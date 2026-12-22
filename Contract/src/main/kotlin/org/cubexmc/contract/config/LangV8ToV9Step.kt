package org.cubexmc.contract.config

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.config.MigrationContext
import org.cubexmc.config.MigrationStep
import org.cubexmc.core.CubexPlugin
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class LangV8ToV9Step(private val plugin: CubexPlugin) : MigrationStep {
    override fun fromVersion(): Int = 8
    override fun toVersion(): Int = 9
    override fun description(): String = "Add completed-contract review command and confirmation text."
    override fun migrate(context: MigrationContext) {
        val resource = plugin.getResource(context.resourcePath()) ?: run {
            context.warning(context.resourcePath(), "Bundled review language resource is missing.")
            return
        }
        val bundled = resource.use { YamlConfiguration.loadConfiguration(InputStreamReader(it, StandardCharsets.UTF_8)) }
        for (key in bundled.getKeys(true)) {
            if (!bundled.isConfigurationSection(key) && !context.yaml().contains(key)) context.yaml()[key] = bundled[key]
        }
    }
}
