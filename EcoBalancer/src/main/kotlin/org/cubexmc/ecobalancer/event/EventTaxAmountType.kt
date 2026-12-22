package org.cubexmc.ecobalancer.event

import java.util.Locale

/** 事件税的计税方式：定额 / 税率 / 复用策略系统。 */
enum class EventTaxAmountType(val configKey: String) {
    /** 定额扣除 `amount.flat`。 */
    FLAT("flat"),

    /** 按余额比例扣除 `amount.percent`（`0.05` = 5%）。 */
    PERCENT("percent"),

    /** 复用 `policies/<name>.yml` 的 bracket / max-deduction / min-balance-protection。 */
    POLICY("policy"),
    ;

    companion object {
        /** 配置里写未知的税型返回 `null`：调用方据此拒绝条目（fail closed）。 */
        @JvmStatic
        fun fromConfig(raw: String?): EventTaxAmountType? {
            val value = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.configKey == value }
        }

        @JvmStatic
        fun configKeys(): List<String> = entries.map { it.configKey }
    }
}
