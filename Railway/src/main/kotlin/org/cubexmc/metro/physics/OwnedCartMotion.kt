package org.cubexmc.metro.physics

import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro

/** Synchronous commit for the existing Bukkit/Paper owning-thread execution path. */
internal object OwnedCartMotion {
    fun apply(cart: Minecart, command: CartMotionCommand, plugin: Metro?): Boolean {
        check(CartMotionFrame.current() == null) { "A planned command cannot acknowledge itself" }
        if (cart.isDead) return false
        command.gravity?.let(cart::setGravity)
        command.slowWhenEmpty?.let { cart.isSlowWhenEmpty = it }
        command.flyingVelocity?.let { cart.flyingVelocityMod = Vector(it.x, it.y, it.z) }
        command.maximumSpeed?.let { cart.maxSpeed = it }
        val velocity = command.velocity?.let { Vector(it.x, it.y, it.z) }
        val position = command.position
        if (position != null && !CartPositionControl.snap(cart, position.location(), velocity ?: Vector(), plugin, command.integrated))
            return false
        if (velocity != null) cart.velocity = if (command.integrated) Vector() else velocity
        if (command.integrated) cart.maxSpeed = 0.0
        return true
    }
}
