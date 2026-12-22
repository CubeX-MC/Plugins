package org.cubexmc.metro.physics

import java.util.Locale
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.persistence.PersistentDataType
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Minecart
import org.bukkit.entity.Mob
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.SchedulerUtil
import kotlin.math.max
import kotlin.math.min

/** Manages invisible leashable entities between cars for visual coupling. */
open class LeashCoupler(
    private val plugin: Metro,
    private val train: TrainInstance,
) {

    private val dummies = HashMap<Int, LivingEntity>()
    private val pendingMoves = java.util.concurrent.ConcurrentHashMap.newKeySet<java.util.UUID>()
    private val dummyKey = NamespacedKey(plugin, "leash-dummy")
    @Volatile private var generation = 0L
    private var offsetY = plugin.leashOffsetY

    open fun start() {
        cleanup()
        val cars = train.consist.getCars()
        if (cars.size < 2) {
            return
        }

        val type = parseEntityType(plugin.leashMobTypeRaw)
        if (type == null || type.entityClass == null || !Mob::class.java.isAssignableFrom(type.entityClass)) {
            plugin.logger.warning("Leashed visual coupling disabled: '${plugin.leashMobTypeRaw}' is not a spawnable mob")
            return
        }

        for (index in 1 until cars.size) {
            val previous = cartOrNull(cars, index - 1)
            val current = cartOrNull(cars, index)
            if (previous == null || current == null || previous.isDead || current.isDead) {
                continue
            }

            val base = midpoint(previous.location, current.location)?.add(0.0, offsetY, 0.0) ?: continue
            if (train.isFoliaRuntime() && !train.ownsLocation(base)) {
                plugin.logger.warning(
                    "Leashed visual coupling disabled for ${train.id}: a link dummy would leave the owning region",
                )
                cleanup()
                return
            }
            val world = base.world ?: throw NullPointerException("world")
            val entityClass = type.entityClass?.asSubclass(LivingEntity::class.java)
                ?: throw NullPointerException("entity class")
            val dummy = try { world.spawn(base, entityClass) { entity ->
                entity.isInvisible = true
                entity.isSilent = true
                entity.isInvulnerable = true
                entity.setGravity(false)
                entity.isCollidable = false
                if (entity is Mob) {
                    entity.setAI(false)
                }
                entity.persistentDataContainer.set(dummyKey, PersistentDataType.STRING, train.id.toString())
                entity.removeWhenFarAway = false
            } } catch (ex: Exception) {
                plugin.logger.warning("Cannot spawn leash visual for ${train.id}: ${ex.message}")
                cleanup()
                return
            }
            // Set leash holder to previous cart (visual rope between previous and dummy)
            try {
                if (!dummy.setLeashHolder(previous)) {
                    dummy.remove()
                    plugin.logger.warning("Leash holder rejected for ${train.id}; removing visual coupling")
                    cleanup()
                    return
                }
            } catch (ex: Exception) {
                dummy.remove()
                plugin.logger.warning("Leash holder failed for ${train.id}: ${ex.message}")
                cleanup()
                return
            }
            dummies[index - 1] = dummy
        }
    }

    open fun update() {
        if (train.isFoliaRuntime()) {
            updateOnFolia()
            return
        }
        val cars = train.consist.getCars()
        if (dummies.isEmpty() || cars.size < 2) {
            return
        }
        for (index in ArrayList(dummies.keys)) {
            val dummy = dummyOrNull(index)
            val previous = cartOrNull(cars, index)
            val current = cartOrNull(cars, index + 1)
            if (dummy == null || dummy.isDead || previous == null || current == null ||
                previous.isDead || current.isDead
            ) {
                continue
            }
            val target = midpoint(previous.location, current.location)?.add(0.0, offsetY, 0.0) ?: run { cleanup(); return }
            if (!pendingMoves.add(dummy.uniqueId)) continue
            val moveGeneration = generation
            try {
                SchedulerUtil.teleportEntity(dummy, target).whenComplete { success, failure ->
                    pendingMoves.remove(dummy.uniqueId)
                    if (moveGeneration == generation && (failure != null || success != true)) {
                        plugin.taskScheduler.runAtEntityLater(dummy, Runnable {
                            if (moveGeneration == generation) {
                                dummies.remove(index, dummy)
                                dummy.remove()
                                plugin.logger.warning("Leash visual movement failed for ${train.id}")
                            }
                        }, 1L)
                    }
                }
            } catch (ex: Exception) {
                pendingMoves.remove(dummy.uniqueId)
                cleanup()
                plugin.logger.warning("Leash visual movement failed for ${train.id}: ${ex.message}")
                return
            }
            // Ensure leash is still tied to previous
            if (!dummy.isLeashed || dummy.leashHolder !== previous) {
                try {
                    if (!dummy.setLeashHolder(previous)) { cleanup(); return }
                } catch (_: Exception) {
                    cleanup(); return
                }
            }
        }
    }

    /**
     * Folia path: cart poses come from the train thread's observations; the dummy itself is
     * teleported/leashed on its own region thread. No cart entity is read from here.
     */
    private fun updateOnFolia() {
        val cars = train.consist.getCars()
        if (dummies.isEmpty() || cars.size < 2) {
            return
        }
        for (index in ArrayList(dummies.keys)) {
            val dummy = dummyOrNull(index) ?: continue
            val previous = cartOrNull(cars, index) ?: continue
            val current = cartOrNull(cars, index + 1) ?: continue
            val previousObservation = train.observationFor(previous) ?: continue
            val currentObservation = train.observationFor(current) ?: continue
            if (previousObservation.dead || currentObservation.dead) continue
            val target = midpoint(previousObservation.location(), currentObservation.location())
                ?.add(0.0, offsetY, 0.0) ?: continue
            if (!pendingMoves.add(dummy.uniqueId)) continue
            val moveGeneration = generation
            try {
                plugin.taskScheduler.runAtEntity(dummy, Runnable {
                    if (moveGeneration != generation || !dummy.isValid || dummy.isDead) {
                        pendingMoves.remove(dummy.uniqueId)
                        return@Runnable
                    }
                    try {
                        SchedulerUtil.teleportEntity(dummy, target).whenComplete { success, failure ->
                            pendingMoves.remove(dummy.uniqueId)
                            if (moveGeneration == generation && (failure != null || success != true)) {
                                plugin.taskScheduler.runAtEntityLater(dummy, Runnable {
                                    if (moveGeneration == generation) {
                                        dummies.remove(index, dummy)
                                        dummy.remove()
                                        plugin.logger.warning("Leash visual movement failed for ${train.id}")
                                    }
                                }, 1L)
                            }
                        }
                        // The leash holder is a cart of the same consist; when the consist
                        // straddles regions this ownership-sensitive call fails closed.
                        if (!dummy.isLeashed || dummy.leashHolder !== previous) {
                            if (!dummy.setLeashHolder(previous)) {
                                pendingMoves.remove(dummy.uniqueId)
                                cleanup()
                            }
                        }
                    } catch (ex: Exception) {
                        pendingMoves.remove(dummy.uniqueId)
                        cleanup()
                        plugin.logger.warning("Leash visual movement failed for ${train.id}: ${ex.message}")
                    }
                })
            } catch (ex: Exception) {
                pendingMoves.remove(dummy.uniqueId)
                cleanup()
                plugin.logger.warning("Leash visual movement failed for ${train.id}: ${ex.message}")
                return
            }
        }
    }

    open fun cleanup() {
        generation++
        pendingMoves.clear()
        if (train.isFoliaRuntime()) {
            // Removal has to run on each dummy's owning region; the map is cleared now so
            // late callbacks observe a closed generation and cannot resurrect a dummy.
            for (entity in ArrayList(dummies.values)) {
                plugin.taskScheduler.runAtEntity(entity, Runnable {
                    if (!entity.isDead) {
                        try {
                            entity.setLeashHolder(null)
                        } catch (_: Throwable) {
                            // Removal below still cleans up the visual dummy.
                        }
                        entity.remove()
                    }
                })
            }
            dummies.clear()
            return
        }
        for (entity in ArrayList(dummies.values)) {
            val leashEntity: LivingEntity? = entity
            if (leashEntity != null && !leashEntity.isDead) {
                try {
                    leashEntity.setLeashHolder(null)
                } catch (_: Throwable) {
                    // Removal below still cleans up the visual dummy.
                }
                leashEntity.remove()
            }
        }
        dummies.clear()
    }

    /** Preserve the old Java implementation's defensive null checks for list elements. */
    private fun cartOrNull(cars: List<Minecart>, index: Int): Minecart? = cars.getOrNull(index)

    /** Preserve the old Java implementation's defensive null check for dummy list elements. */
    private fun dummyOrNull(index: Int): LivingEntity? = dummies[index]

    companion object {
        @JvmStatic
        private fun midpoint(first: Location?, second: Location?): Location? {
            if (first == null) {
                return second
            }
            if (second == null) {
                return first
            }
            if (first.world != second.world) return null
            val firstVector = first.toVector()
            val secondVector = second.toVector()
            val midpoint: Vector = firstVector.clone().add(secondVector).multiply(0.5)
            return Location(first.world, midpoint.x, midpoint.y, midpoint.z)
        }

        @JvmStatic
        private fun parseEntityType(raw: String?): EntityType? {
            if (raw == null) {
                return null
            }
            return try {
                val type = EntityType.valueOf(raw.trim().uppercase(Locale.ROOT))
                if (type.isAlive) type else null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
