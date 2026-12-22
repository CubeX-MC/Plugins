package org.cubexmc.metro.train

import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.PriceRule

/** One immutable fare policy per rider; count actual traversals, including loops. */
internal class JourneyFare(line: Line, private val gameTime: Long, paidBase: Double, val economyActive: Boolean) {
    val id = java.util.UUID.randomUUID()
    var pendingOperation: java.util.UUID? = null
    var pendingAmount = 0.0
    val fareLine = Line(line.id, line.name).also {
        it.owner = line.owner
        it.ticketPrice = line.ticketPrice
        it.priceRule = line.priceRule?.let { rule -> PriceRule.deserialize(rule.serialize()) }
    }
    var distance = 0.0
        private set
    var intervals = 0
        private set
    var settledAmount = paidBase
        private set
    fun addDistance(blocks: Double) { if (blocks.isFinite() && blocks > 0.0) distance += blocks }
    fun completeInterval() { intervals++ }
    fun amountDue(): Double {
        val expected = expectedAmount()
        return (expected - settledAmount).coerceAtLeast(0.0)
    }
    fun markSettled(amount: Double) { settledAmount += amount }
    fun expectedAmount(): Double = fareLine.priceRule?.calculatePrice(distance, intervals, gameTime) ?: fareLine.ticketPrice
    fun checkpoint(player: java.util.UUID): org.cubexmc.metro.service.JourneyStore.Checkpoint =
        org.cubexmc.metro.service.JourneyStore.Checkpoint(id, player, fareLine.id, fareLine.owner,
            expectedAmount(), settledAmount, distance, intervals, pendingOperation, pendingAmount)
}
