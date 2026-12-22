package org.cubexmc.metro.service

import org.bukkit.ChatColor
import org.bukkit.entity.Entity
import org.bukkit.entity.Minecart
import org.bukkit.entity.Player
import org.cubexmc.metro.Metro
import org.cubexmc.metro.manager.LanguageManager
import org.cubexmc.metro.train.TrainInstance

/** All service boarding entries confirm a real mount before performing a fare operation. */
class ServiceBoarding(private val plugin: Metro) {
    private val suppressedMounts = java.util.concurrent.ConcurrentHashMap.newKeySet<java.util.UUID>()

    /**
     * F7 fallback: the /rw board command mounts the player itself on the train thread, so the
     * VehicleEnterEvent confirmation path must not start a second deferred transaction.
     */
    fun suppressMountConfirmation(player: Player) {
        suppressedMounts.add(player.uniqueId)
    }

    fun cancelSuppressedMount(player: Player) {
        suppressedMounts.remove(player.uniqueId)
    }

    /** F7 fallback commit: the transaction was captured on the player thread already. */
    internal fun commitCaptured(
        train: TrainInstance,
        player: Player,
        cart: Minecart,
        transaction: TicketService.TicketTransaction,
        worldTime: Long,
    ): Boolean = commitOnTrainThread(train, player, cart, cart, transaction, worldTime)

    fun canBoard(train: TrainInstance, player: Player): Boolean {
        val failure = if (!player.hasPermission("railway.use")) "interact.no_permission" else trainStateFailure(train)
        if (failure != null) {
            sendStateFailure(player, train, failure)
            return false
        }
        val check = plugin.ticketService.checkCanBoard(player, train.line)
        if (!check.canBoard()) {
            val key = if (check.status == TicketService.TicketCheckStatus.INSUFFICIENT_FUNDS)
                "economy.insufficient_funds" else "economy.vault_unavailable"
            player.sendMessage(plugin.languageManager.getMessage(key,
                LanguageManager.put(LanguageManager.args(), "price", check.formattedPrice)))
            return false
        }
        return true
    }

    /** Train-only boardability gate; does not touch the player entity. */
    private fun trainStateFailure(train: TrainInstance): String? = when {
        !train.line.isServiceEnabled -> "interact.line_no_service"
        !train.line.getLineStatus().isBoardable() -> "line.line_suspended"
        !train.isWaiting || train.isFinished || train.isRelocating -> "passenger.cannot_board_moving"
        train.getCurrentStopId() == null ||
            (!train.service.isLoopLine && train.navigator.currentIndex >= train.navigator.stopIds.size - 1) ->
            "interact.terminal_stop"
        else -> null
    }

    fun confirmMountLater(train: TrainInstance, player: Player, cart: Minecart) {
        if (suppressedMounts.remove(player.uniqueId)) return
        val playerId = player.uniqueId
        if (!train.reserveBoarding(playerId)) return
        try {
            plugin.taskScheduler.runAtEntityLater(
                player,
                Runnable {
                    if (!train.isBoardingReserved(playerId)) {
                        train.releaseBoarding(playerId)
                        return@Runnable
                    }
                    // This task runs on the player's entity thread: only the mount check may
                    // read the player entity here. Fare/registry mutations are handed to the
                    // train's owning thread, which releases the reservation when it finishes.
                    if (player.isOnline && player.vehicle === cart && !cart.isDead) {
                        commitDeferred(train, player, cart, cart) { train.releaseBoarding(playerId) }
                    } else {
                        train.releaseBoarding(playerId)
                    }
                },
                Runnable { train.releaseBoarding(playerId) },
                1L,
            )
        } catch (ex: Exception) {
            train.releaseBoarding(playerId)
            throw ex
        }
    }

    /**
     * Boards a passenger whose mount was already confirmed on the player's thread.
     *
     * Paper executes the historical synchronous [commit] inline. On Folia the
     * player-only work (permission/balance gate, ticket creation, world time) is captured
     * on the calling player thread and the fare/registry transaction is queued on the
     * train thread; [onDone] runs there when it finishes.
     */
    fun commitDeferred(
        train: TrainInstance,
        player: Player,
        cart: Minecart,
        mount: Entity,
        onDone: () -> Unit = {},
    ) {
        if (!train.isFoliaRuntime()) {
            try { commit(train, player, cart, mount) } finally { onDone() }
            return
        }
        val transaction = plugin.ticketService.createTransaction(player, train.line)
        val worldTime = player.world.time
        train.runOnTrainThread(Runnable {
            try { commitOnTrainThread(train, player, cart, mount, transaction, worldTime) }
            finally { onDone() }
        })
    }

    /**
     * Folia continuation of [commitDeferred], executed on the train's owning thread.
     *
     * The player entity is only referenced for messages/registry identity; permission and
     * balance were checked on the player thread before the transaction was created. The
     * remaining train-state gate reads snapshot/volatile state only.
     */
    private fun commitOnTrainThread(
        train: TrainInstance,
        player: Player,
        cart: Minecart,
        mount: Entity,
        transaction: TicketService.TicketTransaction,
        worldTime: Long,
    ): Boolean {
        if (train.isPassenger(player)) return true
        val stateFailure = trainStateFailure(train)
        if (stateFailure != null) {
            train.ejectPassenger(mount, player)
            sendStateFailure(player, train, stateFailure)
            return false
        }
        val status = plugin.ticketService.charge(transaction)
        if (!isSuccessfulCharge(status)) {
            train.ejectPassenger(mount, player)
            player.sendMessage(plugin.languageManager.getMessage("economy.transaction_failed"))
            return false
        }
        train.addPassenger(player, cart)
        train.startJourneyAt(
            player,
            transaction.price,
            status != TicketService.TicketChargeStatus.ECONOMY_DISABLED,
            worldTime,
        )
        announceBoarding(train, player, transaction.price, status)
        return true
    }

    /**
     * Completes a boarding after the mount was confirmed: re-validates the train, charges
     * the fare and registers the passenger.
     *
     * On Folia readers should call [commitDeferred] instead, which performs the player
     * checks on the player thread and queues this transaction on the train thread.
     */
    fun commit(train: TrainInstance, player: Player, cart: Minecart, mount: Entity): Boolean {
        if (train.isPassenger(player)) return true
        if (!player.isOnline || player.vehicle !== mount || cart.isDead || mount.isDead) return false
        if (!canBoard(train, player)) { mount.removePassenger(player); return false }
        val transaction = plugin.ticketService.createTransaction(player, train.line)
        val status = plugin.ticketService.charge(transaction)
        if (!isSuccessfulCharge(status)) {
            mount.removePassenger(player)
            player.sendMessage(plugin.languageManager.getMessage("economy.transaction_failed"))
            return false
        }
        train.addPassenger(player, cart)
        train.startJourney(player, transaction.price, status != TicketService.TicketChargeStatus.ECONOMY_DISABLED)
        announceBoarding(train, player, transaction.price, status)
        return true
    }

    private fun announceBoarding(
        train: TrainInstance,
        player: Player,
        price: Double,
        status: TicketService.TicketChargeStatus,
    ) {
        if (status == TicketService.TicketChargeStatus.CHARGED) {
            player.sendMessage(plugin.languageManager.getMessage(
                "economy.paid_boarding",
                LanguageManager.put(LanguageManager.args(), "price", plugin.ticketService.format(price)),
            ))
        }
        val colorized = ChatColor.translateAlternateColorCodes('&', train.line.color)
        player.sendMessage(plugin.languageManager.getMessage("passenger.boarded", LanguageManager.put(
            LanguageManager.put(LanguageManager.args(), "color_code", colorized), "line_name", train.line.name)))
    }

    private fun sendStateFailure(player: Player, train: TrainInstance, key: String) {
        player.sendMessage(plugin.languageManager.getMessage(key,
            LanguageManager.put(LanguageManager.args(), "line_name", train.line.name)))
    }

    private fun isSuccessfulCharge(status: TicketService.TicketChargeStatus): Boolean =
        status in setOf(
            TicketService.TicketChargeStatus.CHARGED,
            TicketService.TicketChargeStatus.FREE,
            TicketService.TicketChargeStatus.ECONOMY_DISABLED,
        )
}
