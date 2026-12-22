package org.cubexmc.metro.listener

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.cubexmc.metro.Metro

/**
 * Captures player positions on the player's own region thread so the Folia dispatch
 * heartbeat can answer demand questions without iterating `Bukkit.getOnlinePlayers()`.
 */
class PlayerPositionListener(private val plugin: Metro) : Listener {
    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        plugin.playerPositionCache.update(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) {
        plugin.playerPositionCache.update(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) {
        val destination = event.to
        if (destination != null) plugin.playerPositionCache.update(event.player, destination)
        else plugin.playerPositionCache.update(event.player)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) {
        plugin.playerPositionCache.remove(event.player.uniqueId)
    }
}
