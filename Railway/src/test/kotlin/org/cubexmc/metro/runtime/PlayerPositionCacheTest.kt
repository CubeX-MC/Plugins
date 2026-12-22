package org.cubexmc.metro.runtime

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.cubexmc.metro.model.Stop
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.UUID

/**
 * Folia demand lookup: the global dispatch thread may only read cached player snapshots,
 * never live entities. World identity comes from the world UUID, not object identity.
 */
class PlayerPositionCacheTest {
    private class Fixture {
        val world = mock(World::class.java)
        val otherWorld = mock(World::class.java)
        val player = mock(Player::class.java)
        val playerId: UUID = UUID.randomUUID()
        var location = Location(world, 10.0, 64.0, 10.0)
        val cache = PlayerPositionCache()

        init {
            `when`(world.uid).thenReturn(UUID.randomUUID())
            `when`(otherWorld.uid).thenReturn(UUID.randomUUID())
            `when`(player.uniqueId).thenReturn(playerId)
            `when`(player.world).thenReturn(world)
            `when`(player.location).thenAnswer { location.clone() }
        }

        fun base(world: World = this.world, x: Double = 10.0, y: Double = 64.0, z: Double = 10.0) =
            Location(world, x, y, z)
    }

    @Test
    fun `cached position answers the radius query`() {
        val fixture = Fixture()
        assertFalse(fixture.cache.isPlayerNear(null, fixture.base(x = 30.0), 9.0))

        fixture.cache.update(fixture.player)

        assertTrue(fixture.cache.isPlayerNear(null, fixture.base(x = 10.0), 9.0))
        assertFalse(fixture.cache.isPlayerNear(null, fixture.base(x = 30.0), 9.0))
        assertTrue(fixture.cache.isPlayerNear(null, fixture.base(x = 13.0), 9.0))
    }

    @Test
    fun `positions are separated by world uuid`() {
        val fixture = Fixture()
        fixture.cache.update(fixture.player)

        assertFalse(fixture.cache.isPlayerNear(null, fixture.base(world = fixture.otherWorld, x = 10.0), 9.0))
        assertTrue(fixture.cache.isPlayerNear(null, fixture.base(x = 10.0), 9.0))
    }

    @Test
    fun `quit removes the snapshot`() {
        val fixture = Fixture()
        fixture.cache.update(fixture.player)

        fixture.cache.remove(fixture.playerId)

        assertFalse(fixture.cache.isPlayerNear(null, fixture.base(), 9.0))
        assertTrue(fixture.cache.trackedPlayers() == 0)
    }

    @Test
    fun `stop containment uses the same snapshot`() {
        val fixture = Fixture()
        // A 20x20 stop centred on the player position but far outside the radius query.
        val stop = Stop("probe-stop", "Probe").apply {
            corner1 = Location(fixture.world, 0.0, 60.0, 0.0)
            corner2 = Location(fixture.world, 20.0, 70.0, 20.0)
        }
        fixture.location = Location(fixture.world, 5.0, 64.0, 5.0)
        fixture.cache.update(fixture.player)

        assertTrue(fixture.cache.isPlayerNear(stop, fixture.base(x = 500.0), 4.0))
        fixture.location = Location(fixture.otherWorld, 5.0, 64.0, 5.0)
        fixture.cache.update(fixture.player)
        assertFalse(fixture.cache.isPlayerNear(stop, fixture.base(x = 500.0), 4.0))
    }

    @Test
    fun `teleport snapshot does not read the player again`() {
        val fixture = Fixture()
        fixture.location = Location(fixture.world, 10.0, 64.0, 10.0)
        fixture.cache.update(fixture.player)

        // A destination on the other side of the map, e.g. from PlayerTeleportEvent#getTo.
        fixture.cache.update(fixture.player, Location(fixture.world, 900.0, 64.0, 900.0))

        assertFalse(fixture.cache.isPlayerNear(null, fixture.base(x = 10.0), 9.0))
        assertTrue(fixture.cache.isPlayerNear(null, fixture.base(x = 900.0, z = 900.0), 9.0))
    }
}
