package org.cubexmc.metro.runtime

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.physics.CartMotionCommand
import org.cubexmc.metro.physics.RailPoint
import org.cubexmc.scheduler.CubexScheduler
import org.cubexmc.scheduler.CubexTask
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.ArrayDeque

/**
 * Exercises the Folia-only cart bridge with the shipped [EntityMotionDriver]: commands are
 * queued to the cart's scheduler, acknowledgements feed the observation cache, and stale
 * commands are dropped when the cart returns to the train's region.
 */
class AsyncCartTransportTest {
    private class Fixture {
        val scheduler = mock(CubexScheduler::class.java)
        val plugin = mock(Metro::class.java)
        val world = mock(World::class.java)
        val cart = mock(Minecart::class.java)
        val actions = ArrayDeque<Runnable>()
        val retired = ArrayDeque<Runnable>()
        val failures = ArrayList<Throwable>()
        val runtime = ServiceRuntime.forScheduler(scheduler)
        val transport = AsyncCartTransport(runtime, plugin) { _, error -> failures.add(error) }

        var location = Location(world, 8.5, 64.0, 8.5)
        var velocity = Vector()
        var dead = false
        var owned = false
        var valid = true

        init {
            `when`(scheduler.isFolia).thenReturn(true)
            `when`(cart.uniqueId).thenReturn(java.util.UUID.randomUUID())
            `when`(scheduler.ownsEntity(cart)).thenAnswer { owned }
            `when`(cart.isValid).thenAnswer { valid }
            `when`(cart.isDead).thenAnswer { dead }
            `when`(cart.world).thenReturn(world)
            `when`(cart.location).thenAnswer { location.clone() }
            `when`(cart.velocity).thenAnswer { velocity.clone() }
            doAnswer { velocity = it.getArgument<Vector>(0).clone(); null }
                .`when`(cart).velocity = any(Vector::class.java)
            `when`(
                scheduler.runAtEntityLater(
                    eq(cart) ?: cart,
                    any(Runnable::class.java) ?: Runnable {},
                    any(Runnable::class.java) ?: Runnable {},
                    anyLong(),
                ),
            ).thenAnswer {
                actions.add(it.getArgument(1))
                retired.add(it.getArgument(2))
                mock(CubexTask::class.java)
            }
        }

        fun ownerTick() {
            // The queued task always executes on the cart's owning region thread.
            owned = true
            try {
                actions.removeFirst().run()
            } finally {
                owned = false
            }
        }
        fun command() = CartMotionCommand(velocity = RailPoint(0.4, 0.0, 0.0))
    }

    @Test
    fun `foreign cart command is queued and acknowledged later`() {
        val fixture = Fixture()
        clearInvocations(fixture.cart)

        val result = fixture.transport.send(fixture.cart, fixture.command())

        assertEquals(AsyncCartTransport.SendResult.DEFERRED, result)
        assertEquals(1, fixture.actions.size)
        verify(fixture.cart, never()).velocity = any(Vector::class.java)
        assertNull(fixture.transport.observe(fixture.cart), "no observation before the acknowledgement")

        fixture.ownerTick()

        assertEquals(0.4, fixture.velocity.x, 1e-9)
        val observation = fixture.transport.observe(fixture.cart)
        assertNotNull(observation)
        assertEquals(0.4, observation!!.velocity.x, 1e-9)
        assertTrue(fixture.failures.isEmpty())
    }

    @Test
    fun `owned cart command is applied inline`() {
        val fixture = Fixture()
        fixture.owned = true
        clearInvocations(fixture.cart)

        val result = fixture.transport.send(fixture.cart, fixture.command())

        assertEquals(AsyncCartTransport.SendResult.APPLIED, result)
        assertEquals(0.4, fixture.velocity.x, 1e-9)
        assertTrue(fixture.actions.isEmpty())
    }

    @Test
    fun `returning cart invalidates the queued remote command`() {
        val fixture = Fixture()
        fixture.owned = false
        assertEquals(AsyncCartTransport.SendResult.DEFERRED, fixture.transport.send(fixture.cart, fixture.command()))

        // The cart came back into the train thread's region.
        fixture.owned = true
        assertNotNull(fixture.transport.observe(fixture.cart))
        clearInvocations(fixture.cart)
        fixture.ownerTick()

        verify(fixture.cart, never()).velocity = any(Vector::class.java)
        assertTrue(fixture.failures.isEmpty(), "invalidated commands must not retire the train")
    }

    @Test
    fun `retired cart reports exactly one failure`() {
        val fixture = Fixture()
        assertEquals(AsyncCartTransport.SendResult.DEFERRED, fixture.transport.send(fixture.cart, fixture.command()))
        fixture.dead = true

        fixture.ownerTick()

        assertEquals(1, fixture.failures.size)
        assertTrue(fixture.failures[0].message.orEmpty().contains("retired", ignoreCase = true))
    }

    @Test
    fun `invalidate closes the driver without reporting a failure`() {
        val fixture = Fixture()
        assertEquals(AsyncCartTransport.SendResult.DEFERRED, fixture.transport.send(fixture.cart, fixture.command()))

        fixture.transport.close()
        fixture.ownerTick()

        assertTrue(fixture.failures.isEmpty())
        verify(fixture.cart, never()).velocity = any(Vector::class.java)
    }

    @Test
    fun `non-folia runtime applies commands inline`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(false)

        val result = fixture.transport.send(fixture.cart, fixture.command())

        assertEquals(AsyncCartTransport.SendResult.APPLIED, result)
        assertEquals(0.4, fixture.velocity.x, 1e-9)
        assertFalse(fixture.transport.enabled)
    }
}
