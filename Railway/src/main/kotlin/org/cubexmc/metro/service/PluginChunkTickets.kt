package org.cubexmc.metro.service

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.Bukkit
import org.cubexmc.metro.Metro
import org.cubexmc.metro.util.VersionUtil
import java.util.UUID

/** Shared plugin tickets; a train releases only its own references, never another force-load. */
class PluginChunkTickets(private val plugin: Metro) {
    data class Key(val world: World, val x: Int, val z: Int) {
        private val worldId: UUID? = world.uid
        override fun equals(other: Any?): Boolean = other is Key && x == other.x && z == other.z &&
            if (worldId != null && other.worldId != null) worldId == other.worldId else world === other.world
        override fun hashCode(): Int = 31 * (31 * (worldId?.hashCode() ?: System.identityHashCode(world)) + x) + z
    }
    private val owners = HashMap<Key, MutableSet<UUID>>()
    private val active = HashSet<Key>()
    private val pending = HashSet<Key>()
    @Volatile
    private var closed = false

    @Synchronized
    fun acquire(trainId: UUID, key: Key) {
        if (closed) return
        owners.getOrPut(key) { HashSet() }.add(trainId)
        if (!active.contains(key)) synchronizeTicket(key)
    }
    @Synchronized
    fun release(trainId: UUID, key: Key) {
        if (closed) return
        val references = owners[key] ?: return
        if (!references.remove(trainId)) return
        if (references.isEmpty()) owners.remove(key)
        synchronizeTicket(key)
    }
    private fun synchronizeTicket(key: Key) {
        val center = Location(key.world, key.x * 16.0 + 8, 64.0, key.z * 16.0 + 8)
        val action = Runnable {
            synchronized(this) {
                pending.remove(key)
                try {
                if (!owners[key].isNullOrEmpty()) {
                    if (!active.contains(key)) {
                        // false means this plugin's ticket already exists, not failure.
                        key.world.addPluginChunkTicket(key.x, key.z, plugin)
                        active.add(key)
                    }
                } else if (active.contains(key)) {
                    key.world.removePluginChunkTicket(key.x, key.z, plugin)
                    active.remove(key)
                }
                } catch (ex: Exception) {
                    plugin.logger.warning("Chunk ticket operation failed at ${key.world.name}:${key.x},${key.z}: ${ex.message}")
                }
            }
        }
        val primary = try { Bukkit.isPrimaryThread() } catch (_: NullPointerException) { false }
        if (!VersionUtil.isFolia() && primary) action.run()
        else if (pending.add(key)) {
            try { plugin.taskScheduler.runAtLocation(center, action) }
            catch (ex: Exception) { pending.remove(key); throw ex }
        }
    }

    @Synchronized
    fun debugSnapshot(): String {
        val references = owners.values.sumOf { it.size }
        return "owners=${owners.size} references=$references active=${active.size} " +
            "pending=${pending.size} closed=$closed"
    }

    /**
     * Releases this plugin's ticket references.
     *
     * Paper/Bukkit runs the removals through the region scheduler as before. Folia halts
     * its region schedulers *before* `onDisable`, so queued removals would never run; in
     * that case the owner/active bookkeeping is dropped here and the outstanding count is
     * logged for the operator. The plugin chunk tickets themselves die with the world.
     */
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        val keys = HashSet(active) + owners.keys
        owners.clear()
        if (VersionUtil.isFolia()) {
            plugin.logger.info(
                "Dropping ${keys.size} Railway chunk-ticket reference(s) during Folia shutdown; " +
                    "region schedulers halt before onDisable.",
            )
            active.clear()
            pending.clear()
            return
        }
        for (key in keys) synchronizeTicket(key)
    }
}
