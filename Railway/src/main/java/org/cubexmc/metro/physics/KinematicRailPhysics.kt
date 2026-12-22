package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Stop
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.util.MinecartNmsUtil
import org.cubexmc.metro.util.MinecartPhysicsUtil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Integrated lead control (or an explicitly selected native lead) with followers
 * sampled along the lead's trail. Directly positioned cars do not advance natively.
 */
open class KinematicRailPhysics : TrainPhysicsEngine {
    private val trail = KinematicTrailBuffer()

    // Kinematic state (our source of truth)
    private var leadX = 0.0
    private var leadY = 0.0
    private var leadZ = 0.0
    private var leadVx = 0.0
    private var leadVy = 0.0
    private var leadVz = 0.0
    private var initialized = false
    private var lastLeadDirection = Vector(1, 0, 0)
    private var activeTrain: TrainInstance? = null
    private var leadWorld: org.bukkit.World? = null

    override fun init(train: TrainInstance) {
        activeTrain = train
        trail.clear()
        val lead = train.consist.getLeadCar()
        if (lead != null) {
            leadWorld = lead.motionWorld
            val locationAtInit = lead.motionLocation
            // A waiting/newly materialized train has no navigator direction yet.
            // Its spawner already oriented the consist. Bukkit minecart spawn
            // may discard Location.yaw, so infer the rail tangent from the first
            // follower before using yaw for a single car. An east-facing default
            // retires west/north/south consists before departure.
            val initialDirection = train.getTravelDirection()
                ?: if (lead.motionVelocity.lengthSquared() <= 1.0e-6) {
                    train.consist.getCars().getOrNull(1)?.let { follower ->
                        if (follower.motionWorld != lead.motionWorld) null else {
                            val towardLead = locationAtInit.toVector().subtract(follower.motionLocation.toVector())
                            if (towardLead.lengthSquared() <= 1.0e-6) null
                            else RailPathUtil.computeDirection(locationAtInit, towardLead)
                        }
                    } ?: LocationUtil.vectorFromYaw(locationAtInit.yaw)
                } else null
            val state = KinematicLeadBootstrap.initialize(
                locationAtInit,
                initialDirection,
                lead.motionVelocity,
                train.service.cartSpeed,
            )
            val location = state.location
            val velocity = state.velocity
            leadX = location.x
            leadY = location.y
            leadZ = location.z
            leadVx = velocity.x
            leadVy = velocity.y
            leadVz = velocity.z
            lastLeadDirection = state.facingDirection
        }
        seedTrailFromConsist(train)
        initialized = true
    }

    override fun onDeparture(train: TrainInstance, fromStop: Stop?) {
        init(train)
    }

    override fun tick(train: TrainInstance, timeFraction: Double, currentTick: Long) {
        if (!initialized) {
            init(train)
        }

        val plugin = train.service.plugin
        val lead = train.consist.getLeadCar()
        if (lead == null || lead.motionDead) {
            return
        }
        if (plugin.isPhysicsLeadKinematic) {
            val live = lead.motionLocation
            val expected = Location(lead.motionWorld, leadX, leadY, leadZ)
            if (leadWorld != lead.motionWorld || live.distanceSquared(expected) > 0.5625) {
                train.invalidateTravelTimeSample()
                init(train)
            }
        }
        if (train.isFinished) return

        val baseSpeed = train.service.cartSpeed
        val safe = plugin.isSafeSpeedMode
        val travelDirection = train.getTravelDirection()
        val cars = train.consist.getCars()
        val spacing = max(0.1, train.service.trainSpacing)
        // Native lead has already advanced before this controller observes it.
        // Its followers will catch that exact trail in this frame; treating the
        // observed advance as a spacing error permanently reduces nominal speed.
        val leadCorrection = if (plugin.isPhysicsLeadKinematic) calculateLeadCorrection(cars, spacing) else Vector()
        if (train.isFinished) return

        // === LEAD CAR: KINEMATIC CONTROL ===
        if (plugin.isPhysicsLeadKinematic) {
            val live = lead.motionLocation
            val limited = train.navigator.limitSpeedForTarget(live, lastLeadDirection, baseSpeed, timeFraction)
            updateLeadKinematic(lead, limited, safe, travelDirection, timeFraction, plugin, leadCorrection)
        } else {
            val limited = train.navigator.limitSpeedForTarget(lead.motionLocation, lastLeadDirection, baseSpeed)
            updateLeadVanilla(lead, limited, safe, travelDirection, plugin, leadCorrection, timeFraction)
        }
        if (train.isFinished) return

        maintainTrail(train)

        // === FOLLOWERS: TRAINCARTS-STYLE VELOCITY CORRECTION ===
        updateFollowers(train, plugin, baseSpeed, spacing)
    }

    /** Integrate connected track distance once, then commit the checked position. */
    private fun updateLeadKinematic(
        lead: Minecart,
        baseSpeed: Double,
        safe: Boolean,
        travelDirection: Vector?,
        timeFraction: Double,
        plugin: Metro,
        spacingCorrection: Vector,
    ) {
        var currentLocation = Location(lead.motionWorld, leadX, leadY, leadZ)
        currentLocation = RailPathUtil.projectRequired(currentLocation)

        val configuredMax = max(0.05, baseSpeed)
        lead.motionMaxSpeed = configuredMax
        val command = KinematicLeadMotionPlanner.plan(
            currentLocation,
            lastLeadDirection,
            travelDirection,
            lead.motionVelocity.length(),
            baseSpeed,
            safe,
            plugin.physicsLookaheadBlocks,
            lead.motionMaxSpeed,
            spacingCorrection,
            timeFraction,
        )
        val leadState = command.leadState
        if (leadState.vx == 0.0 && leadState.vy == 0.0 && leadState.vz == 0.0 && baseSpeed > 0.0) {
            plugin.debug(
                "service_spawn",
                "kinematic lead state zero train=${activeTrain?.id} base=$baseSpeed " +
                    "safe=$safe max=${lead.motionMaxSpeed} loc=$currentLocation " +
                    "lastDir=$lastLeadDirection travelDir=$travelDirection " +
                    "target=${activeTrain?.navigator?.targetIndex}",
            )
            activeTrain?.finishImmediately()
            return
        }
        if (!snapToPosition(lead, leadState.location, command.correctedVelocity, command.facingDirection, plugin, baseSpeed)) return
        leadX = leadState.x
        leadY = leadState.y
        leadZ = leadState.z
        leadVx = leadState.vx
        leadVy = leadState.vy
        leadVz = leadState.vz

        lastLeadDirection = command.facingDirection.clone()
        val path = ConnectedRailPath.walk(currentLocation, command.facingDirection,
            command.correctedVelocity.length() * timeFraction)
        for (point in path.points) trail.addPoint(point.x, point.y, point.z, leadVx, leadVy, leadVz)
    }

    /** Update lead car with vanilla physics (just clamp speed). */
    private fun updateLeadVanilla(
        lead: Minecart,
        baseSpeed: Double,
        safe: Boolean,
        travelDirection: Vector?,
        plugin: Metro,
        spacingCorrection: Vector,
        timeFraction: Double,
    ) {
        // Vanilla corner ticks can temporarily lie off our diagonal polyline.
        // Observe their projection; keep the native lead's actual position untouched.
        val location = RailPathUtil.projectRequired(lead.motionLocation)
        val velocity = lead.motionVelocity
        val previous = RailPathUtil.projectRequired(Location(leadWorld ?: lead.motionWorld, leadX, leadY, leadZ))
        val chord = if (previous.world == location.world) previous.distanceSquared(location) else Double.POSITIVE_INFINITY
        var observedPath: ConnectedRailPath.Walk? = null
        if (chord > 1e-8) {
            val maximum = (baseSpeed * max(1.0, timeFraction) * 2 + 2.0).coerceIn(2.0, 128.0)
            val traveled = if (previous.world == location.world)
                ConnectedRailPath.distance(previous, location, lastLeadDirection, maximum) else null
            if (traveled == null) {
                activeTrain?.let { it.invalidateTravelTimeSample(); init(it) }
                if (activeTrain?.isFinished == true) return
            } else {
                observedPath = ConnectedRailPath.walk(previous, lastLeadDirection, traveled)
                if (!observedPath.complete) { activeTrain?.finishImmediately(); return }
                lastLeadDirection = observedPath.direction.clone()
            }
        }

        // Update our kinematic state from actual position
        leadX = location.x
        leadY = location.y
        leadZ = location.z

        val configuredMax = max(0.05, baseSpeed)
        lead.motionMaxSpeed = configuredMax

        // Clamp speed if needed
        val currentSpeed = sqrt(velocity.x * velocity.x + velocity.z * velocity.z)
        val railType = LocationUtil.getRailType(location)
        val maxSpeed = minOf(baseSpeed, LocationUtil.getSafeSpeedForRail(railType, baseSpeed, safe))

        val nativeTarget = RailPathUtil.computeDirection(location, lastLeadDirection).multiply(maxSpeed)
        var corrected = KinematicSpacingMath.applySpacingUpdate(nativeTarget, spacingCorrection, lead.motionMaxSpeed)
        corrected = KinematicRailMotionMath.alignVelocityToRail(
            location,
            corrected,
            corrected,
            lastLeadDirection,
        )
        corrected = KinematicSpacingMath.clampVelocity(corrected, maxSpeed)
        MinecartPhysicsUtil.forceVelocity(lead, corrected, plugin)

        leadVx = corrected.x
        leadVy = corrected.y
        leadVz = corrected.z

        val fallback = if (travelDirection != null && travelDirection.lengthSquared() > 1.0e-6) {
            travelDirection.clone()
        } else {
            lastLeadDirection.clone()
        }
        val facingDirection = KinematicRailMotionMath.normalizeOr(corrected, fallback)
        lastLeadDirection = facingDirection.clone()

        val points = observedPath?.points ?: listOf(location.toVector())
        for (point in points) trail.addPoint(point.x, point.y, point.z, leadVx, leadVy, leadVz)
    }

    /** Position follower cars along Railway's connected track history. */
    private fun updateFollowers(train: TrainInstance, plugin: Metro, baseSpeed: Double, spacing: Double) {
        val cars = train.consist.getCars()
        val carCount = cars.size
        if (carCount <= 1) {
            return
        }

        // Process each follower cart
        for (index in 1 until carCount) {
            val car = cartOrNull(cars, index)
            if (car == null || car.motionDead) {
                continue
            }

            car.motionGravity(false)
            car.motionSlowWhenEmpty(false)
            car.motionFlyingVelocity(Vector(0, 0, 0))
            car.motionMaxSpeed = max(0.05, baseSpeed)

            // Step 2: Find target position on trail (spacing * index behind lead)
            val distanceBehind = spacing * index
            val sample = trail.sampleState(distanceBehind, car.motionWorld, lastLeadDirection)

            val command = if (sample == null) {
                KinematicFollowerController.resolveWithoutTrail(
                    car.motionLocation,
                    car.motionVelocity.clone(),
                    lastLeadDirection,
                    car.motionMaxSpeed,
                    baseSpeed,
                )
            } else {
                KinematicFollowerController.resolveWithSample(
                    sample,
                    car.motionVelocity.clone(),
                    lastLeadDirection,
                    baseSpeed,
                )
            }
            if (!snapToPosition(car, command.targetPosition, command.velocity, command.facing, plugin, baseSpeed)) return
        }
    }

    /**
     * Calculate spacing correction ONLY for the lead car.
     * This replaces the removed O(N) `calculateSpeedFactor` method.
     *
     * Use O(1) check of just the first two carts.
     */
    private fun calculateLeadCorrection(cars: List<Minecart?>?, spacing: Double): Vector {
        if (cars == null || cars.size < 2) {
            return Vector(0, 0, 0)
        }

        val lead = cars[0]
        val follower = cars[1]
        if (lead == null || lead.motionDead || follower == null || follower.motionDead) {
            return Vector(0, 0, 0)
        }

        val leadLocation = RailPathUtil.project(lead.motionLocation)
        val followerLocation = RailPathUtil.project(follower.motionLocation)

        val railDirection: Vector? = RailPathUtil.computeDirection(leadLocation, lastLeadDirection)
        var fallback = if (railDirection != null && railDirection.lengthSquared() > 1.0e-6) {
            railDirection.normalize()
        } else {
            lastLeadDirection.clone().normalize()
        }
        if (fallback.lengthSquared() < 1.0e-8) {
            fallback = Vector(1, 0, 0)
        }
        // The follower may still be on the perpendicular segment behind a corner.
        // Orient its distance walk toward the lead; the lead tangent can have no
        // component along that segment and otherwise selects its opposite direction.
        val gap = if (leadLocation != null && followerLocation != null) {
            val towardLead = leadLocation.toVector().subtract(followerLocation.toVector())
            ConnectedRailPath.distance(followerLocation, leadLocation,
                if (towardLead.lengthSquared() > 1.0e-8) towardLead else fallback, spacing * 2 + 4)
        } else null
        if (gap == null) {
            activeTrain?.finishImmediately()
            return Vector()
        }
        return fallback.multiply((spacing - gap).coerceIn(-spacing * 0.5, spacing * 0.5))
    }

    private fun maintainTrail(train: TrainInstance?) {
        if (train == null) {
            return
        }
        trail.maintain(train.consist.getCars().size, train.service.trainSpacing)
    }

    /** Commit a checked position while preventing native motion from advancing it again. */
    private fun snapToPosition(
        cart: Minecart,
        location: Location,
        velocity: Vector?,
        facing: Vector?,
        plugin: Metro?,
        speedLimit: Double,
    ): Boolean {
        cart.motionGravity(false)
        cart.motionSlowWhenEmpty(false)
        cart.motionFlyingVelocity(Vector(0, 0, 0))
        val configuredMax = max(0.05, if (speedLimit > 0.0) speedLimit else plugin?.cartSpeed ?: 0.4)
        cart.motionMaxSpeed = configuredMax

        val oldYaw = cart.motionLocation.yaw
        val command = KinematicSnapMath.prepare(location, velocity, facing, lastLeadDirection, oldYaw)

        val success = CartPositionControl.snap(cart, command.location, command.velocity, plugin, true)
        if (!success) activeTrain?.finishImmediately()
        return success
    }

    private fun seedTrailFromConsist(train: TrainInstance?) {
        val cars = train?.consist?.getCars()
        if (cars.isNullOrEmpty()) {
            return
        }

        val lead = cartOrNull(cars, 0)
        if (lead == null || lead.motionDead) {
            return
        }

        val leadVelocity = KinematicLeadBootstrap.resolveSeedVelocity(
            Vector(leadVx, leadVy, leadVz),
            lastLeadDirection,
            train.service.cartSpeed,
        )

        if (!trail.seedConnectedConsist(cars, leadVelocity, train.service.trainSpacing)) train.finishImmediately()
    }

    /** Preserve the old Java implementation's defensive null checks for list elements. */
    private fun cartOrNull(cars: List<Minecart>, index: Int): Minecart? = cars[index]

    override fun onArrival(train: TrainInstance, atStop: Stop?, currentTick: Long) {
        trail.clear()
        initialized = false
    }

    override fun cleanup(train: TrainInstance) {
        trail.clear()
        initialized = false
        activeTrain = null
    }
}
