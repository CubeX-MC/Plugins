package org.cubexmc.ecobalancer.event

import org.cubexmc.ecobalancer.tax.DebtMode

/**
 * 一条事件税配置（reload 时解析出的不可变对象）。
 *
 * @property id 条目 ID，同时是账本/记录里的 `policy_name`，也会出现在日志与玩家提示里
 * @property notifyPlayer 条目级通知开关；`null` = 跟随 `event-tax.notify-player`
 */
class EventTaxEntry(
    @JvmField val id: String,
    @JvmField val source: EventTaxSource,
    @JvmField val conditions: EventTaxConditions,
    @JvmField val amountType: EventTaxAmountType,
    @JvmField val flatAmount: Double,
    @JvmField val percent: Double,
    @JvmField val policyName: String?,
    @JvmField val minAmount: Double,
    @JvmField val maxAmount: Double,
    @JvmField val destination: EventTaxDestination,
    @JvmField val systemAccount: String?,
    @JvmField val debtMode: DebtMode,
    @JvmField val notifyPlayer: Boolean?,
)
