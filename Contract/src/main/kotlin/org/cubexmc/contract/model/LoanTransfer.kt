package org.cubexmc.contract.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.util.UUID

/** Write-ahead loan operation. WITHDRAWING/PAYING are ambiguous and must never be replayed. */
@ConsistentCopyVisibility
data class LoanTransfer private constructor(
    val contractId: String,
    val kind: Kind,
    val actor: UUID,
    val recipient: UUID?,
    val amount: BigDecimal,
    val startedAt: Long,
    val phase: Phase,
    val paidAt: Long?,
) {
    enum class Kind { RESERVE, DISBURSE, REPAY, CANCEL }
    enum class Phase { READY, WITHDRAWING, WITHDRAWN, PAYING, PAID, DONE }
    val id: String get() = UUID.nameUUIDFromBytes("$contractId\u0000${kind.name}".toByteArray(StandardCharsets.UTF_8)).toString()

    init {
        require(contractId.isNotBlank() && contractId.length <= 200 && startedAt >= 0 && amount.signum() > 0)
        amount.setScale(2, RoundingMode.UNNECESSARY)
        require(amount.toDouble().isFinite())
        require((recipient == null) == (kind == Kind.RESERVE))
        require(kind !in setOf(Kind.DISBURSE, Kind.CANCEL) || phase !in setOf(Phase.WITHDRAWING, Phase.WITHDRAWN))
        require(kind != Kind.RESERVE || phase !in setOf(Phase.PAYING, Phase.PAID))
        require((paidAt != null) == (kind != Kind.RESERVE && phase in setOf(Phase.PAID, Phase.DONE)))
        if (paidAt != null) require(paidAt >= startedAt)
    }

    fun advance(next: Phase, at: Long = startedAt): LoanTransfer {
        val expected = when (phase) {
            Phase.READY -> if (kind in setOf(Kind.RESERVE, Kind.REPAY)) Phase.WITHDRAWING else Phase.PAYING
            Phase.WITHDRAWING -> Phase.WITHDRAWN
            Phase.WITHDRAWN -> if (kind == Kind.RESERVE) Phase.DONE else Phase.PAYING
            Phase.PAYING -> Phase.PAID
            Phase.PAID -> Phase.DONE
            Phase.DONE -> null
        }
        require(next == expected) { "Invalid loan transfer transition $phase -> $next" }
        return copy(phase = next, paidAt = if (next == Phase.PAID) at else paidAt)
    }

    fun uncertain(): Boolean = phase == Phase.WITHDRAWING || phase == Phase.PAYING
    fun toMap(): Map<String, Any?> = linkedMapOf("contract-id" to contractId, "kind" to kind.name,
        "actor" to actor.toString(), "recipient" to recipient?.toString(), "amount" to amount.toPlainString(),
        "started-at" to startedAt, "phase" to phase.name, "paid-at" to paidAt)

    companion object {
        @JvmStatic
        fun prepare(contractId: String, kind: Kind, actor: UUID, recipient: UUID?, amount: BigDecimal, now: Long): LoanTransfer =
            LoanTransfer(contractId, kind, actor, recipient, amount.setScale(2, RoundingMode.UNNECESSARY), now, Phase.READY, null)

        @JvmStatic
        fun fromMap(map: Map<*, *>): LoanTransfer = LoanTransfer(requireNotNull(map["contract-id"]).toString(),
            Kind.valueOf(requireNotNull(map["kind"]).toString()), UUID.fromString(map["actor"].toString()),
            map["recipient"]?.let { UUID.fromString(it.toString()) }, BigDecimal(requireNotNull(map["amount"]).toString()),
            requireNotNull(map["started-at"]?.toString()?.toLongOrNull()), Phase.valueOf(map["phase"].toString()),
            map["paid-at"]?.let { requireNotNull(it.toString().toLongOrNull()) })
    }
}
