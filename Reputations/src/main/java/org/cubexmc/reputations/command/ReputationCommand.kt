package org.cubexmc.reputations.command

import org.bukkit.Bukkit
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Player
import org.cubexmc.command.ClickableLine
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic
import org.cubexmc.core.CubexCommandSuggestions
import org.cubexmc.reputations.ReputationsPlugin
import org.cubexmc.reputations.gui.ReputationGui
import org.cubexmc.reputations.service.ReputationLeaderboard
import org.cubexmc.reputations.service.ReputationServiceImpl
import org.cubexmc.reputations.storage.ReputationStore
import org.cubexmc.reputations.util.Colors
import java.util.Locale
import java.util.UUID

class ReputationCommand(
    private val plugin: ReputationsPlugin,
    private val service: ReputationServiceImpl,
    private val store: ReputationStore,
    private val gui: ReputationGui,
    private val leaderboard: ReputationLeaderboard,
) : CommandExecutor, TabCompleter {
    private val help = CommandGuideView(GUIDE, GUIDE_KEYS) { _, text, placeholders -> render(text, placeholders) }

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        if (args.isEmpty()) {
            if (sender is Player) {
                store.cacheName(sender.uniqueId, sender.name)
                gui.open(sender, sender.uniqueId, sender.name)
            } else {
                help.sendHelp(sender)
            }
            return true
        }
        return when (args[0].lowercase(Locale.ROOT)) {
            "help" -> {
                help.sendHelp(sender, args.drop(1))
                true
            }
            "fields" -> listFields(sender)
            "top" -> leaderboard(sender, args)
            "set" -> mutate(sender, args, set = true)
            "add" -> mutate(sender, args, set = false)
            "reset" -> resetField(sender, args)
            "reload" -> reload(sender)
            else -> view(sender, args[0])
        }
    }

    private fun view(sender: CommandSender, name: String): Boolean {
        if (!sender.hasPermission("reputation.use")) {
            send(sender, "&#E63946你没有权限。")
            return true
        }
        val target = resolve(name)
        if (target == null) {
            send(sender, "&#E63946未找到玩家 $name 的信誉记录。")
            suggestCommand(sender, name)
            return true
        }
        if (sender is Player) {
            gui.open(sender, target.first, target.second)
        } else {
            printProfile(sender, target.first, target.second)
        }
        return true
    }

    private fun printProfile(sender: CommandSender, uuid: UUID, name: String) {
        send(sender, "&#F4D03F$name 的信誉档案:")
        val fields = service.fields().sortedWith(compareBy({ it.namespace() }, { it.id() }))
        if (fields.isEmpty()) {
            send(sender, "&#CFD8DC当前没有任何已注册的信誉字段。")
            return
        }
        for (field in fields) {
            send(sender, "&#CFD8DC${field.displayName()} &#9AA5B1(${field.key()})&#CFD8DC: &#FFFFFF${format(service.get(uuid, field.key()))}")
        }
    }

    private fun listFields(sender: CommandSender): Boolean {
        if (!sender.hasPermission("reputation.use")) {
            send(sender, "&#E63946你没有权限。")
            return true
        }
        val fields = service.fields().sortedWith(compareBy({ it.namespace() }, { it.id() }))
        if (fields.isEmpty()) {
            send(sender, "&#FFE066当前没有任何已注册的信誉字段。")
            return true
        }
        send(sender, "&#F4D03F已注册的信誉字段 (${fields.size}):")
        for (field in fields) {
            send(sender, "&#FFE066${field.key()} &#CFD8DC- &#FFFFFF${field.displayName()} &#9AA5B1(默认 ${format(field.defaultValue())})")
        }
        return true
    }

    private fun leaderboard(sender: CommandSender, args: Array<String>): Boolean {
        if (!sender.hasPermission("reputation.use")) {
            send(sender, "&#E63946你没有权限。")
            return true
        }
        if (args.size < 2) {
            help.sendUsage(sender, args.toList())
            return true
        }
        val field = leaderboard.resolveField(args[1])
        if (field == null) {
            send(sender, "&#E63946未注册的字段 ${args[1]} (用 /reputation fields 查看)。")
            return true
        }
        val entries = leaderboard.entries(field.key())
        if (entries.isEmpty()) {
            send(sender, "&#FFE066${field.displayName()} 暂无排行榜数据。")
            return true
        }
        val pageCount = (entries.size + LEADERBOARD_PAGE_SIZE - 1) / LEADERBOARD_PAGE_SIZE
        val page = if (args.size >= 3) args[2].toIntOrNull() else 1
        if (page == null || page !in 1..pageCount) {
            send(sender, "&#E63946页码无效,请输入 1-$pageCount。")
            return true
        }

        send(sender, "&#F4D03F${field.displayName()} 排行榜 &#9AA5B1($page/$pageCount):")
        val from = (page - 1) * LEADERBOARD_PAGE_SIZE
        val until = minOf(entries.size, from + LEADERBOARD_PAGE_SIZE)
        for (entry in entries.subList(from, until)) {
            send(sender, "&#FFE066#${entry.rank} &#FFFFFF${entry.playerName} &#9AA5B1- &#CFD8DC${format(entry.value)}")
        }
        return true
    }

    private fun mutate(sender: CommandSender, args: Array<String>, set: Boolean): Boolean {
        if (!sender.hasPermission("reputation.admin")) {
            send(sender, "&#E63946你没有权限。")
            return true
        }
        if (args.size < 4) {
            help.sendUsage(sender, args.toList())
            return true
        }
        val field = service.field(args[2])
        if (field == null) {
            send(sender, "&#E63946未注册的字段 ${args[2]} (用 /reputation fields 查看)。")
            return true
        }
        val amount = args[3].toDoubleOrNull()
        if (amount == null || !amount.isFinite()) {
            send(sender, "&#E63946数值格式不正确。")
            return true
        }
        val (uuid, name) = resolveKnown(sender, args[1]) ?: return true
        store.cacheName(uuid, name)
        if (set) {
            service.set(uuid, field.key(), amount)
            send(sender, "&#69DB7C已设置 $name 的 ${field.key()} = ${format(amount)}")
        } else {
            val now = service.add(uuid, field.key(), amount)
            send(sender, "&#69DB7C已调整 $name 的 ${field.key()},现为 ${format(now)}")
        }
        return true
    }

    private fun resetField(sender: CommandSender, args: Array<String>): Boolean {
        if (!sender.hasPermission("reputation.admin")) {
            send(sender, "&#E63946你没有权限。")
            return true
        }
        if (args.size < 3) {
            help.sendUsage(sender, args.toList())
            return true
        }
        val field = service.field(args[2])
        if (field == null) {
            send(sender, "&#E63946未注册的字段 ${args[2]}。")
            return true
        }
        val (uuid, name) = resolveKnown(sender, args[1]) ?: return true
        service.reset(uuid, field.key())
        send(sender, "&#69DB7C已重置 $name 的 ${field.key()}。")
        return true
    }

    private fun reload(sender: CommandSender): Boolean {
        if (!sender.hasPermission("reputation.admin")) {
            send(sender, "&#E63946你没有权限。")
            return true
        }
        plugin.reloadConfig()
        send(sender, "&#69DB7CReputations 配置已重载。")
        return true
    }

    private fun resolve(name: String): Pair<UUID, String>? {
        Bukkit.getPlayerExact(name)?.let { return it.uniqueId to it.name }
        val cached = store.findByName(name) ?: return null
        return cached to (store.nameOf(cached) ?: name)
    }

    /** Refuses names that never joined, so a typo cannot create a reputation record for nobody. */
    private fun resolveKnown(sender: CommandSender, name: String): Pair<UUID, String>? {
        resolve(name)?.let { return it }
        @Suppress("DEPRECATION")
        val offline = Bukkit.getOfflinePlayer(name)
        if (offline.hasPlayedBefore()) return offline.uniqueId to (offline.name ?: name)
        send(sender, "&#E63946玩家 $name 从未进过本服,请检查名字是否写对。")
        return null
    }

    /** `/rep <word>` looks a player up, so a mistyped subcommand only shows as an unknown player. */
    private fun suggestCommand(sender: CommandSender, word: String) {
        val command = GUIDE.correct(sender, listOf(word)) ?: return
        val placeholders = mapOf("command" to command)
        ClickableLine.suggest(sender, render(GUIDE_KEYS.didYouMean, placeholders), command)
    }

    private fun render(text: String, placeholders: Map<String, String>): String =
        placeholders.entries.fold(Colors.color(text)) { line, (key, value) -> line.replace("{$key}", value) }

    private fun format(value: Double): String =
        if (value == Math.rint(value)) value.toLong().toString() else value.toString()

    private fun send(sender: CommandSender, message: String) {
        sender.sendMessage(Colors.color(message))
    }

    override fun onTabComplete(sender: CommandSender, command: Command, alias: String, args: Array<String>): List<String> {
        val commands = GUIDE.literals(sender)
        val players = if (sender.hasPermission("reputation.use")) Bukkit.getOnlinePlayers().map { it.name } else emptyList()
        CubexCommandSuggestions.root(args, listOf("help") + commands + players)?.let { return it }
        val sub = args[0].lowercase(Locale.ROOT)
        if (args.size == 2 && sub == "help") return CubexCommandSuggestions.matching(commands, args[1])
        if (sub !in commands) return emptyList()
        if (args.size == 2 && sub == "top") {
            return service.fields().map { it.key() }
                .filter { it.lowercase(Locale.ROOT).startsWith(args[1].lowercase(Locale.ROOT)) }
        }
        if (args.size == 2 && sub in listOf("set", "add", "reset")) {
            return Bukkit.getOnlinePlayers().map { it.name }.filter { it.lowercase(Locale.ROOT).startsWith(args[1].lowercase(Locale.ROOT)) }
        }
        if (args.size == 3 && sub in listOf("set", "add", "reset")) {
            return service.fields().map { it.key() }.filter { it.lowercase(Locale.ROOT).startsWith(args[2].lowercase(Locale.ROOT)) }
        }
        return emptyList()
    }

    private companion object {
        const val LEADERBOARD_PAGE_SIZE = 10

        val GUIDE_KEYS = CommandGuideKeys(
            header = "&#F4D03FReputations &#9AA5B1- 玩家信誉",
            unknown = "&#E63946没有这个子命令: &#FFFFFF{input}",
            didYouMean = "&#CFD8DC你是不是想输入: &#FFE066{command} &#9AA5B1(点击填入)",
            usage = "&#E63946参数不完整或格式不对,正确用法:",
            clickHint = "&#CFD8DC点击填入 &#FFE066{command}",
            page = "&#CFD8DC第 {page}/{pages} 页 · &#FFE066点击翻页 &#9AA5B1({command})",
        )

        // 本插件没有语言文件,topic 的 textKey 直接就是要显示的文字。
        val GUIDE = CommandGuide(
            "rep",
            listOf(
                CommandTopic("", "&#FFE066/rep [玩家] &#CFD8DC- 查看自己或某位玩家的信誉", "reputation.use", true),
                CommandTopic("fields", "&#FFE066/rep fields &#CFD8DC- 列出全部信誉字段", "reputation.use"),
                CommandTopic("top", "&#FFE066/rep top <字段key> [页码] &#CFD8DC- 查看排行榜", "reputation.use", true),
                CommandTopic("set", "&#FFE066/rep set <玩家> <字段key> <数值> &#CFD8DC- 设置信誉值", "reputation.admin", true),
                CommandTopic("add", "&#FFE066/rep add <玩家> <字段key> <数值> &#CFD8DC- 增减信誉值(可为负数)", "reputation.admin", true),
                CommandTopic("reset", "&#FFE066/rep reset <玩家> <字段key> &#CFD8DC- 恢复为默认值", "reputation.admin", true),
                CommandTopic("reload", "&#FFE066/rep reload &#CFD8DC- 重新加载配置", "reputation.admin"),
            ),
        )
    }
}
