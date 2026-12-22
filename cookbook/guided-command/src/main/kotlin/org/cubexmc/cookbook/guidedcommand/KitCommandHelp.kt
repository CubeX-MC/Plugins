package org.cubexmc.cookbook.guidedcommand

import org.bukkit.command.CommandSender
import org.cubexmc.command.CommandGuide
import org.cubexmc.command.CommandGuideKeys
import org.cubexmc.command.CommandGuideView
import org.cubexmc.command.CommandTopic

/**
 * `/kit` 的指令表：**一处登记**，帮助、用法提示、打错字纠正、Tab 补全都从这里出。
 *
 * [render] 是插件自己的语言查找（键 + 占位符 → `§` 文本）。范例里接一张写死的表；
 * 真实插件接 `cubex-i18n`，文字放进 `lang/<语言>.yml`。
 */
class KitCommandHelp(render: (String, Map<String, String>) -> String) {

    val guide: CommandGuide = CommandGuide(
        "kit",
        listOf(
            // 可见性必须与执行时的检查**同一个节点**，否则帮助会列出用不了的指令。
            CommandTopic("list", "help.list", permission = null),
            CommandTopic("get", "help.get", permission = "kit.use", takesArguments = true),
            CommandTopic("reload", "help.reload", permission = "kit.admin"),
        ),
    )

    val view: CommandGuideView = CommandGuideView(guide, KEYS) { _, key, values -> render(key, values) }

    /** 执行前先问一遍：返回 `false` 表示已经给了提示，调用方直接收工。 */
    fun accepts(sender: CommandSender, args: List<String>, requiredArguments: Int = 0): Boolean = when {
        args.isEmpty() || args[0].equals("help", ignoreCase = true) -> {
            view.sendHelp(sender, args.drop(1))
            false
        }
        guide.resolve(sender, args).isEmpty() -> {
            view.sendUnknown(sender, args)
            false
        }
        args.size - 1 < requiredArguments -> {
            view.sendUsage(sender, args)
            false
        }
        else -> true
    }

    private companion object {
        val KEYS = CommandGuideKeys(
            header = "guide.header",
            unknown = "guide.unknown",
            didYouMean = "guide.did_you_mean",
            usage = "guide.usage",
            clickHint = "guide.click_hint",
            page = "guide.page",
        )
    }
}
