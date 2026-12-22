package org.cubexmc.contract.storage

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.model.LoanTransfer
import org.cubexmc.core.Reloadable
import org.cubexmc.core.Terminable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Permanent operation receipts; strict load and atomic phase changes, without stale backup recovery. */
class LoanTransferStore(private val file: File) : Reloadable, Terminable {
    private val transfers = LinkedHashMap<String, LoanTransfer>()
    private var loaded = false
    private var writable = true
    constructor(plugin: ContractPlugin) : this(File(plugin.dataFolder, "loan-transfers.yml"))

    @Synchronized
    fun load() {
        loaded = true
        writable = false
        val next = LinkedHashMap<String, LoanTransfer>()
        if (file.exists()) {
            val yaml = YamlConfiguration().also { it.load(file) }
            require(yaml["version"]?.toString() == "1") { "Unsupported loan transfer format" }
            val root = requireNotNull(yaml.getConfigurationSection("transfers"))
            for (id in root.getKeys(false)) {
                val row = requireNotNull(root.getConfigurationSection(id))
                val transfer = LoanTransfer.fromMap(row.getValues(false))
                require(id == transfer.id && next.put(id, transfer) == null) { "Invalid loan transfer identity" }
            }
        }
        transfers.clear()
        transfers.putAll(next)
        writable = true
    }

    @Synchronized fun all(): List<LoanTransfer> {
        if (!loaded) load()
        return transfers.values.toList()
    }
    @Synchronized fun find(id: String): LoanTransfer? = transfers[id]
    @Synchronized fun unresolved(contractId: String): List<LoanTransfer> {
        if (!loaded) load()
        check(writable) { "Loan journal is unreadable; all loan actions remain held" }
        return transfers.values.filter { it.contractId == contractId && it.phase != LoanTransfer.Phase.DONE }
    }

    @Synchronized
    @Throws(IOException::class)
    fun begin(transfer: LoanTransfer): LoanTransfer {
        ensureWritable()
        require(transfer.phase == LoanTransfer.Phase.READY)
        transfers[transfer.id]?.let { existing ->
            require(existing.copyIdentity() == transfer.copyIdentity()) { "Conflicting loan transfer" }
            return existing
        }
        require(unresolved(transfer.contractId).isEmpty()) { "Another loan transfer is unresolved" }
        commit(LinkedHashMap(transfers).also { it[transfer.id] = transfer })
        return transfer
    }

    @Synchronized
    @Throws(IOException::class)
    fun advance(id: String, expected: LoanTransfer.Phase, next: LoanTransfer.Phase, at: Long): LoanTransfer {
        ensureWritable()
        val current = requireNotNull(transfers[id])
        require(current.phase == expected) { "Stale loan transfer phase" }
        val updated = current.advance(next, at)
        commit(LinkedHashMap(transfers).also { it[id] = updated })
        return updated
    }

    private fun LoanTransfer.copyIdentity(): List<Any?> = listOf(contractId, kind, actor, recipient, amount)

    private fun ensureWritable() {
        if (!loaded) {
            try { load() } catch (ex: Exception) { throw IOException("Loan transfers cannot be read safely", ex) }
        }
        if (!writable) throw IOException("Loan transfers are held after a failed load")
    }

    private fun commit(next: LinkedHashMap<String, LoanTransfer>) {
        val yaml = YamlConfiguration()
        yaml["version"] = 1
        val root = yaml.createSection("transfers")
        next.forEach { (id, transfer) -> root.createSection(id, transfer.toMap()) }
        val target = file.toPath().toAbsolutePath()
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, "loan-transfers", ".tmp")
        try {
            yaml.save(temp.toFile())
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
        transfers.clear()
        transfers.putAll(next)
    }

    override fun reload() = load()
    override fun close() { /* Every phase is already synchronous. */ }
}
