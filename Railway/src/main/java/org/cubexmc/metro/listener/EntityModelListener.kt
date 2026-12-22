package org.cubexmc.metro.listener

import org.bukkit.ChatColor
import org.bukkit.GameMode
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityTargetEvent
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.vehicle.VehicleExitEvent
import org.cubexmc.metro.Metro
import org.cubexmc.metro.manager.LanguageManager

/** Handles player interaction with visual train entities in entity-model mode. */
class EntityModelListener(private val plugin: Metro) : Listener {
    private val language = plugin.languageManager
    private val boarding = org.cubexmc.metro.service.ServiceBoarding(plugin)

    @EventHandler(priority = EventPriority.NORMAL)
    fun onPlayerInteractEntity(event: PlayerInteractEntityEvent) {
        val clicked = event.rightClicked as? LivingEntity ?: return
        val controller = plugin.entityModelController ?: return
        if (!controller.isModelEntity(clicked.uniqueId)) return

        event.isCancelled = true

        val player = event.player
        val cart = controller.getCartByModelEntity(clicked.uniqueId) ?: return
        if (cart.isDead) return

        val train = plugin.lineServiceManager?.getTrainByMinecart(cart.uniqueId) ?: return
        if (train.isPassenger(player)) return
        if (!boarding.canBoard(train, player)) return

        if (controller.isMultiPassenger()) {
            if (!clicked.addPassenger(player)) return
        } else {
            if (clicked.passengers.isNotEmpty()) {
                player.sendMessage(language.getMessage("passenger.cannot_board_moving"))
                return
            }
            if (!clicked.addPassenger(player)) return
        }

        // Fare/registry mutations are owned by the train thread; the mount was confirmed
        // synchronously above on this (player/entity) thread.
        boarding.commitDeferred(train, player, cart, clicked)
    }

    @EventHandler(priority = EventPriority.NORMAL)
    fun onEntityDismount(event: VehicleExitEvent) {
        val player = event.exited as? Player ?: return
        val controller = plugin.entityModelController ?: return
        val dismounted = event.vehicle
        if (!controller.isModelEntity(dismounted.uniqueId)) return

        val cart = controller.getCartByModelEntity(dismounted.uniqueId) ?: return
        val train = plugin.lineServiceManager?.getTrainByMinecart(cart.uniqueId)
        if (train?.isRelocating == true) return
        train?.runOnTrainThread(Runnable { train.removePassenger(player) })
        plugin.scoreboardManager?.clearPlayerDisplay(player)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onEntityDamage(event: EntityDamageEvent) {
        val controller = plugin.entityModelController ?: return
        if (!controller.isModelEntity(event.entity.uniqueId)) return

        event.isCancelled = true
        val player = (event as? EntityDamageByEntityEvent)?.damager as? Player ?: return
        if (player.hasPermission("railway.admin") && player.gameMode == GameMode.CREATIVE) {
            event.isCancelled = false
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onEntityTarget(event: EntityTargetEvent) {
        val controller = plugin.entityModelController ?: return
        if (controller.isModelEntity(event.entity.uniqueId)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPlayerLeashEntity(event: PlayerLeashEntityEvent) {
        val controller = plugin.entityModelController ?: return
        if (controller.isModelEntity(event.entity.uniqueId)) event.isCancelled = true
    }
}
