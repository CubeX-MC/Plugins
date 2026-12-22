package org.cubexmc.metro.util

import org.bukkit.Location
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.physics.NmsMinecartAdapter

/** Direct control through explicitly named server methods; no plugin integration. */
object MinecartNmsUtil {
    private val accessors = object : ClassValue<java.util.Optional<java.lang.reflect.Method>>() {
        override fun computeValue(type: Class<*>): java.util.Optional<java.lang.reflect.Method> =
            java.util.Optional.ofNullable(type.methods.firstOrNull { it.name == "getHandle" && it.parameterCount == 0 })
    }
    private val adapters = object : ClassValue<NmsMinecartAdapter>() {
        override fun computeValue(type: Class<*>): NmsMinecartAdapter = NmsMinecartAdapter(type)
    }

    @JvmStatic
    fun snap(cart: Minecart?, location: Location?, velocity: Vector?, yaw: Float, pitch: Float): Boolean {
        if (cart == null || location == null || cart.isDead || cart.world != location.world ||
            !location.x.isFinite() || !location.y.isFinite() || !location.z.isFinite()) return false
        return try {
            val accessor = accessors.get(cart.javaClass).orElse(null) ?: return false
            val handle = accessor.invoke(cart) ?: return false
            adapters.get(handle.javaClass).snap(handle, location, velocity ?: Vector(), yaw, pitch)
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
