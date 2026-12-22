package org.cubexmc.ecobalancer.commands

import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cubexmc.ecobalancer.EcoBalancer
import java.util.Locale

/** Root dispatcher of `/ecobal`. Permission and "does it exist" both come from [EcoCommandHelp.ROOT]. */
class UtilCommand(private val plugin: EcoBalancer) : CommandExecutor {
    private val help = EcoCommandHelp(plugin)
    private val taxCommand = TaxCommand(plugin, help)
    private val handlers: Map<String, CommandExecutor> = mapOf(
        "checkall" to CheckAllCommand(plugin, help),
        "checkplayer" to CheckPlayerCommand(plugin, help),
        "stats" to DescripStatsCommand(plugin, help),
        "perc" to PercentileCommand(plugin, help),
        "checkrecords" to CheckRecordsCommand(plugin),
        "checkrecord" to CheckRecordCommand(plugin, help),
        "interval" to IntervalCommand(plugin, help),
        "restore" to RestoreCommand(plugin, help),
        "gini" to GiniCommand(plugin, help),
        "concentration" to ConcentrationCommand(plugin),
        "report" to TaxReportCommand(plugin),
        "health" to HealthCommand(plugin, help),
        "impact" to ImpactCommand(plugin),
        "trends" to TrendsCommand(plugin),
        "tax" to taxCommand,
        "migrate" to MigrateCommand(plugin, help),
    )

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        val subCommand = args.firstOrNull()?.lowercase(Locale.ROOT)
        if (subCommand == null || subCommand == "help") {
            help.sendHelp(sender, args.drop(1))
            return true
        }
        val permission = permissionOf(subCommand)
        if (permission == null) {
            help.sendUnknown(sender, args.toList())
            return true
        }
        if (!sender.hasPermission(permission)) {
            sender.sendMessage(plugin.getFormattedMessage("messages.no_permission", null))
            return true
        }

        val subArgs = args.copyOfRange(1, args.size)
        when (subCommand) {
            "reload" -> reload(sender)
            "gui" -> openGui(sender)
            "policy" -> taxCommand.onCommand(sender, command, label, arrayOf("policy", *subArgs))
            else -> handlers.getValue(subCommand).onCommand(sender, command, label, subArgs)
        }
        return true
    }

    private fun reload(sender: CommandSender) {
        val report = plugin.reloadConfiguration()
        if (report.ok()) {
            sender.sendMessage(plugin.getFormattedMessage("messages.reload_success", null))
        } else {
            val stage = report.failures().first().stage()
            sender.sendMessage(plugin.getFormattedMessage("messages.reload_failed", mapOf("stage" to stage)))
        }
    }

    private fun openGui(sender: CommandSender) {
        if (sender is Player) {
            plugin.guiManager.openMainMenu(sender)
        } else {
            sender.sendMessage(plugin.getFormattedMessage("messages.command_player_only", null))
        }
    }

    private fun permissionOf(subCommand: String): String? = when (subCommand) {
        "gui" -> "ecobalancer.gui.view"
        "policy" -> EcoCommandHelp.TAX_PERMISSION
        "reload" -> "ecobalancer.command.reload"
        else -> if (subCommand in handlers) "ecobalancer.command.$subCommand" else null
    }
}
