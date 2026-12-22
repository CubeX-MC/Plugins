package org.cubexmc.metro.physics

import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.scheduler.CubexScheduler
import org.cubexmc.scheduler.CubexTask
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** The transport boundary for one owned cart. Completion threads never inspect entity state. */
internal class EntityMotionDriver(private val scheduler: CubexScheduler, private val cart: Minecart) {
    private val epoch = AtomicLong(1L)
    private val pending = AtomicReference<CompletableFuture<*>?>()
    private val tasks = ConcurrentHashMap.newKeySet<CubexTask>()
    private var lastCommand = -1L
    fun generation(): Long = epoch.get()

    fun capture(generation: Long): CompletableFuture<CartObservation> = execute(generation) { result ->
        result.complete(CartObservation.capture(cart))
    }

    @Synchronized fun apply(generation: Long, sequence: Long, command: CartMotionCommand): CompletableFuture<CartObservation> {
        if (sequence <= lastCommand) return failed("Duplicate or stale cart command")
        if (pending.get() != null || epoch.get() != generation || generation < 0) return failed("Cart driver unavailable")
        lastCommand = sequence
        return execute(generation) { result ->
            if (cart.isDead || !cart.isValid) { result.completeExceptionally(IllegalStateException("Cart retired")); return@execute }
            configure(command)
            val target = command.position
            if (target == null) {
                applyVelocity(command)
                result.complete(CartObservation.capture(cart))
            } else if (!scheduler.isFolia) {
                val velocity = command.velocity?.vector() ?: Vector()
                if (!CartPositionControl.snap(cart, target.location(), velocity, null, command.integrated))
                    result.completeExceptionally(IllegalStateException("Cart position rejected"))
                else { applyVelocity(command); result.complete(CartObservation.capture(cart)) }
            } else {
                val destination = target.location()
                if (cart.world == target.world && scheduler.ownsLocation(destination) &&
                    CartPositionControl.snap(cart, destination, command.velocity?.vector() ?: Vector(), null, command.integrated)) {
                    applyVelocity(command)
                    result.complete(CartObservation.capture(cart))
                    return@execute
                }
                // Native async teleport performs both source retirement and destination placement.
                // An NMS setPos across a region boundary cannot perform this ownership handoff.
                cart.velocity = Vector()
                cart.maxSpeed = 0.0
                scheduler.teleportAsync(cart, destination).whenComplete { success, failure ->
                    if (failure != null) result.completeExceptionally(failure)
                    else if (success != true) result.completeExceptionally(IllegalStateException("Cart teleport rejected"))
                    else owner(generation, result) {
                        applyVelocity(command)
                        result.complete(CartObservation.capture(cart))
                    }
                }
            }
        }
    }

    /**
     * Same as [apply], but returns `null` instead of a failed future when the driver is
     * still waiting for the previous command's acknowledgement. Service trains use this
     * to skip a remote cart for one tick without treating the busy driver as an error.
     */
    @Synchronized fun applyIfIdle(
        generation: Long,
        sequence: Long,
        command: CartMotionCommand,
    ): CompletableFuture<CartObservation>? {
        if (sequence <= lastCommand) return null
        if (pending.get() != null || epoch.get() != generation || generation < 0) return null
        lastCommand = sequence
        return execute(generation) { result ->
            if (cart.isDead || !cart.isValid) { result.completeExceptionally(IllegalStateException("Cart retired")); return@execute }
            configure(command)
            val target = command.position
            if (target == null) {
                applyVelocity(command)
                result.complete(CartObservation.capture(cart))
            } else if (!scheduler.isFolia) {
                val velocity = command.velocity?.vector() ?: Vector()
                if (!CartPositionControl.snap(cart, target.location(), velocity, null, command.integrated))
                    result.completeExceptionally(IllegalStateException("Cart position rejected"))
                else { applyVelocity(command); result.complete(CartObservation.capture(cart)) }
            } else {
                val destination = target.location()
                if (cart.world == target.world && scheduler.ownsLocation(destination) &&
                    CartPositionControl.snap(cart, destination, command.velocity?.vector() ?: Vector(), null, command.integrated)) {
                    applyVelocity(command)
                    result.complete(CartObservation.capture(cart))
                    return@execute
                }
                cart.velocity = Vector()
                cart.maxSpeed = 0.0
                scheduler.teleportAsync(cart, destination).whenComplete { success, failure ->
                    if (failure != null) result.completeExceptionally(failure)
                    else if (success != true) result.completeExceptionally(IllegalStateException("Cart teleport rejected"))
                    else owner(generation, result) {
                        applyVelocity(command)
                        result.complete(CartObservation.capture(cart))
                    }
                }
            }
        }
    }

    /** Invalidates queued callbacks without requesting entity removal. */
    fun invalidate() {
        epoch.set(-1L)
        pending.getAndSet(null)?.completeExceptionally(IllegalStateException("Cart driver closed"))
        tasks.toTypedArray().forEach(CubexTask::cancel)
        tasks.clear()
    }

    /** Invalidates every queued callback before requesting removal on the entity's current owner. */
    fun retire(): CompletableFuture<Boolean> {
        epoch.set(-1L)
        pending.getAndSet(null)?.completeExceptionally(IllegalStateException("Cart driver closed"))
        tasks.toTypedArray().forEach(CubexTask::cancel)
        tasks.clear()
        val removed = CompletableFuture<Boolean>()
        try {
            scheduler.runAtEntityLater(cart, Runnable {
                try {
                    check(scheduler.ownsEntity(cart)) { "Cart removal outside its owning thread" }
                    if (!cart.isDead) cart.remove()
                    removed.complete(true)
                }
                catch (ex: Exception) { removed.completeExceptionally(ex) }
            }, Runnable { removed.complete(true) }, 1L)
        } catch (ex: Exception) { removed.completeExceptionally(ex) }
        return removed
    }

    private fun configure(command: CartMotionCommand) {
        command.gravity?.let(cart::setGravity)
        command.slowWhenEmpty?.let { cart.isSlowWhenEmpty = it }
        command.flyingVelocity?.let { cart.flyingVelocityMod = it.vector() }
        command.maximumSpeed?.let { cart.maxSpeed = it }
    }

    private fun applyVelocity(command: CartMotionCommand) {
        command.velocity?.let { cart.velocity = if (command.integrated) Vector() else it.vector() }
        if (command.integrated) cart.maxSpeed = 0.0
    }

    private fun <T> execute(generation: Long, action: (CompletableFuture<T>) -> Unit): CompletableFuture<T> {
        val result = CompletableFuture<T>()
        if (generation < 0 || epoch.get() != generation || !pending.compareAndSet(null, result))
            return failed("Cart driver unavailable")
        // Return the dependent stage: callers may chain another operation directly
        // from completion, and that operation must see the slot already released.
        val completion = result.orTimeout(10L, TimeUnit.SECONDS).whenComplete { _, _ -> pending.compareAndSet(result, null) }
        owner(generation, result) { action(result) }
        return completion
    }

    private fun owner(generation: Long, result: CompletableFuture<*>, action: () -> Unit) {
        if (result.isDone) return
        val handle = AtomicReference<CubexTask?>()
        try {
            val task = scheduler.runAtEntityLater(cart, Runnable {
                if (result.isDone) return@Runnable
                if (epoch.get() != generation) { result.completeExceptionally(IllegalStateException("Stale cart generation")); return@Runnable }
                try {
                    check(scheduler.ownsEntity(cart)) { "Cart accessed outside its owning thread" }
                    action()
                } catch (ex: Exception) { result.completeExceptionally(ex) }
            }, Runnable { result.completeExceptionally(IllegalStateException("Cart retired")) }, 1L)
            handle.set(task)
            tasks.add(task)
            result.whenComplete { _, _ -> handle.get()?.let { tasks.remove(it); it.cancel() } }
        } catch (ex: Exception) { result.completeExceptionally(ex) }
    }

    private fun <T> failed(message: String) = CompletableFuture<T>().also {
        it.completeExceptionally(IllegalStateException(message))
    }
    private fun RailPoint.vector() = Vector(x, y, z)
}
