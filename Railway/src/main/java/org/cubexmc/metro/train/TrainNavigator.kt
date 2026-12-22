package org.cubexmc.metro.train

import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.model.Stop
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.util.MinecartPhysicsUtil
import org.bukkit.Location
import org.cubexmc.metro.physics.ConnectedRailPath
import kotlin.math.min
import kotlin.math.sqrt

class TrainNavigator(
    private val train: TrainInstance,
    val stopIds: List<String>,
) {
    // Read by dispatch/ETA paths while the train thread advances the journey.
    @Volatile var currentIndex: Int = 0
    @Volatile var targetIndex: Int = -1
    @Volatile var sectionKey: String? = null
    @Volatile var travelDirection: Vector? = null

    fun attemptDeparture(currentTick: Long) {
        if (train.hasPendingBoardings()) return
        val departure = TrainNavigatorDecisions.resolveDeparture(stopIds.size, currentIndex, targetIndex)
        if (departure.shouldTerminate) {
            beginTermination(currentTick)
            return
        }
        targetIndex = departure.targetIndex

        val fromId = stopIds[currentIndex]
        val toId = stopIds[targetIndex]

        val fromStop = train.service.stopManager.getStop(fromId)
        val toStop = train.service.stopManager.getStop(toId)
        if (fromStop == null || toStop == null || toStop.stopPointLocation == null) {
            beginTermination(currentTick)
            return
        }

        val section = train.service.buildSectionKey(fromId, toId)
        if (!train.service.blockSectionManager.tryEnter(section, train.id, train.service.sectionTrackKeys(fromId, toId))) {
            // Section already occupied -- another train (or a leaked reservation)
            // is holding it. Surface this to debug so a future "stuck train"
            // report can be diagnosed without spelunking.
            train.service.plugin.debug(
                "train_state_transitions",
                "Departure blocked: section '$section' is occupied; train " +
                    "${train.id} staying in WAITING at $fromId",
            )
            return
        }
        sectionKey = section
        train.reuseSection(section)
        train.releasePlatformAfterDeparture()

        var boostDir: Vector? = LocationUtil.vectorFromYaw(fromStop.launchYaw)
        if (boostDir == null || boostDir.lengthSquared() < 1e-6) {
            boostDir = Vector(0, 0, 1)
        }

        travelDirection = boostDir.normalize()

        train.applyInitialBoost(travelDirection)
        train.physicsEngine.onDeparture(train, fromStop)
        if (train.isFinished) return
        train.publishDepartureEvents(fromStop, toStop)
        train.setState(TrainInstance.TrainState.MOVING, currentTick)
        train.setReadyToDepart(false)
        train.onSegmentStart(currentTick)
    }

    fun checkArrival(currentTick: Long) {
        if (targetIndex < 0 || targetIndex >= stopIds.size) {
            return
        }

        val targetStop = train.service.stopManager.getStop(stopIds[targetIndex])
        val stopPointLocation = targetStop?.stopPointLocation ?: return

        val lead = train.consist.getLeadCar()
        if (lead == null || lead.isDead) {
            return
        }

        if (lead.world != stopPointLocation.world) return
        val distSq = lead.location.distanceSquared(stopPointLocation)
        val leadSpeed = lead.velocity.length()
        if (distSq < 4.0) {
            train.service.plugin.debug(
                "service_spawn",
                "arrival-candidate train=${train.id} stop=${targetStop.id} distSq=$distSq " +
                    "speed=$leadSpeed lead=${lead.location} target=$targetIndex",
            )
        }

        if (ArrivalHeuristics.shouldArrive(distSq, leadSpeed)) {
            train.service.plugin.debug(
                "service_spawn",
                "arrival-decision train=${train.id} stop=${targetStop.id} distSq=$distSq speed=$leadSpeed",
            )
            arriveAtStop(targetStop, currentTick)
        }
    }

    @JvmOverloads
    fun limitSpeedForTarget(location: Location, direction: Vector, maximum: Double, deltaTicks: Double = 1.0): Double {
        val stop = getTargetStopId()?.let { train.service.stopManager.getStop(it) } ?: return maximum
        val target = stop.stopPointLocation ?: return maximum
        if (location.world != target.world) return maximum
        val remaining = ConnectedRailPath.distance(location, target, direction, maximum * maximum / 0.2 + maximum + 3)
            ?: return maximum
        return min(min(maximum, sqrt(0.2 * remaining.coerceAtLeast(0.0))), remaining / deltaTicks.coerceAtLeast(1.0))
    }

    private fun arriveAtStop(stop: Stop, currentTick: Long) {
        handleArrival(stop, currentTick)
    }

    fun handleArrival(stop: Stop, currentTick: Long) {
        if (!train.isMoving) {
            return
        }

        val targetId = getTargetStopId()
        if (targetId == null || targetId != stop.id) {
            return
        }

        val lead = train.consist.getLeadCar()
        val point = stop.stopPointLocation
        if (lead != null && point != null) {
            if (lead.world != point.world || !ArrivalHeuristics.shouldArrive(lead.location.distanceSquared(point), 0.0)) return
            val target = point.clone()
            target.yaw = lead.location.yaw
            target.pitch = lead.location.pitch
            if (!org.cubexmc.metro.physics.CartPositionControl.snap(lead, target, Vector(), train.service.plugin, true)) {
                train.service.plugin.debug(
                    "service_spawn",
                    "handleArrival snap failed train=${train.id} stop=${stop.id} " +
                        "distanceSq=${lead.location.distanceSquared(point)} passengers=${lead.passengers.size}",
                )
                train.finishImmediately()
                return
            }
        }

        if (!train.reserveStoppingFootprint()) {
            train.service.plugin.debug(
                "service_spawn",
                "handleArrival reserveStoppingFootprint failed train=${train.id} stop=${stop.id}",
            )
            train.finishImmediately()
            return
        }
        train.consist.zeroVelocity()
        val occupiedSection = sectionKey
        if (occupiedSection != null) {
            train.retainSectionUntilTailClears(occupiedSection)
            sectionKey = null
        }
        travelDirection = null
        val arrival = TrainNavigatorDecisions.resolveArrival(
            stopIds,
            targetIndex,
            stop.id,
            train.service.isLoopLine,
        )
        if (!arrival.valid) {
            return
        }

        train.setState(arrival.nextState, currentTick)
        train.setReadyToDepart(false)
        currentIndex = arrival.currentIndex
        targetIndex = arrival.targetIndex

        train.physicsEngine.onArrival(train, stop, currentTick)
        train.tryRecordTravelTimeSample(currentTick)
        train.settleArrivalFares()
        train.publishArrivalEvents(stop, arrival.terminal)
    }

    fun beginTermination(currentTick: Long) {
        val occupiedSection = sectionKey
        if (occupiedSection != null) {
            train.service.blockSectionManager.leave(occupiedSection, train.id)
            sectionKey = null
        }
        travelDirection = null
        train.setState(TrainInstance.TrainState.TERMINATING, currentTick)
    }

    fun cleanup() {
        val occupiedSection = sectionKey
        if (occupiedSection != null) {
            train.service.blockSectionManager.leave(occupiedSection, train.id)
            sectionKey = null
        }
    }

    fun getTargetStopId(): String? =
        if (targetIndex >= 0 && targetIndex < stopIds.size) stopIds[targetIndex] else null
}
