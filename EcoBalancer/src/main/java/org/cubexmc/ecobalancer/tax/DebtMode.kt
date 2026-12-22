package org.cubexmc.ecobalancer.tax

import java.util.Locale

enum class DebtMode {
    SKIP,
    DRAIN,
    ALLOW_NEGATIVE,
    INHERIT;

    fun toConfigValue(): String = name.lowercase(Locale.ROOT).replace('_', '-')

    companion object {
        @JvmStatic
        fun fromConfig(value: String?, fallback: DebtMode): DebtMode {
            if (value.isNullOrBlank()) {
                return fallback
            }
            return fromConfigOrNull(value) ?: fallback
        }

        /**
         * 严格解析：返回 `null` 表示既不是空串也不是受支持的值。
         *
         * 事件税的配置校验要能区分"没写（走 inherit）"和"写错（必须拒绝条目）"，
         * 所以不能复用 [fromConfig] 的静默 fallback。
         */
        @JvmStatic
        fun fromConfigOrNull(value: String?): DebtMode? {
            if (value.isNullOrBlank()) {
                return null
            }
            return when (value.trim().lowercase(Locale.ROOT).replace('-', '_')) {
                "skip" -> SKIP
                "drain" -> DRAIN
                "allow_negative" -> ALLOW_NEGATIVE
                "inherit" -> INHERIT
                else -> null
            }
        }
    }
}
