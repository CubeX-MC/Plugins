package org.cubexmc.ecobalancer.event

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.regex.Pattern

/** 双语语言键覆盖：源码里引用的 `messages.event_tax.*` 两个语言文件都必须有。 */
class EventTaxLanguageTest {

    @Test
    fun `both bundled locales cover every event tax key used by source`() {
        val keys = HashSet<String>()
        Files.walk(projectPath("src/main")).use { paths ->
            paths.filter { Files.isRegularFile(it) && (it.toString().endsWith(".kt") || it.toString().endsWith(".java")) }
                .forEach { file ->
                    val text = Files.readString(file, StandardCharsets.UTF_8)
                    val matcher = KEY_PATTERN.matcher(text)
                    while (matcher.find()) {
                        keys += matcher.group(1)
                    }
                }
        }

        assertTrue(keys.isNotEmpty(), "expected at least one messages.event_tax.* reference in the sources")
        for (locale in listOf("en_US", "zh_CN")) {
            val language = YamlConfiguration.loadConfiguration(
                projectPath("src/main/resources/lang/$locale.yml").toFile(),
            )
            val missing = keys.filter { language.getString("messages.event_tax.$it") == null }.sorted()
            assertTrue(missing.isEmpty()) { "$locale is missing event tax keys: $missing" }
        }
    }

    private fun projectPath(relative: String): Path {
        val path = Path.of(relative)
        return if (Files.exists(path)) path else Path.of("EcoBalancer").resolve(relative)
    }

    private companion object {
        val KEY_PATTERN: Pattern = Pattern.compile("messages\\.event_tax\\.([A-Za-z0-9_]+)")
    }
}
