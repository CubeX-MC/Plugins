package org.cubexmc.fawereplace.commands

import java.util.Locale
import org.bukkit.Material
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.EntityType
import org.cubexmc.core.CubexCommandSuggestions

/**
 * 处理 /fawereplace 命令的 Tab 补全
 *
 * @param rules 当前 rules.yml，用于只补全真正存在、可以移除的规则
 */
class FaweReplaceTabCompleter(private val rules: () -> ConfigurationSection) : TabCompleter {
    override fun onTabComplete(
        sender: CommandSender,
        command: Command,
        alias: String,
        args: Array<out String>,
    ): List<String> {
        if (!sender.hasPermission(FaweCommandHelp.PERMISSION)) return emptyList()
        val subcommands = FaweCommandHelp.GUIDE.literals(sender)
        CubexCommandSuggestions.root(args, subcommands + "help")?.let { return it }

        val candidates = when (args[0].lowercase(Locale.ROOT) to args.size) {
            "help" to 2 -> subcommands
            "start" to 2 -> listOf("--fresh")
            "addrule" to 2 -> BLOCKS + ENTITIES
            "addrule" to 3 -> if (RuleCommands.blockNamed(args[1]) == null) listOf(Material.AIR.name) else BLOCKS
            "removerule" to 2 -> existingRules()
            else -> emptyList()
        }
        return CubexCommandSuggestions.matching(candidates, args.last())
    }

    private fun existingRules(): List<String> =
        rules().getMapList("blocks").mapNotNull { it["origin"]?.toString() } + rules().getStringList("entities")

    private companion object {
        val BLOCKS: List<String> = Material.values().filter { !it.isLegacy && it.isBlock }.map { it.name }

        // By name: some of these constants were renamed between the versions this plugin supports.
        val DECORATIONS = setOf("ARMOR_STAND", "ITEM_FRAME", "GLOW_ITEM_FRAME", "PAINTING", "ENDER_CRYSTAL", "END_CRYSTAL")
        val ENTITIES: List<String> = EntityType.values().filter { it.isAlive || it.name in DECORATIONS }.map { it.name }
    }
}
