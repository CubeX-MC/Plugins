package org.cubexmc.fawereplace.commands

import org.bukkit.command.CommandSender
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic
import org.cubexmc.fawereplace.LanguageManager

/** Help, usage hints and typo correction for `/fawereplace`. */
class FaweCommandHelp(private val lang: LanguageManager) {
    private val view = CommandGuideView(GUIDE, KEYS) { _, key, placeholders ->
        val values = placeholders + ("label" to GUIDE.label)
        lang.getMessage(key, *values.flatMap { listOf(it.key, it.value) }.toTypedArray())
    }

    fun sendHelp(sender: CommandSender, arguments: List<String>) {
        view.sendHelp(sender, arguments)
        if (arguments.isEmpty()) sender.sendMessage(lang.getMessage("help.aliases"))
    }

    fun sendUsage(sender: CommandSender, subcommand: String) = view.sendUsage(sender, listOf(subcommand))

    fun sendUnknown(sender: CommandSender, arguments: List<String>) = view.sendUnknown(sender, arguments)

    companion object {
        const val PERMISSION = "fawereplace.use"

        /** In the order an administrator needs them: pick an area, set the rules, then run. */
        val GUIDE = CommandGuide(
            "fawereplace",
            listOf(
                CommandTopic("setregion", "help.setregion", PERMISSION),
                CommandTopic("addrule", "help.addrule", PERMISSION, takesArguments = true),
                CommandTopic("removerule", "help.removerule", PERMISSION, takesArguments = true),
                CommandTopic("rules", "help.rules", PERMISSION),
                CommandTopic(
                    "start",
                    "help.start",
                    PERMISSION,
                    detailKeys = listOf("help.start_desc", "help.start_fresh", "help.start_fresh_desc"),
                ),
                CommandTopic("status", "help.status", PERMISSION),
                CommandTopic("stop", "help.stop", PERMISSION, detailKeys = listOf("help.stop_desc")),
                CommandTopic("reload", "help.reload", PERMISSION),
            ),
        )
        val KEYS = CommandGuideKeys(
            header = "help.title",
            unknown = "guide.unknown",
            didYouMean = "guide.did_you_mean",
            usage = "guide.usage",
            clickHint = "guide.click_hint",
            page = "guide.page",
        )
    }
}
