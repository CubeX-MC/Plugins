package org.cubexmc.contract.storage

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.contract.model.*
import org.cubexmc.core.CubexLogger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.math.BigDecimal
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger

class LoanStorageTest {
    @TempDir lateinit var directory: Path
    private val file get() = directory.resolve("contract.yml").toFile()
    private fun storage() = ContractStorage(file, CubexLogger(Logger.getAnonymousLogger()))
    private fun loan() = Contract.createLoan("loan", Participant(ParticipantRole.CREDITOR, UUID.randomUUID(), "A", listOf(Asset.money(BigDecimal.TEN))),
        Participant(ParticipantRole.DEBTOR, UUID.randomUUID(), "B", emptyList()), "Loan", "Terms", BigDecimal("11.25"), 1_000, false, 1_000, 10_000)

    @Test
    fun loanAndLegacyServiceShareAFileWithoutChangingOldContracts() {
        val store = storage()
        store.put(loan())
        val legacy = Contract.createService("service", UUID.randomUUID(), "Owner", "Title", "", BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, 1_000, 10_000)
        store.put(legacy)
        store.save()
        val reloaded = storage().also { it.load() }
        assertEquals(2, reloaded.all().size)
        assertEquals(BigDecimal("11.25"), reloaded.findById("loan").orElseThrow().loanAgreement()?.repayment)
        assertNull(reloaded.findById("service").orElseThrow().loanAgreement())
        assertFalse(YamlConfiguration.loadConfiguration(file).contains("contracts.service.loan"))
    }

    @Test
    fun activeAndTerminalLoansKeepDisbursedPrincipalOutOfEscrowAcrossReload() {
        val contract = loan()
        contract.status(ContractStatus.IN_PROGRESS)
        contract.acceptedAt(2_000)
        contract.loanAgreement(requireNotNull(contract.loanAgreement()).activate(2_000))
        val store = storage()
        store.put(contract)
        store.save()
        val active = storage().also { it.load() }.findById("loan").orElseThrow()
        assertEquals(BigDecimal("0.00"), active.loanAgreement()?.escrowedPrincipal())
        active.status(ContractStatus.COMPLETED)
        active.completedAt(2_500)
        active.loanAgreement(requireNotNull(active.loanAgreement()).repay(2_500))
        val terminalStore = storage()
        terminalStore.put(active)
        terminalStore.save()
        assertEquals(LoanAgreement.State.REPAID, storage().also { it.load() }.findById("loan").orElseThrow().loanAgreement()?.state)
    }

    @Test
    fun malformedLoanRefusesAnOlderBackupAndPreservesTheLiveMap() {
        val store = storage()
        val original = loan()
        store.put(original)
        store.save()
        file.copyTo(directory.resolve("contract.yml.bak").toFile())
        val yaml = YamlConfiguration.loadConfiguration(file)
        yaml["contracts.loan.loan"] = null
        yaml.save(file)

        assertThrows(IllegalStateException::class.java) { store.load() }
        assertSame(original, store.findById("loan").orElseThrow())
    }

    @Test
    fun mismatchedStatusAndTransferStateCannotBeSaved() {
        val store = storage()
        val contract = loan()
        store.put(contract)
        contract.status(ContractStatus.COMPLETED)
        assertThrows(IllegalArgumentException::class.java) { store.save() }
        assertFalse(file.exists())
    }
}
