package org.cubexmc.metro.service

import java.io.File
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class JourneyStoreTest {
    @TempDir lateinit var directory: File
    private fun checkpoint(operation: UUID? = null, amount: Double = 0.0) = JourneyStore.Checkpoint(
        UUID.randomUUID(), UUID.randomUUID(), "red.branch", UUID.randomUUID(), 17.0, 2.0, 30.0, 3, operation, amount)
    private fun store() = JourneyStore(File(directory, "journeys.yml"))

    @Test fun interruptedJourneyPreservesActualUnpaidFareExactlyOnceAcrossRestarts() {
        val entry = checkpoint()
        store().apply { load(); checkpoint(entry); flush() }
        val journal = FareJournal(File(directory, "fares.tsv"))
        val restarted = store().apply { load() }
        assertEquals(1, restarted.recoverInterrupted(journal))
        assertEquals(15.0, journal.get(entry.journey)!!.amount)
        assertEquals("DEBT_DUE", journal.get(entry.journey)!!.stage)
        assertTrue(journal.hasUnresolved(entry.player))
        assertEquals(0, store().apply { load() }.recoverInterrupted(journal))
    }

    @Test fun crashAfterPaymentButBeforeSettlementCheckpointNeverChargesPaidIncrementAgain() {
        val operation = UUID.randomUUID()
        val entry = checkpoint(operation, 15.0)
        store().apply { load(); checkpoint(entry); flush() }
        val journal = FareJournal(File(directory, "fares.tsv"))
        journal.record(operation, entry.player, entry.owner, 15.0, "PAID")
        store().apply { load(); recoverInterrupted(journal) }
        assertNull(journal.get(entry.journey))
        assertFalse(journal.hasUnresolved(entry.player))
    }

    @Test fun unknownPaymentIsNotDuplicatedAsDebtButLaterUnpaidDistanceIsRetained() {
        val operation = UUID.randomUUID()
        val entry = checkpoint(operation, 10.0)
        store().apply { load(); checkpoint(entry); flush() }
        val journal = FareJournal(File(directory, "fares.tsv"))
        journal.record(operation, entry.player, entry.owner, 10.0, "DEPOSIT_PENDING")
        store().apply { load(); recoverInterrupted(journal) }
        assertEquals("DEPOSIT_PENDING", journal.get(operation)!!.stage)
        assertEquals(5.0, journal.get(entry.journey)!!.amount)
    }

    @Test fun crashBeforePaymentIntentPreservesEntireDebtAndSuccessfulExitRemovesCheckpoint() {
        val entry = checkpoint(UUID.randomUUID(), 15.0)
        val first = store().apply { load(); checkpoint(entry); flush() }
        val journal = FareJournal()
        store().apply { load(); recoverInterrupted(journal) }
        assertEquals(15.0, journal.get(entry.journey)!!.amount)
        first.remove(entry.journey); first.flush()
        assertNull(store().apply { load() }.get(entry.journey))
    }

    @Test fun malformedCheckpointDoesNotOverwriteLastFileOrCurrentState() {
        val entry = checkpoint()
        val store = store().apply { load(); checkpoint(entry); flush() }
        File(directory, "journeys.yml").writeText("schema-version: 99\n")
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        assertEquals(entry, store.get(entry.journey))
        assertThrows(IllegalStateException::class.java) { store.close() }
        assertEquals("schema-version: 99\n", File(directory, "journeys.yml").readText())
    }

    @Test fun missingCheckpointFieldsAreRejectedInsteadOfSilentlyForgettingDebt() {
        val file = File(directory, "journeys.yml")
        file.writeText("schema-version: 1\njourneys:\n  ${UUID.randomUUID()}:\n    player: ${UUID.randomUUID()}\n    line: red\n")
        val store = store()
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        assertThrows(IllegalStateException::class.java) { store.flush() }
    }

    @Test fun closingWithDisabledProviderPreservesDebtBeforeAnyRestart() {
        val entry = checkpoint(UUID.randomUUID(), 15.0)
        val journal = FareJournal(File(directory, "fares.tsv"))
        val store = store().apply { load() }
        store.completeUnsettled(entry, journal)
        assertEquals(15.0, journal.get(entry.journey)!!.amount)
        assertTrue(journal.hasUnresolved(entry.player))
        assertEquals(0, store().apply { load() }.recoverInterrupted(journal))
    }

    @Test fun malformedNumericFieldCannotBecomeZeroAndEraseUnpaidFare() {
        val entry = checkpoint()
        val file = File(directory, "journeys.yml")
        store().apply { load(); checkpoint(entry); flush() }
        file.writeText(file.readText().replace("expected: 17.0", "expected: invalid"))
        val store = store()
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        assertThrows(IllegalStateException::class.java) { store.close() }
    }
}
