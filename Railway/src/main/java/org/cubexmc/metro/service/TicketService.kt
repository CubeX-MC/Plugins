package org.cubexmc.metro.service

import java.util.Objects
import java.util.UUID
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import kotlin.math.max
import org.bukkit.entity.Player
import org.cubexmc.metro.integration.VaultIntegration
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.PriceRule

/**
 * Coordinates ticket price checks and delayed economy charges.
 *
 * The flow is: [checkCanBoard] -> [createTransaction] -> [charge]. This
 * two-phase design checks before boarding and charges after a confirmed mount.
 */
class TicketService @JvmOverloads constructor(
    vaultSupplier: Supplier<VaultIntegration?>,
    economyEnabledSupplier: BooleanSupplier,
    private val journal: FareJournal = FareJournal(),
) {
    private val vaultSupplier: Supplier<VaultIntegration?> = Objects.requireNonNull(vaultSupplier, "vaultSupplier")
    private val economyEnabledSupplier: BooleanSupplier =
        Objects.requireNonNull(economyEnabledSupplier, "economyEnabledSupplier")

    /**
     * Result of a pre-boarding balance check.
     */
    enum class TicketCheckStatus {
        /** Player has sufficient funds to board. */
        OK,

        /** No charge applies for this line, boarding is free. */
        FREE,

        /** The in-game economy is disabled in config. */
        ECONOMY_DISABLED,

        /** Vault is not available; cannot check balance. */
        VAULT_UNAVAILABLE,

        /** Player does not have enough money for the fare. */
        INSUFFICIENT_FUNDS,
    }

    /**
     * Result of a delayed charge attempt at minecart spawn time.
     */
    enum class TicketChargeStatus {
        /** Amount was successfully withdrawn and transferred. */
        CHARGED,

        /** No charge applies, ride is free. */
        FREE,

        /** Economy is disabled in config. */
        ECONOMY_DISABLED,

        /** Vault is not available; cannot process payment. */
        VAULT_UNAVAILABLE,

        /** Player no longer has enough funds (race between check and charge). */
        INSUFFICIENT_FUNDS,

        /** Vault withdrawal returned `false` for an unknown reason. */
        TRANSACTION_FAILED,
    }

    /**
     * The result of [checkCanBoard].
     */
    class TicketCheck(
        val status: TicketCheckStatus,
        val price: Double,
        val formattedPrice: String?,
    ) {
        /**
         * Whether the player is allowed to board (status is
         * [TicketCheckStatus.OK], [TicketCheckStatus.FREE],
         * or [TicketCheckStatus.ECONOMY_DISABLED]).
         *
         * @return `true` if boarding is permitted
         */
        fun canBoard(): Boolean =
            status == TicketCheckStatus.OK ||
                status == TicketCheckStatus.FREE ||
                status == TicketCheckStatus.ECONOMY_DISABLED
    }

    /**
     * A delayed charge ticket created by [createTransaction].
     * The actual withdrawal happens later via [TicketService.charge].
     */
    class TicketTransaction private constructor(
        val player: Player,
        val line: Line,
        val price: Double,
    ) {
        val operationId: UUID = UUID.randomUUID()
        val owner: UUID? = line.owner
        var result: TicketChargeStatus? = null
            internal set
        var isCharged: Boolean = false
            @JvmSynthetic
            internal set

        companion object {
            fun create(player: Player, line: Line, price: Double): TicketTransaction =
                TicketTransaction(
                    Objects.requireNonNull(player, "player"),
                    Objects.requireNonNull(line, "line"),
                    max(0.0, price),
                )
        }
    }

    /**
     * Checks whether a player can board the given line (balance check).
     * This is the first phase of the two-phase boarding flow.
     */
    fun checkCanBoard(player: Player, line: Line?): TicketCheck {
        val price = line?.priceRule?.calculatePrice(1.0, 1,
            (player.world as org.bukkit.World?)?.time ?: 6000L) ?: getEstimatedMinimumPrice(line)
        val formattedPrice = format(price)
        if (!economyEnabledSupplier.asBoolean) {
            return TicketCheck(TicketCheckStatus.ECONOMY_DISABLED, price, formattedPrice)
        }
        if (price <= 0.0) {
            return TicketCheck(TicketCheckStatus.FREE, price, formattedPrice)
        }

        val vault = getEnabledVault()
        if (vault == null) {
            return TicketCheck(TicketCheckStatus.VAULT_UNAVAILABLE, price, formattedPrice)
        }
        if (!vault.has(player, price)) {
            return TicketCheck(TicketCheckStatus.INSUFFICIENT_FUNDS, price, formattedPrice)
        }
        return TicketCheck(TicketCheckStatus.OK, price, formattedPrice)
    }

    /**
     * Creates a delayed-charge transaction for the player and line.
     * The actual withdrawal happens later via [charge].
     */
    fun createTransaction(player: Player, line: Line): TicketTransaction =
        TicketTransaction.create(player, line, line.priceRule?.calculatePrice(0.0, 0,
            (player.world as org.bukkit.World?)?.time ?: 6000L) ?: getTicketPrice(line))

    /**
     * Executes the actual economy withdrawal (second phase).
     * This is called after a confirmed mount, after the boardability
     * check in [checkCanBoard].
     */
    @Synchronized
    fun charge(transaction: TicketTransaction?): TicketChargeStatus {
        if (transaction == null) {
            return TicketChargeStatus.TRANSACTION_FAILED
        }
        transaction.result?.let { return it }
        if (!transaction.price.isFinite()) return TicketChargeStatus.TRANSACTION_FAILED
        if (!economyEnabledSupplier.asBoolean) {
            return TicketChargeStatus.ECONOMY_DISABLED
        }
        if (transaction.price <= 0.0) {
            return TicketChargeStatus.FREE
        }
        if (transaction.isCharged) {
            return TicketChargeStatus.CHARGED
        }

        val vault = getEnabledVault()
        if (vault == null) {
            return TicketChargeStatus.VAULT_UNAVAILABLE
        }
        if (!vault.has(transaction.player, transaction.price)) {
            return TicketChargeStatus.INSUFFICIENT_FUNDS
        }
        val status = executeFare(vault, transaction.player, transaction.owner, transaction.price, transaction.operationId)
        transaction.result = status
        if (status != TicketChargeStatus.CHARGED) {
            return status
        }

        transaction.isCharged = true
        return TicketChargeStatus.CHARGED
    }

    /**
     * Takes the fare from the passenger and pays it out.
     *
     * An owned line still pays its owner exactly as before. An **unowned** line
     * routes the fare to `economy.account` instead of destroying it; leaving
     * that key empty keeps the old behaviour, so nothing changes until a server
     * configures it.
     *
     * @return `true` when the fare was collected
     */
    private fun executeFare(vault: VaultIntegration, player: Player, owner: UUID?, price: Double, operation: UUID): TicketChargeStatus {
        val playerId: UUID? = player.uniqueId
        journal.get(operation)?.let { previous ->
            if (previous.player != playerId || previous.owner != owner || previous.amount != price)
                return TicketChargeStatus.TRANSACTION_FAILED
            return if (previous.stage in setOf("PAID", "DESTROYED", "SYSTEM_ROUTING_FAILED"))
                TicketChargeStatus.CHARGED else TicketChargeStatus.TRANSACTION_FAILED
        }
        if (journal.hasUnresolved(playerId)) return TicketChargeStatus.TRANSACTION_FAILED
        val provider = vault.getEconomy()
        fun mark(stage: String) = journal.record(operation, playerId, owner, price, stage)
        try {
            mark("WITHDRAW_PENDING") // durable before calling a provider that may mutate then throw
            if (owner == null) {
                val charged = vault.chargeToAccount(player, price)
                mark(if (!charged) "DECLINED" else vault.lastRouteStage() ?: "PAID")
                return if (charged) TicketChargeStatus.CHARGED else TicketChargeStatus.TRANSACTION_FAILED
            }
            if (!vault.withdraw(player, price)) {
                mark("DECLINED")
                return TicketChargeStatus.TRANSACTION_FAILED
            }
            mark("WITHDRAWN")
            if (provider !== vault.getEconomy()) { mark("REVIEW_REQUIRED"); return TicketChargeStatus.TRANSACTION_FAILED }
            mark("DEPOSIT_PENDING")
            if (vault.deposit(owner, price)) {
                mark("PAID")
                return TicketChargeStatus.CHARGED
            }
            mark("REFUND_PENDING")
            if (provider !== vault.getEconomy()) { mark("REVIEW_REQUIRED"); return TicketChargeStatus.TRANSACTION_FAILED }
            mark(if (vault.deposit(playerId, price)) "REFUNDED" else "REVIEW_REQUIRED")
            return TicketChargeStatus.TRANSACTION_FAILED
        } catch (_: Exception) {
            // The last durable pending stage remains reviewable even if this write fails.
            try { mark("REVIEW_REQUIRED") } catch (_: Exception) { }
            return TicketChargeStatus.TRANSACTION_FAILED
        }
    }

    /**
     * Formats a price amount using Vault's currency format.
     */
    fun format(amount: Double): String? {
        val vault = getEnabledVault()
        if (vault != null) {
            return vault.format(amount)
        }
        return amount.toString()
    }

    private fun getTicketPrice(line: Line?): Double {
        if (line == null) return 0.0
        val rule = line.priceRule
        if (rule != null) {
            return max(0.0, rule.getBasePrice())
        }
        return max(0.0, line.ticketPrice)
    }

    private fun getEstimatedMinimumPrice(line: Line?): Double {
        if (line == null) return 0.0
        val rule = line.priceRule
        if (rule != null) {
            var estimate = rule.getBasePrice()
            if (rule.getMode() == PriceRule.PricingMode.DISTANCE) {
                estimate += rule.getPerBlockRate()
            } else if (rule.getMode() == PriceRule.PricingMode.INTERVAL) {
                estimate += rule.getPerIntervalRate()
            }
            return max(0.0, estimate)
        }
        return max(0.0, line.ticketPrice)
    }

    /**
     * One-shot charge convenience method (bypasses the two-phase flow).
     * Use for direct charges that don't go through the boarding lifecycle.
     */
    @Synchronized
    fun chargePrice(player: Player?, line: Line?, priceToCharge: Double): TicketChargeStatus {
        if (!priceToCharge.isFinite()) return TicketChargeStatus.TRANSACTION_FAILED
        if (player == null || line == null || priceToCharge <= 0.0) {
            return TicketChargeStatus.FREE
        }
        if (!economyEnabledSupplier.asBoolean) {
            return TicketChargeStatus.ECONOMY_DISABLED
        }
        val vault = getEnabledVault()
        if (vault == null) {
            return TicketChargeStatus.VAULT_UNAVAILABLE
        }
        if (!vault.has(player, priceToCharge)) {
            return TicketChargeStatus.INSUFFICIENT_FUNDS
        }
        return executeFare(vault, player, line.owner, priceToCharge, UUID.randomUUID())
    }

    private fun getEnabledVault(): VaultIntegration? {
        val vault = vaultSupplier.get()
        return if (vault != null && vault.isEnabled()) vault else null
    }

    fun preserveUnsettledJourney(store: JourneyStore, checkpoint: JourneyStore.Checkpoint) {
        store.completeUnsettled(checkpoint, journal)
    }

    @Synchronized
    @JvmOverloads
    fun chargeDueFare(player: Player, line: Line, amount: Double, operation: UUID = UUID.randomUUID()): TicketChargeStatus {
        journal.get(operation)?.let { previous ->
            return if (previous.player == player.uniqueId && previous.owner == line.owner && previous.amount == amount &&
                previous.stage in setOf("PAID", "DESTROYED", "SYSTEM_ROUTING_FAILED")) TicketChargeStatus.CHARGED
            else TicketChargeStatus.TRANSACTION_FAILED
        }
        val result = if (!amount.isFinite()) TicketChargeStatus.TRANSACTION_FAILED
            else if (amount <= 0) TicketChargeStatus.FREE
            else if (!economyEnabledSupplier.asBoolean) TicketChargeStatus.ECONOMY_DISABLED
            else getEnabledVault()?.let { vault ->
                if (vault.has(player, amount)) executeFare(vault, player, line.owner, amount, operation)
                else TicketChargeStatus.INSUFFICIENT_FUNDS
            } ?: TicketChargeStatus.VAULT_UNAVAILABLE
        if (amount.isFinite() && amount > 0.0 && result !in setOf(TicketChargeStatus.CHARGED,
                TicketChargeStatus.FREE, TicketChargeStatus.ECONOMY_DISABLED) && !journal.hasUnresolved(player.uniqueId)) {
            journal.record(operation, player.uniqueId, line.owner, amount, "DEBT_DUE")
        }
        return result
    }
}
