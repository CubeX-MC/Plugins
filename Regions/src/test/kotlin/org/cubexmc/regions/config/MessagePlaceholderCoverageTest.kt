package org.cubexmc.regions.config

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * 调用点必须把消息里用到的每个占位符都传进去。
 *
 * 2026-11-30 实服机器人验收（Paper 26.1.2）里，玩家报名后收到的是字面量
 * `/regions game <id> ready`：`game.match.join.ok` 用了 `<id>`，战斗层调用却只传了 `name`。
 * 缺占位符时 MiniMessage 不报错、只原样输出，所以只能靠源码扫描兜住。
 *
 * 扫描所有 `"<语言键>", emptyMap()` 与 `"<语言键>", mapOf(...)` 字面量调用；
 * 动态拼出的键不在范围内（数量少，由各自菜单用例覆盖）。
 */
class MessagePlaceholderCoverageTest {

    @Test
    fun `every literal message call passes the placeholders its text uses`() {
        val messages = flatten(load("/lang/zh_CN.yml")) + flatten(load("/lang/en_US.yml"))
        val call = Regex(""""([a-z][a-z0-9-]*(?:\.[a-z0-9-]+)+)"\s*,\s*""")
        val given = Regex(""""([a-z][a-z0-9_-]*)"\s+to\b""")
        var scanned = 0
        val offenders = ArrayList<String>()

        sourceRoot().walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.forEach { file ->
            val text = file.readText()
            for (match in call.findAll(text)) {
                val key = match.groupValues[1]
                val bodies = messages.filter { it.first == key }.map { it.second }
                if (bodies.isEmpty()) continue
                val rest = text.substring(match.range.last + 1)
                val provided = when {
                    rest.startsWith("emptyMap()") -> emptySet()
                    rest.startsWith("mapOf(") -> given.findAll(balanced(rest)).mapTo(HashSet()) { it.groupValues[1] }
                    else -> continue
                }
                scanned++
                val missing = bodies.flatMap(::placeholders).toSortedSet() - provided
                if (missing.isNotEmpty()) {
                    val line = text.substring(0, match.range.first).count { it == '\n' } + 1
                    offenders += "${file.name}:$line $key missing=$missing"
                }
            }
        }

        assertTrue(scanned > 100, "只扫描到 $scanned 个调用点，源码扫描大概失效了")
        assertEquals(emptyList<String>(), offenders, "这些调用会把 <占位符> 原样显示给玩家")
    }

    /**
     * `GuiText.item(viewer, material, "<键>")` 读的是 `<键>.name` / `<键>.lore`。
     * 键若只是一行字符串，按钮上就显示键名（2026-11-30 机器人爬管理 GUI：比赛管理、查看 diff、返回基础页）。
     */
    @Test
    fun `every literal gui item key has a name entry in both locales`() {
        val locales = listOf(load("/lang/zh_CN.yml"), load("/lang/en_US.yml"))
        val call = Regex("""\bitem\(\s*\w+\s*,\s*[^,()]+(?:\([^)]*\))?\s*,\s*"([a-z][a-z0-9.-]+)"""")
        var scanned = 0
        val missing = ArrayList<String>()
        sourceRoot().walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.forEach { file ->
            for (match in call.findAll(file.readText())) {
                scanned++
                val key = match.groupValues[1]
                if (locales.any { !it.isString("$key.name") }) missing += "${file.name}: $key"
            }
        }
        assertTrue(scanned > 30, "只扫描到 $scanned 个 item() 调用，源码扫描大概失效了")
        assertEquals(emptyList<String>(), missing, "这些按钮会显示键名")
    }

    /** `mapOf(` 开头的文本里，截出与之配对的括号内容。 */
    private fun balanced(text: String): String {
        var depth = 0
        for ((index, char) in text.withIndex()) {
            if (char == '(') depth++
            if (char == ')' && --depth == 0) return text.substring(0, index)
        }
        return text
    }

    private fun placeholders(value: String): Set<String> =
        Regex("<([a-z][a-z0-9_-]*)>").findAll(value.replace("\\<", ""))
            .map { it.groupValues[1] }
            .filterNot { it in MINI_MESSAGE_TAGS }
            .toSet()

    private fun flatten(yaml: YamlConfiguration): List<Pair<String, String>> =
        yaml.getKeys(true).mapNotNull { key -> yaml.getString(key)?.takeIf { yaml.isString(key) }?.let { key to it } }

    private fun sourceRoot(): File =
        listOf("src/main/kotlin", "Regions/src/main/kotlin")
            .map { File(it) }
            .firstOrNull { it.isDirectory }
            ?: error("Cannot locate src/main/kotlin; run the tests from the plugin or repository root.")

    private fun load(resource: String): YamlConfiguration {
        val stream = requireNotNull(javaClass.getResourceAsStream(resource)) { "missing resource $resource" }
        return java.io.InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
    }

    private companion object {
        val MINI_MESSAGE_TAGS = setOf(
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white",
            "bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st", "obfuscated", "obf",
            "reset", "newline", "br",
        )
    }
}
