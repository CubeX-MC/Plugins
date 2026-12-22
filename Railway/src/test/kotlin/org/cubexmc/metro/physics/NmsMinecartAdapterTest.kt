package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.util.Vector
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NmsMinecartAdapterTest {
    class PositionOnly {
        var called = false
        fun setPos(x: Double, y: Double, z: Double) { called = true }
        fun unrelated(x: Double, y: Double, z: Double) { error("wrong method") }
    }
    class Handle {
        var position = Vector()
        var motion = Vector()
        fun setPos(x: Double, y: Double, z: Double) { position = Vector(x, y, z) }
        fun setDeltaMovement(x: Double, y: Double, z: Double) { motion = Vector(x, y, z) }
        fun unrelated(x: Double, y: Double, z: Double) { error("wrong method") }
    }
    @Test fun requiresBothCapabilitiesBeforeMutatingPosition() {
        val handle = PositionOnly()
        assertFalse(NmsMinecartAdapter(handle.javaClass).snap(handle, Location(null, 10.0, 64.0, 0.0), Vector(0.4, 0.0, 0.0), 0f, 0f))
        assertFalse(handle.called)
    }
    @Test fun positionAndMotionUseDistinctNamedMethods() {
        val handle = Handle()
        assertTrue(NmsMinecartAdapter(handle.javaClass).snap(handle, Location(null, 10.0, 64.0, 0.0), Vector(0.4, 0.0, 0.0), 0f, 0f))
        assertEquals(Vector(10.0, 64.0, 0.0), handle.position)
        assertEquals(Vector(0.4, 0.0, 0.0), handle.motion)
    }
}
