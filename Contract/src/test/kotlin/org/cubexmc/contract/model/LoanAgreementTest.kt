package org.cubexmc.contract.model

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.UUID

class LoanAgreementTest {
    private fun terms(collateral: Boolean = false) = LoanAgreement.offer(BigDecimal("100.00"), BigDecimal("110.00"), 1_000, collateral)

    @Test
    fun principalLeavesEscrowOnlyOnConfirmedDisbursement() {
        val offered = terms()
        assertEquals(BigDecimal("100.00"), offered.escrowedPrincipal())
        assertNull(offered.dueAt())
        val active = offered.activate(2_000)
        assertEquals(BigDecimal("0.00"), active.escrowedPrincipal())
        assertEquals(3_000, active.dueAt())
        assertThrows(IllegalArgumentException::class.java) { active.activate(2_100) }
        assertThrows(IllegalArgumentException::class.java) { active.cancel(2_100) }
        assertEquals(LoanAgreement.State.OFFERED, offered.state)
    }

    @Test
    fun repaymentAndDefaultHaveDistinctCollateralOwnersAndCannotBothHappen() {
        val active = terms(true).activate(2_000)
        val repaid = active.repay(2_500)
        assertEquals(ParticipantRole.DEBTOR, repaid.collateralRecipient())
        assertThrows(IllegalArgumentException::class.java) { repaid.default(3_000) }
        assertThrows(IllegalArgumentException::class.java) { active.default(2_999) }
        assertThrows(IllegalArgumentException::class.java) { active.repay(3_000) }
        val defaulted = active.default(3_000)
        assertEquals(ParticipantRole.CREDITOR, defaulted.collateralRecipient())
        assertThrows(IllegalArgumentException::class.java) { defaulted.repay(3_100) }
    }

    @Test
    fun signedMoneyAndTimeRejectRoundingNegativeDebtAndOverflow() {
        for (amount in listOf("0", "-1")) assertThrows(IllegalArgumentException::class.java) {
            LoanAgreement.offer(BigDecimal(amount), BigDecimal.TEN, 1_000, false)
        }
        assertThrows(ArithmeticException::class.java) { LoanAgreement.offer(BigDecimal("1.001"), BigDecimal.TEN, 1_000, false) }
        assertThrows(IllegalArgumentException::class.java) { LoanAgreement.offer(BigDecimal.TEN, BigDecimal.ONE, 1_000, false) }
        assertThrows(IllegalArgumentException::class.java) { LoanAgreement.offer(BigDecimal.ONE, BigDecimal.TEN, 0, false) }
        assertThrows(ArithmeticException::class.java) { terms().activate(Long.MAX_VALUE) }
    }

    @Test
    fun serializedLoanCannotClaimRepaymentWithoutADisbursement() {
        val map = terms().toMap().toMutableMap()
        map["state"] = "REPAID"
        map["ended-at"] = 3_000L
        assertThrows(IllegalArgumentException::class.java) { LoanAgreement.fromMap(map) }
        map["version"] = 2
        assertThrows(IllegalArgumentException::class.java) { LoanAgreement.fromMap(map) }
    }

    @Test
    fun allLifecycleStatesRoundTripWithExactDecimalTerms() {
        val offer = terms()
        val active = offer.activate(2_000)
        for (state in listOf(offer, active, active.repay(2_500), active.default(3_000), offer.cancel(1_000))) {
            assertEquals(state, LoanAgreement.fromMap(state.toMap()))
        }
    }

    @Test
    fun factoryCopiesParticipantTermsAndRejectsSelfLoans() {
        val creditor = Participant(ParticipantRole.CREDITOR, UUID.randomUUID(), "A", listOf(Asset.money(BigDecimal("100"))))
        val debtor = Participant(ParticipantRole.DEBTOR, UUID.randomUUID(), "B", emptyList())
        val contract = Contract.createLoan("loan", creditor, debtor, "Title", "Description", BigDecimal("110"), 1_000, false, 1_000, 10_000)
        creditor.stake(emptyList())
        assertEquals(BigDecimal("100.00"), contract.loanAgreement()?.principal)
        contract.loanAgreement()?.validate(contract)
        assertThrows(IllegalArgumentException::class.java) {
            Contract.createLoan("self", debtor, debtor, "Title", "", BigDecimal.TEN, 1_000, false, 1_000, 10_000)
        }
    }
}
