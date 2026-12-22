package org.cubexmc.ecobalancer.event

import org.cubexmc.ecobalancer.policies.TaxPolicy
import org.cubexmc.ecobalancer.tax.DebtMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class EventTaxCalculatorTest {

    @Test
    fun `flat amount ignores the balance`() {
        assertEquals(25.0, EventTaxCalculator.calculate(entry(EventTaxAmountType.FLAT, flat = 25.0), 1_000.0) { null }!!, 0.0001)
    }

    @Test
    fun `percent amount is a fraction of the balance`() {
        assertEquals(50.0, EventTaxCalculator.calculate(entry(EventTaxAmountType.PERCENT, percent = 0.05), 1_000.0) { null }!!, 0.0001)
    }

    @Test
    fun `policy amount reuses the bracket system`() {
        val policy = TaxPolicy("default").apply {
            taxBrackets = listOf(mapOf("threshold" to 1_000.0, "rate" to 0.10))
            minBalanceProtection = 0.0
            maxDeductionPerPlayer = 0.0
        }

        val amount = EventTaxCalculator.calculate(entry(EventTaxAmountType.POLICY, policyName = "default"), 2_000.0) {
            if (it == "default") policy else null
        }

        assertEquals(200.0, amount!!, 0.0001)
    }

    @Test
    fun `missing policy fails closed with null instead of charging zero`() {
        assertNull(EventTaxCalculator.calculate(entry(EventTaxAmountType.POLICY, policyName = "ghost"), 2_000.0) { null })
    }

    @Test
    fun `max bound caps the amount before the min bound raises it`() {
        val capped = entry(EventTaxAmountType.FLAT, flat = 100.0).copyForTest(minAmount = 10.0, maxAmount = 40.0)
        assertEquals(40.0, EventTaxCalculator.calculate(capped, 1_000.0) { null }!!, 0.0001)

        val raised = entry(EventTaxAmountType.FLAT, flat = 1.0).copyForTest(minAmount = 25.0, maxAmount = 40.0)
        assertEquals(25.0, EventTaxCalculator.calculate(raised, 1_000.0) { null }!!, 0.0001)
    }

    private fun entry(
        type: EventTaxAmountType,
        flat: Double = 0.0,
        percent: Double = 0.0,
        policyName: String? = null,
    ): EventTaxEntry = EventTaxEntry(
        id = "death-tax",
        source = EventTaxSource.PLAYER_DEATH,
        conditions = EventTaxConditions.defaults(),
        amountType = type,
        flatAmount = flat,
        percent = percent,
        policyName = policyName,
        minAmount = 0.0,
        maxAmount = 0.0,
        destination = EventTaxDestination.TREASURY,
        systemAccount = null,
        debtMode = DebtMode.INHERIT,
        notifyPlayer = null,
    )

    private fun EventTaxEntry.copyForTest(minAmount: Double, maxAmount: Double): EventTaxEntry = EventTaxEntry(
        id = id,
        source = source,
        conditions = conditions,
        amountType = amountType,
        flatAmount = flatAmount,
        percent = percent,
        policyName = policyName,
        minAmount = minAmount,
        maxAmount = maxAmount,
        destination = destination,
        systemAccount = systemAccount,
        debtMode = debtMode,
        notifyPlayer = notifyPlayer,
    )
}
