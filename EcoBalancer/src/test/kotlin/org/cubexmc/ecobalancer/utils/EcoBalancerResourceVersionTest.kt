package org.cubexmc.ecobalancer.utils

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.ecobalancer.utils.ConfigMigrator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** 打包资源里的版本号必须与迁移目标的常量一致，否则新装服务器会立刻跑迁移或永不迁移。 */
class EcoBalancerResourceVersionTest {

    @Test
    fun `bundled config and language versions match the migrator targets`() {
        val config = YamlConfiguration.loadConfiguration(projectPath("src/main/resources/config.yml").toFile())
        assertEquals(ConfigMigrator.CURRENT_CONFIG_VERSION, config.getInt("config-version"))

        for (locale in listOf("en_US", "zh_CN")) {
            val language = YamlConfiguration.loadConfiguration(
                projectPath("src/main/resources/lang/$locale.yml").toFile(),
            )
            assertEquals(ConfigMigrator.CURRENT_LANG_VERSION, language.getInt("lang-version"), locale)
        }
    }

    private fun projectPath(relative: String): Path {
        val path = Path.of(relative)
        return if (Files.exists(path)) path else Path.of("EcoBalancer").resolve(relative)
    }
}
