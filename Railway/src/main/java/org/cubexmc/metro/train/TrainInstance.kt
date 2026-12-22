package org.cubexmc.metro.train

import java.util.UUID
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.HumanEntity
import org.bukkit.entity.Minecart
import org.bukkit.entity.Player
import org.cubexmc.core.setUuid
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.control.TrainControlMode
import org.cubexmc.metro.estimation.TravelTimeEstimator
import org.cubexmc.metro.event.MetroTrainArrivalEvent
import org.cubexmc.metro.event.MetroTrainDepartureEvent
import org.cubexmc.metro.model.EntityModelController
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.Stop
import org.cubexmc.metro.physics.KinematicRailPhysics
import org.cubexmc.metro.physics.LeashedRailPhysics
import org.cubexmc.metro.physics.ReactiveRailPhysics
import org.cubexmc.metro.physics.TrainPhysicsEngine
import org.cubexmc.metro.physics.CartObservation
import org.cubexmc.metro.physics.CartMotionCommand
import org.cubexmc.metro.physics.PhysicsMotionPlanner
import org.cubexmc.metro.physics.OwnedCartMotion
import org.cubexmc.metro.physics.RailPoint
import org.cubexmc.metro.runtime.AsyncCartTransport
import org.cubexmc.metro.runtime.ServiceRuntime
import org.cubexmc.metro.service.LineService
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.util.SchedulerUtil
import org.cubexmc.scheduler.CubexTask
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class TrainInstance @JvmOverloads constructor(
    service: LineService?,
    line: Line?,
    consist: TrainConsist?,
    orderedStopIds: List<String>?,
    spawnTick: Long,
    dwellTicks: Int,
    private val monotonicNanos: java.util.function.LongSupplier = java.util.function.LongSupplier(System::nanoTime),
    runtime: ServiceRuntime? = null,
) {
    enum class TrainState {
        WAITING,
        MOVING,
        TERMINATING,
        FINISHED,
    }

    val id: UUID = consist?.reservationOwner ?: UUID.randomUUID()
    val service: LineService = service ?: throw NullPointerException("service")
    val line: Line = line ?: throw NullPointerException("line")
    val consist: TrainConsist = consist ?: throw NullPointerException("consist")
    val navigator: TrainNavigator
    private val key: NamespacedKey

    /**
     * Thread-ownership boundary. The synchronous runtime keeps Paper's historical
     * behaviour; the Folia runtime schedules train work on the lead cart's region.
     */
    private val runtime: ServiceRuntime = runtime ?: ServiceRuntime.synchronous()

    /** Folia-only bridge for carts that are currently queued on another region. */
    private val asyncTransport: AsyncCartTransport? =
        if (this.runtime.isFolia) {
            AsyncCartTransport(this.runtime, this.service.plugin) { _, error -> handleAsyncMotionFailure(error) }
        } else {
            null
        }

    @Volatile
    private var asyncMotionFailure: Throwable? = null

    @Volatile
    private var state: TrainState
    @Volatile
    private var stateSinceTick: Long
    @Volatile
    private var cleaned = false
    private val dwellTicks: Int
    private var readyToDepart = false
    @Volatile
    private var segmentStartTick = -1L
    @Volatile
    private var segmentStartNanos = 0L
    @Volatile
    private var segmentFromStopId: String? = null
    @Volatile
    private var segmentToStopId: String? = null
    @Volatile
    private var lastUpdateTick = spawnTick
    private val segmentDepartPassengers = HashSet<UUID>()
    private var idleVirtualTicks = 0L
    private var stalledTicks = 0

    private val passengerRegistry = TrainPassengerRegistry()
    private val journeys = HashMap<UUID, JourneyFare>()
    private var lastJourneyLocation: Location? = null
    private val pendingBoardings = java.util.concurrent.ConcurrentHashMap<UUID, Long>()
    private val retainedSections = HashMap<String, Double>()
    private var platformSection = this.consist.spawnReservation

    fun reserveBoarding(playerId: UUID): Boolean = pendingBoardings.putIfAbsent(playerId, SchedulerUtil.getCurrentTick() + 40L) == null
    fun releaseBoarding(playerId: UUID) { pendingBoardings.remove(playerId) }
    fun hasPendingBoardings(): Boolean {
        val now = SchedulerUtil.getCurrentTick()
        pendingBoardings.entries.removeIf { it.value < now }
        return pendingBoardings.isNotEmpty()
    }
    fun isBoardingReserved(playerId: UUID): Boolean = (pendingBoardings[playerId] ?: Long.MIN_VALUE) >= SchedulerUtil.getCurrentTick()

    fun retainSectionUntilTailClears(section: String) {
        val distance = (consist.getCars().size - 1).coerceAtLeast(0) * service.trainSpacing
        if (distance <= 0.0) service.blockSectionManager.leave(section, id)
        else retainedSections[section] = distance + 1.0
    }

    fun reuseSection(section: String) { retainedSections.remove(section) }

    fun releasePlatformAfterDeparture() {
        platformSection?.let { retainSectionUntilTailClears(it) }
        platformSection = null
    }

    fun reserveStoppingFootprint(): Boolean {
        val cars = consist.getCars()
        if (cars.isEmpty()) return true
        val section = "platform:$id:${UUID.randomUUID()}"
        val keys = HashSet<String>()
        for (car in cars) {
            val observation = asyncTransport?.observe(car)
            if (observation != null) {
                val position = observation.position
                keys.add(
                    "track:${observation.world.name}:${kotlin.math.floor(position.x).toInt()}," +
                        "${kotlin.math.floor(position.y).toInt()},${kotlin.math.floor(position.z).toInt()}",
                )
            } else if (asyncTransport == null) {
                val point = car.location
                keys.add("track:${car.world.name}:${point.blockX},${point.blockY},${point.blockZ}")
            } else {
                // A cart outside our region has no acknowledged pose yet: do not claim a
                // partial footprint, because a partial reservation would not stop collisions.
                return false
            }
        }
        if (keys.isEmpty()) return true
        if (!service.blockSectionManager.tryEnter(section, id, keys)) return false
        platformSection?.let { retainSectionUntilTailClears(it) }
        platformSection = section
        return true
    }

    fun holdTemporarySection(section: String) {
        retainedSections[section] = (consist.getCars().size - 1).coerceAtLeast(0) * service.trainSpacing + 1.0
    }
    lateinit var physicsEngine: TrainPhysicsEngine
        private set

    private val forcedChunks = HashSet<org.cubexmc.metro.service.PluginChunkTickets.Key>()
    private var lastChunkUpdateTick = 0L

    @Volatile
    var virtualTrainId: UUID? = null
    @Volatile
    var isRelocating: Boolean = false
    var portalCooldownUntil = 0L
        private set
    private var portalGeneration = 0L
    private var portalTask: CubexTask? = null

    fun pauseForPortal(tick: Long): Long {
        sampleJourneyDistance()
        isRelocating = true
        zeroConsistVelocity()
        invalidateTravelTimeSample()
        lastJourneyLocation = null
        lastUpdateTick = tick
        portalGeneration++
        return portalGeneration
    }

    fun isPortalRequestCurrent(generation: Long): Boolean =
        !cleaned && !isFinished && isRelocating && portalGeneration == generation

    fun installPortalTask(generation: Long, task: CubexTask?) {
        if (isPortalRequestCurrent(generation)) portalTask = task else task?.cancel()
    }

    fun releasePortalPause(generation: Long): Boolean {
        if (!isPortalRequestCurrent(generation)) return false
        portalTask = null
        isRelocating = false
        return true
    }

    fun beginPortalTransfer(tick: Long) {
        sampleJourneyDistance()
        isRelocating = true
        zeroConsistVelocity()
        asyncTransport?.invalidate()
        invalidateTravelTimeSample()
        lastJourneyLocation = null
        releaseAllForcedChunks()
        releaseRoutingReservation()
        physicsEngine.cleanup(this)
        lastUpdateTick = tick
    }

    fun completePortalTransfer(direction: Vector, tick: Long) {
        navigator.travelDirection = direction.clone()
        physicsEngine.init(this)
        isRelocating = false
        portalCooldownUntil = tick + 40L
        lastUpdateTick = tick
        lastJourneyLocation = consist.getLeadCar()?.location?.clone()
        lastChunkUpdateTick = tick - service.plugin.chunkLoadingUpdateIntervalTicks
        updateChunkLoading(tick)
    }

    init {
        val stopIdsList = ArrayList(orderedStopIds ?: throw NullPointerException("orderedStopIds"))
        if (stopIdsList.size < 2) {
            throw IllegalArgumentException("orderedStopIds must contain at least two stops")
        }
        navigator = TrainNavigator(this, stopIdsList)

        key = this.service.trainKey
        tagMinecarts()
        state = TrainState.WAITING
        stateSinceTick = spawnTick
        this.dwellTicks = max(20, dwellTicks)
        physicsEngine = selectEngine()
        try {
            physicsEngine.init(this)
            attachEntityModels()
        } catch (ex: Exception) {
            physicsEngine.cleanup(this)
            for (cart in this.consist.getCars()) removeEntityModel(cart)
            throw ex
        }
    }

    private fun tagMinecarts() {
        for (cart in consist.getCars()) {
            cart.persistentDataContainer.setUuid(key, id)
        }
    }

    fun refreshPhysicsEngine() {
        if (cleaned) {
            return
        }
        physicsEngine.cleanup(this)
        invalidateTravelTimeSample()
        physicsEngine = selectEngine()
        physicsEngine.init(this)
    }

    fun refreshEntityModels() {
        if (cleaned) {
            return
        }
        for (cart in consist.getCars()) {
            removeEntityModel(cart)
        }
        attachEntityModels()
    }

    fun getTargetStopId(): String? = navigator.getTargetStopId()

    fun setState(state: TrainState, tick: Long) {
        this.state = state
        stateSinceTick = tick
    }

    fun setReadyToDepart(ready: Boolean) {
        readyToDepart = ready
    }

    fun onSegmentStart(tick: Long) {
        segmentStartTick = tick
        segmentStartNanos = monotonicNanos.asLong
        segmentFromStopId = getCurrentFromStopId()
        segmentToStopId = getCurrentToStopId()
        lastUpdateTick = tick
        segmentDepartPassengers.clear()
        segmentDepartPassengers.addAll(passengerRegistry.snapshotPassengerIds())
        lastJourneyLocation = consist.getLeadCar()?.location?.clone()
    }

    val isFinished: Boolean
        get() = state == TrainState.FINISHED

    val isWaiting: Boolean
        get() = state == TrainState.WAITING

    val isMoving: Boolean
        get() = state == TrainState.MOVING

    fun update(currentTick: Long) {
        if (cleaned || isFinished || currentTick <= lastUpdateTick) return
        asyncMotionFailure?.let { failure ->
            service.plugin.logger.warning("Retiring train $id after an asynchronous cart failure: ${failure.message}")
            finishImmediately()
            lastUpdateTick = currentTick
            return
        }
        val elapsedTicks = (currentTick - lastUpdateTick).coerceAtMost(5L)
        lastUpdateTick = currentTick
        if (isRelocating) return
        reconcilePassengers()
        if (state != TrainState.MOVING) {
            idleVirtualTicks = 0L
        }
        when (state) {
            TrainState.WAITING -> {
                zeroConsistVelocity()
                if (!readyToDepart && currentTick - stateSinceTick >= dwellTicks) {
                    readyToDepart = true
                }
                if (readyToDepart) {
                    navigator.attemptDeparture(currentTick)
                } else {
                    // Passenger-facing waiting UI is driven by MetroTrainArrivalEvent(DOCKED),
                    // matching the legacy Metro display pipeline.
                }
            }

            TrainState.MOVING -> {
                sampleJourneyDistance()
                navigator.checkArrival(currentTick)
                if (state == TrainState.MOVING) {

                    // ConnectedRailPath consumes individual geometry segments internally.
                    // Publish one controller command per cart, rather than teleporting each substep.
                    maintainVelocity(elapsedTicks.toDouble(), currentTick)
                    sampleJourneyDistance()
                    navigator.checkArrival(currentTick)
                    if (state == TrainState.MOVING) maybeVirtualize(currentTick, elapsedTicks)
                    // Passenger-facing journey UI is driven by MetroTrainDepartureEvent,
                    // matching the legacy Metro display pipeline.
                }
            }

            TrainState.TERMINATING -> {
                zeroConsistVelocity()
                if (currentTick - stateSinceTick >= dwellTicks) {
                    finish()
                }
            }

            TrainState.FINISHED -> Unit
        }

        if (service.plugin.isChunkLoadingEnabled) {
            updateChunkLoading(currentTick)
        }

        syncEntityModels()
        consist.getLeadCar()?.let { lead ->
            if (runtime.owns(lead)) publishedLeadLocation = lead.location.clone()
        }
    }

    /**
     * Runs [action] on the thread that currently owns this train's runtime state.
     *
     * Paper executes inline (single server thread). Folia schedules on the lead cart's
     * entity scheduler; callers use this for passenger/journey mutations that must not
     * run on an arbitrary event/region thread. A retired/absent lead falls back to inline
     * execution so cleanup still settles journeys.
     */
    fun runOnTrainThread(action: Runnable) {
        if (!runtime.isFolia) {
            action.run()
            return
        }
        val lead = consist.getLeadCar()
        if (lead == null) {
            action.run()
            return
        }
        runtime.onEntity(lead, action)
    }

    fun isFoliaRuntime(): Boolean = runtime.isFolia

    /** True when the calling thread owns [location]'s region (always true off Folia). */
    fun ownsLocation(location: Location): Boolean = runtime.owns(location)

    /**
     * Observation for a cart on the train thread: live while this region owns it, last
     * acknowledgement while it is queued on another region. `null` means "not yet known".
     */
    internal fun observationFor(cart: Minecart): CartObservation? =
        asyncTransport?.observe(cart) ?: if (!runtime.isFolia) CartObservation.capture(cart) else null

    /**
     * Removes a passenger from a confirmed mount on the player's own region thread.
     * Used when a fare/state check fails inside a train-thread transaction.
     */
    fun ejectPassenger(mount: Entity, player: Player) {
        if (!runtime.isFolia) {
            mount.removePassenger(player)
            return
        }
        runtime.onEntity(player, Runnable {
            if (player.vehicle === mount) mount.removePassenger(player)
        })
    }

    @Volatile
    private var scheduledUpdateTick = Long.MIN_VALUE

    /** Last pose observed on the train thread; read by the crash-recovery snapshot writer. */
    @Volatile
    private var publishedLeadLocation: Location? = null

    fun lastKnownLeadLocation(): Location? = publishedLeadLocation?.clone()

    /**
     * Folia path: asks the lead cart's entity scheduler to run [update] for [currentTick].
     *
     * At most one update is requested per tick. If the lead cart is retired before the
     * scheduler runs the task, the request is simply retried on a later heartbeat instead
     * of leaving a flag latched forever.
     */
    fun requestUpdate(currentTick: Long) {
        if (scheduledUpdateTick >= currentTick) return
        scheduledUpdateTick = currentTick
        val lead = consist.getLeadCar()
        if (lead == null) {
            service.onTrainScheduledFinished(this)
            return
        }
        runtime.onEntity(lead, Runnable {
            try {
                update(currentTick)
            } catch (ex: Exception) {
                service.plugin.logger.warning("Train $id failed on ${line.id}; retiring it: ${ex.message}")
                finishImmediately()
            }
            if (isFinished) service.onTrainScheduledFinished(this)
        })
    }

    private fun maintainVelocity(timeFraction: Double, currentTick: Long) {
        val lead = consist.getLeadCar()
        if (lead == null || isDeadNow(lead)) {
            return
        }
        val transport = asyncTransport
        val observations = java.util.IdentityHashMap<Minecart, CartObservation>()
        for (cart in consist.getCars()) {
            val observation = if (transport != null) transport.observe(cart) else CartObservation.capture(cart)
            if (observation == null) {
                // A cart outside this region has not acknowledged a position yet:
                // hold the whole consist for one tick instead of planning from a lie.
                return
            }
            observations[cart] = observation
        }
        val commands = PhysicsMotionPlanner.plan(this, observations, timeFraction, currentTick)
        if (isFinished) { zeroConsistVelocity(); return }
        for ((cart, command) in commands) {
            if (transport != null && !runtime.owns(cart)) {
                when (transport.send(cart, command)) {
                    AsyncCartTransport.SendResult.DEFERRED -> Unit
                    AsyncCartTransport.SendResult.FAILED -> {
                        service.plugin.debug(
                            "service_spawn",
                            "maintainVelocity transport FAILED train=$id cart=${cart.uniqueId}",
                        )
                        finishImmediately()
                        return
                    }
                    AsyncCartTransport.SendResult.APPLIED -> Unit
                }
            } else if (!OwnedCartMotion.apply(cart, command, service.plugin)) {
                service.plugin.debug(
                    "service_spawn",
                    "maintainVelocity OwnedCartMotion FAILED train=$id cart=${cart.uniqueId} " +
                        "passengers=${cart.passengers.size} dead=${cart.isDead}",
                )
                finishImmediately()
                return
            }
        }
        (physicsEngine as? LeashedRailPhysics)?.afterMotionCommit()
    }

    private fun isDeadNow(cart: Minecart): Boolean =
        if (runtime.isFolia && !runtime.owns(cart)) {
            asyncTransport?.cached(cart)?.dead ?: true
        } else {
            cart.isDead
        }

    /** Live observation for owned carts, last acknowledgement for carts on another region. */
    private fun cartObservationNow(cart: Minecart): CartObservation? =
        asyncTransport?.observe(cart) ?: if (!runtime.isFolia) CartObservation.capture(cart) else null

    /**
     * Zeroes the consist on the thread that owns each cart. Paper keeps the historical
     * one-shot `TrainConsist.zeroVelocity()`; on Folia a cart queued on another region
     * receives the command through its entity scheduler instead.
     */
    private fun zeroConsistVelocity() {
        val transport = asyncTransport
        if (transport == null) {
            consist.zeroVelocity()
            return
        }
        for (cart in consist.getCars()) {
            if (runtime.owns(cart)) {
                if (!cart.isDead) {
                    cart.velocity = Vector()
                    cart.maxSpeed = 0.0
                }
            } else {
                transport.send(cart, CartMotionCommand(velocity = RailPoint.ZERO, maximumSpeed = 0.0))
            }
        }
    }

    private fun handleAsyncMotionFailure(error: Throwable) {
        if (asyncMotionFailure == null) {
            asyncMotionFailure = error
        }
    }

    private fun hasAnyPassengers(): Boolean {        if (passengerRegistry.hasOnlinePassengers()) {
            return true
        }
        for (cart in consist.getCars()) {
            if (cart.passengers.isNotEmpty()) {
                return true
            }
        }
        return false
    }

    private fun maybeVirtualize(currentTick: Long, elapsedTicks: Long) {
        service.plugin.debug(
            "service_spawn",
            "maybeVirtualize train=$id global=${service.isGlobalMode} enabled=${service.plugin.isLocalVirtualizationEnabled} " +
                "passengers=${getPassengers().size} anyPassenger=${hasAnyPassengers()} " +
                "target=${navigator.targetIndex}/${navigator.stopIds.size}",
        )
        if (service.isGlobalMode) {
            idleVirtualTicks = 0L
            return
        }

        val plugin = service.plugin
        if (!plugin.isLocalVirtualizationEnabled) {
            idleVirtualTicks = 0L
            return
        }

        if (hasAnyPassengers()) {
            idleVirtualTicks = 0L
            return
        }

        if (navigator.targetIndex < 0 || navigator.targetIndex >= navigator.stopIds.size) {
            idleVirtualTicks = 0L
            return
        }

        val radius = plugin.localActivationRadius
        val radiusSquared = radius * radius
        val lookahead = plugin.localVirtualLookaheadStops

        val stopManager = service.stopManager
        var demandAhead = false
        var offset = 0
        while (offset < lookahead && navigator.targetIndex + offset < navigator.stopIds.size) {
            val candidate = stopManager.getStop(navigator.stopIds[navigator.targetIndex + offset])
            if (candidate != null && plugin.isPlayerWithinStopRadius(candidate, radiusSquared)) {
                demandAhead = true
                break
            }
            offset++
        }

        if (demandAhead) {
            idleVirtualTicks = 0L
            return
        }

        idleVirtualTicks += elapsedTicks
        if (idleVirtualTicks >= plugin.localVirtualIdleTicks) {
            service.virtualizeBackToPool(this, currentTick)
            service.markVirtualizedTrain(currentTick)
            finishImmediately()
        }
    }

    fun applyInitialBoost(direction: Vector?) {
        var launchDirection = direction?.clone() ?: Vector(0, 0, 1)
        if (launchDirection.lengthSquared() == 0.0) {
            launchDirection = Vector(0, 0, 1)
        }
        launchDirection.normalize()

        val initialSpeed = service.cartSpeed
        for (cart in consist.getCars()) {
            if (cart.isDead) {
                continue
            }
            val velocity = launchDirection.clone().multiply(initialSpeed)
            if (runtime.isFolia) {
                service.plugin.taskScheduler.runAtEntity(cart, Runnable { cart.velocity = velocity })
            } else {
                cart.velocity = velocity
            }
        }
    }

    fun handleArrival(stop: Stop?, currentTick: Long) {
        if (state != TrainState.MOVING) return
        navigator.handleArrival(stop ?: throw NullPointerException("stop"), currentTick)
    }

    private fun finish() {
        zeroConsistVelocity()
        releaseRoutingReservation()
        releaseAllForcedChunks()
        state = TrainState.FINISHED
    }

    fun finishImmediately() {
        val caller = Throwable().stackTrace.getOrNull(2)?.let { "${it.className}.${it.methodName}:${it.lineNumber}" }
        service.plugin.debug(
            "service_spawn",
            "finishImmediately train=$id state=$state thread=${Thread.currentThread().name} caller=$caller",
        )
        zeroConsistVelocity()
        releaseRoutingReservation()
        releaseAllForcedChunks()
        state = TrainState.FINISHED
    }

    /**
     * State-only retirement for plugin disable. Folia has already halted the region
     * schedulers, so entity work (tags/models/removal) must be left for the startup reclaim;
     * this only settles in-memory scheduling state.
     */
    fun abandonForRestart() {
        if (cleaned) {
            return
        }
        cleaned = true
        isRelocating = true
        state = TrainState.FINISHED
        service.plugin.debug("service_spawn", "abandon train $id for startup reclaim")
        try { portalTask?.cancel() } catch (_: Exception) { }
        portalTask = null
        try { asyncTransport?.close() } catch (_: Exception) { }
        try { releaseRoutingReservation() } catch (_: Exception) { }
    }

    fun cleanup() {
        if (cleaned) {
            return
        }
        cleaned = true
        service.plugin.debug("service_spawn", "cleanup train $id on ${Thread.currentThread().name}")
        portalGeneration++
        if (runtime.isFolia) {
            // Journeys are settled on this thread; the entity work below is scheduled
            // per owning region. Sampling must not read a possibly retired lead cart.
            isRelocating = true
        }
        fun step(name: String, action: () -> Unit) {
            try { action() }
            catch (ex: Exception) { service.plugin.logger.warning("Cleanup $name failed for train $id: ${ex.message}") }
        }
        step("portal task") { portalTask?.cancel() }
        portalTask = null
        for (player in passengerRegistry.snapshotPassengers().filterIsInstance<Player>())
            step("journey ${player.uniqueId}") { removePassenger(player) }
        step("physics") { physicsEngine.cleanup(this) }
        step("sections") { releaseRoutingReservation() }
        step("chunks") { releaseAllForcedChunks() }
        asyncTransport?.close()

        for (cart in consist.getCars()) {
            if (runtime.isFolia) {
                try {
                    runtime.onEntity(cart, Runnable { cleanupCart(cart) })
                } catch (ex: Exception) {
                    service.plugin.logger.warning("Cleanup for cart ${cart.uniqueId} could not be scheduled: ${ex.message}")
                }
            } else {
                cleanupCart(cart)
            }
        }
        resetTransientRuntimeState()
        consist.clear()
    }

    private fun cleanupCart(cart: Minecart) {
        if (runtime.isFolia && !ownsForCleanup(cart)) {
            // Folia halts region schedulers before onDisable. If the shutdown thread reaches
            // this cart inline, removing the train tag here would make the cart survive as an
            // untagged remnant (and the entity removal itself fails outside a region). Leave
            // the entity untouched so the next startup reclaim can still identify it.
            service.plugin.debug(
                "service_spawn",
                "defer cart cleanup outside owning region: ${cart.uniqueId} " +
                    "thread=${Thread.currentThread().name}",
            )
            return
        }
        fun step(name: String, action: () -> Unit) {
            try { action() }
            catch (ex: Exception) { service.plugin.logger.warning("Cleanup $name failed for train $id: ${ex.message}") }
        }
        step("cart tag") { cart.persistentDataContainer.remove(key) }
        step("cart model") { removeEntityModel(cart) }
        step("cart motion/passengers") {
            if (!cart.isDead) {
                cart.velocity = Vector()
                cart.maxSpeed = 0.0
                for (passenger in ArrayList(cart.passengers)) {
                    step("passenger display") {
                        if (passenger is Player) service.plugin.scoreboardManager?.clearPlayerDisplay(passenger)
                    }
                    step("passenger exit") { passenger.leaveVehicle() }
                }
            }
        }
        step("cart removal") { if (!cart.isDead) cart.remove() }
    }

    private fun ownsForCleanup(cart: Minecart): Boolean =
        try {
            runtime.owns(cart)
        } catch (_: Exception) {
            false
        }

    fun getCurrentFromStopId(): String? {
        if (
            navigator.targetIndex >= 0 &&
            navigator.currentIndex >= 0 &&
            navigator.currentIndex < navigator.stopIds.size
        ) {
            return navigator.stopIds[navigator.currentIndex]
        }
        return null
    }

    fun getCurrentToStopId(): String? {
        if (navigator.targetIndex >= 0 && navigator.targetIndex < navigator.stopIds.size) {
            return navigator.stopIds[navigator.targetIndex]
        }
        return null
    }

    fun getSegmentElapsedSeconds(currentTick: Long): Double =
        if (state == TrainState.MOVING) {
            if (segmentStartTick >= 0) measuredSegmentSeconds()
            else max(0.0, (currentTick - stateSinceTick) / 20.0)
        } else {
            0.0
        }

    fun estimateEtaSecondsToStop(
        stopId: String?,
        currentTick: Long,
        estimator: TravelTimeEstimator,
    ): Double =
        TrainStateMath.estimateEtaSecondsToStop(
            state,
            navigator.stopIds,
            navigator.currentIndex,
            navigator.targetIndex,
            service.isLoopLine,
            stopId,
            getSegmentElapsedSeconds(currentTick),
            TrainStateMath.SegmentSecondsLookup { fromStopId, toStopId ->
                estimator.estimateSeconds(service.lineId, fromStopId, toStopId)
            },
        )

    fun isLead(cart: Minecart): Boolean {
        val lead = consist.getLeadCar()
        return lead != null && lead.uniqueId == cart.uniqueId
    }

    fun getTravelDirection(): Vector? = navigator.travelDirection

    private fun selectEngine(): TrainPhysicsEngine {
        val mode =
            line.controlMode
                ?: TrainControlMode.from(service.plugin.controlMode, TrainControlMode.KINEMATIC)
                ?: throw NullPointerException("control mode")
        return when (mode) {
            TrainControlMode.REACTIVE -> ReactiveRailPhysics()
            TrainControlMode.LEASHED -> LeashedRailPhysics()
            TrainControlMode.KINEMATIC -> KinematicRailPhysics()
        }
    }

    private fun attachEntityModels() {
        val plugin = service.plugin
        val controller = plugin.entityModelController ?: return
        if (!shouldUseEntityModels(plugin)) {
            plugin.debug("service_spawn", "entity models skipped for train $id: disabled or type override")
            return
        }
        val entityType = line.getEntityType()
        val entityTypeOverride = if (EntityModelController.usesVisualEntity(entityType)) entityType else null
        plugin.debug(
            "service_spawn",
            "attaching entity models for train $id type=$entityType override=$entityTypeOverride cars=${consist.getCars().size}",
        )
        for (cart in consist.getCars()) {
            controller.attachModel(cart, entityTypeOverride)
        }
    }

    private fun syncEntityModels() {
        val controller = service.plugin.entityModelController ?: return
        if (asyncTransport == null) {
            for (cart in consist.getCars()) {
                controller.syncPosition(cart)
            }
            return
        }
        // Folia: pass the observed cart pose; the controller queues the teleport on the
        // model entity's region so no remote cart/model is read from this thread.
        for (cart in consist.getCars()) {
            val observation = cartObservationNow(cart) ?: continue
            controller.syncPosition(cart, observation)
        }
    }

    private fun shouldUseEntityModels(plugin: Metro): Boolean {
        if (EntityModelController.usesVisualEntity(line.getEntityType())) {
            return true
        }
        return !line.hasEntityTypeOverride() && plugin.config.getBoolean("entity-model.enabled", false)
    }

    private fun removeEntityModel(cart: Minecart) {
        service.plugin.entityModelController?.removeModel(cart)
    }

    fun addPassenger(player: HumanEntity?, cart: Minecart?) {
        if (player != null && cart != null && consist.getCars().contains(cart)) {
            val added = passengerRegistry.add(player, cart)
            updatePassengerScoreboard(player)
            if (added && state == TrainState.WAITING) {
                publishDockedEventFor(player, cart, currentStop(), isTerminalStop())
            }
        }
    }

    fun removePassenger(player: HumanEntity?) {
        if (player is Player) {
            sampleJourneyDistance()
            settleJourney(player)
            completeJourneyCheckpoint(player.uniqueId)
            journeys.remove(player.uniqueId)
        }
        if (player != null) segmentDepartPassengers.remove(player.uniqueId)
        passengerRegistry.remove(player)
    }

    fun startJourney(player: Player, basePaid: Double, economyActive: Boolean) {
        startJourneyAt(player, basePaid, economyActive, player.world.time)
    }

    /** Journey start with a caller-captured world time (used by the Folia boarding path). */
    fun startJourneyAt(player: Player, basePaid: Double, economyActive: Boolean, worldTime: Long) {
        if (!journeys.containsKey(player.uniqueId)) {
            val journey = JourneyFare(line, worldTime, basePaid, economyActive)
            checkpointJourney(player.uniqueId, journey)
            service.plugin.journeyStore?.flush()
            journeys[player.uniqueId] = journey
        }
    }

    private fun reconcilePassengers() {
        val models = service.plugin.entityModelController
        for (player in passengerRegistry.snapshotPassengers().filterIsInstance<Player>()) {
            if (asyncTransport != null && !runtime.owns(player)) {
                // A passenger riding a cart that is currently owned by another region is
                // reconciled by the exit/disconnect events for that region instead.
                continue
            }
            val cart = passengerRegistry.cartFor(player)
            val mount = player.vehicle
            if (!player.isOnline || mount == null ||
                (mount !== cart && models?.getCartByModelEntity(mount.uniqueId) !== cart)) removePassenger(player)
        }
    }

    private fun sampleJourneyDistance() {
        if (isRelocating || !isMoving) { lastJourneyLocation = null; return }
        val lead = consist.getLeadCar() ?: return
        val current = if (physicsEngine is KinematicRailPhysics && !service.plugin.isPhysicsLeadKinematic)
            org.cubexmc.metro.physics.RailPathUtil.projectRequired(lead.location)
        else lead.location.clone()
        val previous = lastJourneyLocation
        lastJourneyLocation = current
        if (previous == null || previous.world != current.world) return
        val chord = current.toVector().subtract(previous.toVector())
        if (chord.lengthSquared() < 1e-8) return
        val distance = org.cubexmc.metro.physics.ConnectedRailPath.distance(previous, current, chord,
            max(1.0, service.cartSpeed * 6 + 2))
        if (distance == null) { invalidateTravelTimeSample(); return }
        for ((player, journey) in journeys) {
            journey.addDistance(distance)
            checkpointJourney(player, journey)
        }
        val iterator = retainedSections.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.setValue(entry.value - distance)
            if (entry.value <= 0) { service.blockSectionManager.leave(entry.key, id); iterator.remove() }
        }
    }

    fun settleArrivalFares() {
        service.plugin.debug(
            "service_spawn",
            "settleArrivalFares train=$id state=$state journeys=${journeys.size} " +
                "passengers=${getPassengers().size}",
        )
        for ((player, journey) in journeys) {
            journey.completeInterval()
            checkpointJourney(player, journey)
        }
        for (player in getPassengers().filterIsInstance<Player>()) {
            if (!settleJourney(player)) {
                completeJourneyCheckpoint(player.uniqueId)
                journeys.remove(player.uniqueId)
                getPassengerCart(player)?.removePassenger(player)
                passengerRegistry.remove(player)
            }
        }
    }

    private fun settleJourney(player: Player): Boolean {
        val journey = journeys[player.uniqueId] ?: return true
        val amount = journey.amountDue()
        if (!journey.economyActive || amount <= 1e-9) return true
        val operation = journey.pendingOperation ?: UUID.randomUUID()
        journey.pendingOperation = operation
        journey.pendingAmount = amount
        checkpointJourney(player.uniqueId, journey)
        // Link the operation to this journey durably before the provider can mutate funds.
        service.plugin.journeyStore?.flush()
        val result = service.plugin.ticketService.chargeDueFare(player, journey.fareLine, amount, operation)
        service.plugin.debug(
            "service_spawn",
            "settleJourney train=$id player=${player.uniqueId} due=$amount result=$result " +
                "intervals=${journey.intervals} settled=${journey.settledAmount} " +
                "economyActive=${journey.economyActive}",
        )
        if (result == org.cubexmc.metro.service.TicketService.TicketChargeStatus.CHARGED) {
            journey.markSettled(amount)
            journey.pendingOperation = null
            journey.pendingAmount = 0.0
            checkpointJourney(player.uniqueId, journey)
            service.plugin.journeyStore?.flush()
            return true
        }
        player.sendMessage(service.plugin.languageManager.getMessage("economy.transaction_failed"))
        return false
    }

    private fun checkpointJourney(player: UUID, journey: JourneyFare) {
        if (journey.economyActive) service.plugin.journeyStore?.checkpoint(journey.checkpoint(player))
    }

    private fun completeJourneyCheckpoint(player: UUID) {
        val journey = journeys[player] ?: return
        val store = service.plugin.journeyStore ?: return
        if (!journey.economyActive || journey.amountDue() <= 1e-9) store.remove(journey.id)
        else service.plugin.ticketService.preserveUnsettledJourney(store, journey.checkpoint(player))
    }

    fun getPassengers(): List<HumanEntity> = passengerRegistry.onlinePassengers()

    fun hasPassengers(): Boolean = passengerRegistry.hasOnlinePassengers()

    fun isPassenger(player: HumanEntity?): Boolean = passengerRegistry.contains(player)

    fun getPassengerCart(player: Entity?): Minecart? {
        if (player == null || player.vehicle == null) {
            return if (player is HumanEntity) passengerRegistry.cartFor(player) else null
        }

        val vehicle = player.vehicle
        if (vehicle is Minecart && consist.getCars().contains(vehicle)) {
            return vehicle
        }

        return if (player is HumanEntity) passengerRegistry.cartFor(player) else null
    }

    fun getCurrentStopId(): String? {
        val stopIds = navigator.stopIds
        val currentIndex = navigator.currentIndex
        if (currentIndex >= 0 && currentIndex < stopIds.size) {
            return stopIds[currentIndex]
        }
        return null
    }

    fun getRemainingDwellTicks(currentTick: Long): Int {
        if (state != TrainState.WAITING) {
            return 0
        }
        val elapsed = max(0L, currentTick - stateSinceTick)
        return max(0, (dwellTicks - elapsed).toInt())
    }

    fun publishDepartureEvents(currentStop: Stop?, nextStop: Stop?) {
        if (currentStop == null || nextStop == null) {
            return
        }
        for (passenger in getPassengers()) {
            if (passenger is Player) {
                val passengerCart = passengerRegistry.cartFor(passenger) ?: consist.getLeadCar()
                Bukkit.getPluginManager().callEvent(
                    MetroTrainDepartureEvent(passengerCart, passenger, line, currentStop, nextStop),
                )
            }
        }
    }

    fun publishArrivalEvents(currentStop: Stop?, terminal: Boolean) {
        if (currentStop == null) {
            return
        }
        for (passenger in getPassengers()) {
            val passengerCart = passengerRegistry.cartFor(passenger)
            publishEnteringEventFor(passenger, passengerCart, currentStop, terminal)
            publishDockedEventFor(passenger, passengerCart, currentStop, terminal)
        }
    }

    private fun publishEnteringEventFor(
        passenger: HumanEntity,
        cart: Minecart?,
        stop: Stop?,
        terminal: Boolean,
    ) {
        if (passenger !is Player || stop == null) {
            return
        }
        val eventCart = cart ?: consist.getLeadCar()
        Bukkit.getPluginManager().callEvent(
            MetroTrainArrivalEvent(
                eventCart,
                passenger,
                line,
                stop,
                terminal,
                MetroTrainArrivalEvent.ArrivalType.ENTERING,
            ),
        )
    }

    private fun publishDockedEventFor(
        passenger: HumanEntity,
        cart: Minecart?,
        stop: Stop?,
        terminal: Boolean,
    ) {
        if (passenger !is Player || stop == null) {
            return
        }
        val eventCart = cart ?: consist.getLeadCar()
        Bukkit.getPluginManager().callEvent(
            MetroTrainArrivalEvent(
                eventCart,
                passenger,
                line,
                stop,
                terminal,
                MetroTrainArrivalEvent.ArrivalType.DOCKED,
            ),
        )
    }

    private fun currentStop(): Stop? {
        val currentStopId = getCurrentStopId()
        return if (currentStopId != null) service.stopManager.getStop(currentStopId) else null
    }

    private fun isTerminalStop(): Boolean =
        navigator.currentIndex >= navigator.stopIds.size - 1 && !service.isLoopLine

    private fun updatePassengerScoreboard(passenger: HumanEntity) {
        val player = passenger as? Player ?: return
        val scoreboardManager = service.plugin.scoreboardManager ?: return
        val currentStopId = getCurrentStopId()
        if (state == TrainState.WAITING && currentStopId != null) {
            scoreboardManager.updateEnteringStopScoreboard(player, line, currentStopId)
        } else if (state == TrainState.TERMINATING && currentStopId != null) {
            scoreboardManager.updateTerminalScoreboard(player, line, currentStopId)
        } else {
            scoreboardManager.updateTravelingScoreboard(player, line, getTargetStopId())
        }
    }

    fun tryRecordTravelTimeSample(currentTick: Long) {
        val fromId = segmentFromStopId
        val toId = segmentToStopId
        if (segmentStartTick < 0 || fromId == null || toId == null || currentTick <= segmentStartTick) {
            invalidateTravelTimeSample()
            return
        }
        val durationSeconds = measuredSegmentSeconds()

        var hasCompletePassenger = false
        for (passengerId in segmentDepartPassengers) {
            if (passengerRegistry.contains(passengerId)) {
                hasCompletePassenger = true
                break
            }
        }

        val weight =
            if (hasCompletePassenger) {
                1.0
            } else if (service.plugin.isUseUnboardedSamples) {
                service.plugin.unboardedSampleWeight
            } else {
                0.0
            }

        if (weight > 0.0 && durationSeconds > 0.0) {
            service.plugin.travelTimeEstimator.record(
                service.lineId,
                fromId,
                toId,
                durationSeconds,
                weight,
            )
        }

        invalidateTravelTimeSample()
    }

    private fun measuredSegmentSeconds(): Double =
        max(0.0, (monotonicNanos.asLong - segmentStartNanos) / 1_000_000_000.0)

    fun invalidateTravelTimeSample() {
        segmentStartTick = -1L
        segmentFromStopId = null
        segmentToStopId = null
        segmentDepartPassengers.clear()
    }

    private fun updateChunkLoading(currentTick: Long) {
        val plugin = service.plugin
        val interval = plugin.chunkLoadingUpdateIntervalTicks
        if (interval > 1 && currentTick - lastChunkUpdateTick < interval) {
            return
        }
        lastChunkUpdateTick = currentTick

        val shouldLoad =
            TrainRuntimeDecisions.shouldKeepChunksLoaded(
                service.plugin.isChunkLoadingEnabled,
                service.isGlobalMode,
                hasAnyPassengers(),
                plugin.isChunkLoadingOnlyWhenMoving,
                state,
            )

        if (!shouldLoad) {
            releaseAllForcedChunks()
            return
        }

        val cars = consist.getCars()
        if (cars.isEmpty()) {
            releaseAllForcedChunks()
            return
        }

        val radius = max(0, plugin.chunkLoadingRadius)
        val forwardRadius = max(0, plugin.forwardPreloadRadius)
        val desired = HashSet<org.cubexmc.metro.service.PluginChunkTickets.Key>()
        for (cart in cars) {
            val observation = cartObservationNow(cart) ?: continue
            if (observation.dead) {
                continue
            }
            val chunkX = kotlin.math.floor(observation.position.x).toInt() shr 4
            val chunkZ = kotlin.math.floor(observation.position.z).toInt() shr 4
            addChunkSquare(desired, observation.world, chunkX, chunkZ, radius)
        }

        val lead = consist.getLeadCar()
        val leadObservation = lead?.let { cartObservationNow(it) }
        if (leadObservation != null && !leadObservation.dead && forwardRadius > 0) {
            val travelDirection = navigator.travelDirection
            val direction =
                if (travelDirection != null && travelDirection.lengthSquared() > 0) {
                    travelDirection.clone().setY(0)
                } else {
                    Vector(leadObservation.velocity.x, 0.0, leadObservation.velocity.z)
                }
            if (direction.lengthSquared() > 0.0001) {
                direction.normalize()
                val base = leadObservation.location()
                for (step in 1..forwardRadius) {
                    val ahead = base.clone().add(direction.clone().multiply(16 * step))
                    val aheadChunkX = ahead.blockX shr 4
                    val aheadChunkZ = ahead.blockZ shr 4
                    addChunkSquare(desired, leadObservation.world, aheadChunkX, aheadChunkZ, radius)
                }
            }
        }

        for (chunkKey in desired) {
            service.chunkTickets.acquire(id, chunkKey)
        }
        for (chunkKey in HashSet(forcedChunks)) {
            if (!desired.contains(chunkKey)) {
                service.chunkTickets.release(id, chunkKey)
            }
        }

        forcedChunks.clear()
        forcedChunks.addAll(desired)
    }

    private fun addChunkSquare(out: MutableSet<org.cubexmc.metro.service.PluginChunkTickets.Key>, world: World, chunkX: Int, chunkZ: Int, radius: Int) {
        for (offsetX in -radius..radius) {
            for (offsetZ in -radius..radius) {
                out.add(org.cubexmc.metro.service.PluginChunkTickets.Key(world, chunkX + offsetX, chunkZ + offsetZ))
            }
        }
    }

    private fun releaseAllForcedChunks() {
        if (forcedChunks.isEmpty()) {
            return
        }
        for (chunkKey in HashSet(forcedChunks)) {
            service.chunkTickets.release(id, chunkKey)
        }
        forcedChunks.clear()
    }

    private fun releaseRoutingReservation() {
        platformSection?.let { service.blockSectionManager.leave(it, id) }
        platformSection = null
        for (section in retainedSections.keys) service.blockSectionManager.leave(section, id)
        retainedSections.clear()
        val occupiedSection = navigator.sectionKey
        if (occupiedSection != null) {
            service.blockSectionManager.leave(occupiedSection, id)
            navigator.sectionKey = null
        }
        navigator.travelDirection = null
    }

    private fun resetTransientRuntimeState() {
        readyToDepart = false
        invalidateTravelTimeSample()
        passengerRegistry.clear()
        journeys.clear()
        lastJourneyLocation = null
        pendingBoardings.clear()
        idleVirtualTicks = 0L
        stalledTicks = 0
        virtualTrainId = null
    }

    fun prepareForBoarding(cart: Minecart?) {
        // No-op, conductor removed
    }

    fun forceWaitingState(stopIndex: Int, currentTick: Long) {
        invalidateTravelTimeSample()
        navigator.currentIndex = max(0, min(stopIndex, navigator.stopIds.size - 1))
        navigator.targetIndex = -1
        state = TrainState.WAITING
        stateSinceTick = currentTick
        readyToDepart = false
        navigator.travelDirection = null
        consist.zeroVelocity()
    }

    @JvmOverloads
    fun forceArrivingState(
        targetIndex: Int,
        currentTick: Long,
        explicitDirection: Vector? = null,
    ) {
        invalidateTravelTimeSample()
        navigator.targetIndex = max(0, min(targetIndex, navigator.stopIds.size - 1))
        navigator.currentIndex = navigator.targetIndex
        state = TrainState.MOVING
        stateSinceTick = currentTick
        readyToDepart = false

        if (explicitDirection != null && explicitDirection.lengthSquared() > 1e-6) {
            navigator.travelDirection = explicitDirection.clone().normalize()
        } else {
            val stop = service.stopManager.getStop(navigator.stopIds[navigator.targetIndex])
            if (stop != null) {
                navigator.travelDirection = LocationUtil.vectorFromYaw(stop.launchYaw)
            }
        }

        val travelDirection = navigator.travelDirection
        if (travelDirection == null || travelDirection.lengthSquared() < 1e-6) {
            navigator.travelDirection = Vector(0, 0, 1)
        }

        applyInitialBoost(navigator.travelDirection)
    }

    fun adjustStartIndex(startIndex: Int, currentTick: Long) {
        invalidateTravelTimeSample()
        navigator.currentIndex = max(0, min(startIndex, navigator.stopIds.size - 1))
        navigator.targetIndex = -1
        state = TrainState.WAITING
        stateSinceTick = currentTick
        readyToDepart = true
    }

    fun getVirtualizationState(currentTick: Long): VirtualizationState {
        val stopIds = navigator.stopIds
        val waiting = TrainStateMath.isVirtualWaitingState(state)
        val progress =
            TrainStateMath.estimateVirtualProgress(
                state,
                navigator.currentIndex,
                navigator.targetIndex,
                stopIds,
                getSegmentElapsedSeconds(currentTick),
                TrainStateMath.SegmentSecondsLookup { fromStopId, toStopId ->
                    service.plugin.travelTimeEstimator.estimateSeconds(service.lineId, fromStopId, toStopId)
                },
            )

        return VirtualizationState(navigator.currentIndex, navigator.targetIndex, progress, waiting)
    }

    class VirtualizationState(
        @JvmField val currentIndex: Int,
        @JvmField val targetIndex: Int,
        @JvmField val progress: Double,
        @JvmField val isWaiting: Boolean,
    )
}
