package org.cubexmc.ecobalancer.commands

import org.bukkit.Bukkit
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.cubexmc.core.CubexCommandSuggestions
import org.cubexmc.ecobalancer.EcoBalancer
import org.cubexmc.ecobalancer.policies.TaxPolicy
import java.util.Locale

/** Offers only what the sender may run; subcommand names come from the same guides as the help. */
class EcoTabCompleter(private val plugin: EcoBalancer) : TabCompleter {
    override fun onTabComplete(sender: CommandSender, command: Command, alias: String, args: Array<String>): List<String> {
        val input = args.lastOrNull() ?: return emptyList()
        return CubexCommandSuggestions.matching(candidates(sender, args), input)
    }

    private fun candidates(sender: CommandSender, args: Array<String>): List<String> {
        val allowed = EcoCommandHelp.ROOT.literals(sender)
        if (args.size == 1) return listOf("help") + allowed
        val subCommand = args[0].lowercase(Locale.ROOT)
        val rest = args.drop(1)
        if (subCommand == "help") return if (rest.size == 1) allowed else emptyList()
        if (subCommand !in allowed) return emptyList()
        return when (subCommand) {
            "tax" -> tax(sender, rest)
            "policy" -> policy(sender, rest)
            "checkall", "gini", "health" -> filters(rest)
            "stats" -> if (rest.size == 1) listOf("5", "10", "15", "20", "25", "30") else filters(rest)
            "perc" -> if (rest.size == 1) emptyList() else filters(rest)
            "interval" -> listOf("alphabet", "balance") + filters(rest)
            "concentration" -> listOf("1", "5", "10", "20", "25", "50") + filters(rest)
            "trends" -> if (rest.size == 1) listOf("7", "30", "90", "365") else emptyList()
            "checkplayer" -> if (rest.size == 1) onlinePlayers() else emptyList()
            "checkrecord" -> if (rest.size == 2) listOf("deduction", "alphabet") else emptyList()
            "migrate" -> if (rest.size == 1) listOf("check", "run", "backup") else emptyList()
            else -> emptyList()
        }
    }

    private fun tax(sender: CommandSender, args: List<String>): List<String> {
        if (args.size == 1) return listOf("help") + EcoCommandHelp.TAX.literals(sender)
        val property = args[0].lowercase(Locale.ROOT)
        val rest = args.drop(1)
        return when (property) {
            "policy" -> policy(sender, rest)
            "filter" -> filters(rest)
            "stats" -> if (rest.size == 1) onlinePlayers() else emptyList()
            "account" -> when {
                rest.size == 1 -> listOf("enable", "disable", "name")
                rest.size == 2 && rest[0].equals("name", ignoreCase = true) -> listOf("tax") + onlinePlayers()
                else -> emptyList()
            }
            "help" -> if (rest.size == 1) EcoCommandHelp.TAX.literals(sender) else emptyList()
            else -> property(property, rest, plugin.policyManager.getActivePolicy())
        }
    }

    private fun policy(sender: CommandSender, args: List<String>): List<String> {
        val actions = EcoCommandHelp.POLICY.literals(sender)
        val action = args[0].lowercase(Locale.ROOT)
        return when {
            args.size == 1 -> listOf("help") + actions
            action == "help" -> if (args.size == 2) actions else emptyList()
            args.size == 2 -> if (action in actions - "list" - "create") plugin.policyManager.getPolicyNames() else emptyList()
            action != "edit" -> emptyList()
            args.size == 3 -> TaxCommand.POLICY_PROPERTIES
            else -> property(args[2].lowercase(Locale.ROOT), args.drop(3), plugin.policyManager.getPolicy(args[1]))
        }
    }

    /** Values of one policy setting, shared by `/ecobal tax <setting>` and `/ecobal tax policy edit`. */
    private fun property(property: String, args: List<String>, policy: TaxPolicy?): List<String> {
        when (property) {
            "days" -> return (1..7).map(Int::toString) - args.dropLast(1).toSet()
            "dates" -> return (1..31).map(Int::toString) - args.dropLast(1).toSet()
        }
        if (property == "bracket" && args.size == 2 && args[0].equals("remove", ignoreCase = true)) {
            return policy?.taxBrackets?.map { it["threshold"].toString() }.orEmpty()
        }
        if (args.size != 1) return emptyList()
        return when (property) {
            "schedule" -> listOf("daily", "weekly", "monthly")
            "time" -> listOf("00:00", "06:00", "12:00", "18:00")
            "inactive", "clear" -> listOf("30", "60", "90", "180", "365")
            "mode" -> listOf("absolute", "percentile")
            "debt" -> listOf("inherit", "skip", "drain", "allow-negative")
            "bracket" -> listOf("add", "remove", "list", "clear")
            else -> emptyList()
        }
    }

    /** `d:30 p:10 l:1000 u:50000 lr:10 ur:90`, without the ones already typed. */
    private fun filters(args: List<String>): List<String> {
        val used = args.dropLast(1).map { it.substringBefore(':').lowercase(Locale.ROOT) }.toSet()
        return FILTER_EXAMPLES.filter { it.substringBefore(':') !in used }
    }

    private fun onlinePlayers(): List<String> = Bukkit.getOnlinePlayers().map { it.name }

    private companion object {
        val FILTER_EXAMPLES = listOf("d:30", "p:10", "l:1000", "u:100000", "lr:10", "ur:90")
    }
}
