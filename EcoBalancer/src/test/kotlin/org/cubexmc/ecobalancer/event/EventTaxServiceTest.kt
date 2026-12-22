package org.cubexmc.ecobalancer.event

import net.milkbowl.vault.economy.Economy
import net.milkbowl.vault.economy.EconomyResponse
import org.bukkit.OfflinePlayer
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.Plugin
import org.cubexmc.core.CubexLogger
import org.cubexmc.economy.VaultEconomy
import org.cubexmc.ecobalancer.policies.TaxPolicy
import org.cubexmc.ecobalancer.tax.DebtMode
import org.cubexmc.ecobalancer.tax.TaxOperationType
import org.cubexmc.ecobalancer.tax.TaxRunService
import org.cubexmc.ecobalancer.tax.TaxTreasury
import org.cubexmc.ecobalancer.tax.TaxTreasury.Routing
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger

/**
 * 事件税流水线回归：取消 / 重复 / 免税 / 欠款 / 去向 / 拒付 / 互斥 / reload / 线程。
 *
 * Vault 用可编程的假 `Economy`（真实记账：余额、账户、拒付、异常），
 * 因此可以断言"账本金额之和 == 玩家余额下降之和"。
 */
class EventTaxServiceTest {

    private lateinit var fixture: EventTaxFixture

    @BeforeEach
    fun setUp() {
        fixture = EventTaxFixture()
    }

    @Test
    fun `charges a flat tax on a keepInventory death and records the exact amount`() {
        fixture.reloadDeathTax(flat = 50.0, keepInventory = "true")
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player, keepInventory = true))

        val result = results.single()
        assertEquals(EventTaxOutcome.CHARGED, result.outcome)
        assertEquals(70.0, fixture.balanceOf(player), 0.0001)
        assertEquals(50.0, fixture.accountBalances[EventTaxFixture.TAX_ACCOUNT]!!, 0.0001)
        val record = fixture.records.single()
        assertEquals(50.0, record.decision.actualDeduction, 0.0001)
        assertEquals(120.0, record.decision.oldBalance, 0.0001)
        assertEquals(70.0, record.decision.newBalance, 0.0001)
        assertTrue(record.operationId > 0)
        assertTrue(fixture.conservationHolds(player, initialBalance = 120.0))
        assertFalse(fixture.runService.isRunning())
    }

    @Test
    fun `does not charge when keepInventory was not active`() {
        fixture.reloadDeathTax(flat = 50.0, keepInventory = "true")
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player, keepInventory = false))

        assertEquals(EventTaxOutcome.SKIPPED_CONDITION, results.single().outcome)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
        assertFalse(fixture.runService.isRunning())
    }

    @Test
    fun `the inverse condition also works`() {
        fixture.reloadDeathTax(flat = 5.0, keepInventory = "false")
        val player = fixture.player("Steve", 20.0)

        assertEquals(
            EventTaxOutcome.CHARGED,
            fixture.service.process(fixture.deathFacts(player, keepInventory = false)).single().outcome,
        )
        assertEquals(
            EventTaxOutcome.SKIPPED_CONDITION,
            fixture.service.process(fixture.deathFacts(player, keepInventory = true)).single().outcome,
        )
    }

    @Test
    fun `cancelled event charges nothing`() {
        fixture.reloadDeathTax(flat = 50.0)
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player, cancelled = true))

        assertEquals(EventTaxOutcome.SKIPPED_CANCELLED, results.single().outcome)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
    }

    @Test
    fun `duplicate event inside the dedupe window is skipped and charges once`() {
        fixture.reloadDeathTax(flat = 50.0)
        val player = fixture.player("Steve", 120.0)

        val first = fixture.service.process(fixture.deathFacts(player))
        val second = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.CHARGED, first.single().outcome)
        assertEquals(EventTaxOutcome.SKIPPED_DUPLICATE, second.single().outcome)
        assertEquals(70.0, fixture.balanceOf(player), 0.0001)
        assertEquals(1, fixture.records.size)
    }

    @Test
    fun `a genuinely new death after the dedupe window is taxed again`() {
        fixture.reloadDeathTax(flat = 50.0)
        val player = fixture.player("Steve", 120.0)
        fixture.service.process(fixture.deathFacts(player))

        fixture.now += EventTaxSettings.DEFAULT_DEDUPE_WINDOW_TICKS * 50L + 1L
        val second = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.CHARGED, second.single().outcome)
        assertEquals(20.0, fixture.balanceOf(player), 0.0001)
        assertEquals(2, fixture.records.size)
    }

    @Test
    fun `different players are not affected by another player's dedupe window`() {
        fixture.reloadDeathTax(flat = 50.0)
        val steve = fixture.player("Steve", 120.0)
        val alex = fixture.player("Alex", 120.0)

        fixture.service.process(fixture.deathFacts(steve))
        val alexResult = fixture.service.process(fixture.deathFacts(alex))

        assertEquals(EventTaxOutcome.CHARGED, alexResult.single().outcome)
        assertEquals(70.0, fixture.balanceOf(steve), 0.0001)
        assertEquals(70.0, fixture.balanceOf(alex), 0.0001)
    }

    @Test
    fun `exempt players are never charged`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.exemption = { _, _, _ -> true }
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.EXEMPT, results.single().outcome)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
    }

    @Test
    fun `the per-entry exemption permission reaches the exemption check`() {
        fixture.reloadDeathTax(flat = 50.0) { yaml ->
            yaml.set("event-tax.entries.death-tax.conditions.exempt-permission", "server.taxfree")
        }
        var seenPermission: String? = null
        fixture.exemption = { _, _, extra -> seenPermission = extra; extra == "server.taxfree" }
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.EXEMPT, results.single().outcome)
        assertEquals("server.taxfree", seenPermission)
    }

    @Test
    fun `a required permission gates the entry`() {
        fixture.reloadDeathTax(flat = 50.0) { yaml ->
            yaml.set("event-tax.entries.death-tax.conditions.permission", "server.taxable")
        }
        val player = fixture.player("Steve", 120.0)
        fixture.permissions = { _, permission -> permission == "server.taxable" }
        assertEquals(
            EventTaxOutcome.CHARGED,
            fixture.service.process(fixture.deathFacts(player)).single().outcome,
        )

        val other = fixture.player("Alex", 120.0)
        fixture.permissions = { _, _ -> false }
        assertEquals(
            EventTaxOutcome.SKIPPED_CONDITION,
            fixture.service.process(fixture.deathFacts(other)).single().outcome,
        )
    }

    @Test
    fun `world whitelist and blacklist are honoured`() {
        fixture.reloadDeathTax(flat = 50.0) { yaml ->
            yaml.set("event-tax.entries.death-tax.conditions.worlds", listOf("world"))
            yaml.set("event-tax.entries.death-tax.conditions.ignored-worlds", listOf("world_the_end"))
        }
        val player = fixture.player("Steve", 120.0)

        assertEquals(
            EventTaxOutcome.SKIPPED_CONDITION,
            fixture.service.process(fixture.deathFacts(player, worldName = "world_nether")).single().outcome,
        )
        assertEquals(
            EventTaxOutcome.SKIPPED_CONDITION,
            fixture.service.process(fixture.deathFacts(player, worldName = "world_the_end")).single().outcome,
        )
        assertEquals(
            EventTaxOutcome.CHARGED,
            fixture.service.process(fixture.deathFacts(player, worldName = "world")).single().outcome,
        )
    }

    @Test
    fun `pvp-only entries only tax player kills`() {
        fixture.reloadDeathTax(flat = 50.0) { yaml ->
            yaml.set("event-tax.entries.death-tax.conditions.pvp-only", true)
        }
        val player = fixture.player("Steve", 120.0)

        assertEquals(
            EventTaxOutcome.SKIPPED_CONDITION,
            fixture.service.process(fixture.deathFacts(player, pvpKill = false)).single().outcome,
        )
        assertEquals(
            EventTaxOutcome.CHARGED,
            fixture.service.process(fixture.deathFacts(player, pvpKill = true)).single().outcome,
        )
    }

    @Test
    fun `balance thresholds skip the entry before any charge`() {
        fixture.reloadDeathTax(flat = 50.0) { yaml ->
            yaml.set("event-tax.entries.death-tax.conditions.min-balance", 100.0)
        }
        val poor = fixture.player("Steve", 50.0)

        val results = fixture.service.process(fixture.deathFacts(poor))

        assertEquals(EventTaxOutcome.SKIPPED_CONDITION, results.single().outcome)
        assertEquals(50.0, fixture.balanceOf(poor), 0.0001)
    }

    @Test
    fun `a player without a vault account is skipped`() {
        fixture.reloadDeathTax(flat = 50.0)
        val unknown = fixture.player("Steve", 0.0)
        fixture.balances.clear()

        val results = fixture.service.process(fixture.deathFacts(unknown))

        assertEquals(EventTaxOutcome.NO_ACCOUNT, results.single().outcome)
        assertTrue(fixture.records.isEmpty())
    }

    @Test
    fun `a non-positive balance is never repaired by an event tax`() {
        fixture.reloadDeathTax(flat = 50.0)
        val player = fixture.player("Steve", -7.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.ZERO_DEDUCTION, results.single().outcome)
        assertEquals(-7.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
    }

    @Test
    fun `skip debt mode leaves an insufficient balance untouched`() {
        fixture.reloadDeathTax(flat = 50.0, debtMode = "skip")
        val player = fixture.player("Steve", 20.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.INSUFFICIENT_BALANCE_SKIPPED, results.single().outcome)
        assertEquals(20.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
    }

    @Test
    fun `drain debt mode takes exactly the remaining balance`() {
        fixture.reloadDeathTax(flat = 50.0, debtMode = "drain")
        val player = fixture.player("Steve", 20.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.DRAINED_TO_ZERO, results.single().outcome)
        assertEquals(0.0, fixture.balanceOf(player), 0.0001)
        assertEquals(20.0, fixture.records.single().decision.actualDeduction, 0.0001)
        assertTrue(fixture.conservationHolds(player, initialBalance = 20.0))
    }

    @Test
    fun `allow-negative debt mode leaves a negative balance when the provider allows it`() {
        fixture.reloadDeathTax(flat = 50.0, debtMode = "allow-negative")
        fixture.allowOverdraft = true
        val player = fixture.player("Steve", 20.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.CHARGED, results.single().outcome)
        assertEquals(-30.0, fixture.balanceOf(player), 0.0001)
        assertEquals(50.0, fixture.records.single().decision.actualDeduction, 0.0001)
    }

    @Test
    fun `a provider that refuses the withdrawal charges nothing and writes no ledger entry`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.rejectWithdraw = true
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.ECONOMY_FAILED, results.single().outcome)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
        assertFalse(fixture.runService.isRunning())
    }

    @Test
    fun `a provider exception is contained and treated as a failure`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.throwOnWithdraw = true
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.ECONOMY_FAILED, results.single().outcome)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
        assertFalse(fixture.runService.isRunning())
    }

    @Test
    fun `the three destinations route money differently and conserve the total`() {
        val yaml = YamlConfiguration()
        yaml.set("event-tax.enabled", true)
        setupEntry(yaml, "to-treasury", destination = "treasury", flat = 10.0)
        setupEntry(yaml, "to-destroy", destination = "destroy", flat = 5.0)
        setupEntry(yaml, "to-system", destination = "system", flat = 7.0, systemAccount = EventTaxFixture.SYSTEM_ACCOUNT)
        fixture.reload(yaml)
        val player = fixture.player("Steve", 100.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(3, results.size)
        assertTrue(results.all { it.outcome == EventTaxOutcome.CHARGED })
        assertEquals(78.0, fixture.balanceOf(player), 0.0001)
        assertEquals(10.0, fixture.accountBalances[EventTaxFixture.TAX_ACCOUNT]!!, 0.0001)
        assertEquals(7.0, fixture.accountBalances[EventTaxFixture.SYSTEM_ACCOUNT]!!, 0.0001)
        // 销毁的 5.0 不在任何账户里；三笔账本金额之和 = 玩家余额下降之和。
        assertEquals(22.0, fixture.records.sumOf { it.decision.actualDeduction }, 0.0001)
        assertTrue(fixture.conservationHolds(player, initialBalance = 100.0))
    }

    @Test
    fun `an unknown policy at runtime fails closed without charging`() {
        val yaml = YamlConfiguration()
        yaml.set("event-tax.enabled", true)
        setupEntry(yaml, "death-tax", destination = "treasury", flat = 0.0)
        yaml.set("event-tax.entries.death-tax.amount.type", "policy")
        yaml.set("event-tax.entries.death-tax.amount.policy", "ghost")
        fixture.reload(yaml)
        val player = fixture.player("Steve", 500.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.CONFIGURATION_INVALID, results.single().outcome)
        assertEquals(500.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
    }

    @Test
    fun `policy amount is computed by the existing policy system`() {
        val policy = TaxPolicy("default").apply {
            taxBrackets = listOf(mapOf("threshold" to 1_000.0, "rate" to 0.10))
            minBalanceProtection = 0.0
            maxDeductionPerPlayer = 0.0
        }
        fixture.policies["default"] = policy
        val yaml = YamlConfiguration()
        yaml.set("event-tax.enabled", true)
        setupEntry(yaml, "death-tax", destination = "treasury", flat = 0.0)
        yaml.set("event-tax.entries.death-tax.amount.type", "policy")
        yaml.set("event-tax.entries.death-tax.amount.policy", "default")
        fixture.reload(yaml)
        val player = fixture.player("Steve", 2_000.0)

        fixture.service.process(fixture.deathFacts(player))

        assertEquals(1_800.0, fixture.balanceOf(player), 0.0001)
        assertEquals(200.0, fixture.records.single().decision.actualDeduction, 0.0001)
    }

    @Test
    fun `a failed operation id allocation fails closed before charging`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.operationIdAllocator = { -1 }
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.OPERATION_ID_FAILED, results.single().outcome)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.records.isEmpty())
        assertFalse(fixture.runService.isRunning())
    }

    @Test
    fun `a batch run in progress makes event taxes skip instead of double-charging`() {
        fixture.reloadDeathTax(flat = 50.0)
        val player = fixture.player("Steve", 120.0)
        assertTrue(fixture.runService.tryStart(7, "batch", TaxOperationType.CHECK_ALL, 10, null))
        try {
            val results = fixture.service.process(fixture.deathFacts(player))

            assertEquals(EventTaxOutcome.SKIPPED_BUSY, results.single().outcome)
            assertEquals(120.0, fixture.balanceOf(player), 0.0001)
            assertEquals(1L, fixture.service.busySkipCount())
            assertTrue(fixture.records.isEmpty())
        } finally {
            fixture.runService.finish()
        }
    }

    @Test
    fun `events on the wrong thread are scheduled before any balance is read`() {
        fixture.reloadDeathTax(flat = 50.0)
        val deferred = CopyOnWriteArrayList<Runnable>()
        fixture.dispatcher = { _, task -> deferred += task }
        val player = fixture.player("Steve", 120.0)

        fixture.service.onPlayerDeath(fixture.deathFacts(player))

        assertEquals(1, deferred.size)
        assertEquals(120.0, fixture.balanceOf(player), 0.0001)
        assertTrue(fixture.balanceReads.get() == 0, "the wrong thread must not read balances before dispatch")
        assertTrue(fixture.records.isEmpty())

        deferred.single().run()

        assertEquals(70.0, fixture.balanceOf(player), 0.0001)
        assertEquals(1, fixture.records.size)
        assertTrue(fixture.balanceReads.get() > 0)
    }

    @Test
    fun `a provider that accepts the withdrawal but not the deposit still counts the tax as paid`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.failDeposits = true
        val player = fixture.player("Steve", 120.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.CHARGED, results.single().outcome)
        assertEquals(70.0, fixture.balanceOf(player), 0.0001)
        assertEquals(0.0, fixture.accountBalances[EventTaxFixture.TAX_ACCOUNT]!!, 0.0001)
        val record = fixture.records.single()
        assertEquals(50.0, record.decision.actualDeduction, 0.0001)
        // 钱确实从玩家身上走了；账本照记，差的是国库那一侧（模块已留 WARNING 供核账）。
        assertTrue(fixture.conservationHolds(player, initialBalance = 120.0))
    }

    @Test
    fun `a policy entry passes the resolved policy to the exemption check`() {
        fixture.policies["default"] = TaxPolicy("default").apply {
            taxBrackets = listOf(mapOf("threshold" to 0.0, "rate" to 0.01))
            minBalanceProtection = 0.0
            maxDeductionPerPlayer = 0.0
        }
        val yaml = YamlConfiguration()
        yaml.set("event-tax.enabled", true)
        setupEntry(yaml, "death-tax", destination = "treasury", flat = 0.0)
        yaml.set("event-tax.entries.death-tax.amount.type", "policy")
        yaml.set("event-tax.entries.death-tax.amount.policy", "default")
        fixture.reload(yaml)
        fixture.exemption = { _, policy, _ -> policy?.name == "default" }
        val player = fixture.player("Steve", 500.0)

        val results = fixture.service.process(fixture.deathFacts(player))

        assertEquals(EventTaxOutcome.EXEMPT, results.single().outcome)
        assertEquals(500.0, fixture.balanceOf(player), 0.0001)
    }

    @Test
    fun `reload registers and unregisters exactly one listener`() {
        fixture.reloadDeathTax(flat = 50.0)
        assertTrue(fixture.service.listenerRegistered())
        assertEquals(1, fixture.registry.registerCount.get())
        assertEquals(0, fixture.registry.unregisterCount.get())

        val disabled = YamlConfiguration()
        disabled.set("event-tax.enabled", false)
        fixture.reload(disabled)
        assertFalse(fixture.service.listenerRegistered())
        assertEquals(1, fixture.registry.unregisterCount.get())
        assertTrue(fixture.registry.listeners.isEmpty())

        fixture.reloadDeathTax(flat = 50.0)
        assertTrue(fixture.service.listenerRegistered())
        assertEquals(2, fixture.registry.registerCount.get())
        assertEquals(1, fixture.registry.listeners.size)
    }

    @Test
    fun `invalid config on reload unregisters the listener and reports the rejection`() {
        fixture.reloadDeathTax(flat = 50.0)
        val invalid = YamlConfiguration()
        invalid.set("event-tax.enabled", true)
        invalid.set("event-tax.entries.death-tax.source", "player_join")
        invalid.set("event-tax.entries.death-tax.amount.type", "flat")
        invalid.set("event-tax.entries.death-tax.amount.flat", 5.0)

        val report = fixture.reload(invalid)

        assertTrue(report.rejected.isNotEmpty())
        assertFalse(report.listenerRegistered)
        assertFalse(fixture.service.listenerRegistered())
        assertTrue(fixture.service.entryIds().isEmpty())
        assertTrue(fixture.registry.listeners.isEmpty())
    }

    @Test
    fun `reload with a new entry replaces the old entry set`() {
        fixture.reloadDeathTax(flat = 50.0)
        assertEquals(listOf("death-tax"), fixture.service.entryIds())

        val yaml = YamlConfiguration()
        yaml.set("event-tax.enabled", true)
        setupEntry(yaml, "other-entry", destination = "treasury", flat = 1.0)
        fixture.reload(yaml)

        assertEquals(listOf("other-entry"), fixture.service.entryIds())
        assertEquals(1, fixture.registry.listeners.size)
    }

    @Test
    fun `notifier receives the charge unless the entry or the framework disables it`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.service.process(fixture.deathFacts(fixture.player("Steve", 120.0)))
        assertEquals(1, fixture.notifications.size)
        assertEquals("death-tax", fixture.notifications.single().entryId)
        assertEquals(50.0, fixture.notifications.single().amount, 0.0001)
        assertEquals(EventTaxDestination.TREASURY, fixture.notifications.single().destination)

        fixture.reloadDeathTax(flat = 50.0, notifyPlayer = false)
        fixture.service.process(fixture.deathFacts(fixture.player("Alex", 120.0)))
        assertEquals(1, fixture.notifications.size, "per-entry notify-player: false must silence the message")
    }

    @Test
    fun `shutdown unregisters the listener`() {
        fixture.reloadDeathTax(flat = 50.0)
        fixture.service.shutdown()

        assertFalse(fixture.service.listenerRegistered())
        assertTrue(fixture.registry.listeners.isEmpty())
    }

    private fun setupEntry(
        yaml: YamlConfiguration,
        id: String,
        destination: String,
        flat: Double,
        systemAccount: String? = null,
    ) {
        val path = "event-tax.entries.$id"
        yaml.set("$path.source", "player_death")
        yaml.set("$path.amount.type", "flat")
        yaml.set("$path.amount.flat", flat)
        yaml.set("$path.destination", destination)
        if (systemAccount != null) {
            yaml.set("$path.system-account", systemAccount)
        }
    }

    /**
     * 假 Vault：真实维护玩家余额与命名账户余额，可切换"拒付 / 抛异常 / 允许负余额"。
     * 这是账本金额守恒断言的依据 —— 余额是假经济插件真实变化的。
     */
    private class EventTaxFixture {
        companion object {
            const val TAX_ACCOUNT = "tax"
            const val SYSTEM_ACCOUNT = "server_fund"
        }

        private val logger: Logger = Logger.getLogger("EventTaxServiceTest")
        private val cubexLogger = CubexLogger(logger)
        val balances = HashMap<UUID, Double>()
        val accountBalances = HashMap<String, Double>()
        val records = CopyOnWriteArrayList<EventTaxRecord>()
        val notifications = CopyOnWriteArrayList<Notification>()
        val registry = FakeListenerRegistry()
        val runService = TaxRunService()
        val balanceReads = AtomicInteger()
        var now = 1_000L
        var rejectWithdraw = false
        var throwOnWithdraw = false
        var allowOverdraft = false
        var failDeposits = false
        var exemption: (OfflinePlayer, TaxPolicy?, String?) -> Boolean = { _, _, _ -> false }
        var permissions: (OfflinePlayer, String) -> Boolean = { _, _ -> true }
        var dispatcher: (OfflinePlayer, Runnable) -> Unit = { _, task -> task.run() }
        var operationIdAllocator: () -> Int = { nextOperationId.incrementAndGet() }
        val policies = HashMap<String, TaxPolicy>()
        private val nextOperationId = AtomicInteger(100)
        private val systemEconomies = HashMap<String, VaultEconomy>()

        private val economy: Economy = createEconomy()
        private val globalVault = VaultEconomy(economy, cubexLogger)
        private val treasury = TaxTreasury(globalVault)
        val service: EventTaxService

        init {
            accountBalances[TAX_ACCOUNT] = 0.0
            accountBalances[SYSTEM_ACCOUNT] = 0.0
            assertTrue(treasury.useAccount(true, TAX_ACCOUNT))
            service = EventTaxService(
                logger = logger,
                runService = runService,
                treasury = treasury,
                operationIdAllocator = { operationIdAllocator() },
                balanceLookup = { player ->
                    balanceReads.incrementAndGet()
                    val uuid: UUID? = player.uniqueId
                    uuid?.let { balances[it] }
                },
                policyLookup = { name -> policies[name] },
                permissionCheck = { player, permission -> permissions(player, permission) },
                exemptionCheck = { player, policy, extra -> exemption(player, policy, extra) },
                recorder = { record -> records += record },
                notifier = { player, entryId, amount, destination ->
                    notifications += Notification(player, entryId, amount, destination)
                },
                systemEconomyResolver = { account -> resolveSystemEconomy(account) },
                accountNameValidator = { name -> name.isNotBlank() && name.none(Char::isWhitespace) },
                listenerRegistry = registry,
                threadDispatcher = { player, task -> dispatcher(player, task) },
                dedupeClock = { now },
            )
        }

        fun player(name: String, balance: Double): OfflinePlayer {
            val uuid = UUID.randomUUID()
            balances[uuid] = balance
            val player = Mockito.mock(OfflinePlayer::class.java)
            Mockito.`when`(player.uniqueId).thenReturn(uuid)
            Mockito.`when`(player.name).thenReturn(name)
            return player
        }

        fun balanceOf(player: OfflinePlayer): Double = balances[player.uniqueId] ?: 0.0

        fun deathFacts(
            player: OfflinePlayer,
            keepInventory: Boolean = true,
            pvpKill: Boolean = false,
            worldName: String = "world",
            cancelled: Boolean = false,
        ): EventTaxFacts = EventTaxFacts(
            source = EventTaxSource.PLAYER_DEATH,
            player = player,
            worldName = worldName,
            cancelled = cancelled,
            keepInventory = keepInventory,
            pvpKill = pvpKill,
        )

        /** 账本金额之和 == 玩家余额下降之和（在假经济插件真实记账的前提下）。 */
        fun conservationHolds(player: OfflinePlayer, initialBalance: Double): Boolean {
            val taxed = records.filter { it.player == player }.sumOf { it.decision.actualDeduction }
            val balanceDrop = initialBalance - balanceOf(player)
            return kotlin.math.abs(taxed - balanceDrop) < 0.0001
        }

        fun reload(config: YamlConfiguration, globalDebtMode: DebtMode = DebtMode.SKIP): EventTaxReloadReport =
            service.reload(config.getConfigurationSection("event-tax"), globalDebtMode)

        fun reloadDeathTax(
            flat: Double,
            keepInventory: String = "true",
            destination: String = "treasury",
            debtMode: String = "inherit",
            notifyPlayer: Boolean? = null,
            setup: (YamlConfiguration) -> Unit = {},
        ): EventTaxReloadReport {
            val yaml = YamlConfiguration()
            yaml.set("event-tax.enabled", true)
            yaml.set("event-tax.entries.death-tax.source", "player_death")
            yaml.set("event-tax.entries.death-tax.conditions.keep-inventory", keepInventory)
            yaml.set("event-tax.entries.death-tax.amount.type", "flat")
            yaml.set("event-tax.entries.death-tax.amount.flat", flat)
            yaml.set("event-tax.entries.death-tax.destination", destination)
            yaml.set("event-tax.entries.death-tax.debt-mode", debtMode)
            if (notifyPlayer != null) {
                yaml.set("event-tax.entries.death-tax.notify-player", notifyPlayer)
            }
            setup(yaml)
            return reload(yaml)
        }

        private fun resolveSystemEconomy(account: String): VaultEconomy? {
            if (account != SYSTEM_ACCOUNT) {
                return null
            }
            return systemEconomies.getOrPut(account) {
                val dedicated = VaultEconomy(economy, cubexLogger)
                dedicated.useAccount(org.cubexmc.economy.EconomyAccount.parse("name:$account"))
                dedicated
            }
        }

        private fun createEconomy(): Economy = Mockito.mock(Economy::class.java) { invocation ->
            val arguments = invocation.arguments
            when (invocation.method.name) {
                "getName" -> "FakeEconomy"
                "isEnabled" -> true
                "hasBankSupport" -> false
                "fractionalDigits" -> 2
                "format" -> String.format("%.2f", (arguments[0] as Number).toDouble())
                "currencyNamePlural", "currencyNameSingular" -> "coins"
                "hasAccount" -> when (val target = arguments[0]) {
                    is OfflinePlayer -> {
                        val uuid: UUID? = target.uniqueId
                        uuid != null && balances.containsKey(uuid)
                    }
                    is String -> accountBalances.containsKey(target)
                    else -> false
                }
                "getBalance" -> when (val target = arguments[0]) {
                    is OfflinePlayer -> {
                        val uuid: UUID? = target.uniqueId
                        uuid?.let { balances[it] } ?: 0.0
                    }
                    is String -> accountBalances[target] ?: 0.0
                    else -> 0.0
                }
                "withdrawPlayer" -> withdraw(arguments[0], (arguments[1] as Number).toDouble())
                "depositPlayer" -> deposit(arguments[0], (arguments[1] as Number).toDouble())
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }

        private fun withdraw(target: Any?, amount: Double): EconomyResponse {
            if (throwOnWithdraw) {
                throw IllegalStateException("provider exploded")
            }
            if (rejectWithdraw) {
                return failure("provider refused")
            }
            if (target is OfflinePlayer) {
                val uuid: UUID? = target.uniqueId
                if (uuid == null) {
                    return failure("no uuid")
                }
                val current = balances[uuid] ?: 0.0
                if (current < amount && !allowOverdraft) {
                    return failure("insufficient funds")
                }
                val next = current - amount
                balances[uuid] = next
                return success(amount, next)
            }
            if (target is String) {
                val current = accountBalances[target] ?: 0.0
                if (current < amount && !allowOverdraft) {
                    return failure("insufficient funds")
                }
                val next = current - amount
                accountBalances[target] = next
                return success(amount, next)
            }
            return failure("unsupported target")
        }

        private fun deposit(target: Any?, amount: Double): EconomyResponse {
            if (failDeposits) {
                return failure("deposit refused")
            }
            when (target) {
                is OfflinePlayer -> {
                    val uuid: UUID = target.uniqueId
                    val next = (balances[uuid] ?: 0.0) + amount
                    balances[uuid] = next
                    return success(amount, next)
                }
                is String -> {
                    val next = (accountBalances[target] ?: 0.0) + amount
                    accountBalances[target] = next
                    return success(amount, next)
                }
                else -> return failure("unsupported target")
            }
        }

        private fun success(amount: Double, balance: Double): EconomyResponse =
            EconomyResponse(amount, balance, EconomyResponse.ResponseType.SUCCESS, null)

        private fun failure(reason: String): EconomyResponse =
            EconomyResponse(0.0, 0.0, EconomyResponse.ResponseType.FAILURE, reason)
    }

    private data class Notification(
        val player: OfflinePlayer,
        val entryId: String,
        val amount: Double,
        val destination: EventTaxDestination,
    )

    private class FakeListenerRegistry : EventTaxListenerRegistry {
        val listeners = CopyOnWriteArrayList<org.bukkit.event.Listener>()
        val registerCount = AtomicInteger()
        val unregisterCount = AtomicInteger()

        override fun register(listener: org.bukkit.event.Listener) {
            registerCount.incrementAndGet()
            listeners += listener
        }

        override fun unregister(listener: org.bukkit.event.Listener) {
            unregisterCount.incrementAndGet()
            listeners -= listener
        }
    }
}
