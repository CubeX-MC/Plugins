package org.cubexmc.regions.config

import org.cubexmc.config.MigrationContext

/**
 * lang 12 → 13：帮助从两大段文字（`help`、`help-publishing`）改为每条指令一个键
 * （`command-help.*`、`command-guide.*`），这样才能按权限过滤、点击填入、只提示打错的那一条。
 *
 * 旧键不再读取。服主可能改过它们，所以只提示、不删除。
 */
internal class LangV12ToV13Step(locale: String) : FillMissingLanguageKeysStep(locale, 12, 13) {

    override fun migrate(context: MigrationContext) {
        super.migrate(context)
        val retired = RETIRED_KEYS.filter { context.yaml().isSet(it) }
        if (retired.isNotEmpty()) {
            context.warning(
                null,
                "${retired.joinToString()} no longer used: /regions help now reads command-help.*. " +
                    "If you customised the old text, move your wording there.",
            )
        }
    }

    private companion object {
        val RETIRED_KEYS = listOf("help", "help-publishing")
    }
}
