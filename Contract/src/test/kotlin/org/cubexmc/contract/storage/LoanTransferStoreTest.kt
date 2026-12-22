package org.cubexmc.contract.storage

import org.cubexmc.contract.model.LoanTransfer
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Path
import java.util.UUID

class LoanTransferStoreTest {
    @TempDir lateinit var directory: Path
    private val actor = UUID.randomUUID()
    private val recipient = UUID.randomUUID()
    private val file get() = directory.resolve("loan-transfers.yml").toFile()
    private fun store() = LoanTransferStore(file)
    private fun operation(kind: LoanTransfer.Kind = LoanTransfer.Kind.REPAY) = LoanTransfer.prepare("loan", kind, actor,
        if (kind == LoanTransfer.Kind.RESERVE) null else recipient, BigDecimal.TEN, 1_000)

    @Test
    fun strictReceiptsSurviveReloadAndRejectSkippedOrStalePhases() {
        val store = store()
        val operation = store.begin(operation())
        store.advance(operation.id, LoanTransfer.Phase.READY, LoanTransfer.Phase.WITHDRAWING, 1_001)
        assertThrows(IllegalArgumentException::class.java) {
            store.advance(operation.id, LoanTransfer.Phase.READY, LoanTransfer.Phase.PAID, 1_002)
        }
        val reload = store().also { it.load() }
        assertTrue(requireNotNull(reload.find(operation.id)).uncertain())
        assertEquals(LoanTransfer.Phase.WITHDRAWING, reload.begin(operation()).phase)
        assertEquals(1, reload.all().size)
    }

    @Test
    fun freshStoreReadsExistingReceiptsBeforeAcceptingAnOperation() {
        val first = store().begin(operation())
        assertEquals(first, store().begin(operation()))
        assertThrows(IllegalArgumentException::class.java) { store().begin(operation(LoanTransfer.Kind.DISBURSE)) }
        assertEquals(1, store().also { it.load() }.all().size)
    }

    @Test
    fun futureOrCorruptReceiptFilesBlockWritesAndPreserveMemory() {
        val store = store()
        val operation = store.begin(operation())
        val future = "version: 2\ntransfers: {}\n"
        file.writeText(future)
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        assertEquals(operation, store.find(operation.id))
        assertThrows(IOException::class.java) {
            store.advance(operation.id, LoanTransfer.Phase.READY, LoanTransfer.Phase.WITHDRAWING, 1_001)
        }
        assertEquals(future, file.readText())
    }

    @Test
    fun failedAtomicReplacementDoesNotAdvanceTheInMemoryReceipt() {
        val store = store()
        val operation = store.begin(operation())
        assertTrue(file.delete())
        assertTrue(file.mkdir())
        java.io.File(file, "occupied").writeText("block replacement")
        assertThrows(IOException::class.java) {
            store.advance(operation.id, LoanTransfer.Phase.READY, LoanTransfer.Phase.WITHDRAWING, 1_001)
        }
        assertEquals(LoanTransfer.Phase.READY, store.find(operation.id)?.phase)
    }
}
