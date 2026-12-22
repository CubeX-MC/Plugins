package org.cubexmc.metro.service

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.util.Vector
import org.cubexmc.metro.model.Portal
import org.cubexmc.metro.physics.ConnectedRailPath
import org.cubexmc.metro.physics.MountedEntityTeleport
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.util.SchedulerUtil
import org.cubexmc.metro.util.VersionUtil
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Whole-consist transfer.
 *
 * Paper keeps the historical synchronous transfer: compute destination track, reserve it,
 * detach/teleport/remount the whole passenger tree, then rebuild physics. Folia cannot do
 * that from one thread: the destination geometry is computed in the destination region,
 * then every cart/model is teleported through `Entity.teleportAsync` on its own owner
 * thread, and completion/failure is decided back on the lead cart's train thread.
 */
internal object ServicePortalTransfer {
    fun request(train: TrainInstance, portal: Portal, tick: Long): Boolean {
        if (train.isRelocating || train.isFinished || tick < train.portalCooldownUntil ||
            !train.line.portalIds.contains(portal.id)) return false
        val plugin = train.service.plugin
        val delay = plugin.configFacade.getPortalTeleportDelay().coerceAtLeast(0).toLong()
        try {
            if (VersionUtil.isFolia()) return requestFolia(train, portal, tick, delay)
            effects(train, train.consist.getLeadCar()?.location)
            if (delay == 0L) return transfer(train, portal, tick)
            val generation = train.pauseForPortal(tick)
            val task = plugin.taskScheduler.runGlobalLater(Runnable {
                if (train.releasePortalPause(generation))
                    transfer(train, portal, maxOf(tick + delay, SchedulerUtil.getCurrentTick()))
            }, delay)
            train.installPortalTask(generation, task)
            return true
        } catch (ex: Exception) {
            plugin.logger.warning("Portal ${portal.id} could not start: ${ex.message}")
            train.finishImmediately(); train.cleanup()
            return false
        }
    }

    fun transfer(train: TrainInstance, portal: Portal, tick: Long): Boolean {
        if (train.isRelocating || train.isFinished || tick < train.portalCooldownUntil ||
            !train.line.portalIds.contains(portal.id)) return false
        val plugin = train.service.plugin
        if (VersionUtil.isFolia()) {
            plugin.logger.warning("Service portal ${portal.id} requires the async regional handoff; stopping ${train.id}")
            train.finishImmediately()
            return false
        }
        val destination = portal.getDestination()
        val direction = LocationUtil.vectorFromYaw(portal.destYaw)
        val moves = LinkedHashMap<Entity, Location>()
        val destinationTrack = HashSet<String>()
        var destinationReservation: String? = null
        try {
            if (destination == null || destination.world == null) throw IllegalStateException("Destination world is unavailable")
            for ((index, cart) in train.consist.getCars().withIndex()) {
                if (cart.isDead) throw IllegalStateException("Consist contains a retired cart")
                val path = ConnectedRailPath.walk(destination, direction.clone().multiply(-1), index * train.service.trainSpacing, true)
                if (!path.complete) throw IllegalStateException("Destination lacks enough connected track")
                val target = path.location.apply { yaw = portal.destYaw }
                moves[cart] = target
                for (point in path.points) destinationTrack.add("track:${target.world?.name}:${kotlin.math.floor(point.x).toInt()},${kotlin.math.floor(point.y).toInt()},${kotlin.math.floor(point.z).toInt()}")
                val model = plugin.entityModelController?.getModelEntity(cart)
                if (model != null) {
                    if (model.isDead) throw IllegalStateException("Visual model is retired")
                    moves[model] = target.clone().add(0.0, model.location.y - cart.location.y, 0.0)
                }
            }
            val reservation = "portal:${train.id}:${java.util.UUID.randomUUID()}"
            if (!train.service.blockSectionManager.tryEnter(reservation, train.id, destinationTrack))
                throw IllegalStateException("Destination track is occupied")
            destinationReservation = reservation
            train.beginPortalTransfer(tick)
            train.holdTemporarySection(reservation)
            for ((entity, target) in moves) if (!MountedEntityTeleport.move(entity, target, train))
                throw IllegalStateException("Entity transfer or passenger remount failed: ${entity.uniqueId}")
            train.completePortalTransfer(direction, tick)
            effects(train, destination)
            return true
        } catch (ex: Exception) {
            // A partially transferred train is retired as a unit; no replacement cars
            // or new boarding transaction are created. Cleanup settles the old journeys.
            plugin.logger.warning("Portal ${portal.id} failed for train ${train.id}: ${ex.message}")
            destinationReservation?.let { train.service.blockSectionManager.leave(it, train.id) }
            train.isRelocating = false
            train.finishImmediately()
            train.cleanup()
            return false
        }
    }

    // ---------------------------------------------------------------------------------
    // Folia: destination plan in the destination region, per-entity teleports on the
    // owning region, completion on the train thread.
    // ---------------------------------------------------------------------------------

    private class FoliaPlan(
        val moves: List<Pair<Entity, Location>>,
        val direction: Vector,
        val destination: Location,
        val reservation: String,
        val destinationTrack: Set<String>,
    )

    private fun requestFolia(train: TrainInstance, portal: Portal, tick: Long, delay: Long): Boolean {
        val plugin = train.service.plugin
        val runtime = plugin.serviceRuntime
        val lead = train.consist.getLeadCar() ?: return false
        effectsAt(train, lead.location)
        val generation = train.pauseForPortal(tick)
        if (delay <= 0L) {
            startFoliaTransfer(train, portal, tick, generation)
            return true
        }
        val task = plugin.taskScheduler.runGlobalLater(Runnable {
            runtime.onEntity(lead, Runnable {
                if (!train.isPortalRequestCurrent(generation)) return@Runnable
                train.installPortalTask(generation, null)
                startFoliaTransfer(train, portal, maxOf(tick + delay, SchedulerUtil.getCurrentTick()), generation)
            })
        }, delay)
        train.installPortalTask(generation, task)
        return true
    }

    private fun startFoliaTransfer(train: TrainInstance, portal: Portal, tick: Long, generation: Long) {
        val plugin = train.service.plugin
        val runtime = plugin.serviceRuntime
        val lead = train.consist.getLeadCar()
        val destination = portal.getDestination()
        if (lead == null || destination?.world == null) {
            failFoliaTransfer(train, portal, generation, "destination world is unavailable", null)
            return
        }
        val direction = LocationUtil.vectorFromYaw(portal.destYaw)
        val planFuture = CompletableFuture<FoliaPlan?>()
        runtime.atLocation(destination, Runnable {
            planFuture.complete(
                try { buildFoliaPlan(train, portal, destination, direction) }
                catch (ex: Exception) {
                    plugin.logger.warning("Portal ${portal.id} destination plan failed: ${ex.message}")
                    null
                },
            )
        })
        planFuture.thenAccept { plan ->
            if (plan == null) {
                failFoliaTransfer(train, portal, generation, "destination plan rejected", null)
                return@thenAccept
            }
            runtime.onEntity(lead, Runnable {
                continueFoliaTransfer(train, portal, tick, generation, plan)
            })
        }
    }

    /** Runs in the destination region: pure geometry + a thread-safe reservation. */
    private fun buildFoliaPlan(
        train: TrainInstance,
        portal: Portal,
        destination: Location,
        direction: Vector,
    ): FoliaPlan? {
        val plugin = train.service.plugin
        val controller = plugin.entityModelController
        val moves = ArrayList<Pair<Entity, Location>>()
        val destinationTrack = HashSet<String>()
        for ((index, cart) in train.consist.getCars().withIndex()) {
            val path = ConnectedRailPath.walk(
                destination,
                direction.clone().multiply(-1),
                index * train.service.trainSpacing,
                true,
            )
            if (!path.complete) {
                plugin.logger.warning("Portal ${portal.id}: destination lacks enough connected track")
                return null
            }
            val target = path.location.apply { yaw = portal.destYaw }
            moves.add(cart to target)
            for (point in path.points) {
                destinationTrack.add(
                    "track:${target.world?.name}:${kotlin.math.floor(point.x).toInt()}," +
                        "${kotlin.math.floor(point.y).toInt()},${kotlin.math.floor(point.z).toInt()}",
                )
            }
            val modelTarget = controller?.modelTargetFor(cart, target)
            val model = controller?.getModelEntity(cart)
            if (model != null && modelTarget != null) {
                moves.add(model to modelTarget)
            }
        }
        val reservation = "portal:${train.id}:${UUID.randomUUID()}"
        if (!train.service.blockSectionManager.tryEnter(reservation, train.id, destinationTrack)) {
            plugin.logger.warning("Portal ${portal.id}: destination track is occupied")
            return null
        }
        return FoliaPlan(moves, direction, destination, reservation, destinationTrack)
    }

    /** Runs on the lead cart's train thread. */
    private fun continueFoliaTransfer(
        train: TrainInstance,
        portal: Portal,
        tick: Long,
        generation: Long,
        plan: FoliaPlan,
    ) {
        val plugin = train.service.plugin
        val runtime = plugin.serviceRuntime
        if (!train.isPortalRequestCurrent(generation)) {
            train.service.blockSectionManager.leave(plan.reservation, train.id)
            return
        }
        try {
            train.beginPortalTransfer(tick)
            train.holdTemporarySection(plan.reservation)
        } catch (ex: Exception) {
            train.service.blockSectionManager.leave(plan.reservation, train.id)
            failFoliaTransfer(train, portal, generation, ex.message ?: "begin transfer failed", null)
            return
        }
        val transfers = plan.moves.map { (entity, target) -> runtime.teleport(entity, target) }
        CompletableFuture.allOf(*transfers.toTypedArray()).whenComplete { _, failure ->
            val action = Runnable {
                if (failure == null) {
                    if (train.isPortalRequestCurrent(generation)) {
                        train.completePortalTransfer(plan.direction, tick)
                        effectsAt(train, plan.destination)
                    } else {
                        train.service.blockSectionManager.leave(plan.reservation, train.id)
                    }
                } else {
                    train.service.blockSectionManager.leave(plan.reservation, train.id)
                    failFoliaTransfer(
                        train,
                        portal,
                        generation,
                        failure.message ?: failure.javaClass.simpleName,
                        null,
                    )
                }
            }
            val lead = train.consist.getLeadCar()
            if (lead != null) runtime.onEntity(lead, action) else action.run()
        }
    }

    private fun failFoliaTransfer(
        train: TrainInstance,
        portal: Portal,
        generation: Long,
        reason: String,
        reservation: String?,
    ) {
        val plugin = train.service.plugin
        plugin.logger.warning("Portal ${portal.id} failed for train ${train.id} on Folia: $reason")
        reservation?.let { train.service.blockSectionManager.leave(it, train.id) }
        if (train.isPortalRequestCurrent(generation)) train.releasePortalPause(generation)
        train.isRelocating = false
        train.finishImmediately()
        train.cleanup()
    }

    private fun effectsAt(train: TrainInstance, location: Location?) {
        if (location == null) return
        val plugin = train.service.plugin
        val action = Runnable { effects(train, location) }
        if (plugin.serviceRuntime.isFolia) plugin.serviceRuntime.atLocation(location, action) else action.run()
    }

    private fun effects(train: TrainInstance, location: Location?) {
        try { train.service.plugin.portalManager?.playEffects(location) }
        catch (ex: Exception) { train.service.plugin.logger.warning("Portal effects failed: ${ex.message}") }
    }
}
