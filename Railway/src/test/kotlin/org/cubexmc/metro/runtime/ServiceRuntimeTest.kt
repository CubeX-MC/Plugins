package org.cubexmc.metro.runtime

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.cubexmc.metro.runtime.ServiceRuntime
import org.cubexmc.scheduler.CubexScheduler
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.ArrayDeque

/**
 * The ownership contract used by every Folia scheduling decision in the service runtime.
 * These cases pin the Paper-inline behaviour and the Folia hop; they do not prove any
 * entity work is region-safe by themselves.
 */
class ServiceRuntimeTest {
    private class Fixture {
        val scheduler = mock(CubexScheduler::class.java)
        val entity = mock(Entity::class.java)
        val world = mock(World::class.java)
        val location = Location(world, 4.5, 64.0, 4.5)
        val entityActions = ArrayDeque<Runnable>()
        val locationActions = ArrayDeque<Runnable>()
        val globalActions = ArrayDeque<Runnable>()
        val runtime = ServiceRuntime.forScheduler(scheduler)

        init {
            `when`(
                scheduler.runAtEntity(
                    any(Entity::class.java) ?: entity,
                    any(Runnable::class.java) ?: Runnable {},
                ),
            ).thenAnswer { entityActions.add(it.getArgument(1) as Runnable); null }
            `when`(
                scheduler.runAtLocation(
                    any(Location::class.java) ?: location,
                    any(Runnable::class.java) ?: Runnable {},
                ),
            ).thenAnswer { locationActions.add(it.getArgument(1) as Runnable); null }
            `when`(scheduler.runGlobal(any(Runnable::class.java) ?: Runnable {}))
                .thenAnswer { globalActions.add(it.getArgument(0) as Runnable); null }
        }
    }

    @Test
    fun `paper runs entity callbacks inline`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(false)
        var ran = false

        assertTrue(fixture.runtime.onEntity(fixture.entity, Runnable { ran = true }))
        assertTrue(ran)
        assertTrue(fixture.entityActions.isEmpty())
    }

    @Test
    fun `folia runs entity callbacks inline when the entity is owned`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(true)
        `when`(fixture.scheduler.ownsEntity(fixture.entity)).thenReturn(true)
        var ran = false

        assertTrue(fixture.runtime.onEntity(fixture.entity, Runnable { ran = true }))
        assertTrue(ran)
        verify(fixture.scheduler, never()).runAtEntity(
            any(Entity::class.java) ?: fixture.entity,
            any(Runnable::class.java) ?: Runnable {},
        )
    }

    @Test
    fun `folia schedules entity callbacks for another region`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(true)
        `when`(fixture.scheduler.ownsEntity(fixture.entity)).thenReturn(false)
        var ran = false

        assertFalse(fixture.runtime.onEntity(fixture.entity, Runnable { ran = true }))
        assertFalse(ran)
        fixture.entityActions.removeFirst().run()
        assertTrue(ran)
    }

    @Test
    fun `folia schedules location callbacks for another region`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(true)
        `when`(fixture.scheduler.ownsLocation(fixture.location)).thenReturn(false)
        var ran = false

        assertFalse(fixture.runtime.atLocation(fixture.location, Runnable { ran = true }))
        assertFalse(ran)
        fixture.locationActions.removeFirst().run()
        assertTrue(ran)
    }

    @Test
    fun `folia uses the global scheduler instead of running inline`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(true)
        var ran = false

        fixture.runtime.global(Runnable { ran = true })

        assertFalse(ran)
        fixture.globalActions.removeFirst().run()
        assertTrue(ran)
    }

    @Test
    fun `paper runs global callbacks inline`() {
        val fixture = Fixture()
        `when`(fixture.scheduler.isFolia).thenReturn(false)
        var ran = false

        fixture.runtime.global(Runnable { ran = true })

        assertTrue(ran)
        clearInvocations(fixture.scheduler)
    }

    @Test
    fun `synchronous runtime never delegates to a scheduler`() {
        val runtime = ServiceRuntime.synchronous()
        val entity = mock(Entity::class.java)
        var ran = false

        assertFalse(runtime.isFolia)
        assertTrue(runtime.onEntity(entity, Runnable { ran = true }))
        assertTrue(ran)
    }
}
