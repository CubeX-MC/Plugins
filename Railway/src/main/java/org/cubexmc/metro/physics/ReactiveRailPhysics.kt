package org.cubexmc.metro.physics

import java.util.UUID
import org.bukkit.Location
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Stop
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.LocationUtil
import org.cubexmc.metro.util.MinecartNmsUtil
import org.cubexmc.metro.util.MinecartPhysicsUtil
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Position controller with PD spacing along connected rails. Native movement is capped
 * after each successful position command so the server does not advance it twice.
 */
open class ReactiveRailPhysics : TrainPhysicsEngine {

    private val cartStates = ReactiveCartStateStore()

    override fun init(train: TrainInstance) {
        cartStates.clear()
    }

    override fun onDeparture(train: TrainInstance, fromStop: Stop?) {
        cartStates.clear()
        for (cart in train.consist.getCars()) rememberDirection(cart, train.getTravelDirection())
    }

    override fun tick(train: TrainInstance, timeFraction: Double, currentTick: Long) {
        val plugin = train.service.plugin
        val cars = train.consist.getCars()
        if (cars.isEmpty()) {
            return
        }

        // Prune stale entries - single pass collection of valid UUIDs
        val validUuids = HashSet<UUID>()
        for (index in cars.indices) {
            val cart = cartOrNull(cars, index)
            if (cart != null && !cart.motionDead) {
                validUuids.add(cart.uniqueId)
            }
        }
        cartStates.retainAll(validUuids)

        val baseSpeed = train.service.cartSpeed
        val leadForReset = cars.firstOrNull()
        val previousPosition = leadForReset?.let { cartStates.getPosition(it.uniqueId) }
        if (leadForReset != null && previousPosition != null &&
            (previousPosition.world != leadForReset.motionWorld || previousPosition.distanceSquared(leadForReset.motionLocation) > 0.5625)) {
            cartStates.clear()
            train.invalidateTravelTimeSample()
        }
        for (index in cars.indices) {
            val car = cartOrNull(cars, index)
            if (car != null && !car.motionDead) {
                car.motionSlowWhenEmpty(false)
                car.motionGravity(false)
                car.motionFlyingVelocity(Vector(0, 0, 0))
                car.motionMaxSpeed = max(0.05, baseSpeed)
            }
        }

        val safeMode = train.service.plugin.isSafeSpeedMode
        // A lead leaving a bend must not accelerate away while the tail is still
        // subject to a lower track limit. Plan all limits from this frame's snapshot.
        val safeSpeeds = HashMap<UUID, Double>()
        for (car in cars) if (!car.motionDead) {
            val location = requireRailLocation(getCommandedLocation(car), car)
            safeSpeeds[car.uniqueId] = computeBlendedSafeSpeed(location, getLastDirection(car), baseSpeed, safeMode, plugin)
        }
        val consistMaximum = safeSpeeds.values.minOrNull() ?: baseSpeed
        // Damping compares velocities from the same completed frame. The predecessor
        // is advanced first below; using its new braking/acceleration velocity would
        // count that change again after feed-forward and create a derivative kick.
        val previousAlongSpeeds = cars.associate { it.uniqueId to getCommandedVelocity(it).length() }

        // Lead: clamp to safe/base speed in current rail context
        val lead = cartOrNull(cars, 0)
        if (lead != null && !lead.motionDead) {
            val leadProjected = requireRailLocation(getCommandedLocation(lead), lead)
            var fallbackDirection: Vector? = getCommandedVelocity(lead)
            if (fallbackDirection == null || fallbackDirection.lengthSquared() < 1.0e-6) {
                fallbackDirection = train.getTravelDirection()
            }
            if (fallbackDirection == null || fallbackDirection.lengthSquared() < 1.0e-6) {
                fallbackDirection = Vector(1, 0, 0)
            }

            var direction = computeRailDirection(leadProjected, fallbackDirection, getLastDirection(lead))
            direction = enforceForwardOrientation(
                direction,
                fallbackDirection,
                getLastDirection(lead),
                train.getTravelDirection(),
            )

            val maximum = min(consistMaximum, computeBlendedSafeSpeed(leadProjected, direction, baseSpeed, safeMode, plugin))
            // Enforce the computed target speed exactly (no blending)
            var targetSpeed = max(0.0, maximum)
            val follower = cars.getOrNull(1)
            if (follower != null && !follower.motionDead) {
                val gap = ConnectedRailPath.distance(follower.motionLocation, leadProjected, getCommandedVelocity(follower), train.service.trainSpacing * 4 + baseSpeed * 2)
                if (gap != null && gap > train.service.trainSpacing) {
                    targetSpeed *= (1.0 - (gap - train.service.trainSpacing) * 0.25).coerceIn(0.3, 1.0)
                }
            }
            targetSpeed = train.navigator.limitSpeedForTarget(leadProjected, direction, targetSpeed, timeFraction)

            var targetVelocity = direction.multiply(targetSpeed)
            targetVelocity = alignToRail(lead, leadProjected, targetVelocity, direction)
            targetVelocity = clampVelocity(targetVelocity, baseSpeed)
            val facing = if (targetVelocity.lengthSquared() > 1.0e-8) {
                targetVelocity.clone().normalize()
            } else {
                direction
            }

            val path = ConnectedRailPath.walk(leadProjected, facing, targetVelocity.length() * timeFraction)
            if (!path.complete) { train.finishImmediately(); return }
            val targetLocation = path.location

            rememberDirection(lead, facing)
            rememberVelocity(lead, targetVelocity)
            if (!snapToProjectedPosition(lead, targetLocation, targetVelocity, path.direction, plugin)) {
                train.finishImmediately(); return
            }
            rememberPosition(lead, targetLocation)
        }

        // Followers: Enhanced PD controller with speed-based dynamic spacing
        for (index in 1 until cars.size) {
            val previous = cartOrNull(cars, index - 1)
            val car = cartOrNull(cars, index)
            if (previous == null || car == null || previous.motionDead || car.motionDead) {
                continue
            }

            val previousProjected = requireRailLocation(getCommandedLocation(previous), previous)
            val carProjected = requireRailLocation(getCommandedLocation(car), car)
            val toPrevious = previousProjected.toVector().subtract(carProjected.toVector())
            val distance = ConnectedRailPath.distance(carProjected, previousProjected,
                getLastDirection(car), train.service.trainSpacing * 4 + baseSpeed * 2) ?: run {
                train.finishImmediately(); return
            }
            if (distance < 1.0e-6) {
                continue
            }
            val baseDirection = toPrevious.clone().multiply(1.0 / distance) // from car -> previous
            val carVelocity = getCommandedVelocity(car)
            val previousVelocity = getCommandedVelocity(previous)
            var direction = computeRailDirection(carProjected, baseDirection, getLastDirection(car))
            direction = enforceForwardOrientation(
                direction,
                carVelocity,
                getLastDirection(car),
                baseDirection,
                previousVelocity,
                getLastDirection(previous),
                train.getTravelDirection(),
            )
            // These carts can be on perpendicular pieces of the same connected
            // track. Arc speeds remain positive through bends; world-vector dot
            // products incorrectly make a moving predecessor appear stationary.
            val previousAlong = previousVelocity.length()
            val carAlong = carVelocity.length()

            val maximum = safeSpeeds[car.uniqueId] ?: baseSpeed
            val targetAlong = ReactiveSpacingDecisions.followerTargetAlongSpeed(
                previousAlong,
                carAlong,
                // The preceding cart has already advanced in this frame. Remove
                // that displacement before applying velocity feed-forward and PD.
                max(0.0, distance - previousVelocity.length() * timeFraction),
                timeFraction,
                maximum,
                train.service.trainSpacing,
                previousAlongSpeeds[previous.uniqueId] ?: previousAlong,
            )

            // Enforce the computed along-track speed exactly (no blending)
            var finalVelocity = direction.multiply(targetAlong)
            finalVelocity = alignToRail(car, carProjected, finalVelocity, direction)
            finalVelocity = clampVelocity(finalVelocity, baseSpeed)
            val facing = if (finalVelocity.lengthSquared() > 1.0e-8) {
                finalVelocity.clone().normalize()
            } else {
                direction
            }

            val path = ConnectedRailPath.walk(carProjected, facing, finalVelocity.length() * timeFraction)
            if (!path.complete) { train.finishImmediately(); return }
            val targetLocation = path.location

            rememberDirection(car, facing)
            rememberVelocity(car, finalVelocity)
            if (!snapToProjectedPosition(car, targetLocation, finalVelocity, path.direction, plugin)) {
                train.finishImmediately(); return
            }
            rememberPosition(car, targetLocation)
        }
    }

    override fun onArrival(train: TrainInstance, atStop: Stop?, currentTick: Long) {
        cartStates.clear()
    }

    override fun cleanup(train: TrainInstance) {
        // no-op for reactive
        cartStates.clear()
    }

    private fun computeBlendedSafeSpeed(
        currentLocation: Location?,
        direction: Vector?,
        baseSpeed: Double,
        safeMode: Boolean,
        plugin: Metro,
    ): Double {
        val reference = currentLocation?.clone() ?: return max(0.05, baseSpeed)

        var baseline = min(
            baseSpeed,
            LocationUtil.getSafeSpeedForRail(LocationUtil.getRailType(reference), baseSpeed, safeMode),
        )
        baseline = max(0.05, baseline)
        if (!safeMode) {
            return baseline
        }

        val lookahead = plugin.physicsLookaheadBlocks
        if (lookahead <= 0) {
            return baseline
        }

        var resolvedDirection = direction?.clone() ?: Vector(1, 0, 0)
        if (resolvedDirection.lengthSquared() < 1.0e-6) {
            resolvedDirection = Vector(1, 0, 0)
        } else {
            resolvedDirection.normalize()
        }

        var target = baseline
        for (index in 1..lookahead) {
            val path = ConnectedRailPath.walk(reference, resolvedDirection, index.toDouble())
            if (!path.complete) return min(target, 0.1)
            val ahead = path.location
            val aheadSafe = min(
                baseSpeed,
                LocationUtil.getSafeSpeedForRail(LocationUtil.getRailType(ahead), baseSpeed, true),
            )
            if (aheadSafe < target - 1.0e-4) {
                // Gradual deceleration: blend factor increases as we get closer
                val blendFactor = index.toDouble() / (lookahead + 1)
                val blended = target * blendFactor + aheadSafe * (1.0 - blendFactor)
                target = min(target, blended)
            }
        }
        // Final safety check: never allow negative or zero speed
        return max(0.05, target)
    }

    private fun getCommandedVelocity(cart: Minecart?): Vector {
        if (cart == null) {
            return Vector(0, 0, 0)
        }
        val stored = cartStates.getVelocity(cart.uniqueId)
        if (stored != null) {
            return stored
        }
        val current = velocityOrNull(cart)
        return current?.clone() ?: Vector(0, 0, 0)
    }

    private fun getCommandedLocation(cart: Minecart?): Location? {
        if (cart == null || cart.motionDead) {
            return null
        }
        val live = cart.motionLocation
        var stored = cartStates.getPosition(cart.uniqueId)
        if (stored != null && (stored.world != live.world || stored.distanceSquared(live) > 0.5625)) {
            cartStates.clear()
            stored = null
        }
        if (stored != null) {
            val ensured = requireRailLocation(stored, cart)
            cartStates.rememberPosition(cart.uniqueId, ensured)
            return ensured
        }
        val projected: Location? = RailPathUtil.project(cart.motionLocation)
        val base = requireRailLocation(projected, cart)
        cartStates.rememberPosition(cart.uniqueId, base)
        return base
    }

    private fun rememberPosition(cart: Minecart?, location: Location?) {
        if (cart == null || location == null) {
            return
        }
        cartStates.rememberPosition(cart.uniqueId, requireRailLocation(location, cart))
    }

    private fun rememberVelocity(cart: Minecart?, velocity: Vector?) {
        if (cart != null && velocity != null) {
            cartStates.rememberVelocity(cart.uniqueId, velocity)
        }
    }

    private fun rememberDirection(cart: Minecart?, velocity: Vector?) {
        if (cart == null || velocity == null) {
            return
        }
        val direction = velocity.clone()
        if (direction.lengthSquared() < 1.0e-8) {
            return
        }
        cartStates.rememberDirection(cart.uniqueId, direction)
    }

    private fun getLastDirection(cart: Minecart?): Vector {
        if (cart == null) {
            return Vector(1, 0, 0)
        }
        val stored = cartStates.getDirection(cart.uniqueId)
        if (stored != null && stored.lengthSquared() > 1.0e-8) {
            return stored
        }
        return Vector(1, 0, 0)
    }

    private fun computeRailDirection(
        projectedLocation: Location?,
        fallback: Vector?,
        previousDirection: Vector?,
    ): Vector {
        var preferred = if (fallback != null && fallback.lengthSquared() > 1.0e-8) {
            fallback.clone()
        } else {
            previousDirection?.clone() ?: Vector(1, 0, 0)
        }
        if (preferred.lengthSquared() < 1.0e-8) {
            preferred = Vector(1, 0, 0)
        }
        preferred.normalize()

        val previous = if (previousDirection != null && previousDirection.lengthSquared() > 1.0e-8) {
            previousDirection.clone().normalize()
        } else {
            null
        }

        val snapped = projectedLocation?.clone() ?: return preferred
        val railDirection: Vector? = RailPathUtil.computeDirection(snapped, preferred)
        var result = if (railDirection != null && railDirection.lengthSquared() > 1.0e-8) {
            railDirection.normalize()
        } else {
            preferred.clone()
        }

        val railType = LocationUtil.getRailType(snapped)
        val isSlope = railType == LocationUtil.RailType.ASCENDING || railType == LocationUtil.RailType.DESCENDING

        if (previous != null) {
            val threshold = if (isSlope) 0.99 else 0.707
            val blendFactor = if (isSlope) 0.85 else 0.4

            val dot = result.dot(previous)
            if (dot < threshold) {
                val blended = previous.clone().multiply(1.0 - blendFactor)
                    .add(result.clone().multiply(blendFactor))
                result = if (blended.lengthSquared() > 1.0e-8) {
                    blended.normalize()
                } else {
                    previous.clone()
                }
            }
        }
        return result
    }

    private fun alignToRail(
        cart: Minecart?,
        projectedLocation: Location?,
        velocity: Vector?,
        fallbackDirection: Vector?,
    ): Vector {
        if (cart == null || velocity == null) {
            return Vector()
        }
        val base = velocity.clone()
        var preferred = if (fallbackDirection != null && fallbackDirection.lengthSquared() > 1.0e-8) {
            fallbackDirection.clone()
        } else {
            getLastDirection(cart)
        }
        if (preferred.lengthSquared() < 1.0e-8) {
            preferred = if (base.lengthSquared() > 1.0e-8) base.clone() else getLastDirection(cart)
        }
        val snapped = projectedLocation?.clone() ?: RailPathUtil.project(cart.motionLocation)
        val railDirection: Vector? = RailPathUtil.computeDirection(snapped, preferred)
        if (railDirection != null && railDirection.lengthSquared() > 1.0e-8) {
            val speed = base.length()
            return railDirection.normalize().multiply(speed)
        }
        return base
    }

    private fun clampVelocity(velocity: Vector?, maxSpeed: Double): Vector {
        if (velocity == null) {
            return Vector()
        }
        val result = velocity.clone()
        val limit = max(0.0, maxSpeed)
        val length = result.length()
        if (length > limit) {
            result.multiply(limit / length)
        }
        return result
    }

    private fun enforceForwardOrientation(candidate: Vector?, vararg references: Vector?): Vector {
        if (candidate == null) {
            return Vector()
        }
        val result = candidate.clone()
        if (result.lengthSquared() < 1.0e-8) {
            return result
        }

        val normalized = result.clone().normalize()
        for (reference in references) {
            if (reference == null || reference.lengthSquared() < 1.0e-8) {
                continue
            }
            val referenceNormalized = reference.clone().normalize()
            val dot = normalized.dot(referenceNormalized)
            if (abs(dot) < 0.05) {
                // When nearly perpendicular, try the next reference for a clearer signal
                continue
            }
            if (dot < 0.0) {
                result.multiply(-1.0)
                normalized.multiply(-1.0)
            }
            return result
        }
        return result
    }

    private fun snapToProjectedPosition(
        cart: Minecart?,
        projectedLocation: Location?,
        velocity: Vector?,
        facing: Vector?,
        plugin: Metro?,
    ): Boolean {
        if (cart == null || cart.motionDead || projectedLocation == null) {
            return false
        }

        val resolvedVelocity = velocity?.clone() ?: Vector()
        var direction = when {
            facing != null && facing.lengthSquared() > 1.0e-8 -> facing.clone()
            resolvedVelocity.lengthSquared() > 1.0e-8 -> resolvedVelocity.clone()
            else -> getLastDirection(cart)
        }
        if (direction.lengthSquared() < 1.0e-8) {
            direction = Vector(1, 0, 0)
        }
        direction.normalize()

        val dx = direction.x
        val dy = direction.y
        val dz = direction.z
        val horizontal = sqrt(dx * dx + dz * dz)
        val yaw = Math.toDegrees(atan2(-dx, dz)).toFloat()
        val pitch = Math.toDegrees(atan2(-dy, horizontal)).toFloat()

        val target = projectedLocation.clone()
        target.yaw = yaw
        target.pitch = pitch

        return CartPositionControl.snap(cart, target, resolvedVelocity, plugin, true)
    }

    private fun ensureRailLocation(candidate: Location?, reference: Minecart?): Location? =
        RailPathUtil.project(candidate ?: reference?.motionLocation)

    private fun requireRailLocation(candidate: Location?, reference: Minecart): Location =
        ensureRailLocation(candidate, reference) ?: throw NullPointerException("rail location")

    /** Preserve the old Java implementation's defensive null checks for list elements. */
    private fun cartOrNull(cars: List<Minecart>, index: Int): Minecart? = cars[index]

    /** Preserve the old Java implementation's defensive null check around Bukkit velocity. */
    private fun velocityOrNull(cart: Minecart): Vector? = cart.motionVelocity
}
