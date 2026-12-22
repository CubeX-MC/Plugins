package org.cubexmc.ecobalancer.event

import org.bukkit.OfflinePlayer
import org.cubexmc.ecobalancer.tax.TaxDecision

/**
 * 一次成功扣款的事件税记录。由 [EventTaxService] 在扣款成功后交给
 * [EventTaxRecorder]，默认实现异步写 `tax_ledger` + `records`。
 */
class EventTaxRecord(
    @JvmField val player: OfflinePlayer,
    @JvmField val entryId: String,
    /** 扣款前同步分配的 operation id（保证每笔真实征收都有账本记录）。 */
    @JvmField val operationId: Int,
    @JvmField val decision: TaxDecision,
    @JvmField val timestamp: Long,
)

/** 事件税记账出口；默认实现见 `EcoBalancer#recordEventTax`。 */
fun interface EventTaxRecorder {
    fun record(record: EventTaxRecord)
}

/** 事件税玩家通知出口；默认实现查语言文件并私聊玩家。 */
fun interface EventTaxNotifier {
    fun notifyCharged(
        player: OfflinePlayer,
        entryId: String,
        amount: Double,
        destination: EventTaxDestination,
    )
}

/** 监听器注册/撤销出口，便于把 Bukkit PluginManager 依赖隔离在服务之外单测。 */
interface EventTaxListenerRegistry {
    fun register(listener: org.bukkit.event.Listener)
    fun unregister(listener: org.bukkit.event.Listener)
}
