package org.cubexmc.contract.storage

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.economy.EconomyService
import org.cubexmc.contract.model.Asset
import org.cubexmc.contract.model.Contract
import org.cubexmc.contract.service.ContractService
import org.cubexmc.core.CubexLogger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger

/** 读不出来的存档只能原样留着等人修，不能在下一次保存时被悄悄抹掉。 */
class UnreadableRecordTest {
    @TempDir
    lateinit var directory: Path

    private val logger = CubexLogger(Logger.getAnonymousLogger())
    private val contractFile: File get() = directory.resolve("contract.yml").toFile()

    @Test
    fun `a contract that cannot be read is written back untouched and works again once repaired`() {
        seed(service("good"), service("broken"))
        edit { it["contracts.broken.status"] = "FROM_A_NEWER_VERSION" }

        val storage = storage()
        assertEquals(listOf("good"), storage.all().map { it.id() })
        assertTrue(storage.isUnreadable("broken"))
        storage.put(service("later"))
        storage.save()
        storage.save()

        assertEquals("FROM_A_NEWER_VERSION", yaml(contractFile).getString("contracts.broken.status"))
        edit { it["contracts.broken.status"] = "OPEN" }
        val repaired = storage()
        assertFalse(repaired.isUnreadable("broken"))
        assertEquals(BigDecimal("500.00"), repaired.findById("broken").orElseThrow().reward())
        assertEquals(3, repaired.all().size)
    }

    /** 物品读不出来（跨版本、缺数据包）时少给一件就再也补不回来，所以整份合同先留着。 */
    @Test
    fun `escrowed items that cannot be rebuilt hold the contract instead of vanishing`() {
        val items = listOf(mapOf("type" to "NOT_A_REAL_ITEM", "amount" to 3))
        val sale = Contract.createSale(
            "sale", UUID(0, 1), "Alice", UUID(0, 2), "Bob",
            listOf(Asset.item("emerald x 3")), listOf(Asset.money(BigDecimal("40.00"))), "t", "d", 1_000L, 2_000L,
        )
        seed(service("reward"), sale)
        edit { yaml ->
            yaml["contracts.reward.reward-items"] = items
            val parties = yaml.getMapList("contracts.sale.participants").map { LinkedHashMap(it) }
            val seller = parties.first { it["role"] == "PARTY_A" }
            seller["stake"] = listOf(mapOf("kind" to "ITEM", "reference" to "emerald x 3", "item" to items.first()))
            yaml["contracts.sale.participants"] = parties
        }

        val storage = storage()
        assertTrue(storage.isUnreadable("reward"))
        assertTrue(storage.isUnreadable("sale"))
        storage.save()

        assertEquals(items, yaml(contractFile).getMapList("contracts.reward.reward-items"))
        val seller = yaml(contractFile).getMapList("contracts.sale.participants").first { it["role"] == "PARTY_A" }
        assertEquals(items.first(), ((seller["stake"] as List<*>).single() as Map<*, *>)["item"])
    }

    /** 合同还在文件里，只是读不出来：这时退款，等合同修好就会付两次。 */
    @Test
    fun `crash recovery leaves money alone while its contract is unreadable`() {
        seed(service("broken"))
        edit { it["contracts.broken.type"] = "FROM_A_NEWER_VERSION" }
        val pending = PendingTransactionStore(directory.resolve("pending.yml").toFile(), logger)
        pending.beginWithdraw(UUID(0, 1), BigDecimal("500.00"), "contract-create", "broken")
        pending.beginSettlement("broken", "payout")
        val plugin = mock(ContractPlugin::class.java, RETURNS_DEEP_STUBS)
        `when`(plugin.log()).thenReturn(logger)
        val economy = mock(EconomyService::class.java)
        val service = ContractService(
            plugin, storage(), economy, pending, mock(EventLog::class.java), mock(BatchAcceptanceStore::class.java),
        )

        service.recoverPendingTransactions()

        verifyNoInteractions(economy)
        assertEquals(2, pending.loadAll().size)
    }

    @Test
    fun `corrupt side files are set aside before anything overwrites them`() {
        val garbage = "broken: {unterminated"
        for (name in listOf("reputation.yml", "batch-acceptance.yml", "templates.yml")) {
            Files.writeString(directory.resolve(name), garbage)
        }

        val reputation = ReputationStore(directory.resolve("reputation.yml").toFile(), logger).apply { load() }
        reputation.recordCancelled(UUID(0, 1), "Alice")
        reputation.flushIfDirty()
        val batches = BatchAcceptanceStore(directory.resolve("batch-acceptance.yml").toFile(), logger).apply { load() }
        batches.record("batch", UUID(0, 1), 1L, "c1")
        batches.flushIfDirty()
        ContractTemplateStore(directory.resolve("templates.yml").toFile(), logger).load()

        for (name in listOf("reputation.yml", "batch-acceptance.yml", "templates.yml")) {
            val copies = directory.toFile().listFiles { _, file -> file.startsWith("$name.unreadable-") }.orEmpty()
            assertEquals(listOf(garbage), copies.map { it.readText() }, name)
        }
        assertEquals(1, yaml(directory.resolve("reputation.yml").toFile()).getInt("${UUID(0, 1)}.cancelled"))
    }

    private fun service(id: String): Contract = Contract.createService(
        id, UUID(0, 1), "Alice", "Build", "d", BigDecimal("500.00"), BigDecimal("20.00"), BigDecimal("5"), 1_000L, 2_000L,
    )

    private fun seed(vararg contracts: Contract) {
        val storage = ContractStorage(contractFile, logger)
        contracts.forEach(storage::put)
        storage.save()
    }

    private fun storage(): ContractStorage = ContractStorage(contractFile, logger).apply { load() }

    private fun yaml(file: File): YamlConfiguration = YamlConfiguration.loadConfiguration(file)

    private fun edit(change: (YamlConfiguration) -> Unit) {
        val yaml = yaml(contractFile)
        change(yaml)
        yaml.save(contractFile)
    }
}
