package org.cubexmc.metro.command.newcmd

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cubexmc.metro.Metro
import org.cubexmc.metro.util.OwnershipUtil
import org.incendo.cloud.annotation.specifier.Greedy
import org.incendo.cloud.annotations.Argument
import org.incendo.cloud.annotations.Command
import org.incendo.cloud.annotations.CommandDescription
import org.incendo.cloud.annotations.Permission

class MetroMainCommand(
    private val plugin: Metro,
) {

    private val help = MetroCommandHelp(plugin)

    @Command("rw|railway|rail")
    @CommandDescription("Railway Main Command")
    fun root(sender: CommandSender) {
        help(sender)
    }

    @Command("rw|railway|rail help")
    @CommandDescription("Show Metro Help Menu")
    fun help(sender: CommandSender) {
        help.sendHelp(sender, emptyList())
    }

    @Command("rw|railway|rail help <topic>")
    @CommandDescription("Show Help For One Command")
    fun helpTopic(sender: CommandSender, @Greedy @Argument(value = "topic", suggestions = "helpTopics") topic: String) {
        help.sendHelp(sender, topic.split(' ').filter(String::isNotEmpty))
    }

    @Command("rw|railway|rail board")
    @CommandDescription("Board the nearest stopped service train (fallback for region-boundary clicks)")
    @Permission("railway.use")
    fun board(player: Player) {
        plugin.boardingFallback.request(player)
    }

    @Command("rw|railway|rail gui")
    @CommandDescription("Open the Metro GUI")
    @Permission("railway.gui")
    fun gui(player: Player) {
        plugin.guiManager.openMainMenu(player)
    }

    @Command("rw|railway|rail reload")
    @CommandDescription("Reload Metro configuration")
    @Permission("railway.admin")
    fun reload(sender: CommandSender) {
        if (sender is Player && !OwnershipUtil.hasAdminBypass(sender)) {
            sender.sendMessage(plugin.languageManager.getMessage("plugin.no_permission"))
            return
        }

        if (plugin.isFoliaRuntime()) {
            // Folia has no single server thread: services are quiesced on their train
            // threads and the report is delivered when the chain finishes.
            plugin.reloadRailwayAsync { report ->
                if (!report.ok()) {
                    val stage = report.failures().first().stage()
                    sender.sendMessage(plugin.languageManager.getMessage("plugin.reload_failed", mapOf("stage" to stage)))
                    return@reloadRailwayAsync
                }
                sender.sendMessage(plugin.languageManager.getMessage("plugin.reload"))
            }
            return
        }

        val report = plugin.reloadRailway()
        if (!report.ok()) {
            val stage = report.failures().first().stage()
            sender.sendMessage(plugin.languageManager.getMessage("plugin.reload_failed", mapOf("stage" to stage)))
            return
        }

        sender.sendMessage(plugin.languageManager.getMessage("plugin.reload"))
    }
}
