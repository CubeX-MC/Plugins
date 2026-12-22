package org.cubexmc.ecobalancer.event

import java.util.Locale

/**
 * 事件税支持的事件源。
 *
 * 新增一个源 = 加枚举值 + 在 [EventTaxListener] 里加一个事件映射方法（见
 * `docs/event-tax-design.md` §3）。税目、条件、去向逻辑全部复用，**不需要再写一个税**。
 */
enum class EventTaxSource(val configKey: String) {
    /** 玩家死亡。事实：keepInventory 最终生效值、是否被玩家击杀、世界名。 */
    PLAYER_DEATH("player_death"),
    ;

    companion object {
        /** 配置里写未知的源返回 `null`：调用方据此拒绝条目（fail closed）。 */
        @JvmStatic
        fun fromConfig(raw: String?): EventTaxSource? {
            val value = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.configKey == value }
        }

        @JvmStatic
        fun configKeys(): List<String> = entries.map { it.configKey }
    }
}
