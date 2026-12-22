package org.cubexmc.ecobalancer.event

import org.cubexmc.ecobalancer.tax.TaxDecision

/** 一个事件税条目的处理结果。 */
enum class EventTaxOutcome {
    /** 已扣款并选了非销毁去向。 */
    CHARGED,

    /** 已扣款，但余额被扣到 0（`debt-mode: drain`）。 */
    DRAINED_TO_ZERO,

    /** 余额不足且 `debt-mode: skip`：没扣款。 */
    INSUFFICIENT_BALANCE_SKIPPED,

    /** 命中免税。 */
    EXEMPT,

    /** 余额 <= 0 / 计算出的税额为 0：没扣款。 */
    ZERO_DEDUCTION,

    /** 玩家没有 Vault 账户。 */
    NO_ACCOUNT,

    /** 经济插件拒绝扣款或抛异常：没扣款、不记账。 */
    ECONOMY_FAILED,

    /** operation id 分配失败：fail closed，没扣款。 */
    OPERATION_ID_FAILED,

    /** 运行时策略被删除等配置无法满足的情形：fail closed，没扣款。 */
    CONFIGURATION_INVALID,

    /** 事件已被取消。 */
    SKIPPED_CANCELLED,

    /** 重复事件（去重窗口内）。 */
    SKIPPED_DUPLICATE,

    /** 条件/余额门槛不匹配。 */
    SKIPPED_CONDITION,

    /** 批量税运行进行中，本次跳过（见设计文档 §8）。 */
    SKIPPED_BUSY,
}

/**
 * 一次事件税处理的可观测结果（日志/测试用）。
 *
 * @property decision 真正做过扣款判定时的账本决策；跳过的条目为 `null`
 */
class EventTaxResult(
    @JvmField val entryId: String,
    @JvmField val outcome: EventTaxOutcome,
    @JvmField val decision: TaxDecision?,
    @JvmField val detail: String? = null,
)
