package org.cubexmc.ecobalancer.event

import java.util.Locale

/**
 * 事件税的去处。三者的差别只在"钱最后在哪"，记账口径完全一致。
 */
enum class EventTaxDestination(val configKey: String) {
    /** 扣款后不入账：货币销毁。 */
    DESTROY("destroy"),

    /** 扣款后转进条目自己的专用系统账户（`system-account`）。 */
    SYSTEM("system"),

    /** 扣款后转进现有税金账户（`tax-account` / `tax-account-name`），与定时税同一个国库。 */
    TREASURY("treasury"),
    ;

    companion object {
        /** 配置里写未知的去向返回 `null`：调用方据此拒绝条目（fail closed）。 */
        @JvmStatic
        fun fromConfig(raw: String?): EventTaxDestination? {
            val value = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.configKey == value }
        }

        @JvmStatic
        fun configKeys(): List<String> = entries.map { it.configKey }
    }
}
