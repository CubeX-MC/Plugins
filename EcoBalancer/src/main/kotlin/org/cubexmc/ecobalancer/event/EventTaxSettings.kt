package org.cubexmc.ecobalancer.event

import org.cubexmc.ecobalancer.tax.DebtMode

/**
 * 一次 reload 解析出来的事件税运行配置（不可变）。
 *
 * @property dedupeWindowMillis 同一 `(条目, 玩家)` 重复事件的去重窗口（墙钟毫秒）
 * @property notifyPlayer 条目没有显式 `notify-player` 时的默认通知开关
 * @property globalDebtMode 全局 `debt-mode`；条目 `debt-mode: inherit` 时用它
 */
class EventTaxSettings(
    @JvmField val enabled: Boolean,
    @JvmField val dedupeWindowMillis: Long,
    @JvmField val notifyPlayer: Boolean,
    @JvmField val globalDebtMode: DebtMode,
    @JvmField val entries: List<EventTaxEntry>,
) {
    companion object {
        /** 缺省配置（老配置 / 功能关闭）：不监听、不收税。 */
        @JvmStatic
        fun disabled(globalDebtMode: DebtMode): EventTaxSettings = EventTaxSettings(
            enabled = false,
            dedupeWindowMillis = DEFAULT_DEDUPE_WINDOW_TICKS * 50L,
            notifyPlayer = true,
            globalDebtMode = globalDebtMode,
            entries = emptyList(),
        )

        const val DEFAULT_DEDUPE_WINDOW_TICKS: Long = 40L
        const val MAX_DEDUPE_WINDOW_TICKS: Long = 2400L
    }
}

/** 配置解析结果：合法的 [settings] + 被拒绝条目与警告（由调用方写日志）。 */
class EventTaxParseResult(
    @JvmField val settings: EventTaxSettings,
    @JvmField val rejected: List<String>,
    @JvmField val warnings: List<String>,
    /** `entries` 整体写坏（不是 section）时的错误；非空表示框架被禁用。 */
    @JvmField val frameworkError: String?,
)

/** reload 之后给服主/日志看的摘要。 */
class EventTaxReloadReport(
    @JvmField val enabled: Boolean,
    @JvmField val entryIds: List<String>,
    @JvmField val rejected: List<String>,
    @JvmField val frameworkError: String?,
    @JvmField val listenerRegistered: Boolean,
)
