package org.cubexmc.contract.command

import org.bukkit.command.CommandSender
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic
import org.cubexmc.contract.config.LanguageManager

/** `/contract help`, usage hints and typo correction; every line sits behind its command's own permission. */
class ContractCommandHelp(private val lang: () -> LanguageManager) {
    private val view = CommandGuideView(GUIDE, KEYS) { _, key, placeholders -> lang().command(key, placeholders) }

    fun sendHelp(sender: CommandSender, arguments: List<String> = emptyList()): Unit = view.sendHelp(sender, arguments)

    fun sendUsage(sender: CommandSender, arguments: List<String>): Unit = view.sendUsage(sender, arguments)

    fun sendUnknown(sender: CommandSender, arguments: List<String>): Unit = view.sendUnknown(sender, arguments)

    companion object {
        private val KEYS = CommandGuideKeys(
            header = "header",
            unknown = "unknown",
            didYouMean = "did-you-mean",
            usage = "usage",
            clickHint = "click-hint",
            page = "page",
        )

        /** Everyday commands first: paging must not push `accept` or `submit` behind the create syntax. */
        internal val GUIDE = CommandGuide(
            "contract",
            listOf(
                topic("gui", "contract.use"),
                topic("list", "contract.use", takesArguments = true),
                topic("my", "contract.use"),
                topic("info", "contract.use", takesArguments = true),
                topic("accept", "contract.accept", takesArguments = true),
                topic("submit", "contract.submit", takesArguments = true),
                topic("claim", "contract.claim", takesArguments = true),
                topic("approve", "contract.approve", takesArguments = true),
                topic("cancel", "contract.cancel", takesArguments = true),
                topic("dispute", "contract.dispute", takesArguments = true),
                topic("withdraw", "contract.dispute", takesArguments = true),
                topic("review", "contract.review.submit", takesArguments = true),
                topic("rep", "contract.use", takesArguments = true),
                topic("service", "contract.create", takesArguments = true, details = listOf("service-batch", "service-mediator", "service-objective", "service-types")),
                topic("sale", "contract.create", takesArguments = true, details = listOf("sale-mediator")),
                topic("wager", "contract.create", takesArguments = true),
                topic("partner", "contract.create", takesArguments = true, details = listOf("partner-mediator")),
                topic("alliance", "contract.create", takesArguments = true, details = listOf("alliance-flow")),
                topic("resolve", "contract.use", takesArguments = true),
                topic("mediate", "contract.mediate", takesArguments = true),
                topic("all", "contract.admin.view", takesArguments = true),
                topic("admin pay", "contract.admin.settle", takesArguments = true),
                topic("admin refund", "contract.admin.settle", takesArguments = true),
                topic("admin close", "contract.admin.settle", takesArguments = true),
                topic("admin breach", "contract.admin.settle", takesArguments = true),
                topic("admin reload", "contract.admin.reload"),
            ),
        )

        private fun topic(
            path: String,
            permission: String,
            takesArguments: Boolean = false,
            details: List<String> = emptyList(),
        ) = CommandTopic(
            path,
            "help." + path.replace(' ', '-'),
            permission,
            takesArguments,
            details.map { "details.$it" },
        )
    }
}
