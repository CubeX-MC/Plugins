package org.cubexmc.metro.physics

import java.lang.reflect.Method
import org.bukkit.Location
import org.bukkit.util.Vector

/** Position and motion have separate capabilities. Unknown/obfuscated names fall back safely. */
internal class NmsMinecartAdapter(type: Class<*>) {
    private val doubleType = java.lang.Double.TYPE
    private val floatType = java.lang.Float.TYPE
    private val positionWithRotation = named(type, listOf("absMoveTo", "moveTo", "setLocation"),
        doubleType, doubleType, doubleType, floatType, floatType)
    private val position = named(type, listOf("setPos", "setPosition"), doubleType, doubleType, doubleType)
    private val motion = named(type, listOf("setDeltaMovement", "setMot", "setVelocity"), doubleType, doubleType, doubleType)
    private val vectorMotion = type.methods.firstOrNull { method ->
        method.name in listOf("setDeltaMovement", "setMot") && method.parameterCount == 1 &&
            method.parameterTypes[0].constructors.any { it.parameterTypes.contentEquals(arrayOf(doubleType, doubleType, doubleType)) }
    }
    private val rotation = named(type, listOf("setRot", "setRotation"), floatType, floatType)
    private val yawSetter = named(type, listOf("setYRot"), floatType)
    private val pitchSetter = named(type, listOf("setXRot"), floatType)

    fun snap(handle: Any, location: Location, velocity: Vector, yaw: Float, pitch: Float): Boolean {
        if ((positionWithRotation == null && position == null) || (motion == null && vectorMotion == null)) return false
        if (!velocity.x.isFinite() || !velocity.y.isFinite() || !velocity.z.isFinite() || !yaw.isFinite() || !pitch.isFinite()) return false
        if (positionWithRotation != null) positionWithRotation.invoke(handle, location.x, location.y, location.z, yaw, pitch)
        else {
            position?.invoke(handle, location.x, location.y, location.z)
            if (rotation != null) rotation.invoke(handle, yaw, pitch)
            else {
                yawSetter?.invoke(handle, yaw)
                pitchSetter?.invoke(handle, pitch)
            }
        }
        if (motion != null) motion.invoke(handle, velocity.x, velocity.y, velocity.z)
        else {
            val method = vectorMotion ?: return false
            val vector = method.parameterTypes[0].getConstructor(doubleType, doubleType, doubleType)
                .newInstance(velocity.x, velocity.y, velocity.z)
            method.invoke(handle, vector)
        }
        return true
    }

    private fun named(type: Class<*>, names: List<String>, vararg parameters: Class<*>): Method? {
        for (name in names) {
            try { return type.getMethod(name, *parameters) } catch (_: NoSuchMethodException) { }
        }
        return null
    }
}
