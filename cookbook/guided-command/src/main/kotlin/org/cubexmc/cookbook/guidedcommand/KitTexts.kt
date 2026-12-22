package org.cubexmc.cookbook.guidedcommand

/** 纯逻辑，不依赖 Bukkit。真实插件把这些放进语言文件，这里写死只为了让范例短一点。 */
object KitTexts {

    val MESSAGES: Map<String, String> = mapOf(
        "guide.header" to "&6—— 礼包指令 ——",
        "guide.unknown" to "&c没有 &e/kit {input} &c这条指令。",
        "guide.did_you_mean" to "&7你是不是想输入 &e{command}&7？",
        "guide.usage" to "&e用法：",
        "guide.click_hint" to "&7点击填入 {command}",
        "guide.page" to "&7第 {page}/{pages} 页，点这里看下一页",
        "help.list" to "&e/kit list &7- 列出所有礼包",
        "help.get" to "&e/kit get <礼包> &7- 领取一个礼包",
        "help.reload" to "&e/kit reload &7- 重新加载配置",
    )

    fun render(key: String, values: Map<String, String>): String =
        values.entries.fold(MESSAGES[key] ?: key) { text, (name, value) -> text.replace("{$name}", value) }
}
