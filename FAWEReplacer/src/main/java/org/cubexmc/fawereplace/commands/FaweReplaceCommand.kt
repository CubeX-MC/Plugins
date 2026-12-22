package org.cubexmc.fawereplace.commands

import com.sk89q.worldedit.IncompleteRegionException
import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.regions.Region
import java.util.Locale
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cubexmc.fawereplace.FAWEReplace
import org.cubexmc.fawereplace.LanguageManager
import org.cubexmc.fawereplace.tasks.CleaningTask

/**
 * 处理 /fawereplace 命令的执行逻辑
 */
class FaweReplaceCommand(
    private val plugin: FAWEReplace,
    private val cleaningTask: CleaningTask,
) : CommandExecutor {
    private val lang: LanguageManager = plugin.getLanguageManager()
    private val help = FaweCommandHelp(lang)
    private val rules = RuleCommands(plugin, help)

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        if (!sender.hasPermission(FaweCommandHelp.PERMISSION)) {
            sender.sendMessage(lang.getMessage("no_permission"))
            return true
        }

        val rest = args.drop(1)
        when (args.firstOrNull()?.lowercase(Locale.ROOT)) {
            null, "help" -> help.sendHelp(sender, rest)
            "start" -> handleStart(sender, rest)
            "stop" -> handleStop(sender)
            "status" -> handleStatus(sender)
            "reload" -> handleReload(sender)
            "setregion" -> handleSetRegion(sender)
            "addrule" -> changeRules(sender) { rules.add(sender, rest) }
            "removerule" -> changeRules(sender) { rules.remove(sender, rest) }
            "rules" -> rules.list(sender)
            else -> help.sendUnknown(sender, args.toList())
        }
        return true
    }

    /** A running task keeps the rules it started with, so changing them now would only mislead. */
    private fun changeRules(sender: CommandSender, change: () -> Unit) {
        if (cleaningTask.isRunning) {
            sender.sendMessage(lang.getMessage("rule.cannot_while_running"))
            return
        }
        change()
    }

    /**
     * 处理 start 子命令
     */
    private fun handleStart(sender: CommandSender, options: List<String>) {
        val fresh = options.singleOrNull().equals(FRESH_OPTION, ignoreCase = true)
        if (options.isNotEmpty() && !fresh) {
            help.sendUsage(sender, "start")
            return
        }

        if (!plugin.isFaweEnabled()) {
            sender.sendMessage(lang.getMessage("start.fawe_required"))
            return
        }

        // 检查世界是否已正确配置
        if (!plugin.isWorldConfigured()) {
            sender.sendMessage(lang.getMessage("start.world_not_configured", "world", plugin.getConfiguredWorldName()))
            sender.sendMessage(lang.getMessage("start.check_config"))
            return
        }

        if (cleaningTask.isRunning) {
            sender.sendMessage(lang.getMessage("start.already_running"))
            return
        }

        if (!cleaningTask.hasWork) sender.sendMessage(lang.getMessage("start.no_rules"))
        cleaningTask.start(sender, fresh)
    }

    /**
     * 处理 stop 子命令
     */
    private fun handleStop(sender: CommandSender) {
        if (!cleaningTask.isRunning) {
            sender.sendMessage(lang.getMessage("stop.not_running"))
            return
        }

        cleaningTask.stop(sender)
        sender.sendMessage(lang.getMessage("stop.stopping"))
    }

    /**
     * 处理 status 子命令
     */
    private fun handleStatus(sender: CommandSender) {
        // 显示世界配置状态
        if (!plugin.isWorldConfigured()) {
            sender.sendMessage(lang.getMessage("status.world_status", "world", plugin.getConfiguredWorldName()))
            sender.sendMessage(lang.getMessage("status.reload_suggestion"))
            sender.sendMessage("")
        }

        cleaningTask.sendStatus(sender)
    }

    /**
     * 处理 reload 子命令
     */
    private fun handleReload(sender: CommandSender) {
        if (cleaningTask.isRunning) {
            sender.sendMessage(lang.getMessage("reload.cannot_while_running"))
            return
        }

        sender.sendMessage(lang.getMessage("reload.reloading"))

        // 调用主插件的配置重载方法
        if (plugin.reloadConfiguration()) {
            sender.sendMessage(lang.getMessage("reload.success"))
            sender.sendMessage(lang.getMessage("reload.world_found", "world", plugin.getConfiguredWorldName()))
            sender.sendMessage(lang.getMessage("reload.language_changed", "language", lang.getCurrentLanguage()))
            sender.sendMessage(lang.getMessage("reload.apply_next_start"))
        } else {
            sender.sendMessage(lang.getMessage("reload.failed"))
            if (!plugin.isWorldConfigured()) {
                sender.sendMessage(lang.getMessage("reload.world_not_found", "world", plugin.getConfiguredWorldName()))
                sender.sendMessage(lang.getMessage("reload.check_world_name"))
            } else {
                sender.sendMessage(lang.getMessage("reload.check_console"))
            }
        }
    }

    /**
     * 处理 setregion 子命令
     */
    private fun handleSetRegion(sender: CommandSender) {
        if (sender !is Player) {
            sender.sendMessage(lang.getMessage("player_only"))
            return
        }
        val selection = selectionOf(sender)
        if (selection == null) {
            sender.sendMessage(lang.getMessage("setregion.no_selection"))
            return
        }
        changeRules(sender) { saveRegion(sender, selection) }
    }

    private fun selectionOf(player: Player): Region? = try {
        WorldEdit.getInstance().sessionManager.get(BukkitAdapter.adapt(player))
            .getSelection(BukkitAdapter.adapt(player.world))
    } catch (ignored: IncompleteRegionException) {
        null
    }

    private fun saveRegion(player: Player, region: Region) {
        val min = region.minimumPoint
        val max = region.maximumPoint
        val saved = plugin.updateRules {
            set("world", player.world.name)
            set("target.start.x", min.blockX)
            set("target.start.y", min.blockY)
            set("target.start.z", min.blockZ)
            set("target.end.x", max.blockX)
            set("target.end.y", max.blockY)
            set("target.end.z", max.blockZ)
        }
        if (!saved) {
            player.sendMessage(lang.getMessage("rule.save_failed"))
            return
        }
        player.sendMessage(lang.getMessage("setregion.success"))
        player.sendMessage(
            lang.getMessage(
                "setregion.coords",
                "x1", min.blockX, "y1", min.blockY, "z1", min.blockZ,
                "x2", max.blockX, "y2", max.blockY, "z2", max.blockZ,
            ),
        )
    }

    private companion object {
        const val FRESH_OPTION = "--fresh"
    }
}
