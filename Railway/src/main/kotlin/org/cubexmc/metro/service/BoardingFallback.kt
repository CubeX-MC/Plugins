package org.cubexmc.metro.service

import org.bukkit.entity.Player
import org.cubexmc.metro.Metro
import org.cubexmc.metro.train.TrainInstance

/**
 * F7 fallback for Folia region-boundary boarding.
 *
 * Folia can silently drop an entity interaction when the clicked cart is owned by another
 * region (see `docs/folia-rw-r01-design.md` B5). `/rw board` retries boarding deterministically:
 * the player-side work (permission, balance/ticket snapshot, world time) runs on the player's
 * own region thread, the mount/fare transaction runs on the train's thread, and every failure
 * produces an explicit message instead of no response.
 */
class BoardingFallback(private val plugin: Metro) {
    private val maxDistanceSquared = 16.0 * 16.0

    fun request(player: Player) {
        if (!player.hasPermission("railway.use")) {
            player.sendMessage(plugin.languageManager.getMessage("interact.no_permission"))
            return
        }
        val scheduled = plugin.taskScheduler.runAtEntityLater(
            player,
            Runnable {
                val train = findNearestWaitingTrain(player)
                if (train == null) {
                    player.sendMessage(plugin.languageManager.getMessage("interact.fallback_no_train"))
                    return@Runnable
                }
                if (train.isPassenger(player)) return@Runnable
                val transaction = plugin.ticketService.createTransaction(player, train.line)
                val worldTime = player.world.time
                val playerId = player.uniqueId
                plugin.serviceBoarding.suppressMountConfirmation(player)
                train.runOnTrainThread(Runnable {
                    try {
                        val cart = train.consist.getCars().firstOrNull()
                        if (cart == null || cart.isDead || !train.isWaiting || !player.isOnline) {
                            fail(player)
                            return@Runnable
                        }
                        if (!cart.addPassenger(player)) {
                            fail(player)
                            return@Runnable
                        }
                        plugin.serviceBoarding.commitCaptured(train, player, cart, transaction, worldTime)
                    } finally {
                        plugin.serviceBoarding.cancelSuppressedMount(player)
                    }
                })
            },
            Runnable { player.sendMessage(plugin.languageManager.getMessage("interact.fallback_failed")) },
            1L,
        )
        if (scheduled == null) {
            player.sendMessage(plugin.languageManager.getMessage("interact.fallback_failed"))
        }
    }

    private fun findNearestWaitingTrain(player: Player): TrainInstance? {
        var best: TrainInstance? = null
        var bestDistance = maxDistanceSquared
        for (line in plugin.lineManager.getAllLines()) {
            val service = plugin.lineServiceManager.getService(line.id) ?: continue
            for (train in service.activeTrains) {
                if (!train.line.isServiceEnabled || !train.isWaiting || train.isFinished ||
                    train.isRelocating) {
                    continue
                }
                val location = train.lastKnownLeadLocation() ?: continue
                val world = location.world ?: continue
                if (world.uid != player.world.uid) continue
                val distance = location.distanceSquared(player.location)
                if (distance <= bestDistance) {
                    bestDistance = distance
                    best = train
                }
            }
        }
        return best
    }

    private fun fail(player: Player) {
        plugin.taskScheduler.runAtEntityLater(
            player,
            Runnable { player.sendMessage(plugin.languageManager.getMessage("interact.fallback_failed")) },
            1L,
        )
    }
}
