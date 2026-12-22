package org.cubexmc.ecobalancer.utils

/**
 * Bundled texts shipped up to language v8 that named commands which never existed, or did not match what
 * the command does. The v9 migration replaces them only where an owner has not changed the wording.
 */
internal object OutdatedLanguageTexts {
    val BY_KEY: Map<String, List<String>> = mapOf(
        "messages.commands.checkall" to listOf(
            "<white>/ecobal checkall <gold>- 检查并清洗全部玩家余额",
            "<white>/ecobal checkall <gold>- Check and clean all player balances",
        ),
        "messages.commands.checkplayer" to listOf(
            "<white>/ecobal checkplayer \\<player> <gold>- 检查并清洗单个玩家余额",
            "<white>/ecobal checkplayer \\<player> <gold>- Check and clean a single player balance",
        ),
        "messages.commands.gini" to listOf(
            "<white>/ecobal gini [days] <gold>- 计算基尼系数",
            "<white>/ecobal gini [days] <gold>- Calculate Gini Coefficient",
        ),
        "messages.commands.concentration" to listOf(
            "<white>/ecobal concentration [%...] <gold>- 财富集中度分析",
            "<white>/ecobal concentration [%...] <gold>- Wealth concentration analysis",
        ),
        "messages.commands.report" to listOf(
            "<white>/ecobal report [operation_id] <gold>- 税收报告",
            "<white>/ecobal report [operation_id] <gold>- Tax report",
        ),
        "messages.commands.checkrecords" to listOf(
            "<white>/ecobal checkrecords [page] <gold>- 查看税收操作记录",
            "<white>/ecobal checkrecords [page] <gold>- View tax operation records",
        ),
        "messages.commands.checkrecord" to listOf(
            "<white>/ecobal checkrecord \\<operation_id> [alphabet|deduction] [page] <gold>- 查看玩家余额变动记录",
            "<white>/ecobal checkrecord \\<operation_id> [alphabet|deduction] [page] <gold>- View player balance change records",
        ),
        "messages.commands.restore" to listOf(
            "<white>/ecobal restore \\<operation_id> <gold>- 恢复操作",
            "<white>/ecobal restore \\<operation_id> <gold>- Restore operation",
        ),
        "messages.commands.stats" to listOf(
            "<white>/ecobal stats \\<number of bars> [low] [up] <gold>- 显示描述性统计",
            "<white>/ecobal stats \\<number of bars> [low] [up] <gold>- Show descriptive statistics",
        ),
        "messages.commands.interval" to listOf(
            "<white>/ecobal interval [alphabet|balance] [low] [up] [page] <gold>- 显示指定区间的玩家",
            "<white>/ecobal interval [alphabet|balance] [low] [up] [page] <gold>- Show players in the specified interval",
        ),
        "messages.commands.perc" to listOf(
            "<white>/ecobal perc \\<balance> [low] [up] <gold>- 显示玩家余额百分位",
            "<white>/ecobal perc \\<balance> [low] [up] <gold>- Show player balance percentile",
        ),
        "messages.commands.health" to listOf(
            "<white>/ecobal health <gold>- 经济健康报告",
            "<white>/ecobal health <gold>- Economy health report",
        ),
        "messages.commands.impact" to listOf(
            "<white>/ecobal impact [operation_id] <gold>- 税收影响分析",
            "<white>/ecobal impact [operation_id] <gold>- Tax impact analysis",
        ),
        "messages.commands.trends" to listOf(
            "<white>/ecobal trends [days] <gold>- 经济趋势报告",
            "<white>/ecobal trends [days] <gold>- Economy trends report",
        ),
        "messages.commands.tax" to listOf(
            "<white>/ecobal tax <gold>- 管理税收配置",
            "<white>/ecobal tax <gold>- Manage tax configuration",
        ),
        "messages.commands.policy" to listOf(
            "<white>/ecobal tax policy \\<list|create|set|execute> <gold>- 通过 tax 命令管理策略",
            "<white>/ecobal tax policy \\<list|create|set|execute> <gold>- Manage policies via tax command",
        ),
        "messages.commands.migrate" to listOf(
            "<white>/ecobal migrate <gold>- 管理配置迁移",
            "<white>/ecobal migrate <gold>- Manage configuration migration",
        ),
        "messages.commands.gui" to listOf(
            "<white>/ecobal gui <gold>- 打开 EcoBalancer 图形界面",
            "<white>/ecobal gui <gold>- Open EcoBalancer GUI",
        ),
        "messages.commands.reload" to listOf(
            "<white>/ecobal reload <gold>- 重载配置文件",
            "<white>/ecobal reload <gold>- Reload configuration file",
        ),
        "messages.all_players_processed" to listOf(
            "<green>所有玩家都已被洗劫:D",
            "<green>All players have been robbed :D",
        ),
        "messages.records_footer" to listOf(
            "<gray><italic>使用 /checkrecords \\<页码> 查看更多。",
            "<gray><italic>Use /checkrecords [page] to view more.",
        ),
        "messages.record_footer" to listOf(
            "<gray><italic>使用 /checkrecord \\<操作ID> [alphabet|deduction] [页码] 查看更多。",
            "<gray><italic>Use /checkrecord \\<operation_id> [alphabet|deduction] [page] to view more.",
        ),
        "messages.interval_footer" to listOf(
            "<gray><italic>使用 /interval \\<page> 查看更多。",
            "<gray><italic>Use /interval \\<page> to view more.",
        ),
        "messages.tax.saved" to listOf(
            "<green>配置已保存到 config.yml",
            "<green>Configuration saved to config.yml",
        ),
        "messages.tax.error_save_failed" to listOf(
            "<red>保存配置失败: <error>",
            "<red>Failed to save configuration: <error>",
        ),
        "messages.tax.set_filter" to listOf(
            "<green>默认征税过滤器已设置为 <white><filter>",
            "<green>Default tax filter set to <white><filter>",
        ),
        "messages.tax.filter_line" to listOf(
            "<gray>默认过滤器: <white><filter>",
            "<gray>Default Filter: <white><filter>",
        ),
        "messages.unknown_command" to listOf(
            "<red>未知子命令。使用 /ecobal help 查看帮助。",
            "<red>Unknown subcommand. Use /ecobal help.",
        ),
    )
}
