package org.cubexmc.config

/**
 * Corrects bundled texts that turned out to be wrong, without touching anything an owner wrote.
 *
 * [replacements] maps a key to `old default -> new default`; list every language's old text for a key
 * that is shared by several locale files. A value is replaced only while it still equals one of the
 * old defaults, so customised, missing and unknown keys all stay exactly as they are.
 */
public class ReplaceDefaultTextStep(
    private val from: Int,
    private val to: Int,
    private val description: String,
    private val replacements: Map<String, Map<String, String>>,
) : MigrationStep {
    override fun fromVersion(): Int = from
    override fun toVersion(): Int = to
    override fun description(): String = description

    override fun migrate(context: MigrationContext) {
        val yaml = context.yaml()
        for ((path, texts) in replacements) {
            val replacement = texts[yaml.getString(path) ?: continue] ?: continue
            yaml.set(path, replacement)
        }
    }
}
