package org.cubexmc.ecobalancer.commands

import org.bukkit.OfflinePlayer
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.cubexmc.ecobalancer.EcoBalancer
import org.cubexmc.ecobalancer.utils.AnalysisFilters
import org.cubexmc.ecobalancer.utils.MessageUtils
import org.cubexmc.ecobalancer.utils.PageUtils
import org.cubexmc.ecobalancer.utils.VaultUtils
import java.util.Locale

class IntervalCommand(private val plugin: EcoBalancer, private val help: EcoCommandHelp) : CommandExecutor {
    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        val filters = AnalysisFilters.parse(args)
        val words = filters.remainingArgs
        val sortWord = words.firstOrNull()?.lowercase(Locale.ROOT)?.takeIf { it in SORT_ORDERS }
        val paging = if (sortWord == null) words else words.drop(1)
        val page = paging.firstOrNull()?.toIntOrNull()
        if (help.rejectUnknownFilters(sender, if (page == null) paging else paging.drop(1))) return true
        showPage(sender, args, filters.criteria, sortWord ?: SORT_ORDERS.first(), page ?: 1)
        return true
    }

    private fun showPage(
        sender: CommandSender,
        args: Array<String>,
        criteria: AnalysisFilters.FilterCriteria,
        sortBy: String,
        page: Int,
    ) {
        val matchedPlayers = AnalysisFilters.collectFilteredPlayers(criteria, plugin.config.getString("stats-world", "")).toMutableList()

        sender.sendMessage(MessageUtils.formatMessage(plugin.langConfig, "messages.interval_sorting", null, plugin.messagePrefix))
        if (sortBy == "balance") {
            matchedPlayers.sortWith { p1, p2 -> java.lang.Double.compare(VaultUtils.getBalance(p2), VaultUtils.getBalance(p1)) }
        } else {
            matchedPlayers.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name ?: "" })
        }

        if (matchedPlayers.isEmpty()) {
            sender.sendMessage(plugin.getFormattedMessage("messages.gini.no_data", null))
            return
        }

        val pageSize = 10
        val totalPages = PageUtils.calculateTotalPages(matchedPlayers.size, pageSize)

        if (!PageUtils.isValidPage(page, totalPages)) {
            sender.sendMessage(MessageUtils.formatMessage(plugin.langConfig, "messages.invalid_page", null, plugin.messagePrefix))
            return
        }

        val headerPlaceholders: MutableMap<String, String> = HashMap()
        val low = criteria.minBalance ?: Double.NEGATIVE_INFINITY
        val up = criteria.maxBalance ?: Double.POSITIVE_INFINITY
        headerPlaceholders["low"] = if (low == Double.NEGATIVE_INFINITY) "∞" else String.format("%.2f", low)
        headerPlaceholders["up"] = if (up == Double.POSITIVE_INFINITY) "∞" else String.format("%.2f", up)

        val cmdFmt = StringBuilder("/ecobal interval")
        for (token in args) {
            if (token.contains(":")) cmdFmt.append(' ').append(token)
        }
        cmdFmt.append(' ').append(sortBy).append(' ').append("%d")
        val commandFormat = cmdFmt.toString()

        PageUtils.renderPagination(
            sender,
            matchedPlayers,
            pageSize,
            page,
            PageUtils.ItemRenderer<OfflinePlayer> { s, player, _ ->
                val balance = VaultUtils.getBalance(player)
                val lastPlayed = player.lastPlayed
                val currentTime = System.currentTimeMillis()
                val daysOffline = (currentTime - lastPlayed) / (1000 * 60 * 60 * 24)

                val placeholders: MutableMap<String, String> = HashMap()
                placeholders["player"] = player.name ?: "Unknown"
                placeholders["balance"] = String.format("%.2f", balance)
                placeholders["days_offline"] = daysOffline.toString()

                s.sendMessage(MessageUtils.formatMessage(plugin.langConfig, "messages.interval_player", placeholders, plugin.messagePrefix))
            },
            "messages.interval_header",
            "messages.interval_footer",
            "messages.interval_page",
            commandFormat,
            plugin.langConfig,
            "messages.invalid_page",
            plugin.messagePrefix,
            headerPlaceholders,
        )
    }

    private companion object {
        val SORT_ORDERS = listOf("alphabet", "balance")
    }
}
