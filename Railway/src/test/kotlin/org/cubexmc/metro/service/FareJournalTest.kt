package org.cubexmc.metro.service

import java.io.File
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FareJournalTest {
    @TempDir lateinit var directory: File
    @Test fun pendingPaymentSurvivesRestartAndKnownRefundReleasesBlock() {
        val file = File(directory, "journal.tsv")
        val player = UUID.randomUUID(); val owner = UUID.randomUUID(); val op = UUID.randomUUID()
        FareJournal(file).record(op, player, owner, 7.0, "DEPOSIT_PENDING")
        val restarted = FareJournal(file)
        assertTrue(restarted.hasUnresolved(player))
        restarted.record(op, player, owner, 7.0, "REFUNDED")
        assertFalse(FareJournal(file).hasUnresolved(player))
    }
}
