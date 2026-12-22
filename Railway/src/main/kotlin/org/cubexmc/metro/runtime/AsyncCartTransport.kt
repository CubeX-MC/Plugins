package org.cubexmc.metro.runtime

import org.bukkit.entity.Minecart
import org.cubexmc.metro.Metro
import org.cubexmc.metro.physics.CartMotionCommand
import org.cubexmc.metro.physics.CartObservation
import org.cubexmc.metro.physics.EntityMotionDriver
import org.cubexmc.metro.physics.OwnedCartMotion
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Folia-only bridge for carts that are not owned by the current train thread.
 *
 * A consist normally stays inside one region, so the train thread reads and writes every
 * cart directly. When a consist straddles a region boundary, or while a cart is being
 * handed off, the train thread must not touch the cart. For those carts this transport
 * keeps the last acknowledged [CartObservation] and forwards motion commands through the
 * shipped, generation-guarded [EntityMotionDriver] on the cart's entity scheduler.
 *
 * Only one command per cart is in flight at a time. The acknowledgement refreshes the
 * cached observation for the next planning tick. When a cart comes back into the train's
 * region, its driver is invalidated so a queued command cannot overwrite the fresh pose.
 */
internal class AsyncCartTransport(
    private val runtime: ServiceRuntime,
    private val plugin: Metro,
    private val onFailure: (Minecart, Throwable) -> Unit,
) {
    enum class SendResult {
        /** The command was executed synchronously on the owning thread. */
        APPLIED,

        /** The command was queued; the observation arrives on a later tick. */
        DEFERRED,

        /** The cart cannot be controlled (retired or scheduler unavailable). */
        FAILED,
    }

    private val drivers: MutableMap<UUID, EntityMotionDriver> = ConcurrentHashMap()
    private val observations: MutableMap<UUID, CartObservation> = ConcurrentHashMap()
    private val sequences: MutableMap<UUID, AtomicLong> = ConcurrentHashMap()

    val enabled: Boolean
        get() = runtime.isFolia

    /** Live observation when the caller owns the cart, last acknowledgement otherwise. */
    fun observe(cart: Minecart): CartObservation? {
        if (!runtime.isFolia) {
            return CartObservation.capture(cart)
        }
        if (runtime.owns(cart)) {
            // Back in our region: drop any queued remote command before it can write.
            drivers.remove(cart.uniqueId)?.invalidate()
            return CartObservation.capture(cart).also { observations[cart.uniqueId] = it }
        }
        return observations[cart.uniqueId]
    }

    fun cached(cart: Minecart): CartObservation? = observations[cart.uniqueId]

    fun send(cart: Minecart, command: CartMotionCommand): SendResult {
        if (!runtime.isFolia) {
            return if (OwnedCartMotion.apply(cart, command, plugin)) SendResult.APPLIED else SendResult.FAILED
        }
        if (runtime.owns(cart)) {
            return if (OwnedCartMotion.apply(cart, command, plugin)) SendResult.APPLIED else SendResult.FAILED
        }
        val scheduler = runtime.schedulerOrNull() ?: return SendResult.FAILED
        val driver = drivers.getOrPut(cart.uniqueId) { EntityMotionDriver(scheduler, cart) }
        val sequence = sequences.getOrPut(cart.uniqueId) { AtomicLong() }.incrementAndGet()
        val pending = driver.applyIfIdle(driver.generation(), sequence, command)
            ?: return SendResult.DEFERRED
        pending.whenComplete { observation, failure ->
            if (failure == null) {
                if (observation != null) observations[cart.uniqueId] = observation
            } else if (!isIgnorable(failure)) {
                onFailure(cart, failure)
            }
        }
        return SendResult.DEFERRED
    }

    /** Drops queued commands and cached observations, e.g. before a portal handoff. */
    fun invalidate() {
        drivers.values.forEach { it.invalidate() }
        drivers.clear()
    }

    fun close() {
        invalidate()
        observations.clear()
        sequences.clear()
    }

    private fun isIgnorable(failure: Throwable): Boolean {
        val message = failure.message ?: return false
        // A queued command invalidated by invalidate()/ownership transfer is not a fault.
        return message.contains("driver closed") || message.contains("Stale cart generation")
    }
}
