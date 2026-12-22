package org.cubexmc.metro.service

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.config.AtomicYamlFiles
import org.cubexmc.core.Reloadable
import org.cubexmc.core.Terminable
import java.io.File
import java.util.UUID

/** Active fare checkpoints, linked to durable payment intents before any withdrawal. */
class JourneyStore(private val file: File) : Reloadable, Terminable {
    data class Checkpoint(
        val journey: UUID, val player: UUID, val line: String, val owner: UUID?,
        val expected: Double, val settled: Double, val distance: Double, val intervals: Int,
        val pendingOperation: UUID? = null, val pendingAmount: Double = 0.0,
        val recovered: Boolean = false,
    )
    private val entries = HashMap<UUID, Checkpoint>()
    private var dirty = false
    private var writesBlocked = false

    @Synchronized fun load() {
        try {
            val yaml = AtomicYamlFiles.read(file)
            if (file.exists()) require(yaml.isInt("schema-version") && yaml.isConfigurationSection("journeys")) {
                "Incomplete journey checkpoint file"
            }
            require(yaml.getInt("schema-version", 1) == 1) { "Unsupported journey checkpoint schema" }
            val loaded = HashMap<UUID, Checkpoint>()
            val root = yaml.getConfigurationSection("journeys")
            for (key in root?.getKeys(false).orEmpty()) {
                val row = requireNotNull(root?.getConfigurationSection(key))
                require(listOf("expected", "settled", "distance", "pending-amount").all { row.get(it) is Number } &&
                    row.isInt("intervals") && row.isBoolean("recovered")) {
                    "Incomplete journey checkpoint $key"
                }
                val entry = Checkpoint(UUID.fromString(key), UUID.fromString(row.getString("player")),
                    requireNotNull(row.getString("line")), row.getString("owner")?.let(UUID::fromString),
                    row.getDouble("expected"), row.getDouble("settled"), row.getDouble("distance"), row.getInt("intervals"),
                    row.getString("pending-operation")?.let(UUID::fromString), row.getDouble("pending-amount"), row.getBoolean("recovered"))
                validate(entry)
                loaded[entry.journey] = entry
            }
            entries.clear(); entries.putAll(loaded)
            dirty = false; writesBlocked = false
        } catch (ex: Exception) { writesBlocked = true; throw ex }
    }

    @Synchronized fun checkpoint(entry: Checkpoint) {
        validate(entry)
        if (entries[entry.journey] != entry) { entries[entry.journey] = entry; dirty = true }
    }

    @Synchronized fun get(journey: UUID): Checkpoint? = entries[journey]

    @Synchronized fun remove(journey: UUID) { if (entries.remove(journey) != null) dirty = true }

    /** Never auto-charge an interrupted ride. Preserve known debt and ambiguous intents for reconciliation. */
    @Synchronized fun recoverInterrupted(journal: FareJournal): Int {
        var recovered = 0
        for (entry in entries.values.toList().filter { !it.recovered }) {
            recover(entry, journal)
            recovered++
        }
        flush()
        return recovered
    }

    /** Closing an unpaid ride preserves debt now, including a provider disabled mid-ride. */
    @Synchronized fun completeUnsettled(entry: Checkpoint, journal: FareJournal) {
        checkpoint(entry)
        recover(entry, journal)
        flush()
    }

    private fun recover(entry: Checkpoint, journal: FareJournal) {
        val pending = entry.pendingOperation?.let(journal::get)
        if (pending != null) require(pending.player == entry.player && pending.owner == entry.owner &&
            kotlin.math.abs(pending.amount - entry.pendingAmount) < 1e-8) { "Journey payment intent does not match checkpoint" }
        val protectedAmount = when (pending?.stage) {
            "PAID", "DESTROYED", "SYSTEM_ROUTING_FAILED", "WITHDRAW_PENDING", "WITHDRAWN",
            "DEPOSIT_PENDING", "REFUND_PENDING", "REVIEW_REQUIRED", "DEBT_DUE" -> entry.pendingAmount
            else -> 0.0
        }
        val due = (entry.expected - entry.settled - protectedAmount).coerceAtLeast(0.0)
        if (due > 1e-9 && journal.get(entry.journey) == null)
            journal.record(entry.journey, entry.player, entry.owner, due, "DEBT_DUE")
        checkpoint(entry.copy(recovered = true))
    }

    @Synchronized fun flush() {
        check(!writesBlocked) { "Refusing to overwrite unreadable journey checkpoints" }
        if (!dirty) return
        val yaml = YamlConfiguration()
        yaml.set("schema-version", 1)
        yaml.createSection("journeys")
        for (entry in entries.values) {
            val row = yaml.createSection("journeys.${entry.journey}")
            row.set("player", entry.player.toString()); row.set("line", entry.line)
            row.set("owner", entry.owner?.toString()); row.set("expected", entry.expected); row.set("settled", entry.settled)
            row.set("distance", entry.distance); row.set("intervals", entry.intervals)
            row.set("pending-operation", entry.pendingOperation?.toString()); row.set("pending-amount", entry.pendingAmount)
            row.set("recovered", entry.recovered)
        }
        AtomicYamlFiles.write(file, yaml)
        dirty = false
    }

    override fun reload() { flush(); load() }
    override fun close() = flush()

    private fun validate(entry: Checkpoint) {
        require(entry.line.isNotBlank() && entry.intervals >= 0 &&
            listOf(entry.expected, entry.settled, entry.distance, entry.pendingAmount).all { it.isFinite() && it >= 0 } &&
            (entry.pendingOperation != null || entry.pendingAmount == 0.0)) { "Invalid journey checkpoint" }
    }
}
