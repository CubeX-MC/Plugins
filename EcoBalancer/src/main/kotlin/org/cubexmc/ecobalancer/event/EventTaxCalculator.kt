package org.cubexmc.ecobalancer.event

import org.cubexmc.ecobalancer.policies.TaxPolicy
import kotlin.math.max
import kotlin.math.min

/** 事件税计税：定额 / 余额比例 / 复用策略系统，最后套 min-max 包络。 */
object EventTaxCalculator {

    /**
     * 计算本条目对 [balance] 的请求扣税额。
     *
     * @return `null` 表示配置当前无法满足（例如 `type: policy` 引用的策略已被删除）——
     *   调用方按 fail closed 处理：不扣款并留一条节流 WARNING。
     */
    @JvmStatic
    fun calculate(
        entry: EventTaxEntry,
        balance: Double,
        policyLookup: (String) -> TaxPolicy?,
    ): Double? {
        val raw = when (entry.amountType) {
            EventTaxAmountType.FLAT -> entry.flatAmount
            EventTaxAmountType.PERCENT -> balance * entry.percent
            EventTaxAmountType.POLICY -> {
                val policyName = entry.policyName?.takeUnless { it.isBlank() } ?: return null
                val policy = policyLookup(policyName) ?: return null
                policy.calculateTax(balance) { name -> policyLookup(name) }
            }
        }
        var amount = if (raw.isFinite()) raw else 0.0
        if (entry.maxAmount > 0.0) {
            amount = min(amount, entry.maxAmount)
        }
        if (entry.minAmount > 0.0) {
            amount = max(amount, entry.minAmount)
        }
        return max(0.0, amount)
    }
}
