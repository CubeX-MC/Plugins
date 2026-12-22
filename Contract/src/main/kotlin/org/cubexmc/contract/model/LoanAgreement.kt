package org.cubexmc.contract.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Signed loan terms and confirmed lifecycle. Principal is escrow only while OFFERED; after
 * activation it belongs to the debtor. An external transfer journal must confirm money movement
 * before the service publishes any transition. This model never performs a Vault operation.
 */
@ConsistentCopyVisibility
data class LoanAgreement private constructor(
    val principal: BigDecimal,
    val repayment: BigDecimal,
    val termMillis: Long,
    val collateralRequired: Boolean,
    val state: State,
    val disbursedAt: Long?,
    val endedAt: Long?,
) {
    enum class State { OFFERED, ACTIVE, REPAID, DEFAULTED, CANCELLED }

    init {
        require(principal.signum() > 0 && repayment >= principal)
        principal.setScale(2, RoundingMode.UNNECESSARY)
        repayment.setScale(2, RoundingMode.UNNECESSARY)
        require(principal.toDouble().isFinite() && repayment.toDouble().isFinite())
        require(termMillis > 0)
        require((disbursedAt != null) == (state in setOf(State.ACTIVE, State.REPAID, State.DEFAULTED)))
        require((endedAt != null) == (state in setOf(State.REPAID, State.DEFAULTED, State.CANCELLED)))
        if (disbursedAt != null) {
            require(disbursedAt >= 0)
            Math.addExact(disbursedAt, termMillis)
        }
        if (endedAt != null) require(endedAt >= (disbursedAt ?: 0L))
        if (state == State.DEFAULTED) require(requireNotNull(endedAt) >= requireNotNull(dueAt()))
    }

    fun dueAt(): Long? = disbursedAt?.let { Math.addExact(it, termMillis) }
    fun escrowedPrincipal(): BigDecimal = if (state == State.OFFERED) principal else BigDecimal.ZERO.setScale(2)
    fun overdue(now: Long): Boolean = state == State.ACTIVE && now >= requireNotNull(dueAt())

    fun activate(at: Long): LoanAgreement {
        require(state == State.OFFERED) { "Loan principal is not available for a second disbursement" }
        return copy(state = State.ACTIVE, disbursedAt = at)
    }

    @JvmOverloads
    fun repay(at: Long, confirmedAt: Long = at): LoanAgreement {
        require(state == State.ACTIVE && at < requireNotNull(dueAt())) { "Only an active, unexpired loan can be repaid" }
        require(confirmedAt >= at)
        return copy(state = State.REPAID, endedAt = confirmedAt)
    }

    fun default(at: Long): LoanAgreement {
        require(overdue(at)) { "Loan repayment deadline has not passed" }
        return copy(state = State.DEFAULTED, endedAt = at)
    }

    fun cancel(at: Long): LoanAgreement {
        require(state == State.OFFERED) { "Disbursed principal cannot be refunded from escrow" }
        return copy(state = State.CANCELLED, endedAt = at)
    }

    /** The debtor keeps collateral on repayment; the creditor receives it only after default. */
    fun collateralRecipient(): ParticipantRole? = when (state) {
        State.REPAID -> ParticipantRole.DEBTOR
        State.DEFAULTED -> ParticipantRole.CREDITOR
        else -> null
    }

    fun validate(contract: Contract) {
        require(contract.type() == ContractType.LOAN)
        val creditor = contract.participant(ParticipantRole.CREDITOR).orElseThrow()
        val debtor = contract.participant(ParticipantRole.DEBTOR).orElseThrow()
        require(contract.participants().size == 2 && creditor.uuid() != null && debtor.uuid() != null && creditor.uuid() != debtor.uuid())
        require(creditor.moneyStake().compareTo(principal) == 0 && creditor.itemStakeCount() == 0)
        require(creditor.stake().size == 1 && creditor.stake().single().isMoney())
        require(debtor.moneyStake().signum() == 0 && (collateralRequired || debtor.itemStakeCount() == 0))
        if (state == State.OFFERED || state == State.CANCELLED) require(debtor.stake().isEmpty())
        require(contract.payouts().isEmpty()) { "Loans cannot use escrow-only payout rules" }
        val expected = when (state) {
            State.OFFERED -> ContractStatus.PENDING_ACCEPT
            State.ACTIVE -> ContractStatus.IN_PROGRESS
            State.REPAID -> ContractStatus.COMPLETED
            State.DEFAULTED -> ContractStatus.EXPIRED
            State.CANCELLED -> ContractStatus.CANCELLED
        }
        require(contract.status() == expected || (state in setOf(State.OFFERED, State.ACTIVE) && contract.status() == ContractStatus.DISPUTED))
        require(disbursedAt == contract.acceptedAt())
        require(endedAt == contract.completedAt())
        if (disbursedAt != null) require(disbursedAt >= contract.createdAt())
        if (state != State.OFFERED && state != State.CANCELLED && collateralRequired) {
            // A claimed terminal collateral keeps its display-only stake; active collateral must be physical.
            require(debtor.itemStakeCount() > 0)
            if (state == State.ACTIVE) require(debtor.itemStakeAmount() > 0)
        }
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "version" to 1, "principal" to principal.toPlainString(), "repayment" to repayment.toPlainString(),
        "term-millis" to termMillis, "collateral-required" to collateralRequired, "state" to state.name,
        "disbursed-at" to disbursedAt, "ended-at" to endedAt,
    )

    companion object {
        @JvmStatic
        fun offer(principal: BigDecimal, repayment: BigDecimal, termMillis: Long, collateralRequired: Boolean): LoanAgreement =
            LoanAgreement(principal.setScale(2, RoundingMode.UNNECESSARY), repayment.setScale(2, RoundingMode.UNNECESSARY),
                termMillis, collateralRequired, State.OFFERED, null, null)

        @JvmStatic
        fun fromMap(map: Map<*, *>): LoanAgreement {
            require(map["version"]?.toString() == "1") { "Unsupported loan format" }
            val collateral = map["collateral-required"] as? Boolean ?: error("Missing collateral requirement")
            fun time(key: String): Long? = map[key]?.let { requireNotNull(it.toString().toLongOrNull()) { "Invalid $key" } }
            return LoanAgreement(BigDecimal(requireNotNull(map["principal"]).toString()),
                BigDecimal(requireNotNull(map["repayment"]).toString()), requireNotNull(time("term-millis")),
                collateral, State.valueOf(requireNotNull(map["state"]).toString()), time("disbursed-at"), time("ended-at"))
        }
    }
}
