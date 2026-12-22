package org.cubexmc.metro.train

import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.PriceRule
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class JourneyFareTest {
    @Test fun chargesOnlyUnsettledIntervalsAndCountsLoopTraversals() {
        val line = Line("red", "Red")
        line.priceRule = PriceRule(PriceRule.PricingMode.INTERVAL, 2.0).also { it.setPerIntervalRate(5.0) }
        val fare = JourneyFare(line, 6000, 2.0, true)
        repeat(3) {
            fare.completeInterval()
            assertEquals(5.0, fare.amountDue(), 1e-9)
            fare.markSettled(5.0)
            assertEquals(0.0, fare.amountDue(), 1e-9)
        }
        assertEquals(17.0, fare.settledAmount, 1e-9)
    }
    @Test fun preservesPolicyAtBoardingAndKeepsFailedAmountDue() {
        val line = Line("red", "Red")
        line.priceRule = PriceRule(PriceRule.PricingMode.DISTANCE, 2.0).also { it.setPerBlockRate(0.5); it.setMaxPrice(10.0) }
        val fare = JourneyFare(line, 6000, 2.0, true)
        line.priceRule!!.setPerBlockRate(20.0)
        fare.addDistance(4.0)
        assertEquals(2.0, fare.amountDue(), 1e-9)
        assertEquals(2.0, fare.amountDue(), 1e-9)
        fare.markSettled(2.0)
        fare.addDistance(100.0)
        assertEquals(6.0, fare.amountDue(), 1e-9)
    }
}
