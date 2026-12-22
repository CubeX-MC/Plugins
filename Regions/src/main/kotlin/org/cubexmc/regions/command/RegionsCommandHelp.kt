package org.cubexmc.regions.command

import java.util.Locale
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic
import org.cubexmc.regions.RegionsPlugin

/**
 * `/regions` 的指令表：帮助、用法提示、打错字纠正与根指令补全都从这里出。
 *
 * 可见性与执行时的检查一致（PLAN.md §5.4），所以帮助和补全不会列出发送者用不了的指令。
 */
internal class RegionsCommandHelp(private val plugin: RegionsPlugin) {
    private val topics = listOf(
        topic("", "lobby") { it is Player },
        topic("game", arguments = true) { mayPlay(it) },
        topic("language", arguments = true) { maySelectLanguage(it) },
        topic("gui") { it is Player && mayManage(it) },
        managed("create", arguments = true),
        managed("list"),
        topic("trial", arguments = true) { it is Player && mayManage(it) },
        managed("preview", arguments = true),
        managed("validate"),
        managed("publish", arguments = true),
        managed("withdraw", arguments = true),
        managed("enable", arguments = true),
        managed("disable", arguments = true),
        topic("game", "teams", arguments = true) { mayManage(it) },
        topic("game", "judge", arguments = true) { mayManage(it) },
        managed("mode set", "mode", arguments = true),
        managed("flag set", "flag", arguments = true),
        managed("effect add", "effect", arguments = true),
        managed("bind", arguments = true),
        managed("history", arguments = true),
        managed("rollback", arguments = true),
        managed("archive", arguments = true),
        managed("remove", arguments = true),
        global("freeze", arguments = true),
        global("unfreeze", arguments = true),
        global("audit"),
        global("inspect", RegionsCommand.INSPECT_PERMISSION, arguments = true),
        global("cleanup", RegionsCommand.CLEANUP_PERMISSION, arguments = true),
        global("doctor"),
        global("reload", RegionsCommand.RELOAD_PERMISSION),
        topic("help") { true },
    )
    private val guide = CommandGuide("regions", topics)
    private val view = CommandGuideView(guide, KEYS) { sender, key, values ->
        plugin.lang().messageFor(sender, key, values)
    }

    /** `/regions help [页码|指令]`。普通玩家先看到一段玩法说明，再是能点的指令。 */
    fun sendHelp(sender: CommandSender, words: List<String> = emptyList()) {
        if (words.isEmpty() && !mayManage(sender)) plugin.lang().send(sender, "help-player")
        view.sendHelp(sender, canonical(words))
    }

    fun sendUnknown(sender: CommandSender, words: List<String>) = view.sendUnknown(sender, words)

    /** 指令是否存在，与发送者能不能用无关。 */
    fun knows(word: String): Boolean = canonical(listOf(word)).single() in ROOTS

    fun isVisible(sender: CommandSender, word: String): Boolean =
        canonical(listOf(word)).single() in guide.literals(sender)

    fun visibleNames(sender: CommandSender): List<String> = guide.literals(sender)

    /** 只对统治者与超管开放的指令；其余指令自己检查各自的权限节点。 */
    fun needsManagement(word: String): Boolean = canonical(listOf(word)).single() !in OPEN_ROOTS

    private fun canonical(words: List<String>): List<String> {
        val root = words.firstOrNull()?.lowercase(Locale.ROOT) ?: return words
        return listOf(ALIASES[root] ?: root) + words.drop(1)
    }

    private fun mayManage(sender: CommandSender): Boolean = plugin.authority().canEnterManagement(sender).allowed

    private fun mayPlay(sender: CommandSender): Boolean =
        sender.hasPermission(RegionsCommand.USE_PERMISSION) || mayManage(sender)

    private fun maySelectLanguage(sender: CommandSender): Boolean =
        sender is Player && plugin.lang().playerLocaleEnabled() &&
            (sender.hasPermission(LANGUAGE_PERMISSION) || mayManage(sender))

    private fun managed(path: String, text: String = path, arguments: Boolean = false) =
        topic(path, text, arguments) { mayManage(it) }

    private fun global(path: String, permission: String? = null, arguments: Boolean = false) =
        topic(path, path, arguments) { plugin.authority().canUseGlobalAdministration(it, permission).allowed }

    private fun topic(
        path: String,
        text: String = path,
        arguments: Boolean = false,
        visible: (CommandSender) -> Boolean,
    ) = CommandTopic(path, "command-help.$text", arguments, visible = visible)

    companion object {
        const val LANGUAGE_PERMISSION = "regions.language.select"

        private val ALIASES = mapOf("delete" to "remove", "unpublish" to "withdraw")

        /** 不要求统治者身份的指令。 */
        private val OPEN_ROOTS = setOf("game", "language", "help", "reload", "inspect", "cleanup")

        private val ROOTS = OPEN_ROOTS + setOf(
            "gui", "list", "create", "remove", "enable", "disable", "bind", "mode", "flag", "effect", "trial",
            "preview", "publish", "withdraw", "history", "rollback", "archive", "freeze", "unfreeze", "audit",
            "validate", "doctor",
        )
        private val KEYS = CommandGuideKeys(
            header = "command-guide.header",
            unknown = "command-guide.unknown",
            didYouMean = "command-guide.did-you-mean",
            usage = "command-guide.usage",
            clickHint = "command-guide.click-hint",
            page = "command-guide.page",
        )
    }
}
