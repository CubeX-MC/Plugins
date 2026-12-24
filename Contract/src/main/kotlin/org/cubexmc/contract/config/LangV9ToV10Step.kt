package org.cubexmc.contract.config

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.config.MigrationContext
import org.cubexmc.config.MigrationStep
import org.cubexmc.core.CubexPlugin
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class LangV9ToV10Step(private val plugin: CubexPlugin) : MigrationStep {
    override fun fromVersion(): Int = 9
    override fun toVersion(): Int = 10
    override fun description(): String = "Add the messages for refused disputes, rulings and unpaid counterparties."
    override fun migrate(context: MigrationContext) {
        val resource = plugin.getResource(context.resourcePath()) ?: run {
            context.warning(context.resourcePath(), "Bundled settlement language resource is missing.")
            return
        }
        val bundled = resource.use { YamlConfiguration.loadConfiguration(InputStreamReader(it, StandardCharsets.UTF_8)) }
        for (key in bundled.getKeys(true)) {
            if (!bundled.isConfigurationSection(key) && !context.yaml().contains(key)) context.yaml()[key] = bundled[key]
        }
    }
}
