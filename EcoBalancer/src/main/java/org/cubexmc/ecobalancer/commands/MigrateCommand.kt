package org.cubexmc.ecobalancer.commands

import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.cubexmc.ecobalancer.EcoBalancer
import org.cubexmc.ecobalancer.utils.ConfigMigrator
import java.io.File
import java.util.Locale

class MigrateCommand(private val plugin: EcoBalancer, private val help: EcoCommandHelp) : CommandExecutor {
    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        if (!sender.hasPermission("ecobalancer.admin")) {
            sender.sendMessage(plugin.getFormattedMessage("messages.no_permission", null))
            return true
        }

        if (args.isEmpty()) {
            help.sendUsage(sender, "migrate")
            return true
        }

        val action = args[0].lowercase(Locale.ROOT)
        val migrator = ConfigMigrator(plugin)

        when (action) {
            "check" -> {
                val configNeeded = migrator.isConfigMigrationNeeded()
                val lang = plugin.config.getString("language", "en_US") ?: "en_US"
                val langNeeded = migrator.isLangMigrationNeeded(lang)

                sender.sendMessage(plugin.getFormattedMessage("messages.migration.status_check", null))
                val configPh: MutableMap<String, String> = HashMap()
                configPh["status"] = status(migrator.getCurrentConfigVersion(), ConfigMigrator.CURRENT_CONFIG_VERSION, configNeeded)
                sender.sendMessage(plugin.getFormattedMessage("messages.migration.status_config_line", configPh))
                val langPh: MutableMap<String, String> = HashMap()
                langPh["lang"] = lang
                langPh["status"] = status(migrator.getCurrentLangVersion(lang), ConfigMigrator.CURRENT_LANG_VERSION, langNeeded)
                sender.sendMessage(plugin.getFormattedMessage("messages.migration.status_lang_line", langPh))

                if (configNeeded || langNeeded) {
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.hint_run", null))
                }
            }
            "run" -> {
                sender.sendMessage(plugin.getFormattedMessage("messages.migration.run_starting", null))
                val configMigrated = migrator.migrateConfig()
                val currentLang = plugin.config.getString("language", "en_US") ?: "en_US"
                val langMigrated = migrator.migrateLanguageFile(currentLang)

                if (configMigrated) {
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.run_config_migrated", null))
                } else {
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.run_config_not_needed", null))
                }

                if (langMigrated) {
                    val migratedLangPh: MutableMap<String, String> = HashMap()
                    migratedLangPh["lang"] = currentLang
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.run_lang_migrated", migratedLangPh))
                } else {
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.run_lang_not_needed", null))
                }
                if (configMigrated || langMigrated) {
                    val report = plugin.reloadConfiguration()
                    if (report.ok()) {
                        val key = if (configMigrated) "messages.migration.run_config_reloaded" else "messages.reload_success"
                        sender.sendMessage(plugin.getFormattedMessage(key, null))
                    } else {
                        sender.sendMessage(plugin.getFormattedMessage("messages.reload_failed", mapOf("stage" to report.failures().first().stage())))
                    }
                }
            }
            "backup" -> {
                sender.sendMessage(plugin.getFormattedMessage("messages.migration.backup_starting", null))
                val configFile = File(plugin.dataFolder, "config.yml")
                val langName = plugin.config.getString("language", "en_US") ?: "en_US"
                val langFile = File(plugin.dataFolder, "lang/$langName.yml")

                migrator.createBackup(configFile, "config")
                if (langFile.exists()) {
                    migrator.createBackup(langFile, "lang_$langName")
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.backup_done", null))
                } else {
                    sender.sendMessage(plugin.getFormattedMessage("messages.migration.backup_lang_missing", null))
                }
            }
            else -> help.sendUsage(sender, "migrate")
        }

        return true
    }

    private fun status(current: Int, target: Int, outdated: Boolean): String = plugin.getFormattedMessage(
        if (outdated) "messages.migration.status_outdated" else "messages.migration.status_current",
        mapOf("current" to current.toString(), "target" to target.toString()),
    )
}
