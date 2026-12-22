package org.cubexmc.command

import java.util.Locale
import org.bukkit.command.CommandSender
import org.cubexmc.core.CubexCommandSuggestions

/**
 * One documented command.
 *
 * @property path the literal words after the root label, lower case: `list`, `admin give`.
 * @property textKey the language key of the whole help line, owned and rendered by the plugin.
 * @property takesArguments whether anything follows [path]; decides the trailing space on click.
 * @property detailKeys extra lines (options, examples) shown for this command alone, never in the list.
 * @property visible must be the same check the command itself performs before running.
 */
public class CommandTopic(
    path: String,
    public val textKey: String,
    public val takesArguments: Boolean = false,
    public val detailKeys: List<String> = emptyList(),
    public val visible: (CommandSender) -> Boolean,
) {
    public val path: String = path.trim().lowercase(Locale.ROOT)
    internal val words: List<String> = this.path.split(' ').filter(String::isNotEmpty)

    /** A topic guarded by a single [permission]; `null` means everybody may see it. */
    @JvmOverloads
    public constructor(
        path: String,
        textKey: String,
        permission: String?,
        takesArguments: Boolean = false,
        detailKeys: List<String> = emptyList(),
    ) : this(
        path,
        textKey,
        takesArguments,
        detailKeys,
        { sender -> permission == null || sender.hasPermission(permission) },
    )
}

/**
 * The catalogue behind `/<label> help`, usage hints, root completion and typo correction.
 *
 * It only *describes* commands. Dispatching stays in the plugin (or Cloud): this is not a router and
 * not a command DSL. Every query is filtered by [CommandTopic.visible], so help, completion and
 * "did you mean" can never reveal a command the sender may not run.
 */
public class CommandGuide(public val label: String, private val topics: List<CommandTopic>) {

    public fun visibleTo(sender: CommandSender): List<CommandTopic> = topics.filter { it.visible(sender) }

    /** The literal words that may follow [parents]: the root subcommands when it is empty. */
    @JvmOverloads
    public fun literals(sender: CommandSender, parents: List<String> = emptyList()): List<String> {
        val prefix = normalize(parents)
        return visibleTo(sender)
            .filter { it.words.size > prefix.size && it.words.subList(0, prefix.size) == prefix }
            .map { it.words[prefix.size] }
            .distinct()
    }

    /**
     * The topics that document [arguments]: the command itself when the typed words name one, or
     * everything below it when they name a group (`admin`). Empty when the first word is unknown.
     */
    public fun resolve(sender: CommandSender, arguments: List<String>): List<CommandTopic> {
        val typed = normalize(arguments)
        val visible = visibleTo(sender)
        for (depth in typed.size downTo 1) {
            val prefix = typed.subList(0, depth)
            val matches = visible.filter { it.words.size >= depth && it.words.subList(0, depth) == prefix }
            if (matches.isEmpty()) continue
            return matches.filter { it.words.size == depth }.ifEmpty { matches }
        }
        return emptyList()
    }

    /**
     * The full command the sender probably meant, with the first misspelt word replaced (or the
     * forgotten group word added) and all other arguments kept, or `null` when nothing is close enough.
     */
    public fun correct(sender: CommandSender, arguments: List<String>): String? {
        val typed = normalize(arguments)
        for (depth in typed.indices) {
            val options = literals(sender, typed.subList(0, depth)) + if (depth == 0) listOf(HELP) else emptyList()
            if (options.isEmpty()) return null
            if (typed[depth] in options) continue
            nestedCommand(sender, typed.subList(0, depth), typed[depth])?.let { nested ->
                return (listOf("/$label", nested.path) + arguments.drop(depth + 1)).joinToString(" ")
            }
            val best = CubexCommandSuggestions.closest(typed[depth], options).firstOrNull() ?: return null
            return (listOf("/$label") + typed.subList(0, depth) + best + arguments.drop(depth + 1)).joinToString(" ")
        }
        return null
    }

    /** `/demo reload` when only `/demo admin reload` exists: the group word was forgotten. */
    private fun nestedCommand(sender: CommandSender, parents: List<String>, word: String): CommandTopic? =
        visibleTo(sender).singleOrNull {
            it.words.size == parents.size + 2 && it.words.subList(0, parents.size) == parents && it.words.last() == word
        }

    /** What a click on [topic] puts into the chat box. */
    public fun commandFor(topic: CommandTopic): String =
        "/$label ${topic.path}".trimEnd() + if (topic.takesArguments) " " else ""

    private fun normalize(words: List<String>): List<String> = words.map { it.lowercase(Locale.ROOT) }

    private companion object {
        /** Every guide has it, so no topic needs to document it. */
        const val HELP = "help"
    }
}
