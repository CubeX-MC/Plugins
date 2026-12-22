package org.cubexmc.metro.service

import org.bukkit.Location
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.Stop
import org.cubexmc.metro.service.virtual.SpawnMode
import org.cubexmc.metro.train.TrainConsist
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.physics.ConnectedRailPath
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Handles physical train spawning for a line service. */
class TrainSpawner(
    private val plugin: Metro,
    private val service: LineService,
) {
    private val runtime get() = plugin.serviceRuntime

    /**
     * Requests a train at the line's first stop.
     *
     * Paper runs the whole operation and [onComplete] synchronously on the server thread.
     * Folia schedules the world/entity work on the start stop's region and invokes
     * [onComplete] there; the caller (LineService) moves the resulting state back to the
     * service thread.
     */
    fun requestSpawnTrainAtFirstStop(currentTick: Long, onComplete: (TrainInstance?) -> Unit) {
        val line = service.line
        val lineId = service.lineId
        if (line == null) {
            plugin.logger.warning("Line $lineId not found when spawning train.")
            onComplete(null)
            return
        }
        val stops = line.orderedStopIds
        if (stops.size < 2) {
            plugin.logger.warning("Line $lineId needs at least two stops to spawn trains.")
            onComplete(null)
            return
        }
        val startStop = plugin.stopManager.getStop(stops[0])
        val startLocation = startStop?.stopPointLocation
        if (startStop == null || startLocation == null) {
            plugin.logger.warning("Start stop for line $lineId is not configured with a stop point.")
            onComplete(null)
            return
        }
        val action = Runnable {
            plugin.debug("service_spawn", "spawn action start for $lineId at $startLocation")
            val train = try {
                val consist = spawnConsist(line, startStop)
                plugin.debug("service_spawn", "spawn consist for $lineId cars=${consist.getCars().size}")
                if (consist.getCars().isEmpty()) {
                    plugin.logger.warning("Failed to spawn minecart consist for line $lineId.")
                    null
                } else {
                    initializeTrain(line, consist, stops, currentTick)
                }
            } catch (ex: Exception) {
                plugin.logger.warning("Failed to spawn train on $lineId: ${ex.message}")
                null
            }
            plugin.debug("service_spawn", "spawn action result for $lineId: ${train != null}")
            onComplete(train)
        }
        plugin.debug("service_spawn", "request spawn for $lineId tick=$currentTick folia=${runtime.isFolia}")
        if (runtime.isFolia) runtime.atLocation(startLocation, action) else action.run()
    }

    /**
     * Requests a virtual-train materialization.
     *
     * The anchor is chosen with data only (no block reads) so the region task can be
     * submitted from the dispatch thread. Track walking, spawning and initialization then
     * run inside that region; consists whose spawn points leave the region fail closed in
     * [spawnConsistAt].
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
        val line = service.line
        if (line == null) {
            onComplete(null)
            return
        }
        val stops = line.orderedStopIds
        if (stops.size < 2) {
            onComplete(null)
            return
        }
        val anchor = spawnAnchor(stops, targetStopId, fromStopIndex)
        if (anchor == null) {
            plugin.logger.warning("Failed to find spawn anchor for line ${service.lineId} at $targetStopId")
            onComplete(null)
            return
        }
        val action = Runnable {
            val train = try {
                spawnForVirtualNow(
                    line,
                    stops,
                    currentTick,
                    fromStopIndex,
                    toStopIndex,
                    progress,
                    virtualTrainId,
                    targetStopId,
                )
            } catch (ex: Exception) {
                plugin.logger.warning("Failed to materialize train on ${service.lineId}: ${ex.message}")
                null
            }
            onComplete(train)
        }
        if (runtime.isFolia) runtime.atLocation(anchor, action) else action.run()
    }

    /** Data-only scheduling anchor: target stop, then departure stop, then first stop. */
    private fun spawnAnchor(stops: List<String>, targetStopId: String, fromStopIndex: Int): Location? =
        plugin.stopManager.getStop(targetStopId)?.stopPointLocation
            ?: stops.getOrNull(fromStopIndex)?.let { plugin.stopManager.getStop(it)?.stopPointLocation }
            ?: plugin.stopManager.getStop(stops[0])?.stopPointLocation

    private fun spawnForVirtualNow(
        line: Line,
        stops: List<String>,
        currentTick: Long,
        fromStopIndex: Int,
        toStopIndex: Int,
        progress: Double,
        virtualTrainId: UUID,
        targetStopId: String,
    ): TrainInstance? {
        val lineId = service.lineId
        val mode = SpawnMode.from(plugin.localSpawnMode, SpawnMode.CURRENT_STOP) ?: SpawnMode.CURRENT_STOP
        var spawnLoc: Location? = null
        var yaw = 0f
        var effectiveFromIndex = fromStopIndex

        when (mode) {
            SpawnMode.MID_SEGMENT -> {
                spawnLoc = findMidSegmentSpawnLocation(stops, fromStopIndex, toStopIndex, progress)
                if (spawnLoc != null) {
                    yaw = computeYawBetweenStops(stops, fromStopIndex)
                } else {
                    val fromStop = stopAt(stops, fromStopIndex)
                    val stopPoint = fromStop?.stopPointLocation
                    if (stopPoint != null) {
                        spawnLoc = LocationUtil.center(stopPoint.clone())
                        yaw = fromStop.launchYaw
                        effectiveFromIndex = fromStopIndex
                    }
                }
            }

            SpawnMode.PREVIOUS_STOP -> {
                val fromStop = stopAt(stops, fromStopIndex)
                val stopPoint = fromStop?.stopPointLocation
                if (stopPoint != null) {
                    spawnLoc = LocationUtil.center(stopPoint.clone())
                    yaw = fromStop.launchYaw
                    effectiveFromIndex = fromStopIndex
                }
            }

            SpawnMode.PLATFORM_BOUNDARY -> {
                spawnLoc = findPlatformBoundarySpawnLocation(stops, targetStopId, fromStopIndex)
                if (spawnLoc != null) {
                    yaw = computeYawTowardsStop(targetStopId)
                } else {
                    val fallbackStop = stopAt(stops, fromStopIndex)
                    val stopPoint = fallbackStop?.stopPointLocation
                    if (stopPoint != null) {
                        spawnLoc = LocationUtil.center(stopPoint.clone())
                        yaw = fallbackStop.launchYaw
                    }
                }
            }

            SpawnMode.CURRENT_STOP -> {
                val targetStop = plugin.stopManager.getStop(targetStopId)
                val stopPoint = targetStop?.stopPointLocation
                if (stopPoint != null) {
                    spawnLoc = LocationUtil.center(stopPoint.clone())
                    yaw = targetStop.launchYaw
                    effectiveFromIndex = stops.indexOf(targetStopId).coerceAtLeast(0)
                }
            }
        }

        if (spawnLoc == null) {
            plugin.logger.warning("Failed to find spawn location for line $lineId in mode $mode")
            return null
        }
        var railLoc = findNearestRail(spawnLoc, plugin.localRailSearchRadius)
        if (railLoc == null) {
            plugin.logger.warning("No rail found near spawn location for line $lineId at $spawnLoc")
            val firstStop = plugin.stopManager.getStop(stops[0])
            val firstStopPoint = firstStop?.stopPointLocation
            if (firstStopPoint == null) {
                return null
            }
            railLoc = LocationUtil.center(firstStopPoint.clone())
            yaw = firstStop.launchYaw
            effectiveFromIndex = 0
        } else {
            railLoc = LocationUtil.center(railLoc)
        }

        val consist = spawnConsistAt(railLoc ?: return null, yaw)
        if (consist.getCars().isEmpty()) {
            plugin.logger.warning("Failed to spawn minecart consist for line $lineId")
            return null
        }
        val train = initializeTrain(line, consist, stops, currentTick) ?: return null
        train.virtualTrainId = virtualTrainId

        if (mode == SpawnMode.CURRENT_STOP) {
            train.forceWaitingState(effectiveFromIndex, currentTick)
        } else if (mode == SpawnMode.PLATFORM_BOUNDARY && fromStopIndex == toStopIndex) {
            val targetStop = plugin.stopManager.getStop(targetStopId)
            val targetPoint = targetStop?.stopPointLocation
            if (targetPoint != null) {
                val spawnVec = train.consist.getLeadCar()?.location?.toVector()
                if (spawnVec == null) {
                    train.forceArrivingState(effectiveFromIndex, currentTick)
                } else {
                    val distinctDir = targetPoint.toVector().subtract(spawnVec)
                    if (distinctDir.lengthSquared() > 0.001) {
                        distinctDir.normalize()
                        train.forceArrivingState(effectiveFromIndex, currentTick, distinctDir)
                        val lead = consist.getLeadCar()
                        if (lead != null && !lead.isDead) {
                            lead.velocity = distinctDir.clone().multiply(service.cartSpeed)
                        }
                    } else {
                        train.forceArrivingState(effectiveFromIndex, currentTick)
                    }
                }
            } else {
                train.forceArrivingState(effectiveFromIndex, currentTick)
            }
        } else {
            train.adjustStartIndex(effectiveFromIndex, currentTick)
        }
        return train
    }

    private fun spawnConsist(line: Line, startStop: Stop): TrainConsist {
        val stopPoint = startStop.stopPointLocation ?: return TrainConsist()
        val basePoint = LocationUtil.center(stopPoint.clone()) ?: throw NullPointerException("location")
        return spawnConsistAt(basePoint, startStop.launchYaw)
    }

    private fun initializeTrain(line: Line, consist: TrainConsist, stops: List<String>, tick: Long): TrainInstance? =
        try {
            TrainInstance(
                service,
                line,
                consist,
                stops,
                tick,
                service.dwellTicks,
                runtime = plugin.serviceRuntime,
            )
        } catch (ex: Exception) {
            cleanupIncompleteConsist(consist)
            plugin.logger.warning("Failed to initialize train on ${line.id}: ${ex.message}")
            null
        }

    private fun spawnConsistAt(initialBasePoint: Location, yaw: Float): TrainConsist {
        val consist = TrainConsist()
        var direction = vectorFromYawOrNull(yaw)
        if (direction == null || direction.lengthSquared() == 0.0) {
            direction = Vector(0, 0, 1)
        }
        val railSearchRadius = max(2, plugin.localRailSearchRadius)
        val basePoint = findNearestRail(initialBasePoint, railSearchRadius) ?: initialBasePoint
        val railDirection = LocationUtil.railDirection(basePoint, direction)
        if (railDirection != null && railDirection.lengthSquared() > 1.0e-6) {
            railDirection.y = 0.0
            if (railDirection.lengthSquared() > 1.0e-6) {
                direction = railDirection.normalize()
            }
        }
        val spacing = service.trainSpacing
        val maxSpeed = service.cartSpeed
        val trainCars = service.trainCars
        plugin.debug(
            "service_spawn",
            "consist plan line=${service.lineId} base=$basePoint dir=$direction cars=$trainCars",
        )
        // The conservative world/route reservation below is the real occupancy guard.
        // Scanning other trains' live cart positions is Paper-only; on Folia those carts
        // may belong to another region.
        if (!runtime.isFolia && service.activeTrains.any { train -> train.consist.getCars().any { cart ->
                !cart.isDead && cart.world == basePoint.world && cart.location.distanceSquared(basePoint) < (trainCars * spacing + 1) * (trainCars * spacing + 1)
            } }) return consist
        val spawnPoints = ArrayList<Location>()
        val occupiedTrack = HashSet<String>()
        for (index in 0 until trainCars) {
            val path = ConnectedRailPath.walk(basePoint, direction.clone().multiply(-1), index * spacing)
            if (!path.complete) {
                plugin.logger.warning("Not enough connected rail behind the platform for $trainCars cars on ${service.lineId}")
                return consist
            }
            val spawnLoc = path.location
            spawnLoc.yaw = yaw
            spawnPoints.add(spawnLoc)
            for (point in path.points) occupiedTrack.add("track:${spawnLoc.world?.name}:${kotlin.math.floor(point.x).toInt()},${kotlin.math.floor(point.y).toInt()},${kotlin.math.floor(point.z).toInt()}")
        }
        // Reserve the conservative world scope before spawning, otherwise multiple
        // narrow platform leases could deadlock when an unmapped line departs.
        val worldFallback = "track:${basePoint.world?.name}:*"
        if (service.line?.orderedStopIds?.zipWithNext()?.any { (from, to) ->
                worldFallback in service.sectionTrackKeys(from, to)
            } == true) occupiedTrack.add(worldFallback)
        if (runtime.isFolia) {
            // Starting/spawning carts is only legal in the region owning their chunk. A
            // consist that would straddle a region boundary is refused as a whole instead
            // of spawning a partial train or touching another region.
            val outside = spawnPoints.firstOrNull { !runtime.owns(it) }
            if (outside != null) {
                plugin.logger.warning(
                    "Consist for ${service.lineId} would leave the owning region at " +
                        "${outside.world?.name}:${outside.blockX},${outside.blockY},${outside.blockZ}; refusing it",
                )
                return consist
            }
        }
        val owner = UUID.randomUUID()
        val reservation = "spawn:$owner"
        if (!service.blockSectionManager.tryEnter(reservation, owner, occupiedTrack)) {
            plugin.logger.warning("Spawn reservation conflict for ${service.lineId}; skipping this spawn attempt")
            return consist
        }
        plugin.debug("service_spawn", "consist reserved line=${service.lineId} keys=${occupiedTrack.size}")
        consist.reservationOwner = owner
        consist.spawnReservation = reservation
        for (spawnLoc in spawnPoints) {
            val world = spawnLoc.world ?: throw NullPointerException("world")
            val cart = try { world.spawn(spawnLoc, Minecart::class.java) { minecart ->
                minecart.customName = plugin.trainName
                minecart.isCustomNameVisible = plugin.isTrainNameVisible
                minecart.isSlowWhenEmpty = false
                minecart.maxSpeed = maxSpeed
                minecart.setGravity(false)
                plugin.debug("service_spawn", "spawned cart persistent=${minecart.isPersistent}")
            } } catch (ex: Exception) {
                cleanupIncompleteConsist(consist)
                plugin.logger.warning("Failed to spawn consist for ${service.lineId}: ${ex.message}")
                return consist
            }
            consist.addCar(cart)
        }
        if (consist.getCars().size != trainCars) {
            cleanupIncompleteConsist(consist)
        }
        return consist
    }

    private fun findMidSegmentSpawnLocation(
        stops: List<String>,
        fromIndex: Int,
        toIndex: Int,
        progress: Double,
    ): Location? {
        if (fromIndex !in stops.indices || toIndex !in stops.indices) {
            return null
        }
        val fromStop = plugin.stopManager.getStop(stops[fromIndex]) ?: return null
        val toStop = plugin.stopManager.getStop(stops[toIndex]) ?: return null
        val from = fromStop.stopPointLocation ?: return null
        val to = toStop.stopPointLocation ?: return null
        val world = from.world ?: return null
        if (world != to.world) {
            return null
        }
        val progressClamped = max(0.0, min(1.0, progress))
        val interpolated = Location(
            world,
            from.x + (to.x - from.x) * progressClamped,
            from.y + (to.y - from.y) * progressClamped,
            from.z + (to.z - from.z) * progressClamped,
        )
        return findNearestRail(interpolated, plugin.localRailSearchRadius)
    }

    @Suppress("UNUSED_PARAMETER")
    private fun findPlatformBoundarySpawnLocation(
        stops: List<String>,
        targetStopId: String,
        fromIndex: Int,
    ): Location? {
        val targetStop = plugin.stopManager.getStop(targetStopId) ?: return null
        val stopPoint = targetStop.stopPointLocation ?: return null
        var launchDir = vectorFromYawOrNull(targetStop.launchYaw)
        if (launchDir == null || launchDir.lengthSquared() < 1.0e-6) {
            launchDir = Vector(1, 0, 0)
        } else {
            launchDir = launchDir.normalize()
        }
        val corner1 = targetStop.corner1
        val corner2 = targetStop.corner2
        if (corner1 != null && corner2 != null && corner1.world != null && corner1.world == corner2.world) {
            val minX = min(corner1.x, corner2.x)
            val maxX = max(corner1.x, corner2.x)
            val minZ = min(corner1.z, corner2.z)
            val maxZ = max(corner1.z, corner2.z)
            val entryPoint = stopPoint.clone()
            if (abs(launchDir.x) > abs(launchDir.z)) {
                entryPoint.x = if (launchDir.x > 0) minX - 3.0 else maxX + 3.0
            } else {
                entryPoint.z = if (launchDir.z > 0.0) minZ - 3.0 else maxZ + 3.0
            }
            return findNearestRail(entryPoint, plugin.localRailSearchRadius + 3)
        }
        val approxEntry = stopPoint.clone().subtract(launchDir.multiply(20.0))
        return findNearestRail(approxEntry, plugin.localRailSearchRadius)
    }

    private fun computeYawBetweenStops(stops: List<String>, fromIndex: Int): Float {
        if (fromIndex !in stops.indices) {
            return 0f
        }
        return stopAt(stops, fromIndex)?.launchYaw ?: 0f
    }

    private fun computeYawTowardsStop(toStopId: String): Float =
        plugin.stopManager.getStop(toStopId)?.launchYaw ?: 0f

    private fun stopAt(stops: List<String>, index: Int): Stop? =
        plugin.stopManager.getStop(stops[index])

    private fun findNearestRail(center: Location, radius: Int): Location? =
        LocationUtil.findNearestRail(center, max(0, radius).toDouble())

    private fun vectorFromYawOrNull(yaw: Float): Vector? = LocationUtil.vectorFromYaw(yaw)

    private fun cleanupIncompleteConsist(consist: TrainConsist) {
        val owner = consist.reservationOwner
        if (owner != null) consist.spawnReservation?.let { service.blockSectionManager.leave(it, owner) }
        consist.spawnReservation = null
        for (cart in consist.getCars()) {
            if (!cart.isDead) {
                cart.remove()
            }
        }
        consist.clear()
    }
}
