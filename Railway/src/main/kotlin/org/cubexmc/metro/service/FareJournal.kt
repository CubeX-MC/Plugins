package org.cubexmc.metro.service

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.*
import java.util.UUID

/** Durable intent/result records. Pending/unknown operations are never replayed automatically. */
class FareJournal @JvmOverloads constructor(private val file: File? = null) {
    data class Entry(val operation: UUID, val player: UUID?, val owner: UUID?, val amount: Double, val stage: String)
    private val entries = HashMap<UUID, Entry>()
    private val unresolvedByPlayer = HashMap<UUID, MutableSet<UUID>>()
    init {
        if (file != null && file.exists()) {
            for (line in file.readLines(Charsets.UTF_8)) {
                val fields = line.split('\t')
                require(fields.size == 5) { "Malformed fare journal; refusing to forget unresolved payments" }
                val operation = UUID.fromString(fields[0])
                val player = fields[1].takeUnless { it == "-" }?.let { UUID.fromString(it) }
                val owner = fields[2].takeUnless { it == "-" }?.let { UUID.fromString(it) }
                val amount = fields[3].toDouble()
                require(amount.isFinite() && amount > 0.0) { "Invalid amount in fare journal" }
                updateEntry(Entry(operation, player, owner, amount, fields[4]))
            }
        }
    }

    @Synchronized
    fun record(operation: UUID, player: UUID?, owner: UUID?, amount: Double, stage: String) {
        require(amount.isFinite() && amount > 0 && stage.matches(Regex("[A-Z_]+"))) { "Invalid fare journal entry" }
        val entry = Entry(operation, player, owner, amount, stage)
        if (file != null) {
            file.parentFile?.mkdirs()
            val row = "$operation\t${player ?: "-"}\t${owner ?: "-"}\t$amount\t$stage\n"
            FileChannel.open(file.toPath(), CREATE, WRITE, APPEND).use { channel ->
                val bytes = ByteBuffer.wrap(row.toByteArray(Charsets.UTF_8))
                while (bytes.hasRemaining()) channel.write(bytes)
                channel.force(true)
            }
        }
        updateEntry(entry)
    }

    @Synchronized
    fun hasUnresolved(player: UUID?): Boolean = player != null && !unresolvedByPlayer[player].isNullOrEmpty()

    @Synchronized
    fun get(operation: UUID): Entry? = entries[operation]

    private fun updateEntry(entry: Entry) {
        entries.put(entry.operation, entry)?.player?.let { previous ->
            unresolvedByPlayer[previous]?.remove(entry.operation)
            if (unresolvedByPlayer[previous].isNullOrEmpty()) unresolvedByPlayer.remove(previous)
        }
        if (entry.player != null && entry.stage !in setOf("PAID", "DESTROYED", "DECLINED", "REFUNDED"))
            unresolvedByPlayer.getOrPut(entry.player) { HashSet() }.add(entry.operation)
    }
}
