package org.cubexmc.metro.update

import org.cubexmc.config.MigrationContext
import org.cubexmc.config.MigrationStep

/**
 * v3 -> v4: Railway 品牌修正。
 *
 * Railway 的 7 份语言文件是从 Metro 同源拷贝来的，其中 `command.help_header` 与
 * `gui.main_menu.title` 的官方默认值一直写着 "Metro"。新装/重置语言的服务器会拿到
 * 已修正的 jar 默认值，但**升级服**的旧语言文件按既有迁移纪律"只合缺失键、不覆盖已有值"
 * 不会自动改；`/rw help` 仍显示 Metro（2026-10-18 冒烟实测）。
 *
 * 这里只替换**逐字仍等于旧官方默认值**的条目，服主改过的文案原样保留。
 */
class RailwayBrandingLanguageStep : MigrationStep {
    override fun fromVersion(): Int = 3

    override fun toVersion(): Int = 4

    override fun description(): String =
        "Replace Metro-branded bundled help/GUI defaults with Railway, preserving custom text."

    override fun migrate(context: MigrationContext) {
        val language = context.resourcePath().substringAfterLast('/').removeSuffix(".yml")
        val previous = PREVIOUS_DEFAULTS[language] ?: return
        val current = CURRENT_DEFAULTS[language] ?: return
        for ((path, oldValue) in previous) {
            val existing = context.yaml().getString(path)
            val replacement = current[path] ?: continue
            if (existing != null && existing == oldValue) {
                context.yaml().set(path, replacement)
            }
        }
    }

    private companion object {
        /** 旧 jar 里各语言的官方默认值（只匹配这些逐字值）。 */
        val PREVIOUS_DEFAULTS: Map<String, Map<String, String>> = mapOf(
            "zh_CN" to mapOf(
                "command.help_header" to "<green>===== Metro 管理员命令帮助 =====",
                "gui.main_menu.title" to "Metro 管理",
            ),
            "zh_TW" to mapOf(
                "command.help_header" to "<green>===== Metro 管理員指令幫助 =====",
                "gui.main_menu.title" to "Metro 管理",
            ),
            "en_US" to mapOf(
                "gui.main_menu.title" to "Metro Management",
            ),
            "de_DE" to mapOf(
                "command.help_header" to "<green>===== Metro Administrator Befehl Hilfe =====",
                "gui.main_menu.title" to "Metro Verwaltung",
            ),
            "es_ES" to mapOf(
                "command.help_header" to "<green>===== Ayuda de Comandos de Administrador Metro =====",
                "gui.main_menu.title" to "Gestión Metro",
            ),
            "nl_NL" to mapOf(
                "command.help_header" to "<green>===== Metro Beheerder Commando Hulp =====",
                "gui.main_menu.title" to "Metro Beheer",
            ),
            "tr_TR" to mapOf(
                "command.help_header" to "<green>===== Metro Admin Komut Yardımı =====",
                "gui.main_menu.title" to "Metro Yönetimi",
            ),
        )

        /** 当前 jar 里的 Railway 默认值。 */
        val CURRENT_DEFAULTS: Map<String, Map<String, String>> = mapOf(
            "zh_CN" to mapOf(
                "command.help_header" to "<green>===== Railway 管理员命令帮助 =====",
                "gui.main_menu.title" to "Railway 管理",
            ),
            "zh_TW" to mapOf(
                "command.help_header" to "<green>===== Railway 管理員指令幫助 =====",
                "gui.main_menu.title" to "Railway 管理",
            ),
            "en_US" to mapOf(
                "gui.main_menu.title" to "Railway Management",
            ),
            "de_DE" to mapOf(
                "command.help_header" to "<green>===== Railway Administrator Befehl Hilfe =====",
                "gui.main_menu.title" to "Railway Verwaltung",
            ),
            "es_ES" to mapOf(
                "command.help_header" to "<green>===== Ayuda de Comandos de Administrador Railway =====",
                "gui.main_menu.title" to "Gestión Railway",
            ),
            "nl_NL" to mapOf(
                "command.help_header" to "<green>===== Railway Beheerder Commando Hulp =====",
                "gui.main_menu.title" to "Railway Beheer",
            ),
            "tr_TR" to mapOf(
                "command.help_header" to "<green>===== Railway Admin Komut Yardımı =====",
                "gui.main_menu.title" to "Railway Yönetimi",
            ),
        )
    }
}
