package org.cubexmc.metro.update

import org.cubexmc.config.MigrationContext
import org.cubexmc.config.MigrationStep
import org.cubexmc.config.ReplaceDefaultTextStep

/**
 * v4 -> v5: the `line`, `stop` and `portal` help still introduced themselves as Metro. Only headers that
 * are still the bundled wording are replaced. Keys new in v5 need no step: a missing key falls back to
 * the bundled file.
 */
class RailwayHelpHeaderLanguageStep : MigrationStep {
    override fun fromVersion(): Int = 4

    override fun toVersion(): Int = 5

    override fun description(): String = "Name Railway instead of Metro in untouched help headers."

    override fun migrate(context: MigrationContext) {
        val language = context.resourcePath().substringAfterLast('/').removeSuffix(".yml")
        val replacements = METRO_HEADERS[language].orEmpty().mapValues { (_, old) ->
            mapOf(old to old.replace("Metro", "Railway"))
        }
        ReplaceDefaultTextStep(fromVersion(), toVersion(), description(), replacements).migrate(context)
    }

    private companion object {
        val METRO_HEADERS: Map<String, Map<String, String>> = mapOf(
            "zh_CN" to mapOf(
                "line.help_header" to "<green>===== Metro线路管理命令 =====",
                "portal.help_header" to "<green>===== Metro传送门管理命令 =====",
                "stop.help_header" to "<green>===== Metro停靠区管理命令 =====",
            ),
            "zh_TW" to mapOf(
                "line.help_header" to "<green>===== Metro 路線管理指令 =====",
                "portal.help_header" to "<green>===== Metro 傳送門管理指令 =====",
                "stop.help_header" to "<green>===== Metro 停靠區管理指令 =====",
            ),
            "en_US" to mapOf(
                "line.help_header" to "<green>===== Metro Line Management Commands =====",
                "portal.help_header" to "<green>===== Metro Portal Management Commands =====",
                "stop.help_header" to "<green>===== Metro Stop Management Commands =====",
            ),
            "de_DE" to mapOf(
                "line.help_header" to "<green>===== Metro Linienverwaltung Befehle =====",
                "portal.help_header" to "<green>===== Metro Portalverwaltungsbefehle =====",
                "stop.help_header" to "<green>===== Metro Haltebereichsverwaltung Befehle =====",
            ),
            "es_ES" to mapOf(
                "line.help_header" to "<green>===== Comandos de Gestión de Líneas Metro =====",
                "portal.help_header" to "<green>===== Comandos de Gestión de Portales Metro =====",
                "stop.help_header" to "<green>===== Comandos de Gestión de Áreas de Parada Metro =====",
            ),
            "nl_NL" to mapOf(
                "line.help_header" to "<green>===== Metro Lijnbeheer Commando's =====",
                "portal.help_header" to "<green>===== Metro Portaalbeheer Commando's =====",
                "stop.help_header" to "<green>===== Metro Stopgebiedbeheer Commando's =====",
            ),
            "tr_TR" to mapOf(
                "line.help_header" to "<green>===== Metro Hat Yönetim Komutları =====",
                "portal.help_header" to "<green>===== Metro Portal Yönetim Komutları =====",
                "stop.help_header" to "<green>===== Metro Durak Yönetim Komutları =====",
            ),
        )
    }
}
