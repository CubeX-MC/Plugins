package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import org.cubexmc.scheduler.CubexScheduler
import org.cubexmc.scheduler.CubexTask
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture

class EntityMotionDriverTest {
    private class Fixture {
        val scheduler = mock(CubexScheduler::class.java)
        val world = mock(World::class.java)
        val cart = mock(Minecart::class.java)
        val actions = ArrayDeque<Runnable>()
        val retired = ArrayDeque<Runnable>()
        val teleport = CompletableFuture<Boolean>()
        val driver: EntityMotionDriver
        var location = Location(world, 15.9, 64.0625, 0.5)
        var velocity = Vector()
        init {
            `when`(scheduler.ownsEntity(cart)).thenReturn(true)
            `when`(cart.isValid).thenReturn(true)
            `when`(cart.world).thenReturn(world)
            `when`(cart.location).thenAnswer { location.clone() }
            `when`(cart.velocity).thenAnswer { velocity.clone() }
            doAnswer { velocity = it.getArgument<Vector>(0).clone(); null }.`when`(cart).velocity = any(Vector::class.java)
            `when`(scheduler.runAtEntityLater(eq(cart) ?: cart,
                any(Runnable::class.java) ?: Runnable {}, any(Runnable::class.java) ?: Runnable {}, anyLong()))
                .thenAnswer { actions.add(it.getArgument(1)); retired.add(it.getArgument(2)); mock(CubexTask::class.java) }
            `when`(scheduler.teleportAsync(eq(cart) ?: cart, any(Location::class.java) ?: location)).thenReturn(teleport)
            driver = EntityMotionDriver(scheduler, cart)
            clearInvocations(cart, world, scheduler)
        }
        fun ownerTick() = actions.removeFirst().run()
        fun command() = CartMotionCommand(CartPosition(world, RailPoint(16.3, 64.0625, 0.5), 0f, 0f),
            RailPoint.ZERO, 0.0, false, false, RailPoint.ZERO, true)
    }

    @Test fun captureReadsOnlyWhenOwnerCallbackExecutesAndReturnsDetachedValues() {
        val f = Fixture()
        val captured = f.driver.capture(f.driver.generation())
        assertFalse(captured.isDone)
        verifyNoInteractions(f.cart, f.world)
        f.ownerTick()
        val value = captured.join()
        val editable = value.location().apply { x = 200.0 }
        assertEquals(200.0, editable.x)
        assertEquals(15.9, value.location().x)
        verifyNoInteractions(f.world)
    }

    @Test fun asynchronousPositionIsAcknowledgedOnDestinationOwnerAfterSuccessfulPlacement() {
        val f = Fixture()
        `when`(f.scheduler.isFolia).thenReturn(true)
        val result = f.driver.apply(f.driver.generation(), 1L, f.command())
        verifyNoInteractions(f.cart)
        f.ownerTick()
        assertFalse(result.isDone)
        clearInvocations(f.cart)
        f.location = f.command().position!!.location()
        f.teleport.complete(true)
        assertFalse(result.isDone)
        verifyNoInteractions(f.cart)
        f.ownerTick()
        assertEquals(16.3, result.join().position.x, 1e-9)
        assertEquals(0.0, f.velocity.length())
        assertTrue(f.driver.apply(f.driver.generation(), 1L, f.command()).isCompletedExceptionally)
    }

    @Test fun failedPlacementHasNoAcknowledgementOrCompletionThreadEntityRead() {
        val f = Fixture()
        `when`(f.scheduler.isFolia).thenReturn(true)
        val result = f.driver.apply(f.driver.generation(), 1L, f.command())
        f.ownerTick()
        clearInvocations(f.cart)
        f.teleport.complete(false)
        assertTrue(result.isCompletedExceptionally)
        assertTrue(f.actions.isEmpty())
        verifyNoInteractions(f.cart)
    }

    @Test fun entityRetirementCompletesOutstandingCaptureWithoutInspectingEntity() {
        val f = Fixture()
        val result = f.driver.capture(f.driver.generation())
        f.retired.removeFirst().run()
        f.ownerTick()
        assertTrue(result.isCompletedExceptionally)
        verifyNoInteractions(f.cart)
    }

    @Test fun closeDuringTeleportRejectsOldCommandsAndPreventsLateVelocityWrite() {
        val f = Fixture()
        `when`(f.scheduler.isFolia).thenReturn(true)
        val generation = f.driver.generation()
        val result = f.driver.apply(generation, 1L, f.command())
        f.ownerTick()
        val removal = f.driver.retire()
        assertTrue(result.isCompletedExceptionally)
        assertTrue(f.driver.apply(generation, 2L, f.command()).isCompletedExceptionally)
        clearInvocations(f.cart)
        f.teleport.complete(true)
        verifyNoInteractions(f.cart)
        f.ownerTick()
        assertTrue(removal.join())
        verify(f.cart).remove()
        verify(f.cart, never()).velocity = any(Vector::class.java)
    }

    @Test fun overlappingCommandsAreRejectedWithoutSchedulingOrReplacingFirstCommand() {
        val f = Fixture()
        val result = f.driver.capture(f.driver.generation())
        assertTrue(f.driver.apply(f.driver.generation(), 2L, f.command()).isCompletedExceptionally)
        assertEquals(1, f.actions.size)
        f.ownerTick()
        assertEquals(15.9, result.join().position.x)
    }

    @Test fun wrongOwnerIsRejectedBeforeAnyEntityObservation() {
        val f = Fixture()
        `when`(f.scheduler.ownsEntity(f.cart)).thenReturn(false)
        val result = f.driver.capture(f.driver.generation())
        f.ownerTick()
        assertTrue(result.isCompletedExceptionally)
        verifyNoInteractions(f.cart)
    }

    @Test fun completionCallbackCanImmediatelyChainTheNextOwnerOperation() {
        val f = Fixture()
        val result = f.driver.capture(f.driver.generation()).thenCompose { f.driver.capture(f.driver.generation()) }
        f.ownerTick()
        assertFalse(result.isDone)
        f.ownerTick()
        assertEquals(15.9, result.join().position.x)
    }
}
