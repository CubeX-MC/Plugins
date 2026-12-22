package org.cubexmc.fawereplace.commands

import java.util.Locale
import org.bukkit.Material
import org.bukkit.command.CommandSender
import org.bukkit.entity.EntityType
import org.cubexmc.fawereplace.FAWEReplace
import org.cubexmc.fawereplace.LanguageManager

/** `/fawereplace addrule | removerule | rules`: edits the rules stored in `rules.yml`. */
class RuleCommands(
    private val plugin: FAWEReplace,
    private val help: FaweCommandHelp,
) {
    private val lang: LanguageManager = plugin.getLanguageManager()

    fun add(sender: CommandSender, args: List<String>) {
        if (args.size != 2) {
            help.sendUsage(sender, "addrule")
            return
        }
        // A name shared by a block and an entity (TNT) means the block, which is what the target is about.
        val origin = blockNamed(args[0])
        val entity = if (origin == null) entityNamed(args[0]) else null
        when {
            origin != null -> addBlock(sender, origin, args[1])
            entity != null -> addEntity(sender, entity, args[1])
            else -> sender.sendMessage(lang.getMessage("rule.invalid_type", "type", args[0]))
        }
    }

    private fun addBlock(sender: CommandSender, origin: Material, targetName: String) {
        val target = blockNamed(targetName)
        if (target == null) {
            sender.sendMessage(lang.getMessage("rule.invalid_material", "material", targetName))
            return
        }
        val rules = blockRules()
        val updated = when {
            rules.any { isFor(it, origin.name) } ->
                rules.map { if (isFor(it, origin.name)) it + ("target" to target.name) else it }
            else -> rules + mapOf("origin" to origin.name, "target" to target.name)
        }
        if (store(sender, "blocks", updated)) sendAdded(sender, origin.name, target.name)
    }

    private fun addEntity(sender: CommandSender, entity: EntityType, targetName: String) {
        if (blockNamed(targetName) != Material.AIR) {
            sender.sendMessage(lang.getMessage("rule.entity_target_error"))
            return
        }
        val entities = plugin.getRulesConfig().getStringList("entities")
        if (entity.name in entities || store(sender, "entities", entities + entity.name)) {
            sendAdded(sender, entity.name, ENTITY_TARGET)
            warnIfEntitiesAreOff(sender)
        }
    }

    private fun sendAdded(sender: CommandSender, origin: String, target: String) {
        sender.sendMessage(lang.getMessage("rule.add_success", "origin", origin, "target", target))
    }

    fun remove(sender: CommandSender, args: List<String>) {
        if (args.size != 1) {
            help.sendUsage(sender, "removerule")
            return
        }
        val origin = (blockNamed(args[0])?.name ?: entityNamed(args[0])?.name ?: args[0]).uppercase(Locale.ROOT)
        val rules = blockRules()
        val entities = plugin.getRulesConfig().getStringList("entities")
        val stored = when {
            rules.any { isFor(it, origin) } -> store(sender, "blocks", rules.filterNot { isFor(it, origin) })
            origin in entities -> store(sender, "entities", entities - origin)
            else -> {
                sender.sendMessage(lang.getMessage("rule.remove_failed", "origin", origin))
                return
            }
        }
        if (stored) sender.sendMessage(lang.getMessage("rule.remove_success", "origin", origin))
    }

    fun list(sender: CommandSender) {
        val blocks = blockRules().ifEmpty { plugin.config.getMapList("blocks") }
        val entities = plugin.getRulesConfig().getStringList("entities")
            .ifEmpty { plugin.config.getStringList("entities.types") }
        if (blocks.isEmpty() && entities.isEmpty()) {
            sender.sendMessage(lang.getMessage("rule.list_empty"))
            return
        }
        sender.sendMessage(lang.getMessage("rule.list_header", "count", (blocks.size + entities.size).toString()))
        val lines = blocks.map { "${it["origin"]}" to "${it["target"]}" } + entities.map { it to ENTITY_TARGET }
        for ((origin, target) in lines) {
            sender.sendMessage(lang.getMessage("rule.list_format", "origin", origin, "target", target))
        }
        if (entities.isNotEmpty()) warnIfEntitiesAreOff(sender)
    }

    private fun warnIfEntitiesAreOff(sender: CommandSender) {
        if (!plugin.isEntityCleanupEnabled()) sender.sendMessage(lang.getMessage("rule.entities_disabled"))
    }

    private fun blockRules(): List<Map<String, Any?>> =
        plugin.getRulesConfig().getMapList("blocks").map { rule -> rule.entries.associate { "${it.key}" to it.value } }

    private fun isFor(rule: Map<String, Any?>, origin: String): Boolean =
        rule["origin"]?.toString().equals(origin, ignoreCase = true)

    private fun store(sender: CommandSender, path: String, value: List<Any?>): Boolean {
        val saved = plugin.updateRules { set(path, value) }
        if (!saved) sender.sendMessage(lang.getMessage("rule.save_failed"))
        return saved
    }

    companion object {
        private const val ENTITY_TARGET = "AIR (Entity)"

        /** Accepts `stone`, `STONE` and `minecraft:stone`; items that cannot be placed are not blocks. */
        fun blockNamed(name: String): Material? =
            Material.matchMaterial(name)?.takeIf { !it.isLegacy && it.isBlock }

        fun entityNamed(name: String): EntityType? {
            val key = name.lowercase(Locale.ROOT).removePrefix("minecraft:").uppercase(Locale.ROOT)
            return runCatching { EntityType.valueOf(key) }.getOrNull()?.takeUnless { it == EntityType.UNKNOWN }
        }
    }
}
