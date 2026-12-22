package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.util.Vector
import org.cubexmc.metro.util.LocationUtil

internal object KinematicLeadStateMath {

    internal class LeadState(
        @JvmField val x: Double,
        @JvmField val y: Double,
        @JvmField val z: Double,
        @JvmField val vx: Double,
        @JvmField val vy: Double,
        @JvmField val vz: Double,
        @JvmField val location: Location,
    )

    @JvmStatic
    fun advanceAndRecover(currentLocation: Location, correctedVelocity: Vector, timeFraction: Double): LeadState {
        val path = ConnectedRailPath.walk(currentLocation, correctedVelocity, correctedVelocity.length() * timeFraction)
        val nextLocation = if (path.complete) path.location else currentLocation.clone()
        val nextVelocity = if (path.complete) path.direction.clone().multiply(correctedVelocity.length()) else Vector()

        return LeadState(
            nextLocation.x,
            nextLocation.y,
            nextLocation.z,
            nextVelocity.x,
            nextVelocity.y,
            nextVelocity.z,
            nextLocation,
        )
    }
}
