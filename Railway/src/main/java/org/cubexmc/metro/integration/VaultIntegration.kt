package org.cubexmc.metro.integration

import java.math.BigDecimal
import net.milkbowl.vault.economy.Economy
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.cubexmc.economy.EconomyAccount
import org.cubexmc.economy.VaultEconomy
import org.cubexmc.metro.Metro
import java.util.UUID
import org.bukkit.event.Listener
import org.bukkit.event.EventHandler
import org.bukkit.event.server.ServiceRegisterEvent
import org.bukkit.event.server.ServiceUnregisterEvent

class VaultIntegration(private val plugin: Metro) : Listener {

    @Volatile private var economy: Economy? = null

    /**
     * The shared `cubex-economy` wrapper around the same provider, used for the
     * one thing raw Vault cannot express: routing a fare to `economy.account`
     * when the line has no owner to pay.
     */
    private var routed: VaultEconomy? = null

    private var account: EconomyAccount = EconomyAccount.None
    private var lastRouteStage: String? = null

    init { refresh() }

    /** Bukkit introspects handlers; the optional Vault API must exist before registration. */
    fun registerEventsIfAvailable(): Boolean {
        if (!plugin.server.pluginManager.isPluginEnabled("Vault")) return false
        plugin.server.pluginManager.registerEvents(this, plugin)
        return true
    }

    fun refresh(): Boolean {
        val provider = if (plugin.server.pluginManager.isPluginEnabled("Vault")) {
            plugin.server.servicesManager.getRegistration(Economy::class.java)?.provider
        } else null
        if (provider === economy) return provider != null
        economy = provider
        routed = provider?.let { VaultEconomy(it, plugin.log()).also { wrapper -> wrapper.useAccount(account) } }
        return provider != null
    }

    @EventHandler
    fun onServiceRegister(event: ServiceRegisterEvent) {
        if (event.provider.service == Economy::class.java) refresh()
    }

    @EventHandler
    fun onServiceUnregister(event: ServiceUnregisterEvent) {
        if (event.provider.service == Economy::class.java) refresh()
    }

    /**
     * Sets where fares go when the line has no owner. Resolving a name can hit
     * the profile cache, so callers do this on enable and on reload - never per
     * fare (the resolved target lives in [VaultEconomy]).
     */
    fun useAccount(spec: EconomyAccount) {
        account = spec
        routed?.useAccount(spec)
    }

    /** Human readable description of the current fare destination, for logs. */
    fun accountDescription(): String = routed?.accountDescription() ?: account.label()

    /**
     * Withdraws the fare and routes it to `economy.account`.
     *
     * Used for lines with no owner: before this the money was simply destroyed,
     * which is what an empty `economy.account` still does - only now it is a
     * configured choice instead of the only option.
     *
     * The returned flag is the *withdrawal* result. A failed deposit into the
     * server account is not rolled back (the player already rode the train);
     * `VaultEconomy` logs it so the owner can reconcile.
     */
    fun chargeToAccount(player: Player, amount: Double): Boolean {
        lastRouteStage = null
        val result = routed?.charge(player, BigDecimal.valueOf(amount)) ?: return false
        lastRouteStage = when {
            !result.success() -> "DECLINED"
            result.depositFailed() -> "SYSTEM_ROUTING_FAILED"
            account == EconomyAccount.None -> "DESTROYED"
            else -> "PAID"
        }
        return result.success()
    }

    fun lastRouteStage(): String? = lastRouteStage

    fun isEnabled(): Boolean = economy != null

    fun getEconomy(): Economy? = economy

    fun has(player: Player, amount: Double): Boolean {
        val economy = this.economy
        if (economy == null) return false
        return try { amount.isFinite() && amount >= 0.0 && economy.has(player, amount) } catch (_: Exception) { false }
    }

    fun withdraw(player: Player, amount: Double): Boolean {
        val economy = this.economy
        if (economy == null) return false
        return (economy.withdrawPlayer(player, amount)
            ?: throw IllegalStateException("Vault returned no withdrawal result")).transactionSuccess()
    }

    fun deposit(uuid: UUID?, amount: Double): Boolean {
        val economy = this.economy
        if (uuid == null || economy == null) return false
        val offlinePlayer = Bukkit.getOfflinePlayer(uuid)
        return (economy.depositPlayer(offlinePlayer, amount)
            ?: throw IllegalStateException("Vault returned no deposit result")).transactionSuccess()
    }

    fun format(amount: Double): String {
        val economy = this.economy
        if (economy == null) return amount.toString()
        return economy.format(amount) ?: amount.toString()
    }
}
