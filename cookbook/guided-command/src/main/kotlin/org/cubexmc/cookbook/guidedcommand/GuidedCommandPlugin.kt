package org.cubexmc.cookbook.guidedcommand

import java.util.Locale
import org.bukkit.command.CommandExecutor
import org.bukkit.command.TabCompleter
import org.cubexmc.core.CubexCommandSuggestions
import org.cubexmc.core.CubexPlugin

/**
 * Cookbook 06 —— 会自己解释的命令（`CommandGuide` + `CommandGuideView`）。
 *
 * 手写命令最常见的三种难用：打错一个字母刷出整页帮助；帮助列出玩家没权限用的指令；
 * 少写一个参数只回一句"用法错误"。指令表登记一次，这三件事就都有了，而且点一下就能填进聊天框。
 *
 * 它**不是**命令路由：分发仍然是下面这个普通的 `when`（或者 Cloud）。
 */
class GuidedCommandPlugin : CubexPlugin() {

    private val help = KitCommandHelp { key, values -> text().color(KitTexts.render(key, values)) }

    override fun enablePlugin() {
        registerCommand(
            "kit",
            CommandExecutor { sender, _, _, args ->
                val words = args.toList()
                val root = words.firstOrNull()?.lowercase(Locale.ROOT)
                if (help.accepts(sender, words, requiredArguments = if (root == "get") 1 else 0)) {
                    messager().send(sender, text().color("&a执行 /kit ${words.joinToString(" ")}"))
                }
                true
            },
        )
        getCommand("kit")?.tabCompleter = TabCompleter { sender, _, _, args ->
            CubexCommandSuggestions.root(args, help.guide.literals(sender) + "help") ?: emptyList()
        }
    }
}
