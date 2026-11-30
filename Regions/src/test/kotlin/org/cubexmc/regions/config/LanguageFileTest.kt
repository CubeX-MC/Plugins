package org.cubexmc.regions.config

import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.InputStreamReader

class LanguageFileTest {
    @Test
    fun `shipped locales expose exactly the same keys`() {
        val chinese = keys("/lang/zh_CN.yml")
        val english = keys("/lang/en_US.yml")

        // A key present in one locale but not the other renders as the raw key path in game, so the
        // two files have to move together.
        assertEquals(emptySet<String>(), chinese - english, "keys missing from en_US")
        assertEquals(emptySet<String>(), english - chinese, "keys missing from zh_CN")
    }

    @Test
    fun `both locales match the declared baseline version`() {
        val expected = RegionBaseline.files.single { it.path == "lang/zh_CN.yml" }.version
        for (path in listOf("/lang/zh_CN.yml", "/lang/en_US.yml")) {
            assertEquals(expected, load(path).getInt("lang-version"), path)
        }
    }

    @Test
    fun `english locale carries no leftover source language text`() {
        val english = load("/lang/en_US.yml")
        val untranslated = english.getKeys(true)
            .filterNot { english.isConfigurationSection(it) }
            .filterNot { NATIVE_LANGUAGE_NAMES.contains(it) }
            .filter { key -> values(english, key).any { CJK.containsMatchIn(it) } }

        assertEquals(emptyList<String>(), untranslated)
    }


    @Test
    fun `menu entries that build a button expose a name`() {
        val chinese = load("/lang/zh_CN.yml")
        val loreKeys = chinese.getKeys(true).filter { it.startsWith("gui.") && it.endsWith(".lore") }

        assertTrue(loreKeys.isNotEmpty())
        for (loreKey in loreKeys) {
            val nameKey = loreKey.removeSuffix(".lore") + ".name"
            assertTrue(chinese.contains(nameKey), "$loreKey has no matching $nameKey")
        }
    }

    @Test
    fun `every value is MiniMessage, with no legacy colour codes left behind`() {
        for (path in listOf("/lang/zh_CN.yml", "/lang/en_US.yml")) {
            val yaml = load(path)
            for (key in yaml.getKeys(true).filterNot { yaml.isConfigurationSection(it) }) {
                for (value in values(yaml, key)) {
                    // A leftover &-code renders as literal "&a" text under MiniMessage rather than
                    // as a colour, and nothing else in the pipeline would notice.
                    assertTrue(!LEGACY_CODE.containsMatchIn(value), "$path:$key still uses legacy colours: $value")
                    MiniMessage.miniMessage().deserialize(value)
                }
            }
        }
    }

    @Test
    fun `usage syntax stays literal instead of resolving as a placeholder`() {
        val yaml = load("/lang/zh_CN.yml")

        // `/regions rollback <id>` is help text, but `id` is also a real placeholder name elsewhere.
        // Only the escape keeps the two apart, so assert on the rendered output rather than the file.
        val rendered = PlainTextComponentSerializer.plainText().serialize(
            MiniMessage.miniMessage().deserialize(
                yaml.getString("gui.history.rollback-hint")!!,
                Placeholder.unparsed("id", "arena"),
            ),
        )

        assertTrue(rendered.contains("<revision>"), "expected a literal <revision> in: $rendered")
        assertTrue(rendered.contains("arena"), "expected the id placeholder to resolve in: $rendered")
    }

    private fun values(yaml: YamlConfiguration, key: String): List<String> =
        if (yaml.isList(key)) yaml.getStringList(key) else listOfNotNull(yaml.getString(key))

    private fun keys(resource: String): Set<String> = load(resource).getKeys(true).toSet()

    /**
     * Bukkit 把带点的键当路径：同一层里既有 `eliminated: "..."` 又有 `eliminated.broadcast: "..."`
     * 时，后者把前者整段换成子节，字符串就没了——玩家看到 `MemorySection[...]`（2026-11-30 实服）。
     * 用不拆路径的原始 YAML 检查：标量键不能同时是同层带点键的前缀。
     */
    @Test
    fun `no scalar key is shadowed by a dotted sibling key`() {
        for (path in listOf("/lang/zh_CN.yml", "/lang/en_US.yml", "/config.yml", "/templates.yml")) {
            val raw = requireNotNull(javaClass.getResourceAsStream(path)).use {
                org.yaml.snakeyaml.Yaml().load<Any?>(InputStreamReader(it, Charsets.UTF_8))
            }
            val clashes = ArrayList<String>()
            fun walk(node: Any?, prefix: String) {
                val map = node as? Map<*, *> ?: return
                val keys = map.keys.map { it.toString() }
                for (key in keys) {
                    if (map[key] !is Map<*, *> && keys.any { it.startsWith("$key.") }) clashes += "$prefix$key"
                    walk(map[key], "$prefix$key.")
                }
            }
            walk(raw, "")
            assertEquals(emptyList<String>(), clashes, "$path 里这些字符串会被同层带点键覆盖")
        }
    }

    private fun load(resource: String): YamlConfiguration {
        val stream = requireNotNull(javaClass.getResourceAsStream(resource)) { "missing resource $resource" }
        return InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
    }

    private companion object {
        /**
         * 语言名字按惯例用**它自己的语言**写（中文 / English），
         * 英文界面里出现"中文"不是漏翻，而是语言选择器的正确做法。
         */
        val NATIVE_LANGUAGE_NAMES = setOf("gui.lobby.language.zh_CN", "gui.lobby.language.en_US")

        val CJK = Regex("[\\u4e00-\\u9fff]")
        val LEGACY_CODE = Regex("(?i)&(#[0-9a-f]{6}|[0-9a-fk-or])")
    }
}
