package org.cubexmc.metro.service

import org.bukkit.NamespacedKey
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.manager.StopManager
import org.cubexmc.metro.model.EntityModelController
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.Stop
import org.cubexmc.metro.service.strategy.GlobalDispatchStrategy
import org.cubexmc.metro.service.strategy.LocalDispatchStrategy
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.LineTopologyUtil
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.util.SchedulerUtil
import java.util.LinkedHashSet
import java.util.UUID
import java.util.function.ToDoubleBiFunction
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

class LineService(
    val plugin: Metro,
    private val manager: LineServiceManager,
    val lineId: String,
    headwaySeconds: Int,
    dwellTicks: Int,
    trainCars: Int,
    private val dispatchStrategy: DispatchStrategy?,
) {
    private val spawner = TrainSpawner(plugin, this)
    private val activeTrainStorage: MutableList<TrainInstance> = java.util.concurrent.CopyOnWriteArrayList()
    private val pendingRemoval: MutableSet<TrainInstance> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    var headwaySeconds = headwaySeconds
    var dwellTicks = dwellTicks
    var trainCars = max(1, trainCars)
        set(value) {
            field = max(1, value)
        }
    @Volatile
    private var lastDepartureTick = -1L
    @Volatile
    var totalTicks = 0L
        private set
    @Volatile
    var totalTrainUpdates = 0L
        private set
    @Volatile
    var totalSpawns = 0L
        private set

    val runtime: org.cubexmc.metro.runtime.ServiceRuntime
        get() = plugin.serviceRuntime

    val headwayTicks: Int
        get() = max(20, headwaySeconds * 20)
    val trainKey: NamespacedKey
        get() = manager.getTrainKey()
    val blockSectionManager: BlockSectionManager
        get() = manager.getBlockSectionManager()
    val chunkTickets: PluginChunkTickets
        get() = manager.getChunkTickets()
    val stopManager: StopManager
        get() = plugin.stopManager
    val line: Line?
        get() = plugin.lineManager.getLine(lineId)
    val activeTrains: List<TrainInstance>
        get() = ArrayList(activeTrainStorage)
    val cartSpeed: Double
        get() {
            val currentLine = line
            if (currentLine != null) {
                val lineSpeed = currentLine.getMaxSpeed() ?: throw NullPointerException("line max speed")
                if (lineSpeed > 0) {
                    return lineSpeed
                }
            }
            return plugin.cartSpeed
        }
    val trainSpacing: Double
        get() {
            val currentLine = line
            var entityType: String? = if (currentLine != null) {
                lineEntityTypeOrNull(currentLine)
            } else {
                EntityModelController.MINECART_ENTITY_TYPE
            }
            val modelController = plugin.entityModelController
            if (currentLine != null && !currentLine.hasEntityTypeOverride() &&
                plugin.config.getBoolean("entity-model.enabled", false) && modelController != null
            ) {
                entityType = modelController.getDefaultEntityTypeRaw()
            }
            return if (modelController != null) {
                modelController.getRecommendedSpacing(entityType, plugin.trainSpacing)
            } else {
                EntityModelController.recommendedSpacing(entityType, plugin.trainSpacing)
            }
        }
    val isGlobalMode: Boolean
        get() = dispatchStrategy is GlobalDispatchStrategy
    val isLoopLine: Boolean
        get() {
            val currentLine = line ?: return false
            return LineTopologyUtil.isLoop(currentLine.orderedStopIds)
        }

    @JvmOverloads
    fun tick(dispatch: Boolean = true) {
        totalTicks++
        val currentTick = SchedulerUtil.getCurrentTick()
        if (dispatch) dispatchStrategy?.tick(this, currentTick)
        updateActiveTrains(currentTick)
    }

    fun shutdown() {
        shutdownInternal(null)
    }

    /**
     * Retires every train; [onDone] runs on the service thread once the structural cleanup
     * of each train has run on its own region (Folia) or inline (Paper).
     */
    fun shutdownAsync(onDone: () -> Unit) {
        shutdownInternal(onDone)
    }

    private fun shutdownInternal(onDone: (() -> Unit)?) {
        if (!runtime.isFolia) {
            for (train in activeTrainStorage) {
                queueTrainRemoval(train)
            }
            flushPendingTrainRemoval()
            onDone?.invoke()
            return
        }
        val trains = ArrayList(activeTrainStorage)
        activeTrainStorage.clear()
        if (trains.isEmpty()) {
            onDone?.invoke()
            return
        }
        if (!plugin.isEnabled) {
            // Plugin disable (Folia halted the region schedulers already): entity work cannot
            // run any more. Leave the tagged carts/models in place for the next startup
            // reclaim instead of mutating and half-removing entities from the shutdown thread.
            for (train in trains) {
                manager.unregisterTrain(train)
                train.abandonForRestart()
            }
            onDone?.invoke()
            return
        }
        val currentTick = SchedulerUtil.getCurrentTick()
        val remaining = java.util.concurrent.atomic.AtomicInteger(trains.size)
        for (train in trains) {
            restoreVirtualAuthorityIfNeeded(train, currentTick)
            manager.unregisterTrain(train)
            val action = Runnable {
                try { train.cleanup() }
                finally { if (remaining.decrementAndGet() == 0) onDone?.invoke() }
            }
            val lead = train.consist.getLeadCar()
            plugin.debug(
                "service_spawn",
                "shutdownAsync line=$lineId train=${train.id} lead=${lead != null} " +
                    "thread=${Thread.currentThread().name}",
            )
            if (lead != null) {
                val inline = runtime.onEntity(lead, action)
                plugin.debug(
                    "service_spawn",
                    "shutdown cleanup scheduled inline=$inline train=${train.id} " +
                        "thread=${Thread.currentThread().name}",
                )
            } else {
                action.run()
            }
        }
    }

    fun refreshStops() {
        val line = line ?: return
        val newStops = line.orderedStopIds
        val currentTick = SchedulerUtil.getCurrentTick()
        dispatchStrategy?.refreshTopology(this, newStops, currentTick)
        if (activeTrainStorage.isEmpty()) {
            return
        }

        val localDispatch = dispatchStrategy as? LocalDispatchStrategy
        var retiredTrains = 0
        var releasedVirtualTrains = 0
        for (train in ArrayList(activeTrainStorage)) {
            val virtualTrainId = train.virtualTrainId
            if (localDispatch != null && virtualTrainId != null) {
                localDispatch.releaseMaterializedTrain(virtualTrainId)
                releasedVirtualTrains++
            }
            train.finishImmediately()
            queueTrainRemoval(train)
            retiredTrains++
        }
        flushPendingTrainRemoval()

        plugin.logger.info(
            "Refreshed topology for line $lineId; retired $retiredTrains active train(s)" +
                if (releasedVirtualTrains > 0) {
                    " and released $releasedVirtualTrains virtual train(s) to prevent stop-index desync."
                } else {
                    " to prevent stop-index desync."
                },
        )
    }

    fun addTrain(train: TrainInstance, currentTick: Long) {
        activeTrainStorage.add(train)
        totalSpawns++
        manager.registerTrain(train)
    }

    fun spawnTrain(currentTick: Long) {
        spawner.requestSpawnTrainAtFirstStop(currentTick) { train ->
            onServiceThread {
                if (train != null) {
                    addTrain(train, currentTick)
                }
            }
        }
    }

    /**
     * Requests a virtual-train materialization. [onComplete] is always invoked on the
     * service thread: immediately on Paper, and through the global scheduler when the
     * spawn itself ran in a region thread on Folia.
     */
    fun requestSpawnTrainForVirtual(
        currentTick: Long,
        fromStopIndex: Int,
        toStopIndex: Int,
        progress: Double,
        virtualTrainId: UUID,
        targetStopId: String,
        onComplete: (TrainInstance?) -> Unit,
    ) {
        spawner.requestSpawnTrainForVirtual(
            currentTick,
            fromStopIndex,
            toStopIndex,
            progress,
            virtualTrainId,
            targetStopId,
        ) { train ->
            onServiceThread {
                if (train != null) {
                    addTrain(train, currentTick)
                }
                onComplete(train)
            }
        }
    }

    private fun onServiceThread(action: () -> Unit) {
        if (runtime.isFolia) runtime.global(Runnable(action)) else action()
    }

    fun requestStop(stopId: String, currentTick: Long) {
        dispatchStrategy?.requestStop(this, stopId, currentTick)
    }

    private fun updateActiveTrains(currentTick: Long) {
        for (train in activeTrainStorage) {
            totalTrainUpdates++
            if (runtime.isFolia) {
                // The global heartbeat only schedules; the actual per-tick train work runs
                // on the lead cart's owning region thread.
                train.requestUpdate(currentTick)
            } else {
                updateTrainInline(train, currentTick)
            }
        }
        flushPendingTrainRemoval()
    }

    private fun updateTrainInline(train: TrainInstance, currentTick: Long) {
        try { train.update(currentTick) }
        catch (ex: Exception) {
            plugin.logger.warning("Train ${train.id} failed on $lineId; retiring it: ${ex.message}")
            train.finishImmediately()
        }
        if (train.isFinished) {
            queueTrainRemoval(train)
        }
    }

    /** Called from the train's owning region thread after a scheduled update finished. */
    fun onTrainScheduledFinished(train: TrainInstance) {
        plugin.debug(
            "service_spawn",
            "scheduled update finished line=$lineId train=${train.id} finished=${train.isFinished} " +
                "thread=${Thread.currentThread().name}",
        )
        queueTrainRemoval(train)
    }

    fun handleTrainDerail(train: TrainInstance?) {
        if (train == null) {
            return
        }
        if (runtime.isFolia) {
            val lead = train.consist.getLeadCar() ?: return
            runtime.onEntity(lead, Runnable {
                train.finishImmediately()
                queueTrainRemoval(train)
            })
            return
        }
        train.finishImmediately()
        queueTrainRemoval(train)
    }

    fun virtualizeBackToPool(train: TrainInstance, currentTick: Long) {
        (dispatchStrategy as? LocalDispatchStrategy)?.returnTrainToPool(train, currentTick)
    }

    private fun queueTrainRemoval(train: TrainInstance?) {
        if (train != null) {
            pendingRemoval.add(train)
        }
    }

    private fun flushPendingTrainRemoval() {
        if (pendingRemoval.isEmpty()) {
            return
        }
        val currentTick = SchedulerUtil.getCurrentTick()
        for (train in pendingRemoval) {
            restoreVirtualAuthorityIfNeeded(train, currentTick)
            manager.unregisterTrain(train)
            activeTrainStorage.remove(train)
            if (runtime.isFolia) {
                // Entity removal has to run on the region owning each cart; cleanup settles
                // the remaining journeys first and then schedules the per-cart work.
                val lead = train.consist.getLeadCar()
                if (lead != null) {
                    runtime.onEntity(lead, Runnable { train.cleanup() })
                } else {
                    train.cleanup()
                }
            } else {
                train.cleanup()
            }
        }
        pendingRemoval.clear()
    }

    private fun restoreVirtualAuthorityIfNeeded(train: TrainInstance?, currentTick: Long) {
        val localDispatch = dispatchStrategy as? LocalDispatchStrategy ?: return
        val virtualTrainId = train?.virtualTrainId ?: return
        if (!localDispatch.isMaterializedTrain(virtualTrainId)) {
            return
        }
        localDispatch.returnTrainToPool(train, currentTick)
    }

    fun estimateNextEtaSeconds(currentTick: Long): Int {
        val headwayTicks = headwayTicks
        if (lastDepartureTick < 0) {
            val mod = currentTick % headwayTicks
            val etaTicks = if (mod == 0L) headwayTicks.toLong() else headwayTicks - mod
            return ceil(etaTicks / 20.0).toInt()
        }
        var elapsed = currentTick - lastDepartureTick
        if (elapsed < 0) {
            elapsed = 0
        }
        var remaining = headwayTicks - elapsed % headwayTicks
        if (remaining == headwayTicks.toLong()) {
            remaining = 0
        }
        return ceil(remaining / 20.0).toInt()
    }

    fun estimateNextEtaSeconds(currentTick: Long, stopId: String?): Int {
        val virtualEta = estimateVirtualEtaSeconds(stopId)
        if (virtualEta != null) {
            return virtualEta
        }
        val departureEtaSeconds = estimateNextEtaSeconds(currentTick).toDouble()
        val line = line
        if (line == null || stopId.isNullOrEmpty()) {
            return ceil(departureEtaSeconds).toInt()
        }
        val etaSeconds = ServiceEtaCalculator.estimateScheduledEtaSeconds(
            line.orderedStopIds,
            stopId,
            dwellTicks,
            departureEtaSeconds,
            ToDoubleBiFunction { fromStopId, toStopId ->
                plugin.travelTimeEstimator.estimateSeconds(lineId, fromStopId, toStopId)
            },
        )
        return ceil(etaSeconds).toInt()
    }

    private fun estimateVirtualEtaSeconds(stopId: String?): Int? {
        val localDispatch = dispatchStrategy as? LocalDispatchStrategy ?: return null
        if (stopId.isNullOrEmpty()) {
            return null
        }
        val line = line ?: return null
        val pool = localDispatch.pool ?: return null
        val stopIds = line.orderedStopIds
        val stopIndex = stopIds.indexOf(stopId)
        if (stopIndex < 0) {
            return null
        }
        val candidate = pool.findBestCandidateForStop(
            stopId,
            stopIds,
            Double.POSITIVE_INFINITY,
            plugin.travelTimeEstimator,
            SchedulerUtil.getCurrentTick(),
        ) ?: return null
        val etaSeconds = candidate.estimateEtaToStop(
            stopIndex,
            plugin.travelTimeEstimator,
            SchedulerUtil.getCurrentTick(),
        )
        if (!etaSeconds.isFinite()) {
            return null
        }
        return max(0, etaSeconds.roundToInt())
    }

    fun isDepartureWindow(currentTick: Long): Boolean =
        lastDepartureTick < 0 || currentTick - lastDepartureTick >= headwayTicks

    fun markDeparture(currentTick: Long) {
        lastDepartureTick = currentTick
    }

    fun tryMarkDeparture(currentTick: Long): Boolean {
        if (!isDepartureWindow(currentTick)) {
            return false
        }
        markDeparture(currentTick)
        return true
    }

    fun markVirtualizedTrain(currentTick: Long) {
        if (!isGlobalMode) {
            lastDepartureTick = max(0L, currentTick - headwayTicks)
        }
    }

    fun computeTravelDirection(fromStop: Stop?, toStop: Stop?): Vector {
        if (fromStop == null) {
            return Vector(0, 0, 1)
        }
        val direction = vectorFromYawOrNull(fromStop.launchYaw)
        return if (direction != null && direction.lengthSquared() > 0) {
            direction.normalize()
        } else {
            Vector(0, 0, 1)
        }
    }

    fun buildSectionKey(fromStopId: String, toStopId: String): String =
        "$lineId:$fromStopId->$toStopId"

    fun sectionTrackKeys(fromId: String, toId: String): Set<String> {
        val currentLine = line ?: return setOf("unmapped")
        val from = stopManager.getStop(fromId)?.stopPointLocation
        val to = stopManager.getStop(toId)?.stopPointLocation
        val points = currentLine.routePoints
        val world = from?.world?.name ?: currentLine.worldName ?: "unknown"
        // Without a trustworthy recording, serialize the world's railway network.
        // This conservatively conflicts with mapped lines too, rather than claiming
        // collision protection from unrelated stop IDs.
        val fallback = setOf("track:$world:*")
        if (from == null || to == null || points.size < 2) return fallback
        fun nearest(location: org.bukkit.Location): Int = points.indices.filter { points[it].worldName() == location.world?.name }
            .minByOrNull { index ->
                val point = points[index]
                val dx = point.x() - location.x; val dy = point.y() - location.y; val dz = point.z() - location.z
                dx * dx + dy * dy + dz * dz
            } ?: -1
        val start = nearest(from); val end = nearest(to)
        if (start < 0 || end < 0) return fallback
        fun error(index: Int, location: org.bukkit.Location): Double {
            val point = points[index]
            return Vector(point.x(), point.y(), point.z()).distanceSquared(location.toVector())
        }
        // Squared-distance tolerance: 4.0 means the stop must lie within 2.0 blocks
        // (inclusive) of the recorded route endpoint; otherwise fall back to the world wildcard.
        if (error(start, from) > 4.0 || error(end, to) > 4.0) return fallback
        val indices = if (end >= start) (start..end).toList() else
            if (isLoopLine) (start until points.size).toList() + (0..end).toList() else (end..start).toList()
        val keys = HashSet<String>()
        val selected = indices.map { points[it] }
        for ((index, point) in selected.withIndex()) {
            val next = selected.getOrNull(index + 1) ?: point
            if (next.worldName() != point.worldName()) {
                keys.add("track:${point.worldName()}:*")
                keys.add("track:${next.worldName()}:*")
                continue
            }
            val distance = Vector(point.x(), point.y(), point.z()).distance(Vector(next.x(), next.y(), next.z()))
            if (!distance.isFinite() || distance > 4.0) return fallback
            val count = max(1, ceil(distance / 0.25).toInt())
            for (step in 0..count) {
                val ratio = step.toDouble() / count
                val x = kotlin.math.floor(point.x() + (next.x() - point.x()) * ratio).toInt()
                val y = kotlin.math.floor(point.y() + (next.y() - point.y()) * ratio).toInt()
                val z = kotlin.math.floor(point.z() + (next.z() - point.z()) * ratio).toInt()
                keys.add("track:${point.worldName()}:$x,$y,$z")
            }
        }
        keys.add("track:${from.world?.name}:${from.blockX},${from.blockY},${from.blockZ}")
        keys.add("track:${to.world?.name}:${to.blockX},${to.blockY},${to.blockZ}")
        return keys.ifEmpty { fallback }
    }

    private fun vectorFromYawOrNull(yaw: Float): Vector? = LocationUtil.vectorFromYaw(yaw)

    private fun lineEntityTypeOrNull(line: Line): String? = line.getEntityType()

    fun refreshPhysicsEngines() {
        for (train in activeTrainStorage) {
            train.refreshPhysicsEngine()
        }
    }

    fun refreshEntityModels() {
        for (train in activeTrainStorage) {
            train.refreshEntityModels()
        }
    }

}
