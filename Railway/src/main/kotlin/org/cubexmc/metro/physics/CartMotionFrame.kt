package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import java.util.IdentityHashMap

/** Values captured on the cart's owning thread; readers receive fresh mutable Bukkit values. */
internal data class CartObservation(
    val world: World, val position: RailPoint, val velocity: RailPoint,
    val yaw: Float, val pitch: Float, val maximumSpeed: Double, val dead: Boolean,
) {
    fun location() = Location(world, position.x, position.y, position.z, yaw, pitch)
    companion object {
        fun capture(cart: Minecart): CartObservation {
            val position = cart.location
            val velocity = cart.velocity
            return CartObservation(cart.world, RailPoint(position.x, position.y, position.z),
                RailPoint(velocity.x, velocity.y, velocity.z), position.yaw, position.pitch, cart.maxSpeed, cart.isDead)
        }
    }
}

internal data class CartPosition(val world: World, val point: RailPoint, val yaw: Float, val pitch: Float) {
    init { require(point.finite() && yaw.isFinite() && pitch.isFinite()) { "Invalid cart position" } }
    fun location() = Location(world, point.x, point.y, point.z, yaw, pitch)
}

internal data class CartMotionCommand(
    val position: CartPosition? = null, val velocity: RailPoint? = null,
    val maximumSpeed: Double? = null, val gravity: Boolean? = null,
    val slowWhenEmpty: Boolean? = null, val flyingVelocity: RailPoint? = null,
    val integrated: Boolean = false,
) {
    init {
        require(velocity == null || velocity.finite()) { "Invalid cart velocity" }
        require(flyingVelocity == null || flyingVelocity.finite()) { "Invalid flying modifier" }
        require(maximumSpeed == null || maximumSpeed.isFinite() && maximumSpeed >= 0.0) { "Invalid speed limit" }
    }
}

/** Only the planner touches this frame. Command acceptance is distinct from an entity acknowledgement. */
internal class CartMotionFrame(observations: Map<Minecart, CartObservation>) {
    private val observations = IdentityHashMap(observations)
    private val commands = IdentityHashMap<Minecart, CartMotionCommand>()
    fun observation(cart: Minecart): CartObservation = requireNotNull(observations[cart]) { "Cart missing from motion frame" }
    fun command(cart: Minecart): CartMotionCommand? = commands[cart]
    fun commands(): Map<Minecart, CartMotionCommand> = IdentityHashMap(commands)
    fun change(cart: Minecart, update: (CartMotionCommand) -> CartMotionCommand) {
        observation(cart)
        commands[cart] = update(commands[cart] ?: CartMotionCommand())
    }
    fun <T> plan(action: () -> T): T {
        val previous = current.get()
        current.set(this)
        try { return action() } finally { if (previous == null) current.remove() else current.set(previous) }
    }
    companion object {
        private val current = ThreadLocal<CartMotionFrame>()
        fun current(): CartMotionFrame? = current.get()
    }
}

internal val Minecart.motionLocation: Location
    get() {
        val frame = CartMotionFrame.current() ?: return location
        return frame.command(this)?.position?.location() ?: frame.observation(this).location()
    }
internal val Minecart.motionWorld: World
    get() = CartMotionFrame.current()?.observation(this)?.world ?: world
internal val Minecart.motionDead: Boolean
    get() = CartMotionFrame.current()?.observation(this)?.dead ?: isDead
internal var Minecart.motionVelocity: Vector
    get() {
        val frame = CartMotionFrame.current() ?: return velocity
        val point = frame.command(this)?.velocity ?: frame.observation(this).velocity
        return Vector(point.x, point.y, point.z)
    }
    set(value) {
        val frame = CartMotionFrame.current()
        if (frame == null) velocity = value
        else frame.change(this) { it.copy(velocity = RailPoint(value.x, value.y, value.z)) }
    }
internal var Minecart.motionMaxSpeed: Double
    get() {
        val frame = CartMotionFrame.current() ?: return maxSpeed
        return frame.command(this)?.maximumSpeed ?: frame.observation(this).maximumSpeed
    }
    set(value) {
        val frame = CartMotionFrame.current()
        if (frame == null) maxSpeed = value else frame.change(this) { it.copy(maximumSpeed = value) }
    }
internal fun Minecart.motionSlowWhenEmpty(value: Boolean) {
    val frame = CartMotionFrame.current()
    if (frame == null) isSlowWhenEmpty = value else frame.change(this) { it.copy(slowWhenEmpty = value) }
}
internal fun Minecart.motionFlyingVelocity(value: Vector) {
    val frame = CartMotionFrame.current()
    if (frame == null) flyingVelocityMod = value
    else frame.change(this) { it.copy(flyingVelocity = RailPoint(value.x, value.y, value.z)) }
}
internal fun Minecart.motionGravity(value: Boolean) {
    val frame = CartMotionFrame.current()
    if (frame == null) setGravity(value) else frame.change(this) { it.copy(gravity = value) }
}
