package org.cubexmc.metro.update

import org.cubexmc.config.MigrationContext
import org.cubexmc.config.MigrationStep
import org.cubexmc.metro.Metro

/** v2 -> v3: add service GUI prompts without converting or replacing custom text. */
class RailwayServiceLanguageStep(private val plugin: Metro) : MigrationStep {
    override fun fromVersion(): Int = 2
    override fun toVersion(): Int = 3
    override fun description(): String = "Merge Railway service GUI language defaults, preserving custom text."
    override fun migrate(context: MigrationContext) {
        MetroLanguageModernizationStep(plugin).mergeCurrentDefaults(context)
    }
}
