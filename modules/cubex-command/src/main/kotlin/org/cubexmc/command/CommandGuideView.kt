package org.cubexmc.command

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Language keys for the parts of a guide that are not help lines.
 *
 * Placeholders: [unknown] gets `input`; [didYouMean] and [clickHint] get `command`; [page] gets
 * `page`, `pages` and `command`. A `null` key skips that line.
 */
public class CommandGuideKeys(
    public val header: String?,
    public val unknown: String,
    public val didYouMean: String,
    public val usage: String?,
    public val clickHint: String?,
    public val page: String,
)

/**
 * Renders a [CommandGuide] the same way in every plugin: paged, clickable help; the usage of just the
 * command that was typed wrong; and a correction for unknown subcommands.
 *
 * [render] is the plugin's own language lookup and must return a `§`-coded string, so wording,
 * colours, prefix and locale all stay with the plugin.
 */
public class CommandGuideView(
    private val guide: CommandGuide,
    private val keys: CommandGuideKeys,
    private val render: (CommandSender, String, Map<String, String>) -> String,
) {
    /**
     * `/<label> help [page | command words...]`. [arguments] is everything after `help`.
     * Console output is never paged: it has scrollback, and logs should hold the full list.
     */
    @JvmOverloads
    public fun sendHelp(sender: CommandSender, arguments: List<String> = emptyList()) {
        val requested = arguments.firstOrNull()
        val page = requested?.toIntOrNull()
        if (requested != null && page == null) {
            val topics = guide.resolve(sender, arguments)
            if (topics.isEmpty()) sendUnknown(sender, arguments) else sendDetailed(sender, topics)
            return
        }
        sendPage(sender, guide.visibleTo(sender), page ?: 1)
    }

    /** For missing or malformed arguments: shows only the command(s) the sender was typing. */
    public fun sendUsage(sender: CommandSender, arguments: List<String>) {
        val topics = guide.resolve(sender, arguments)
        if (topics.isEmpty()) {
            sendUnknown(sender, arguments)
            return
        }
        keys.usage?.let { sender.sendMessage(render(sender, it, emptyMap())) }
        sendDetailed(sender, topics)
    }

    /** For unknown subcommands: names the unknown word and offers the closest real command. */
    public fun sendUnknown(sender: CommandSender, arguments: List<String>) {
        sender.sendMessage(render(sender, keys.unknown, mapOf("input" to arguments.joinToString(" "))))
        val suggestion = guide.correct(sender, arguments) ?: "/${guide.label} help"
        val values = mapOf("command" to suggestion)
        ClickableLine.suggest(sender, render(sender, keys.didYouMean, values), suggestion, hint(sender, suggestion))
    }

    /** Options and examples only fit when one command is on screen; a whole group stays a plain list. */
    private fun sendDetailed(sender: CommandSender, topics: List<CommandTopic>) {
        topics.forEach { sendTopic(sender, it) }
        val single = topics.map { it.path }.distinct().size == 1
        if (!single) return
        topics.flatMap { it.detailKeys }.forEach { sender.sendMessage(render(sender, it, emptyMap())) }
    }

    private fun sendPage(sender: CommandSender, topics: List<CommandTopic>, requested: Int) {
        val paged = sender is Player && topics.size > SINGLE_PAGE_LIMIT
        val pages = if (paged) (topics.size + PAGE_SIZE - 1) / PAGE_SIZE else 1
        val page = requested.coerceIn(1, pages)
        keys.header?.let { sender.sendMessage(render(sender, it, emptyMap())) }
        val shown = if (paged) topics.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE) else topics
        shown.forEach { sendTopic(sender, it) }
        if (pages > 1) sendPageLine(sender, page, pages)
    }

    private fun sendPageLine(sender: CommandSender, page: Int, pages: Int) {
        val next = "/${guide.label} help ${if (page == pages) 1 else page + 1}"
        val values = mapOf("page" to page.toString(), "pages" to pages.toString(), "command" to next)
        ClickableLine.run(sender, render(sender, keys.page, values), next)
    }

    private fun sendTopic(sender: CommandSender, topic: CommandTopic) {
        val command = guide.commandFor(topic)
        ClickableLine.suggest(sender, render(sender, topic.textKey, emptyMap()), command, hint(sender, command))
    }

    private fun hint(sender: CommandSender, command: String): String? =
        keys.clickHint?.let { render(sender, it, mapOf("command" to command.trimEnd())) }

    private companion object {
        /** Up to this many lines fit the default chat window, so they stay on one page. */
        const val SINGLE_PAGE_LIMIT = 10
        const val PAGE_SIZE = 8
    }
}
