package org.cubexmc.metro.listener

import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Entity
import org.bukkit.entity.Minecart
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.persistence.PersistentDataType
import org.cubexmc.metro.Metro
import org.cubexmc.metro.util.VersionUtil

/** Reclaims tagged remnants after a crash when their chunks are safely accessible. */
class RailwayEntityLifecycleListener(private val plugin: Metro) : Listener {
    private val trainKey = NamespacedKey(plugin, "train-id")
    private val modelKey = NamespacedKey(plugin, "visual-model")
    private val leashKey = NamespacedKey(plugin, "leash-dummy")

    @EventHandler
    fun onChunkLoad(event: ChunkLoadEvent) {
        for (entity in event.chunk.entities) {
            if (hasTag(entity)) {
                plugin.taskScheduler.runAtEntityLater(entity, Runnable { reclaim(entity) }, 1L)
            }
        }
    }

    fun reclaimLoadedOnBukkit() {
        if (VersionUtil.isFolia()) return
        for (world in Bukkit.getWorlds()) for (entity in world.entities) if (hasTag(entity)) reclaim(entity)
    }

    private fun hasTag(entity: Entity): Boolean = entity.persistentDataContainer.keys.any {
        it == trainKey || it == modelKey || it == leashKey
    }

    private fun reclaim(entity: Entity) {
        if (entity.isDead) return
        val data = entity.persistentDataContainer
        if (entity is Minecart && data.keys.contains(trainKey) &&
            plugin.lineServiceManager.getTrainByMinecart(entity.uniqueId) != null) return
        if (data.has(modelKey, PersistentDataType.STRING) && plugin.entityModelController?.isModelEntity(entity.uniqueId) == true) return
        val leashTrain = data.get(leashKey, PersistentDataType.STRING)
        if (leashTrain != null && plugin.lineServiceManager.hasTrain(leashTrain)) return
        // A freshly spawned service cart is tagged in its TrainInstance constructor before the
        // service-thread callback registers it with the manager, so a chunk-load reclaim can
        // race the registration (especially on Folia where the registration callback hops to
        // the global service thread). Visual models/leash dummies have the same window. Give
        // all young tagged entities a grace window and re-check instead of reclaiming them out
        // from under an active train; genuine crash remnants are still removed on the retry.
        val isTrainCart = entity is Minecart && data.keys.contains(trainKey)
        val isVisual = data.has(modelKey, PersistentDataType.STRING) ||
            data.has(leashKey, PersistentDataType.STRING)
        if ((isTrainCart || isVisual) && entity.ticksLived < 100) {
            plugin.taskScheduler.runAtEntityLater(entity, Runnable { reclaim(entity) }, 40L)
            return
        }
        try {
            entity.eject()
            entity.remove()
            plugin.logger.info(
                "Reclaimed tagged ${entity.type} remnant ${entity.uniqueId} at " +
                    "${entity.location.world?.name}:${entity.location.blockX}," +
                    "${entity.location.blockY},${entity.location.blockZ} after chunk load",
            )
        } catch (ex: Exception) {
            plugin.logger.warning("Could not reclaim tagged remnant ${entity.uniqueId}: ${ex.message}")
        }
    }
}
