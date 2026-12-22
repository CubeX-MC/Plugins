package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*

class MountedEntityTeleportTest {
    @Test fun throwingTeleportStillRestoresEveryPassenger() {
        val world = mock(World::class.java)
        val mount = mock(Entity::class.java)
        val first = mock(Entity::class.java); val second = mock(Entity::class.java)
        val target = Location(world, 2.0, 64.0, 0.0)
        `when`(mount.passengers).thenReturn(listOf(first, second))
        `when`(mount.removePassenger(any(Entity::class.java))).thenReturn(true)
        `when`(mount.teleport(target)).thenThrow(IllegalStateException("server rejected move"))
        `when`(mount.addPassenger(first)).thenThrow(IllegalStateException("first rider retired"))
        `when`(mount.addPassenger(second)).thenReturn(true)
        assertFalse(MountedEntityTeleport.move(mount, target, null))
        verify(mount).addPassenger(first)
        verify(mount).addPassenger(second)
    }

    @Test fun failedTeleportStillAttemptsToRestorePassengersAndReportsFailure() {
        val world = mock(World::class.java)
        val mount = mock(Entity::class.java); val rider = mock(Entity::class.java)
        val target = Location(world, 2.0, 64.0, 0.0)
        `when`(mount.passengers).thenReturn(listOf(rider))
        `when`(mount.removePassenger(rider)).thenReturn(true)
        `when`(mount.addPassenger(rider)).thenReturn(true)
        `when`(mount.teleport(target)).thenReturn(false)
        assertFalse(MountedEntityTeleport.move(mount, target, null))
        verify(mount).addPassenger(rider)
    }

    @Test fun rejectedDismountDoesNotTeleportAndRejectedRemountIsNotSuccess() {
        val world = mock(World::class.java)
        val mount = mock(Entity::class.java); val rider = mock(Entity::class.java)
        val target = Location(world, 2.0, 64.0, 0.0)
        `when`(mount.passengers).thenReturn(listOf(rider))
        assertFalse(MountedEntityTeleport.move(mount, target, null))
        verify(mount, never()).teleport(target)
    }
}
