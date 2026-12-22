package org.cubexmc.metro.model

import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Minecart
import org.bukkit.entity.Mob
import org.cubexmc.metro.Metro
import org.cubexmc.metro.physics.CartObservation
import org.cubexmc.metro.runtime.ServiceRuntime
import org.cubexmc.metro.util.SchedulerUtil
import org.cubexmc.metro.util.VersionUtil
import org.bukkit.NamespacedKey
import org.bukkit.persistence.PersistentDataType
import org.cubexmc.metro.physics.MountedEntityTeleport

/**
 * Manages visual entity models that replace minecart appearance.
 *
 * When enabled, each minecart gets an invisible-but-visible-model living entity
 * that is synchronized to the minecart's position every tick. The minecart itself
 * is hidden from players. Players interact with (ride) the visual entity instead
 * of the minecart, enabling multi-passenger support.
 */
class EntityModelController(
    private val plugin: Metro,
    private val runtime: ServiceRuntime = ServiceRuntime.synchronous(),
) {
    private val cartToModel: MutableMap<UUID, LivingEntity> = ConcurrentHashMap()
    private val modelToCart: MutableMap<UUID, Minecart> = ConcurrentHashMap()
    private val cartModelType: MutableMap<UUID, String> = ConcurrentHashMap()
    private val pendingMoves = ConcurrentHashMap<UUID, Any>()
    private val modelKey = NamespacedKey(plugin, "visual-model")

    private var offsetY = 0.0
    private var multiPassenger = false
    private var defaultEntityTypeRaw = ""
    private var lastWarnedInvalidType: String? = null
    private var displayConfig = EntityDisplayConfig.empty()

    /**
     * Reload settings from config. Should be called after config load.
     */
    fun reload() {
        offsetY = plugin.config.getDouble("entity-model.offset-y", 0.0)
        multiPassenger = plugin.config.getBoolean("entity-model.multi-passenger", false)
        defaultEntityTypeRaw = resolveDefaultEntityTypeRaw(plugin.entityTypeOverride, plugin.leashMobTypeRaw)
        lastWarnedInvalidType = null
        displayConfig = EntityDisplayConfig.load(File(plugin.dataFolder, "entity.yml"), plugin.logger)
    }

    /**
     * Attach a visual entity model to a minecart using the global entity type.
     * The model entity is spawned at the minecart's location.
     */
    fun attachModel(cart: Minecart?) {
        attachModel(cart, null)
    }

    /**
     * Attach a visual entity model to a minecart with an optional per-line entity type override.
     * The model entity is spawned at the minecart's location.
     *
     * @param cart the minecart to attach a model to
     * @param entityTypeOverride if non-null, use this entity type instead of the global config
     */
    fun attachModel(cart: Minecart?, entityTypeOverride: String?) {
        if (cart == null) {
            return
        }
        plugin.debug("service_spawn", "attachModel request cart=${cart.uniqueId} override=$entityTypeOverride folia=${runtime.isFolia}")
        if (runtime.isFolia && !runtime.owns(cart)) {
            // Spawning a model is only legal in the region owning the cart's chunk.
            runtime.onEntity(cart, Runnable { attachModelNow(cart, entityTypeOverride) })
            return
        }
        attachModelNow(cart, entityTypeOverride)
    }

    private fun attachModelNow(cart: Minecart?, entityTypeOverride: String?) {
        if (cart == null || cart.isDead) {
            return
        }

        val typeRaw = resolveEntityTypeRaw(entityTypeOverride, defaultEntityTypeRaw)
        val entityType = parseEntityType(typeRaw)
        if (entityType == null) {
            warnInvalidEntityType(typeRaw)
            return
        }
        if (cartToModel.containsKey(cart.uniqueId)) {
            return
        }

        val settings = displayConfig.settingsFor(typeRaw)
        val modelOffsetY = settings.offsetY ?: offsetY
        val spawnLoc = cart.location.clone().add(0.0, modelOffsetY, 0.0)

        @Suppress("UNCHECKED_CAST")
        val entityClass = entityType.entityClass as Class<out LivingEntity>
        val world = spawnLoc.world ?: throw NullPointerException("world")
        val model = world.spawn(spawnLoc, entityClass) { entity ->
            entity.isInvisible = false
            entity.isSilent = true
            entity.isInvulnerable = true
            entity.setGravity(false)
            entity.isCollidable = false
            entity.customName = cart.customName
            entity.isCustomNameVisible = cart.isCustomNameVisible
            entity.persistentDataContainer.set(modelKey, PersistentDataType.STRING, cart.uniqueId.toString())
            if (entity is Mob) {
                entity.setAI(false)
            }
        }
        try { displayConfig.applyProperties(model, settings) }
        catch (ex: Exception) { model.remove(); throw ex }

        model.removeWhenFarAway = false

        plugin.debug(
            "service_spawn",
            "attached model ${model.uniqueId} type=$typeRaw to cart ${cart.uniqueId} at " +
                "${spawnLoc.world?.name}:${spawnLoc.blockX},${spawnLoc.blockY},${spawnLoc.blockZ}",
        )

        cartToModel[cart.uniqueId] = model
        modelToCart[model.uniqueId] = cart
        cartModelType[cart.uniqueId] = typeRaw

        makeCartInvisible(cart)
    }

    /**
     * Synchronize the visual entity's position to its minecart.
     * Called every tick for each cart in the consist.
     */
    fun syncPosition(cart: Minecart?) {
        syncPosition(cart, null)
    }

    /**
     * Folia-aware position sync. Paper keeps the historical synchronous body. On Folia
     * the caller (train thread) supplies the observed cart pose and the teleport itself is
     * queued on the model entity's owning region; no cart entity is read from there.
     */
    internal fun syncPosition(cart: Minecart?, observation: CartObservation?) {
        if (!runtime.isFolia) {
            syncPositionNow(cart)
            return
        }
        if (cart == null || observation == null) return
        val model = cartToModel[cart.uniqueId] ?: return
        val typeRaw = cartModelType[cart.uniqueId] ?: return
        val settings = displayConfig.settingsFor(typeRaw)
        val modelOffsetY = settings.offsetY ?: offsetY
        val target = observation.location().apply {
            add(0.0, modelOffsetY, 0.0)
            yaw = observation.yaw
            pitch = observation.pitch
        }
        runtime.onEntity(model, Runnable { syncModelNow(cart, model, target) })
    }

    private fun syncPositionNow(cart: Minecart?) {
        if (cart == null || cart.isDead) {
            cleanupModel(cart)
            return
        }
        val model = cartToModel[cart.uniqueId]
        if (model == null || model.isDead) {
            cartToModel.remove(cart.uniqueId)
            if (model != null) {
                modelToCart.remove(model.uniqueId)
            }
            cartModelType.remove(cart.uniqueId)
            return
        }

        val modelType: EntityType? = model.type
        val typeRaw = modelType?.name
        val settings = displayConfig.settingsFor(typeRaw)
        val modelOffsetY = settings.offsetY ?: offsetY
        val target = cart.location.clone().add(0.0, modelOffsetY, 0.0)
        target.yaw = cart.location.yaw
        target.pitch = cart.location.pitch

        val current = model.location
        if (current.world == target.world && current.distanceSquared(target) < 1e-8 &&
            kotlin.math.abs(current.yaw - target.yaw) < 0.01f &&
            kotlin.math.abs(current.pitch - target.pitch) < 0.01f) return

        val token = Any()
        if (pendingMoves.putIfAbsent(model.uniqueId, token) != null) return
        val train = plugin.lineServiceManager?.getTrainByMinecart(cart.uniqueId)
        val transfer = if (!VersionUtil.isFolia()) {
            java.util.concurrent.CompletableFuture.completedFuture(MountedEntityTeleport.move(model, target, train))
        } else SchedulerUtil.teleportEntity(model, target)
        transfer.whenComplete { success, failure ->
            if (pendingMoves.remove(model.uniqueId, token) && (failure != null || success != true)) {
                plugin.taskScheduler.runAtEntityLater(cart, Runnable {
                    if (cartToModel[cart.uniqueId] === model) {
                        plugin.logger.warning("Visual model transfer failed for cart ${cart.uniqueId}; retiring train")
                        train?.finishImmediately()
                        removeModel(cart)
                    }
                }, 1L)
            }
        }
    }

    /** Executes on the model entity's owning region thread on Folia. */
    private fun syncModelNow(cart: Minecart, model: LivingEntity, target: Location) {
        if (!model.isValid || model.isDead) {
            cartToModel.remove(cart.uniqueId)
            modelToCart.remove(model.uniqueId)
            cartModelType.remove(cart.uniqueId)
            return
        }
        val current = model.location
        if (current.world == target.world && current.distanceSquared(target) < 1e-8 &&
            kotlin.math.abs(current.yaw - target.yaw) < 0.01f &&
            kotlin.math.abs(current.pitch - target.pitch) < 0.01f) return

        val token = Any()
        if (pendingMoves.putIfAbsent(model.uniqueId, token) != null) return
        val train = plugin.lineServiceManager?.getTrainByMinecart(cart.uniqueId)
        // We are already on the model's owning thread, so the entity-scheduler based
        // FoliaLib teleport is safe here.
        val transfer = SchedulerUtil.teleportEntity(model, target)
        transfer.whenComplete { success, failure ->
            if (pendingMoves.remove(model.uniqueId, token) && (failure != null || success != true)) {
                runtime.onEntity(cart, Runnable {
                    if (cartToModel[cart.uniqueId] === model) {
                        plugin.logger.warning("Visual model transfer failed for cart ${cart.uniqueId}; retiring train")
                        train?.finishImmediately()
                        removeModel(cart)
                    }
                })
            }
        }
    }

    /**
     * Destination for a model teleport, computed from configuration only (no entity
     * access). Used by the Folia portal handoff, which must not read the source model.
     */
    fun modelTargetFor(cart: Minecart?, cartTarget: Location): Location? {
        if (cart == null) return null
        if (!cartToModel.containsKey(cart.uniqueId)) return null
        val typeRaw = cartModelType[cart.uniqueId] ?: return null
        val settings = displayConfig.settingsFor(typeRaw)
        return cartTarget.clone().add(0.0, settings.offsetY ?: offsetY, 0.0)
    }

    /**
     * Remove the visual entity model for a given minecart.
     *
     * On Folia the model removal is queued on the model's region and visibility is
     * restored on the cart's region; Paper keeps the synchronous body.
     */
    fun removeModel(cart: Minecart?) {
        if (!runtime.isFolia) {
            cleanupModel(cart)
            makeCartVisible(cart)
            return
        }
        if (cart == null) return
        val model = cartToModel[cart.uniqueId]
        if (model != null) {
            runtime.onEntity(model, Runnable { cleanupModel(cart, model) })
        }
        runtime.onEntity(cart, Runnable { makeCartVisible(cart) })
    }

    /**
     * Get the visual entity associated with a minecart.
     */
    fun getModelEntity(cart: Minecart?): LivingEntity? =
        cart?.let { cartToModel[it.uniqueId] }

    /**
     * Get the minecart associated with a visual entity (by UUID).
     */
    fun getCartByModelEntity(modelEntityId: UUID): Minecart? = modelToCart[modelEntityId]

    /**
     * Check if a given entity UUID corresponds to a Railway visual model entity.
     */
    fun isModelEntity(entityId: UUID): Boolean = modelToCart.containsKey(entityId)

    /**
     * Check if multi-passenger mode is enabled.
     */
    fun isMultiPassenger(): Boolean = multiPassenger

    fun getDefaultEntityTypeRaw(): String = defaultEntityTypeRaw

    fun getRecommendedSpacing(raw: String?, fallbackSpacing: Double): Double {
        val settings = displayConfig.settingsFor(raw)
        val spacing = settings.spacing
        if (spacing != null && spacing.isFinite() && spacing > 0) {
            return spacing
        }
        return recommendedSpacing(raw, fallbackSpacing)
    }

    /**
     * Hide a minecart from players by making it invisible.
     */
    fun makeCartInvisible(cart: Minecart?) {
        if (cart == null || cart.isDead) {
            return
        }
        cart.isSilent = true
        invokeBooleanSetter(cart, "setVisibleByDefault", false)
        try {
            cart.javaClass.getMethod("setInvisible", java.lang.Boolean.TYPE).invoke(cart, true)
        } catch (_: Exception) {
            // setInvisible may not be fully effective for minecarts on some versions
        }
    }

    /**
     * Restore minecart visibility (e.g., during cleanup).
     */
    fun makeCartVisible(cart: Minecart?) {
        if (cart == null || cart.isDead) {
            return
        }
        cart.isSilent = false
        invokeBooleanSetter(cart, "setVisibleByDefault", true)
        invokeBooleanSetter(cart, "setInvisible", false)
    }

    /**
     * Remove all tracked model entities. Called on plugin disable.
     */
    fun shutdown() {
        if (!runtime.isFolia) {
            for (cart in ArrayList(modelToCart.values)) removeModel(cart)
            pendingMoves.clear()
            return
        }
        for ((cartId, model) in ArrayList(cartToModel.entries)) {
            runtime.onEntity(model, Runnable { cleanupModelById(cartId, model) })
        }
        pendingMoves.clear()
    }

    private fun cleanupModel(cart: Minecart?) {
        if (cart == null) {
            return
        }
        cleanupModelById(cart.uniqueId, cartToModel[cart.uniqueId])
    }

    /** Removes a known model; on Folia this runs on the model entity's owning thread. */
    private fun cleanupModel(cart: Minecart, expectedModel: LivingEntity) {
        if (cartToModel[cart.uniqueId] !== expectedModel) {
            return
        }
        cleanupModelById(cart.uniqueId, expectedModel)
    }

    private fun cleanupModelById(cartId: UUID, model: LivingEntity?) {
        cartModelType.remove(cartId)
        if (model == null) {
            cartToModel.remove(cartId)
            return
        }
        cartToModel.remove(cartId)
        pendingMoves.remove(model.uniqueId)
        modelToCart.remove(model.uniqueId)
        if (!model.isDead) {
            for (passenger in ArrayList(model.passengers)) {
                passenger.leaveVehicle()
            }
            model.remove()
        }
    }

    private fun warnInvalidEntityType(typeRaw: String?) {
        val display = typeRaw ?: ""
        if (display == lastWarnedInvalidType) {
            return
        }
        lastWarnedInvalidType = display
        plugin.logger.warning("EntityModel: invalid entity type '$display', skipping model attach")
    }

    private fun invokeBooleanSetter(cart: Minecart, methodName: String, value: Boolean) {
        try {
            cart.javaClass.getMethod(methodName, java.lang.Boolean.TYPE).invoke(cart, value)
        } catch (_: Exception) {
            // Optional server API.
        }
    }

    companion object {
        const val MINECART_ENTITY_TYPE: String = "MINECART"
        private const val DEFAULT_ENTITY_TYPE: String = "PIG"
        private const val MIN_ENTITY_MODEL_SPACING: Double = 0.8
        private const val ENTITY_MODEL_SPACING_PADDING: Double = 0.6

        @JvmStatic
        fun resolveEntityTypeRaw(preferredRaw: String?, fallbackRaw: String?): String =
            when {
                hasText(preferredRaw) -> preferredRaw.orEmpty().trim()
                hasText(fallbackRaw) -> fallbackRaw.orEmpty().trim()
                else -> ""
            }

        @JvmStatic
        fun resolveDefaultEntityTypeRaw(overrideRaw: String?, leashMobTypeRaw: String?): String {
            if (hasText(overrideRaw)) {
                return overrideRaw.orEmpty().trim()
            }
            val inherited = resolveEntityTypeRaw(null, leashMobTypeRaw)
            return if (parseEntityType(inherited) != null) inherited else DEFAULT_ENTITY_TYPE
        }

        @JvmStatic
        fun normalizeLineEntityType(raw: String?): String? {
            val normalized = normalizeConfiguredEntityName(raw) ?: return null
            if (normalized == MINECART_ENTITY_TYPE || normalized == "CART") {
                return MINECART_ENTITY_TYPE
            }
            return parseEntityType(normalized)?.name
        }

        @JvmStatic
        fun usesVisualEntity(raw: String?): Boolean {
            val normalized = normalizeLineEntityType(raw)
            return normalized != null && normalized != MINECART_ENTITY_TYPE
        }

        @JvmStatic
        fun recommendedSpacing(raw: String?, fallbackSpacing: Double): Double {
            val normalized = normalizeLineEntityType(raw)
            val fallback =
                if (fallbackSpacing.isFinite() && fallbackSpacing > 0) {
                    fallbackSpacing
                } else {
                    MIN_ENTITY_MODEL_SPACING
                }
            if (normalized == null || normalized == MINECART_ENTITY_TYPE) {
                return fallback
            }
            return maxOf(
                fallback,
                maxOf(MIN_ENTITY_MODEL_SPACING, estimatedEntitySpacing(normalized) + ENTITY_MODEL_SPACING_PADDING),
            )
        }

        @JvmStatic
        fun suggestedEntityTypeNames(): List<String> {
            val suggestions = ArrayList<String>()
            suggestions.add(MINECART_ENTITY_TYPE.lowercase(Locale.ROOT))
            for (type in EntityType.values()) {
                if (type.isAlive && type.entityClass != null) {
                    suggestions.add(type.name.lowercase(Locale.ROOT))
                }
            }
            suggestions.sort()
            return suggestions
        }

        private fun hasText(raw: String?): Boolean = raw != null && raw.trim().isNotEmpty()

        @JvmStatic
        fun parseEntityType(raw: String?): EntityType? {
            val normalized = normalizeConfiguredEntityName(raw) ?: return null
            return try {
                val type = EntityType.valueOf(normalized)
                if (!type.isAlive || type.entityClass == null) null else type
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        @JvmStatic
        fun normalizeConfiguredEntityName(raw: String?): String? {
            if (!hasText(raw)) {
                return null
            }
            var normalized = raw.orEmpty().trim()
            val namespacedSeparator = normalized.indexOf(':')
            if (namespacedSeparator >= 0 && namespacedSeparator + 1 < normalized.length) {
                normalized = normalized.substring(namespacedSeparator + 1)
            }
            normalized = normalized
                .replace('-', '_')
                .replace(' ', '_')
                .uppercase(Locale.ROOT)
            return normalized.ifEmpty { null }
        }

        private fun estimatedEntitySpacing(normalizedEntityType: String): Double =
            when (normalizedEntityType) {
                "RABBIT", "CHICKEN", "ALLAY", "BAT", "BEE", "ENDERMITE", "SILVERFISH",
                "TROPICAL_FISH", "COD", "SALMON", "PUFFERFISH",
                -> 1.0

                "CAT", "OCELOT", "FOX", "WOLF", "PIG", "SHEEP", "GOAT", "VILLAGER",
                "WANDERING_TRADER",
                -> 1.4

                "HORSE", "DONKEY", "MULE", "SKELETON_HORSE", "ZOMBIE_HORSE", "LLAMA",
                "TRADER_LLAMA", "CAMEL",
                -> 2.0

                "POLAR_BEAR", "PANDA", "HOGLIN", "ZOGLIN", "RAVAGER", "SNIFFER" -> 2.7
                "IRON_GOLEM", "WARDEN" -> 2.2
                "GHAST" -> 4.5
                "ENDER_DRAGON" -> 16.0
                else -> 1.6
            }
    }
}
