package org.cubexmc.fawereplace

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LanguageKeysTest {
    @Test
    fun `every message used in code exists in both languages`() {
        val call = Regex("""getMessage\(\s*"([a-z_.]+)"""")
        val used = File("src/main/java").walk().filter { it.extension == "kt" }
            .flatMap { file -> call.findAll(file.readText()).map { it.groupValues[1] } }
            .toSortedSet()

        assertTrue(used.size > 50, "only found $used")
        for (locale in listOf("zh_CN", "en_US")) {
            val yaml = YamlConfiguration.loadConfiguration(File("src/main/resources/lang/$locale.yml"))
            assertEquals(emptyList<String>(), used.filterNot(yaml::isString), locale)
        }
    }
}
