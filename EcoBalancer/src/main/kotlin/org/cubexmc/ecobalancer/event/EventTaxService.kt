package org.cubexmc.ecobalancer.event

import org.bukkit.OfflinePlayer
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.event.Listener
import org.cubexmc.economy.VaultEconomy
import org.cubexmc.ecobalancer.policies.TaxPolicy
import org.cubexmc.ecobalancer.tax.DebtMode
import org.cubexmc.ecobalancer.tax.TaxDecision
import org.cubexmc.ecobalancer.tax.TaxDecisionResult
import org.cubexmc.ecobalancer.tax.TaxOperationType
import org.cubexmc.ecobalancer.tax.TaxRunService
import org.cubexmc.ecobalancer.tax.TaxTreasury
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.math.max

/**
 * 事件税框架的核心：配置生命周期 + 事件处理流水线。
 *
 * 流水线：事件事实 → 条件 → 免税 → 去重 → 余额 → 税额 → 债务模式 →
 * （复用）`TaxRunService` 互斥 → `TaxTreasury` 扣款/入账 → 异步记账。
 *
 * 线程：本类的方法要么是 reload（主线程），要么在 [threadDispatcher] 保证的玩家所属线程上
 * 执行（见 `docs/event-tax-design.md` §9）；账本写入由 [EventTaxRecorder] 的默认实现异步完成。
 * 这里**不直接**访问 Bukkit 服务器、Vault provider 或数据库，全部经构造参数注入，
 * 因此可以脱离服务器做回归测试。
 */
class EventTaxService(
    private val logger: Logger,
    private val runService: TaxRunService,
    private val treasury: TaxTreasury,
    private val operationIdAllocator: () -> Int,
    private val balanceLookup: (OfflinePlayer) -> Double?,
    private val policyLookup: (String) -> TaxPolicy?,
    private val permissionCheck: (OfflinePlayer, String) -> Boolean,
    private val exemptionCheck: (OfflinePlayer, TaxPolicy?, String?) -> Boolean,
    private val recorder: EventTaxRecorder,
    private val notifier: EventTaxNotifier,
    private val systemEconomyResolver: (String) -> VaultEconomy?,
    private val accountNameValidator: (String) -> Boolean,
    private val listenerRegistry: EventTaxListenerRegistry,
    private val threadDispatcher: (OfflinePlayer, Runnable) -> Unit,
    private val dedupeClock: () -> Long = { System.currentTimeMillis() },
) {
    private val parser = EventTaxConfigParser(accountNameValidator)
    private val listener: Listener = EventTaxListener(this)
    private val listenerLock = Any()

    @Volatile
    private var runtime: Runtime? = null

    @Volatile
    private var registered = false

    private val lastHandled = ConcurrentHashMap<String, Long>()
    private val busySkips = AtomicLong()
    private val policyWarnings = ConcurrentHashMap<String, Long>()

    private class Runtime(
        val settings: EventTaxSettings,
        val entries: List<RuntimeEntry>,
    )

    private class RuntimeEntry(
        val entry: EventTaxEntry,
        /** `destination: system` 时 reload 解析好的专用入账路由；其余为 null。 */
        val systemEconomy: VaultEconomy?,
    )

    /**
     * 应用 `event-tax` 配置：解析 → 解析 system 账户 → 撤销旧监听器 → 按需注册新监听器。
     *
     * 失败的条目只丢弃自己（fail closed），不影响其余条目；`entries` 整体写坏时框架禁用。
     */
    fun reload(section: ConfigurationSection?, globalDebtMode: DebtMode): EventTaxReloadReport {
        val parsed = parser.parse(section, globalDebtMode)
        val rejected = ArrayList(parsed.rejected)
        val accepted = ArrayList<RuntimeEntry>(parsed.settings.entries.size)
        for (entry in parsed.settings.entries) {
            var systemEconomy: VaultEconomy? = null
            if (entry.destination == EventTaxDestination.SYSTEM) {
                val account = entry.systemAccount
                if (account.isNullOrBlank()) {
                    rejected += "event-tax.entries.${entry.id}.system-account: required when destination is 'system'"
                    continue
                }
                systemEconomy = try {
                    systemEconomyResolver(account)
                } catch (throwable: Throwable) {
                    logger.log(Level.SEVERE, "event-tax: failed to resolve system account '$account' for entry '${entry.id}'", throwable)
                    null
                }
                if (systemEconomy == null) {
                    rejected += "event-tax.entries.${entry.id}.system-account: '$account' could not be resolved into a usable economy route"
                    continue
                }
            }
            accepted += RuntimeEntry(entry, systemEconomy)
        }

        val settings = EventTaxSettings(
            enabled = parsed.settings.enabled,
            dedupeWindowMillis = parsed.settings.dedupeWindowMillis,
            notifyPlayer = parsed.settings.notifyPlayer,
            globalDebtMode = parsed.settings.globalDebtMode,
            entries = accepted.map { it.entry },
        )
        runtime = Runtime(settings, accepted)
        lastHandled.clear()
        policyWarnings.clear()

        synchronized(listenerLock) {
            if (registered) {
                listenerRegistry.unregister(listener)
                registered = false
            }
            if (settings.enabled && accepted.isNotEmpty()) {
                try {
                    listenerRegistry.register(listener)
                    registered = true
                } catch (throwable: Throwable) {
                    logger.log(Level.SEVERE, "event-tax: failed to register the event listener", throwable)
                }
            }
        }

        if (parsed.frameworkError != null) {
            logger.severe("event-tax is disabled: ${parsed.frameworkError}")
        }
        for (warning in parsed.warnings) {
            logger.warning("event-tax: $warning")
        }
        for (rejection in rejected) {
            logger.severe("event-tax entry disabled: $rejection")
        }
        val entryIds = accepted.map { it.entry.id }
        if (settings.enabled || entryIds.isNotEmpty() || rejected.isNotEmpty() || parsed.frameworkError != null) {
            logger.info(
                "Event tax framework reloaded: enabled=${settings.enabled}, entries=$entryIds, " +
                    "rejected=${rejected.size}, listener=$registered",
            )
            if (settings.enabled && entryIds.isEmpty()) {
                logger.warning("event-tax.enabled is true but no entry passed validation; no event listener is registered.")
            }
        }
        return EventTaxReloadReport(settings.enabled, entryIds, rejected, parsed.frameworkError, registered)
    }

    /**
     * 监听器入口：只做事实检查与线程调度，真正处理在 [threadDispatcher] 给到的线程上。
     *
     * `player_death` 本身不可取消；[EventTaxFacts.cancelled] 是给未来可取消事件源留的。
     */
    fun onPlayerDeath(facts: EventTaxFacts) {
        val current = runtime ?: return
        if (!current.settings.enabled) return
        if (facts.source != EventTaxSource.PLAYER_DEATH) return
        if (facts.cancelled) return
        if (current.entries.none { it.entry.source == facts.source }) return
        try {
            threadDispatcher(facts.player) {
                try {
                    process(facts)
                } catch (throwable: Throwable) {
                    logger.log(Level.SEVERE, "event-tax: failed to process ${facts.source.configKey} for ${safePlayerName(facts.player)}", throwable)
                }
            }
        } catch (throwable: Throwable) {
            // 调度失败 = 没扣款（fail closed），绝不在错误线程上补一次 Vault 调用。
            logger.log(
                Level.WARNING,
                "event-tax: could not schedule ${facts.source.configKey} handling for ${safePlayerName(facts.player)}; no tax was taken",
                throwable,
            )
        }
    }

    /**
     * 在"玩家所属线程"上执行完整流水线，返回每个匹配条目的处理结果（测试与日志用）。
     */
    fun process(facts: EventTaxFacts): List<EventTaxResult> {
        val current = runtime ?: return emptyList()
        if (!current.settings.enabled) return emptyList()
        val matched = current.entries.filter { it.entry.source == facts.source }
        if (matched.isEmpty()) return emptyList()
        val results = ArrayList<EventTaxResult>(matched.size)
        for (runtimeEntry in matched) {
            val result = try {
                processEntry(facts, runtimeEntry, current.settings)
            } catch (throwable: Throwable) {
                logger.log(Level.SEVERE, "event-tax entry '${runtimeEntry.entry.id}' failed; skipping it", throwable)
                EventTaxResult(runtimeEntry.entry.id, EventTaxOutcome.CONFIGURATION_INVALID, null, "internal_error")
            }
            results += result
        }
        return results
    }

    private fun processEntry(
        facts: EventTaxFacts,
        runtimeEntry: RuntimeEntry,
        settings: EventTaxSettings,
    ): EventTaxResult {
        val entry = runtimeEntry.entry
        if (facts.cancelled) {
            return skipped(entry, EventTaxOutcome.SKIPPED_CANCELLED, "cancelled")
        }
        if (!entry.conditions.matchesFacts(facts)) {
            return skipped(entry, EventTaxOutcome.SKIPPED_CONDITION, "conditions")
        }
        val requiredPermission = entry.conditions.permission
        if (!requiredPermission.isNullOrBlank() && !safePermission(facts.player, requiredPermission)) {
            return skipped(entry, EventTaxOutcome.SKIPPED_CONDITION, "permission")
        }
        if (isExempt(facts.player, entry)) {
            return skipped(entry, EventTaxOutcome.EXEMPT, "exempt")
        }
        if (isDuplicate(entry, facts.player, settings)) {
            return skipped(entry, EventTaxOutcome.SKIPPED_DUPLICATE, "duplicate")
        }

        val balance = readBalance(facts.player)
            ?: return skipped(entry, EventTaxOutcome.NO_ACCOUNT, "no_vault_account")
        if (!entry.conditions.matchesBalance(balance)) {
            return skipped(entry, EventTaxOutcome.SKIPPED_CONDITION, "balance_threshold")
        }
        if (balance <= 0.0) {
            markHandled(entry, facts.player, settings)
            return EventTaxResult(
                entry.id,
                EventTaxOutcome.ZERO_DEDUCTION,
                TaxDecision(balance, 0.0, 0.0, balance, TaxDecisionResult.ZERO_DEDUCTION, "non_positive_balance"),
                "non_positive_balance",
            )
        }

        val requested = EventTaxCalculator.calculate(entry, balance, policyLookup)
        if (requested == null) {
            warnPolicyMissing(entry)
            return skipped(entry, EventTaxOutcome.CONFIGURATION_INVALID, "unknown_policy")
        }
        if (requested <= 0.0) {
            markHandled(entry, facts.player, settings)
            return EventTaxResult(
                entry.id,
                EventTaxOutcome.ZERO_DEDUCTION,
                TaxDecision(balance, requested, 0.0, balance, TaxDecisionResult.ZERO_DEDUCTION, "calculated_tax_zero"),
                "calculated_tax_zero",
            )
        }

        val debtMode = resolveDebtMode(entry, settings)
        var actualDeduction = requested
        var result = TaxDecisionResult.TAXED
        var reason = "event_tax"
        if (balance < requested) {
            when (debtMode) {
                DebtMode.SKIP, DebtMode.INHERIT -> {
                    markHandled(entry, facts.player, settings)
                    return EventTaxResult(
                        entry.id,
                        EventTaxOutcome.INSUFFICIENT_BALANCE_SKIPPED,
                        TaxDecision(
                            balance,
                            requested,
                            0.0,
                            balance,
                            TaxDecisionResult.INSUFFICIENT_BALANCE_SKIPPED,
                            "insufficient_balance_skip",
                        ),
                        "insufficient_balance_skip",
                    )
                }
                DebtMode.DRAIN -> {
                    actualDeduction = max(0.0, balance)
                    result = TaxDecisionResult.DRAINED_TO_ZERO
                    reason = "insufficient_balance_drain"
                }
                DebtMode.ALLOW_NEGATIVE -> {
                    result = TaxDecisionResult.TAXED
                    reason = "insufficient_balance_allow_negative"
                }
            }
        }

        // 复用定时税的运行互斥：批量运行进行中时本事件跳过，避免同一玩家被并发扣两次。
        if (!runService.tryStart(-1, entry.id, TaxOperationType.EVENT, 1, null)) {
            busySkips.incrementAndGet()
            logger.fine("event-tax entry '${entry.id}' skipped for ${safePlayerName(facts.player)}: another tax run is in progress")
            return skipped(entry, EventTaxOutcome.SKIPPED_BUSY, "tax_run_in_progress")
        }
        try {
            val operationId = try {
                operationIdAllocator()
            } catch (throwable: Throwable) {
                logger.log(Level.SEVERE, "event-tax: failed to allocate an operation id for entry '${entry.id}'", throwable)
                -1
            }
            if (operationId <= 0) {
                // fail closed：没有操作号就不扣款，保证"每一笔真实征收都有账本记录"。
                logger.severe(
                    "event-tax entry '${entry.id}' skipped for ${safePlayerName(facts.player)}: " +
                        "could not allocate an operation id; no tax was taken.",
                )
                return skipped(entry, EventTaxOutcome.OPERATION_ID_FAILED, "operation_id_unavailable")
            }

            val outcome = collect(entry, runtimeEntry, facts.player, actualDeduction)
            markHandled(entry, facts.player, settings)
            if (!outcome.collected) {
                val newBalance = readBalanceOr(facts.player, balance)
                logger.warning(
                    "event-tax '${entry.id}': failed to collect ${treasury.format(actualDeduction)} from " +
                        "${safePlayerName(facts.player)}: ${outcome.reason}",
                )
                return EventTaxResult(
                    entry.id,
                    EventTaxOutcome.ECONOMY_FAILED,
                    TaxDecision(
                        balance,
                        requested,
                        0.0,
                        newBalance,
                        TaxDecisionResult.ECONOMY_FAILED,
                        "economy_withdraw_failed",
                    ),
                    outcome.reason,
                )
            }

            val newBalance = readBalanceOr(facts.player, max(0.0, balance - actualDeduction))
            val decision = TaxDecision(balance, requested, actualDeduction, newBalance, result, reason)
            if (!outcome.banked) {
                logger.warning(
                    "event-tax '${entry.id}': collected ${treasury.format(actualDeduction)} from " +
                        "${safePlayerName(facts.player)} but it did not reach " +
                        "${describeDestination(entry, runtimeEntry)}: ${outcome.reason}",
                )
            }
            try {
                recorder.record(EventTaxRecord(facts.player, entry.id, operationId, decision, dedupeClock()))
            } catch (throwable: Throwable) {
                // 钱已经扣了：这里只能大声留痕，不能回滚（Vault 无事务）。默认实现是异步调度，正常不会抛。
                logger.log(
                    Level.SEVERE,
                    "event-tax '${entry.id}': charged ${treasury.format(actualDeduction)} from " +
                        "${safePlayerName(facts.player)} but the ledger record could not be queued; reconcile manually",
                    throwable,
                )
            }
            if (shouldNotify(entry, settings)) {
                try {
                    notifier.notifyCharged(facts.player, entry.id, actualDeduction, entry.destination)
                } catch (throwable: Throwable) {
                    logger.log(Level.FINE, "event-tax: failed to notify ${safePlayerName(facts.player)}", throwable)
                }
            }
            val chargedOutcome = if (result == TaxDecisionResult.DRAINED_TO_ZERO) {
                EventTaxOutcome.DRAINED_TO_ZERO
            } else {
                EventTaxOutcome.CHARGED
            }
            return EventTaxResult(entry.id, chargedOutcome, decision, outcome.reason)
        } finally {
            runService.finish()
        }
    }

    private fun collect(
        entry: EventTaxEntry,
        runtimeEntry: RuntimeEntry,
        player: OfflinePlayer,
        amount: Double,
    ): TaxTreasury.Outcome {
        val routing = when (entry.destination) {
            EventTaxDestination.TREASURY -> TaxTreasury.Routing.Configured
            EventTaxDestination.DESTROY -> TaxTreasury.Routing.Destroy
            EventTaxDestination.SYSTEM -> {
                val economy = runtimeEntry.systemEconomy
                if (economy == null) {
                    return TaxTreasury.Outcome(collected = false, banked = false, reason = "system account route is unavailable")
                }
                TaxTreasury.Routing.Dedicated(economy)
            }
        }
        return try {
            treasury.collect(player, amount, routing)
        } catch (throwable: Throwable) {
            logger.log(
                Level.WARNING,
                "event-tax '${entry.id}': economy provider threw while charging ${safePlayerName(player)}",
                throwable,
            )
            TaxTreasury.Outcome(collected = false, banked = false, reason = "economy exception: ${throwable.message ?: throwable.javaClass.simpleName}")
        }
    }

    private fun isExempt(player: OfflinePlayer, entry: EventTaxEntry): Boolean {
        val policy = if (entry.amountType == EventTaxAmountType.POLICY) {
            entry.policyName?.takeUnless { it.isBlank() }?.let { name ->
                try {
                    policyLookup(name)
                } catch (throwable: Throwable) {
                    logger.log(Level.FINE, "event-tax: policy lookup '$name' failed", throwable)
                    null
                }
            }
        } else {
            null
        }
        return try {
            exemptionCheck(player, policy, entry.conditions.exemptPermission)
        } catch (throwable: Throwable) {
            logger.log(Level.FINE, "event-tax: exemption check failed for ${safePlayerName(player)}", throwable)
            false
        }
    }

    private fun safePermission(player: OfflinePlayer, permission: String): Boolean = try {
        permissionCheck(player, permission)
    } catch (throwable: Throwable) {
        logger.log(Level.FINE, "event-tax: permission check '$permission' failed for ${safePlayerName(player)}", throwable)
        false
    }

    private fun readBalance(player: OfflinePlayer): Double? = try {
        balanceLookup(player)
    } catch (throwable: Throwable) {
        logger.log(Level.WARNING, "event-tax: failed to read the balance of ${safePlayerName(player)}", throwable)
        null
    }

    private fun readBalanceOr(player: OfflinePlayer, fallback: Double): Double = readBalance(player) ?: fallback

    private fun resolveDebtMode(entry: EventTaxEntry, settings: EventTaxSettings): DebtMode {
        if (entry.debtMode != DebtMode.INHERIT) {
            return entry.debtMode
        }
        val global = settings.globalDebtMode
        return if (global == DebtMode.INHERIT) DebtMode.SKIP else global
    }

    private fun shouldNotify(entry: EventTaxEntry, settings: EventTaxSettings): Boolean =
        entry.notifyPlayer ?: settings.notifyPlayer

    private fun describeDestination(entry: EventTaxEntry, runtimeEntry: RuntimeEntry): String = when (entry.destination) {
        EventTaxDestination.TREASURY -> treasury.accountDescription()
        EventTaxDestination.DESTROY -> "destroy"
        EventTaxDestination.SYSTEM -> runtimeEntry.systemEconomy?.accountDescription() ?: "system account"
    }

    private fun warnPolicyMissing(entry: EventTaxEntry) {
        val now = dedupeClock()
        val last = policyWarnings[entry.id] ?: 0L
        if (now - last < POLICY_WARNING_INTERVAL_MILLIS) {
            return
        }
        policyWarnings[entry.id] = now
        logger.warning(
            "event-tax entry '${entry.id}' references missing policy '${entry.policyName}'; " +
                "no tax is taken until the policy exists again.",
        )
    }

    private fun dedupePlayerKey(player: OfflinePlayer): String {
        val uuid: UUID? = player.uniqueId
        return uuid?.toString() ?: player.name ?: "unknown-player"
    }

    private fun dedupeKey(entry: EventTaxEntry, player: OfflinePlayer): String =
        entry.id + "|" + dedupePlayerKey(player)

    private fun isDuplicate(entry: EventTaxEntry, player: OfflinePlayer, settings: EventTaxSettings): Boolean {
        val window = settings.dedupeWindowMillis
        if (window <= 0L) {
            return false
        }
        val last = lastHandled[dedupeKey(entry, player)] ?: return false
        val elapsed = dedupeClock() - last
        return elapsed >= 0L && elapsed < window
    }

    private fun markHandled(entry: EventTaxEntry, player: OfflinePlayer, settings: EventTaxSettings) {
        lastHandled[dedupeKey(entry, player)] = dedupeClock()
        if (lastHandled.size > DEDUPE_PRUNE_THRESHOLD) {
            // ConcurrentHashMap 的视图在并发下不保证 removeIf 语义，逐项 remove(key, value) 才是安全的清理。
            val cutoff = dedupeClock() - settings.dedupeWindowMillis
            for (key in lastHandled.keys) {
                val value = lastHandled[key]
                if (value != null && value < cutoff) {
                    lastHandled.remove(key, value)
                }
            }
        }
    }

    private fun skipped(entry: EventTaxEntry, outcome: EventTaxOutcome, detail: String): EventTaxResult =
        EventTaxResult(entry.id, outcome, null, detail)

    private fun safePlayerName(player: OfflinePlayer?): String {
        if (player == null) return "unknown-player"
        return try {
            player.name ?: player.uniqueId?.toString() ?: "unknown-player"
        } catch (throwable: Throwable) {
            "unknown-player"
        }
    }

    /** 当前是否启用且至少有一个有效条目。 */
    fun isEnabled(): Boolean {
        val current = runtime ?: return false
        return current.settings.enabled && current.entries.isNotEmpty()
    }

    /** 当前有效条目 ID（reload 摘要/测试用）。 */
    fun entryIds(): List<String> = runtime?.settings?.entries?.map { it.id } ?: emptyList()

    fun listenerRegistered(): Boolean = registered

    /** 被运行互斥挡掉的事件税次数（日志/诊断用）。 */
    fun busySkipCount(): Long = busySkips.get()

    /** 插件关闭时撤销监听器并清空运行状态。 */
    fun shutdown() {
        synchronized(listenerLock) {
            if (registered) {
                listenerRegistry.unregister(listener)
                registered = false
            }
        }
        runtime = null
        lastHandled.clear()
        policyWarnings.clear()
    }

    private companion object {
        const val DEDUPE_PRUNE_THRESHOLD = 512
        const val POLICY_WARNING_INTERVAL_MILLIS = 60_000L
    }
}
