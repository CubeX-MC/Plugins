package org.cubexmc.metro.service

import org.cubexmc.metro.Metro
import java.io.File
import java.util.UUID

/**
 * Small crash-recovery snapshot of where physical trains were when the manager last ran.
 *
 * Folia halts region schedulers before `onDisable`, so the normal in-memory cleanup cannot
 * reach the entities. The snapshot lets the next startup schedule a region-local reclaim at
 * the last known train positions. Paper keeps its historical full-world reclaim; this file is
 * still written so a Folia -> Paper data migration does not leave tagged remnants behind.
 *
 * Format (CSV, one entry per line): `world,dimension-x,dimension-y,dimension-z,uuid-or-empty`.
 */
class LiveTrainRegistry(private val plugin: Metro) {
    private val file = File(plugin.dataFolder, "data/live-carts.csv")

    data class Snapshot(val world: String, val x: Double, val y: Double, val z: Double, val trainId: String?)

    fun write(snapshots: List<Snapshot>) {
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            val body = snapshots.joinToString("\n") { snapshot ->
                "${escape(snapshot.world)},${snapshot.x},${snapshot.y},${snapshot.z},${escape(snapshot.trainId ?: "")}"
            }
            temp.writeText(body + if (body.isEmpty()) "" else "\n")
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (ex: Exception) {
            plugin.logger.warning("Could not persist live train locations: ${ex.message}")
        }
    }

    fun read(): List<Snapshot> {
        if (!file.isFile) return emptyList()
        return try {
            file.readLines().mapNotNull(::parse).filter { it.world.isNotBlank() }
        } catch (ex: Exception) {
            plugin.logger.warning("Could not read live train locations: ${ex.message}")
            emptyList()
        }
    }

    fun clear() {
        try {
            file.delete()
        } catch (ex: Exception) {
            plugin.logger.warning("Could not clear live train locations: ${ex.message}")
        }
    }

    fun file(): File = file

    private fun parse(line: String): Snapshot? {
        val parts = line.split(',')
        if (parts.size < 4) return null
        return try {
            Snapshot(
                world = unescape(parts[0]),
                x = parts[1].toDouble(),
                y = parts[2].toDouble(),
                z = parts[3].toDouble(),
                trainId = parts.getOrNull(4)?.let(::unescape)?.takeIf { it.isNotBlank() },
            )
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun escape(value: String): String = value.replace("%", "%25").replace(",", "%2C")

    private fun unescape(value: String): String = value.replace("%2C", ",").replace("%25", "%")

    companion object {
        @JvmStatic
        fun snapshot(worldName: String, x: Double, y: Double, z: Double, trainId: UUID?): Snapshot =
            Snapshot(worldName, x, y, z, trainId?.toString())
    }
}
