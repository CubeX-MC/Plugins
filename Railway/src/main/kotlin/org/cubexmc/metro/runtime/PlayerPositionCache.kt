package org.cubexmc.metro.runtime

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.cubexmc.metro.model.Stop
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Folia-safe demand lookup.
 *
 * Player positions are captured on each player's own region thread by
 * [org.cubexmc.metro.listener.PlayerPositionListener] and read by the global dispatch
 * heartbeat, which must never iterate `Bukkit.getOnlinePlayers()` or touch player
 * entities. On Paper the service keeps its historical live scan; this cache is only the
 * Folia path (and is intentionally cheap so it could also serve as a diagnostic later).
 */
class PlayerPositionCache {
    private data class Snapshot(
        val worldId: UUID?,
        val world: World,
        val x: Double,
        val y: Double,
        val z: Double,
    )

    private val positions: MutableMap<UUID, Snapshot> = ConcurrentHashMap()

    fun update(player: Player) {
        update(player, player.location)
    }

    fun update(player: Player, location: Location) {
        val world = location.world ?: player.world
        positions[player.uniqueId] = Snapshot(world.uid, world, location.x, location.y, location.z)
    }

    fun remove(playerId: UUID) {
        positions.remove(playerId)
    }

    fun clear() {
        positions.clear()
    }

    fun trackedPlayers(): Int = positions.size

    /**
     * True when any cached player is inside [stop] or within [radiusSquared] of [base].
     * [radiusSquared] matches the live-scan callers (`radius * radius`).
     */
    fun isPlayerNear(stop: Stop?, base: Location, radiusSquared: Double): Boolean {
        val baseWorld = base.world ?: return false
        val baseWorldId = baseWorld.uid
        for (snapshot in positions.values) {
            if (snapshot.worldId != baseWorldId) continue
            val location = Location(snapshot.world, snapshot.x, snapshot.y, snapshot.z)
            if (stop != null && stop.isInStop(location)) return true
            if (location.distanceSquared(base) <= radiusSquared) return true
        }
        return false
    }
}
