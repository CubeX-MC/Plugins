package org.cubexmc.metro.util

import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.physics.motionDead
import org.cubexmc.metro.physics.motionGravity
import org.cubexmc.metro.physics.motionSlowWhenEmpty
import org.cubexmc.metro.physics.motionFlyingVelocity
import org.cubexmc.metro.physics.motionVelocity

/**
 * Helpers for applying consistent minecart physics overrides regardless of passengers.
 */
object MinecartPhysicsUtil {

    /**
     * Applies a command once on the owning entity thread. The legacy follow-up argument
     * remains source-compatible but no longer queues stale velocity writes.
     */
    @JvmStatic
    @JvmOverloads
    fun forceVelocity(cart: Minecart?, velocity: Vector?, plugin: Metro?, scheduleFollowup: Boolean = true) {
        if (cart == null || cart.motionDead || plugin == null) {
            return
        }
        val vel = velocity?.clone() ?: Vector()
        if (!vel.x.isFinite() || !vel.y.isFinite() || !vel.z.isFinite()) return
        cart.motionGravity(false)
        cart.motionSlowWhenEmpty(false)

        // Override fly speed for passengers to prevent input from affecting velocity
        cart.motionFlyingVelocity(Vector(0, 0, 0))

        cart.motionVelocity = vel
    }
}
