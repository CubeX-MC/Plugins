package org.cubexmc.metro.service

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.entity.Minecart
import org.bukkit.persistence.PersistentDataType
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.service.strategy.GlobalDispatchStrategy
import org.cubexmc.metro.service.strategy.LocalDispatchStrategy
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.SchedulerUtil
import org.cubexmc.scheduler.CubexTask
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LineServiceManager(
    private val plugin: Metro,
    private val runtime: org.cubexmc.metro.runtime.ServiceRuntime = plugin.serviceRuntime,
) {
    private val lineIdToService: MutableMap<String, LineService> = ConcurrentHashMap()
    private val trainsById: MutableMap<UUID, TrainInstance> = ConcurrentHashMap()
    private val trainsByMinecart: MutableMap<UUID, TrainInstance> = ConcurrentHashMap()
    private val cartIdsByTrain = ConcurrentHashMap<UUID, List<UUID>>()
    private val trainKey = NamespacedKey(plugin, "train-id")
    private val modelKey = NamespacedKey(plugin, "visual-model")
    private val leashKey = NamespacedKey(plugin, "leash-dummy")
    private val blockSectionManager = BlockSectionManager()
    private val chunkTickets = PluginChunkTickets(plugin)
    private val liveTrainRegistry = LiveTrainRegistry(plugin)
    private val liveSaveInFlight = AtomicBoolean()
    private var liveSaveScheduledTick = -1L
    private var heartbeat: CubexTask? = null
    private var operationMode: OperationMode? = OperationMode.from(plugin.serviceModeRaw, OperationMode.LOCAL)
    private var lastMetricsLogTick = -1L

    init {
        for (line in plugin.lineManager.getAllLines()) {
            if (line.isServiceEnabled) {
                createAndRegisterService(line.id, line.headwaySeconds, line.dwellTicks, line.trainCars)
            }
        }
    }

    fun start() = startHeartbeat()

    private fun startHeartbeat() {
        stopHeartbeat()
        val period = maxOf(1L, plugin.serviceHeartbeatIntervalTicks.toLong())
        heartbeat = plugin.taskScheduler.runGlobalTimer(
            Runnable {
                val currentTick = SchedulerUtil.getCurrentTick()
                val startNanos = System.nanoTime()
                for (service in lineIdToService.values) {
                    service.tick(currentTick % period == 0L)
                }
                try { plugin.journeyStore?.flush() }
                catch (ex: Exception) {
                    plugin.logger.severe("Journey checkpoints failed; stopping services: ${ex.message}")
                    quiesce()
                    return@Runnable
                }
                if (currentTick % period == 0L) {
                    plugin.lineManager.tick()
                    plugin.stopManager.tick()
                }
                maybeLogServiceMetrics(currentTick, System.nanoTime() - startNanos)
                maybePersistLiveLocations(currentTick)
            },
            1L,
            1L,
        )
    }

    private fun stopHeartbeat() {
        val currentHeartbeat = heartbeat ?: return
        currentHeartbeat.cancel()
        heartbeat = null
    }

    fun shutdown() {
        // Folia halts regions before onDisable; persist the last known train poses so the
        // next startup can reclaim tagged remnants region-locally.
        persistLiveLocations(sync = true, log = true)
        quiesce()
        chunkTickets.close()
        plugin.lineManager.saveLines()
        plugin.stopManager.saveStops()
        if (!runtime.isFolia) {
            // Paper's quiesce removes the trains inline, so there is nothing left to reclaim.
            liveTrainRegistry.clear()
        }
    }

    /** End journeys against the old topology/provider before reloading either. */
    fun quiesce() {
        quiesceAsync(null)
    }

    /**
     * Async quiesce used by the Folia reload path: heartbeats stop immediately, the
     * registries are cleared, and each service retires its trains on the train threads.
     * [onComplete] runs on the service (global) thread.
     */
    fun quiesceAsync(onComplete: (() -> Unit)?) {
        stopHeartbeat()
        val services = ArrayList(lineIdToService.values)
        lineIdToService.clear()
        trainsById.clear()
        trainsByMinecart.clear()
        cartIdsByTrain.clear()
        if (!runtime.isFolia) {
            for (service in services) {
                service.shutdown()
            }
            onComplete?.invoke()
            return
        }
        if (services.isEmpty()) {
            onComplete?.invoke()
            return
        }
        val remaining = java.util.concurrent.atomic.AtomicInteger(services.size)
        for (service in services) {
            service.shutdownAsync {
                if (remaining.decrementAndGet() == 0) {
                    runtime.global(Runnable { onComplete?.invoke() })
                }
            }
        }
    }

    fun getService(lineId: String): LineService? = lineIdToService[lineId]

    fun registerService(lineId: String, service: LineService) {
        lineIdToService[lineId] = service
    }

    fun createAndRegisterService(
        lineId: String,
        headwaySeconds: Int,
        dwellTicks: Int,
        trainCars: Int,
    ): LineService {
        val service = LineService(
            plugin,
            this,
            lineId,
            headwaySeconds,
            dwellTicks,
            trainCars,
            createStrategy(),
        )
        registerService(lineId, service)
        return service
    }

    private fun createStrategy(): DispatchStrategy =
        if (operationMode == OperationMode.GLOBAL) GlobalDispatchStrategy() else LocalDispatchStrategy()

    fun estimateNextEtaSeconds(lineId: String, stopId: String): Int {
        val service = lineIdToService[lineId] ?: return plugin.serviceDefaultHeadwaySeconds
        return service.estimateNextEtaSeconds(SchedulerUtil.getCurrentTick(), stopId)
    }

    fun startService(line: Line?) {
        if (line == null || lineIdToService.containsKey(line.id)) {
            return
        }
        createAndRegisterService(line.id, line.headwaySeconds, line.dwellTicks, line.trainCars)
    }

    fun requestStop(lineId: String?, stopId: String?) {
        if (lineId == null || stopId == null) {
            return
        }
        var service = lineIdToService[lineId]
        if (service == null) {
            val line = plugin.lineManager.getLine(lineId)
            if (line != null && line.isServiceEnabled) {
                startService(line)
                service = lineIdToService[lineId]
            }
        }
        service?.requestStop(stopId, SchedulerUtil.getCurrentTick())
    }

    fun stopService(lineId: String) {
        lineIdToService.remove(lineId)?.shutdown()
    }

    fun rebuildFromLines() {
        quiesce()
        rebuildFromLinesAfterQuiesce()
    }

    /** Rebuilds services after an asynchronous quiesce (Folia reload path). */
    fun rebuildFromLinesAfterQuiesce() {
        operationMode = OperationMode.from(plugin.serviceModeRaw, OperationMode.LOCAL)

        for (line in plugin.lineManager.getAllLines()) {
            if (line.isServiceEnabled) {
                createAndRegisterService(line.id, line.headwaySeconds, line.dwellTicks, line.trainCars)
            }
        }
        startHeartbeat()
    }

    fun getBlockSectionManager(): BlockSectionManager = blockSectionManager
    fun getChunkTickets(): PluginChunkTickets = chunkTickets

    fun getTrainKey(): NamespacedKey = trainKey

    fun debugChunkTicketSnapshot(): String = chunkTickets.debugSnapshot()

    fun registerTrain(train: TrainInstance) {
        trainsById[train.id] = train
        val ids = train.consist.getCars().map { it.uniqueId }
        cartIdsByTrain[train.id] = ids
        ids.forEach { trainsByMinecart[it] = train }
    }

    fun unregisterTrain(train: TrainInstance) {
        trainsById.remove(train.id)
        cartIdsByTrain.remove(train.id)?.forEach { trainsByMinecart.remove(it, train) }
    }

    fun getTrainByMinecart(minecartId: UUID): TrainInstance? = trainsByMinecart[minecartId]
    fun getTrainByPassenger(player: org.bukkit.entity.Player): TrainInstance? = trainsById.values.firstOrNull { it.isPassenger(player) }
    fun hasTrain(id: String): Boolean = try { trainsById.containsKey(UUID.fromString(id)) } catch (_: IllegalArgumentException) { false }

    private fun maybeLogServiceMetrics(currentTick: Long, tickElapsedNanos: Long) {
        val metricsInterval = plugin.serviceMetricsLogIntervalTicks
        if (metricsInterval <= 0 ||
            lastMetricsLogTick >= 0 && currentTick - lastMetricsLogTick < metricsInterval
        ) {
            return
        }
        lastMetricsLogTick = currentTick
        var totalActiveTrains = 0L
        var totalSpawns = 0L
        var totalUpdates = 0L
        for (service in lineIdToService.values) {
            totalActiveTrains += service.activeTrains.size
            totalSpawns += service.totalSpawns
            totalUpdates += service.totalTrainUpdates
        }
        plugin.logger.info(
            "[ServiceMetrics] services=${lineIdToService.size}" +
                ", activeTrains=$totalActiveTrains" +
                ", totalSpawns=$totalSpawns" +
                ", totalTrainUpdates=$totalUpdates" +
                ", heartbeatNanos=$tickElapsedNanos",
        )
    }

    private fun collectLiveSnapshots(): List<LiveTrainRegistry.Snapshot> =
        trainsById.values.mapNotNull { train ->
            val location = train.lastKnownLeadLocation() ?: return@mapNotNull null
            val world = location.world?.name ?: return@mapNotNull null
            LiveTrainRegistry.snapshot(world, location.x, location.y, location.z, train.id)
        }

    private fun maybePersistLiveLocations(currentTick: Long) {
        if (liveSaveScheduledTick >= 0 &&
            currentTick - liveSaveScheduledTick < LIVE_SAVE_INTERVAL_TICKS
        ) {
            return
        }
        liveSaveScheduledTick = currentTick
        persistLiveLocations(sync = false, log = false)
    }

    private fun persistLiveLocations(sync: Boolean, log: Boolean) {
        val snapshots = collectLiveSnapshots()
        if (snapshots.isEmpty()) {
            if (log) plugin.logger.info("No active train locations to persist")
            liveTrainRegistry.clear()
            return
        }
        if (sync || !runtime.isFolia) {
            liveTrainRegistry.write(snapshots)
        } else if (liveSaveInFlight.compareAndSet(false, true)) {
            plugin.taskScheduler.runAsync(Runnable {
                try { liveTrainRegistry.write(snapshots) } finally { liveSaveInFlight.set(false) }
            })
        }
        if (log) {
            plugin.logger.info("Persisted ${snapshots.size} active train location(s) for startup reclaim")
        }
    }

    /**
     * Schedules region-local reclaim of tagged remnants persisted by a previous (likely dirty)
     * Folia shutdown. Runs at startup; normal service spawns are independent of it.
     */
    fun reclaimPersistedTrainLocations() {
        val snapshots = liveTrainRegistry.read()
        if (snapshots.isEmpty()) return
        plugin.logger.info("Checking ${snapshots.size} persisted train location(s) for restart remnants")
        val remaining = AtomicInteger(snapshots.size)
        for (snapshot in snapshots) {
            val world = Bukkit.getWorld(snapshot.world)
            if (world == null) {
                if (remaining.decrementAndGet() == 0) liveTrainRegistry.clear()
                continue
            }
            val location = Location(world, snapshot.x, snapshot.y, snapshot.z)
            val action = Runnable {
                try {
                    reclaimTaggedEntities(world, location)
                } catch (ex: Exception) {
                    plugin.logger.warning(
                        "Startup reclaim failed near ${snapshot.world}:${snapshot.x}," +
                            "${snapshot.y},${snapshot.z}: ${ex.message}",
                    )
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        runtime.global(Runnable { liveTrainRegistry.clear() })
                    }
                }
            }
            try {
                // A persisted location may name a chunk the server has not loaded yet at
                // enable; getNearbyEntities only sees loaded chunks, so load it first.
                loadChunkAsync(world, location.blockX shr 4, location.blockZ shr 4) {
                    if (runtime.isFolia) runtime.atLocation(location, action) else action.run()
                }
            } catch (ex: Exception) {
                plugin.logger.warning("Could not schedule startup reclaim: ${ex.message}")
                if (remaining.decrementAndGet() == 0) liveTrainRegistry.clear()
            }
        }
    }

    private fun loadChunkAsync(world: org.bukkit.World, chunkX: Int, chunkZ: Int, then: () -> Unit) {
        try {
            val method = world.javaClass.getMethod(
                "getChunkAtAsync",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            )
            val future = method.invoke(world, chunkX, chunkZ, true) as? java.util.concurrent.CompletableFuture<*>
            if (future != null) {
                future.whenComplete { _, _ -> then() }
                return
            }
        } catch (_: Throwable) {
            // Paper-only API; fall through to scheduling the region task directly.
        }
        then()
    }

    private fun reclaimTaggedEntities(world: org.bukkit.World, center: Location) {
        val chunkX = center.blockX shr 4
        val chunkZ = center.blockZ shr 4
        var chunkLoaded = world.isChunkLoaded(chunkX, chunkZ)
        if (!chunkLoaded) {
            try {
                world.getChunkAt(chunkX, chunkZ)
                chunkLoaded = true
            } catch (ex: Exception) {
                plugin.logger.warning("Startup reclaim could not load chunk $chunkX,$chunkZ: ${ex.message}")
            }
        }
        var reclaimed = 0
        var taggedFound = 0
        var scanned = 0
        for (entity in world.getNearbyEntities(center, 48.0, 24.0, 48.0)) {
            scanned++
            val data = entity.persistentDataContainer
            val keys = data.keys
            val tagged = keys.contains(trainKey) || keys.contains(modelKey) || keys.contains(leashKey)
            if (!tagged) continue
            taggedFound++
            if (entity is Minecart && keys.contains(trainKey) && getTrainByMinecart(entity.uniqueId) != null) {
                continue
            }
            if (data.has(modelKey, PersistentDataType.STRING) &&
                plugin.entityModelController?.isModelEntity(entity.uniqueId) == true
            ) {
                continue
            }
            val leashTrain = data.get(leashKey, PersistentDataType.STRING)
            if (leashTrain != null && hasTrain(leashTrain)) continue
            try {
                entity.eject()
                entity.remove()
                reclaimed++
            } catch (ex: Exception) {
                plugin.logger.warning("Could not reclaim tagged remnant ${entity.uniqueId}: ${ex.message}")
            }
        }
        plugin.logger.info(
            "Startup reclaim scan near ${world.name}:${center.blockX},${center.blockY},${center.blockZ} " +
                "chunkLoaded=$chunkLoaded entities=$scanned tagged=$taggedFound reclaimed=$reclaimed",
        )
    }

    private companion object {
        const val LIVE_SAVE_INTERVAL_TICKS = 100L
    }
}
