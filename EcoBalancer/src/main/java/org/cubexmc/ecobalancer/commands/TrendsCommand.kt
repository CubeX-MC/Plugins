package org.cubexmc.ecobalancer.commands

import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.cubexmc.ecobalancer.EcoBalancer
import org.cubexmc.ecobalancer.utils.DatabaseUtils
import org.cubexmc.ecobalancer.utils.EconomicMetrics
import org.cubexmc.ecobalancer.utils.MessageUtils
import org.cubexmc.ecobalancer.utils.SchedulerUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.logging.Level
import kotlin.math.abs

class TrendsCommand(private val plugin: EcoBalancer) : CommandExecutor {
    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        var days = 30
        if (args.isNotEmpty()) {
            days = try {
                val parsed = args[0].toInt()
                if (parsed < 1 || parsed > 365) {
                    MessageUtils.sendMessage(sender, plugin.getFormattedMessage("messages.trends.invalid_days", null), plugin.logger, false)
                    return true
                }
                parsed
            } catch (_: NumberFormatException) {
                MessageUtils.sendMessage(sender, plugin.getFormattedMessage("messages.trends.invalid_days", null), plugin.logger, false)
                return true
            }
        }

        val queryDays = days
        MessageUtils.sendMessage(sender, plugin.getFormattedMessage("messages.trends.loading", null), plugin.logger, false)

        SchedulerUtils.asyncRun(
            plugin,
            Runnable {
                try {
                    val snapshots = DatabaseUtils.getSnapshotHistory(plugin, queryDays, plugin.logger)

                    if (snapshots.isEmpty()) {
                        SchedulerUtils.runTask(plugin, Runnable {
                            MessageUtils.sendMessage(sender, plugin.getFormattedMessage("messages.trends.no_data", null), plugin.logger, false)
                        })
                        return@Runnable
                    }

                    SchedulerUtils.runTask(plugin, Runnable { sendReport(sender, snapshots, queryDays) })
                } catch (exception: Exception) {
                    plugin.logger.log(Level.SEVERE, "Failed to load economy trends", exception)
                    SchedulerUtils.runTask(plugin, Runnable {
                        MessageUtils.sendMessage(sender, plugin.getFormattedMessage("messages.trends.error", null), plugin.logger, false)
                    })
                }
            },
            0,
        )

        return true
    }

    private fun send(sender: CommandSender, key: String, placeholders: Map<String, String> = emptyMap()) {
        MessageUtils.sendMessage(sender, text(key, placeholders), plugin.logger, false)
    }

    private fun text(key: String, placeholders: Map<String, String> = emptyMap()): String =
        plugin.getFormattedMessage("messages.trends.$key", placeholders)

    private fun sendReport(sender: CommandSender, snapshots: List<DatabaseUtils.EconomicSnapshot>, days: Int) {
        val first = snapshots.first()
        val last = snapshots.last()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd")
        val banner = plugin.getFormattedMessage("messages.impact.banner", null)

        sender.sendMessage(banner)
        send(sender, "title")
        send(
            sender,
            "range",
            mapOf(
                "from" to dateFormat.format(Date(first.timestamp)),
                "to" to dateFormat.format(Date(last.timestamp)),
                "days" to days.toString(),
            ),
        )
        send(sender, "samples", mapOf("count" to snapshots.size.toString()))
        sender.sendMessage(banner)

        sendMetric(sender, "section_gini", snapshots, lowerIsBetter = true, { String.format("%.3f", it) }) { it.gini }
        sendMetric(sender, "section_top1", snapshots, lowerIsBetter = true, { String.format("%.1f%%", it) }) { it.top1Pct * 100 }
        sendMetric(sender, "section_money", snapshots, lowerIsBetter = false, EconomicMetrics::formatLargeNumber) { it.totalMoney }
        sendMetric(sender, "section_players", snapshots, lowerIsBetter = false, { it.toInt().toString() }) { it.playerCount.toDouble() }

        send(sender, "section_assessment")
        val assessment = assessmentKey(
            giniChange = last.gini - first.gini,
            top1Change = (last.top1Pct - first.top1Pct) * 100,
            moneyChange = last.totalMoney - first.totalMoney,
        )
        send(sender, "assessment.$assessment")
        sender.sendMessage(banner)
    }

    private fun sendMetric(
        sender: CommandSender,
        titleKey: String,
        snapshots: List<DatabaseUtils.EconomicSnapshot>,
        lowerIsBetter: Boolean,
        format: (Double) -> String,
        value: (DatabaseUtils.EconomicSnapshot) -> Double,
    ) {
        val values = snapshots.map(value)
        val before = values.first()
        val change = values.last() - before
        val percent = if (before > 0) change / before * 100 else 0.0
        val improving = if (lowerIsBetter) change < 0 else change > 0
        send(sender, titleKey)
        send(
            sender,
            if (improving || change == 0.0) "change_better" else "change_worse",
            mapOf(
                "before" to format(before),
                "after" to format(values.last()),
                "delta" to (if (change >= 0) "+" else "-") + format(abs(change)),
                "percent" to String.format("%+.1f%%", percent),
            ),
        )
        sender.sendMessage("  " + chart(values))
        send(sender, "direction.${directionKey(percent, improving)}", mapOf("arrow" to if (change < 0) "↓" else "↑"))
    }

    private fun directionKey(percent: Double, improving: Boolean): String {
        val size = abs(percent)
        if (size < STABLE_PERCENT) return "stable"
        val strength = if (size > MAJOR_PERCENT) "major" else if (size > NOTICEABLE_PERCENT) "noticeable" else "slight"
        return (if (improving) "better_" else "worse_") + strength
    }

    private fun chart(values: List<Double>): String {
        val min = values.min()
        val range = values.max() - min
        if (range == 0.0) return "§7[§8" + "_".repeat(CHART_WIDTH) + "§7]"
        val bars = (0 until CHART_WIDTH).joinToString("") { column ->
            val value = values[column * values.size / CHART_WIDTH]
            CHART_BARS[((value - min) / range * (CHART_BARS.size - 1)).toInt()]
        }
        return "§7[$bars§7]"
    }

    private fun assessmentKey(giniChange: Double, top1Change: Double, moneyChange: Double): String {
        val giniImproves = giniChange < -0.01
        val top1Improves = top1Change < -0.5
        val improvements = listOf(giniImproves, top1Improves, moneyChange > 0).count { it }
        return when {
            improvements == 3 -> "strong"
            improvements == 2 -> "positive"
            improvements == 1 -> "mixed"
            else -> "worsening"
        }
    }

    private companion object {
        const val CHART_WIDTH = 40
        const val STABLE_PERCENT = 0.1
        const val NOTICEABLE_PERCENT = 5.0
        const val MAJOR_PERCENT = 10.0
        val CHART_BARS = listOf("§8_", "§a▁", "§e▄", "§c▇")
    }
}
