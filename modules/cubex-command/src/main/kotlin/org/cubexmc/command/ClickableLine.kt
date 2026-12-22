package org.cubexmc.command

import net.md_5.bungee.api.chat.BaseComponent
import net.md_5.bungee.api.chat.ClickEvent
import net.md_5.bungee.api.chat.HoverEvent
import net.md_5.bungee.api.chat.TextComponent
import net.md_5.bungee.api.chat.hover.content.Text
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Sends one already rendered (`§`-coded) line that players can click.
 *
 * Uses the chat components every Spigot and Paper server ships, so it works no matter whether the
 * plugin bundles its own relocated Adventure. Console and RCON receive the plain line.
 */
public object ClickableLine {

    /** Clicking puts [command] into the chat box; nothing runs until the player presses enter. */
    @JvmStatic
    @JvmOverloads
    public fun suggest(target: CommandSender, line: String, command: String, hint: String? = null): Unit =
        send(target, line, ClickEvent.Action.SUGGEST_COMMAND, command, hint)

    /** Clicking runs [command] at once. Only for harmless navigation such as the next help page. */
    @JvmStatic
    @JvmOverloads
    public fun run(target: CommandSender, line: String, command: String, hint: String? = null): Unit =
        send(target, line, ClickEvent.Action.RUN_COMMAND, command, hint)

    private fun send(target: CommandSender, line: String, action: ClickEvent.Action, command: String, hint: String?) {
        if (target !is Player) {
            target.sendMessage(line)
            return
        }
        target.spigot().sendMessage(component(line, action, command, hint))
    }

    internal fun component(line: String, action: ClickEvent.Action, command: String, hint: String?): BaseComponent {
        val root = TextComponent()
        root.extra = TextComponent.fromLegacyText(line).toList()
        root.clickEvent = ClickEvent(action, command)
        if (!hint.isNullOrEmpty()) {
            root.hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, Text(TextComponent.fromLegacyText(hint)))
        }
        return root
    }
}
