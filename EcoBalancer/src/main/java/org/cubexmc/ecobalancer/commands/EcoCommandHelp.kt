package org.cubexmc.ecobalancer.commands

import org.bukkit.command.CommandSender
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic
import org.cubexmc.ecobalancer.EcoBalancer
import java.util.Locale

/**
 * `/ecobal help`, `/ecobal tax help` and `/ecobal tax policy help`, plus usage hints and typo correction.
 * Every line sits behind the same permission as the command it describes.
 */
class EcoCommandHelp(private val plugin: EcoBalancer) {
    private val root = view(ROOT)
    private val tax = view(TAX)
    private val policy = view(POLICY)

    /** [arguments] is everything after `help`; `help tax` and `help policy` open the nested lists. */
    fun sendHelp(sender: CommandSender, arguments: List<String> = emptyList()) {
        if (sender.hasPermission(TAX_PERMISSION)) {
            when (arguments.firstOrNull()?.lowercase(Locale.ROOT)) {
                "tax" -> return sendTaxHelp(sender, arguments.drop(1))
                "policy" -> return sendPolicyHelp(sender, arguments.drop(1))
            }
        }
        root.sendHelp(sender, arguments)
        plugin.getFormattedMessage("messages.help_footer", null).takeIf { it.isNotBlank() }?.let(sender::sendMessage)
    }

    fun sendTaxHelp(sender: CommandSender, arguments: List<String> = emptyList()) {
        if (arguments.firstOrNull().equals("policy", ignoreCase = true)) {
            sendPolicyHelp(sender, arguments.drop(1))
        } else {
            tax.sendHelp(sender, arguments)
        }
    }

    fun sendPolicyHelp(sender: CommandSender, arguments: List<String> = emptyList()): Unit =
        policy.sendHelp(sender, arguments)

    fun sendUsage(sender: CommandSender, subCommand: String): Unit = root.sendUsage(sender, listOf(subCommand))

    fun sendTaxUsage(sender: CommandSender, subCommand: String): Unit = tax.sendUsage(sender, listOf(subCommand))

    fun sendPolicyUsage(sender: CommandSender, action: String): Unit = policy.sendUsage(sender, listOf(action))

    fun sendUnknown(sender: CommandSender, arguments: List<String>): Unit = root.sendUnknown(sender, arguments)

    fun sendUnknownTax(sender: CommandSender, arguments: List<String>): Unit = tax.sendUnknown(sender, arguments)

    fun sendUnknownPolicy(sender: CommandSender, arguments: List<String>): Unit = policy.sendUnknown(sender, arguments)

    /** Leftover words are never ignored: a mistyped filter must not turn into "everybody". */
    fun rejectUnknownFilters(sender: CommandSender, leftover: List<String>): Boolean {
        if (leftover.isEmpty()) return false
        sender.sendMessage(plugin.getFormattedMessage("messages.invalid_filter", mapOf("input" to leftover.joinToString(" "))))
        sender.sendMessage(plugin.getFormattedMessage(FILTERS_KEY, null))
        return true
    }

    private fun view(guide: CommandGuide) =
        CommandGuideView(guide, KEYS) { _, key, placeholders -> plugin.getFormattedMessage(key, placeholders) }

    companion object {
        const val TAX_PERMISSION: String = "ecobalancer.command.tax"
        private const val FILTERS_KEY = "messages.commands.filters"
        private val FILTERS = listOf(FILTERS_KEY)

        private val KEYS = CommandGuideKeys(
            header = "messages.help_header",
            unknown = "messages.unknown_command",
            didYouMean = "messages.did_you_mean",
            usage = "messages.usage",
            clickHint = "messages.click_hint",
            page = "messages.help_page",
        )

        internal val ROOT = CommandGuide(
            "ecobal",
            listOf(
                CommandTopic("gui", "messages.commands.gui", "ecobalancer.gui.view"),
                root("health", arguments = true, details = FILTERS),
                root("trends", arguments = true),
                root("stats", arguments = true, details = FILTERS),
                root("interval", arguments = true, details = FILTERS),
                root("perc", arguments = true, details = FILTERS),
                root("gini", arguments = true, details = FILTERS),
                root("concentration", arguments = true, details = FILTERS),
                root("tax", arguments = true),
                CommandTopic("policy", "messages.commands.policy", TAX_PERMISSION, takesArguments = true),
                root("checkall", arguments = true, details = FILTERS),
                root("checkplayer", arguments = true),
                root("checkrecords", arguments = true),
                root("checkrecord", arguments = true),
                root("report", arguments = true),
                root("impact", arguments = true),
                root("restore", arguments = true),
                CommandTopic("migrate", "messages.commands.migrate", takesArguments = true) { sender ->
                    sender.hasPermission("ecobalancer.command.migrate") && sender.hasPermission("ecobalancer.admin")
                },
                root("reload"),
            ),
        )

        internal val TAX = CommandGuide(
            "ecobal tax",
            listOf(
                tax("show"),
                tax("status"),
                tax("schedule", arguments = true),
                tax("time", arguments = true),
                tax("days", arguments = true),
                tax("dates", arguments = true),
                tax("bracket", arguments = true),
                tax("mode", arguments = true),
                tax("inactive", arguments = true),
                tax("clear", arguments = true),
                tax("debt", arguments = true),
                tax("filter", arguments = true, details = FILTERS),
                tax("account", arguments = true),
                tax("fund"),
                tax("stats", arguments = true),
                tax("policy", arguments = true),
                tax("save"),
                tax("reload"),
            ),
        )

        internal val POLICY = CommandGuide(
            "ecobal tax policy",
            listOf("list", "info", "set", "execute", "create", "clone", "rename", "delete", "edit").map { action ->
                CommandTopic(
                    action,
                    "messages.tax.policy_commands.$action",
                    TAX_PERMISSION,
                    takesArguments = action != "list",
                    detailKeys = if (action == "edit") listOf("messages.tax.policy_properties") else emptyList(),
                )
            },
        )

        private fun root(name: String, arguments: Boolean = false, details: List<String> = emptyList()) =
            CommandTopic(name, "messages.commands.$name", "ecobalancer.command.$name", arguments, details)

        private fun tax(name: String, arguments: Boolean = false, details: List<String> = emptyList()) =
            CommandTopic(name, "messages.tax.commands.$name", TAX_PERMISSION, arguments, details)
    }
}
