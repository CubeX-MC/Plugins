package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.util.MinecartNmsUtil
import org.cubexmc.metro.util.VersionUtil

internal object CartPositionControl {
    private val warnedFallbacks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun snap(cart: Minecart, target: Location, velocity: Vector, plugin: Metro?, integrated: Boolean): Boolean {
        CartMotionFrame.current()?.let { frame ->
            val world = target.world ?: return false
            val point = RailPoint(target.x, target.y, target.z)
            val motion = RailPoint(velocity.x, velocity.y, velocity.z)
            if (!point.finite() || !motion.finite() || !target.yaw.isFinite() || !target.pitch.isFinite()) return false
            frame.change(cart) { it.copy(position = CartPosition(world, point, target.yaw, target.pitch),
                velocity = if (integrated) RailPoint.ZERO else motion, integrated = integrated,
                maximumSpeed = if (integrated) 0.0 else it.maximumSpeed) }
            return true
        }
        val motion = if (integrated) Vector() else velocity
        var success = MinecartNmsUtil.snap(cart, target, motion, target.yaw, target.pitch)
        if (!success) {
            // Synchronous fallback is only valid on Bukkit/Paper's owning thread.
            if (VersionUtil.isFolia()) return false
            val train = plugin?.lineServiceManager?.getTrainByMinecart(cart.uniqueId)
            if (plugin != null && warnedFallbacks.add(cart.javaClass.name)) plugin.logger.warning(
                "Minecart position adapter unavailable for ${cart.javaClass.name}; using checked Bukkit teleport fallback")
            success = MountedEntityTeleport.move(cart, target, train)
            if (success) cart.setRotation(target.yaw, target.pitch)
        }
        if (success) {
            cart.velocity = motion.clone()
            if (integrated) cart.maxSpeed = 0.0 // the position controller owns this tick's advancement
        }
        return success
    }
}
