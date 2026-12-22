package org.cubexmc.contract.service

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.config.LanguageManager
import org.cubexmc.contract.economy.EconomyService
import org.cubexmc.contract.model.*
import org.cubexmc.contract.storage.*
import org.cubexmc.core.CubexLogger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.*
import java.math.BigDecimal
import java.io.IOException
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger

class LoanServiceTest {
    @TempDir lateinit var directory: Path
    private val creditorId = UUID.randomUUID()
    private val debtorId = UUID.randomUUID()
    private val principal = BigDecimal("100.00")
    private val repayment = BigDecimal("110.00")
    private val creditor = mock(Player::class.java)
    private val debtor = mock(Player::class.java)
    private val invited = mock(OfflinePlayer::class.java)
    private val plugin = mock(ContractPlugin::class.java)
    private val economy = mock(EconomyService::class.java)
    private val events = mock(EventLog::class.java)
    private lateinit var storage: ContractStorage
    private lateinit var transfers: LoanTransferStore
    private lateinit var pending: PendingTransactionStore
    private lateinit var service: LoanService

    @BeforeEach
    fun setup() {
        val logger = CubexLogger(Logger.getAnonymousLogger())
        `when`(plugin.log()).thenReturn(logger)
        val language = mock(LanguageManager::class.java)
        `when`(plugin.lang()).thenReturn(language)
        `when`(language.ui(anyString(), anyMap())).thenAnswer { it.getArgument<String>(0) }
        `when`(plugin.config).thenReturn(YamlConfiguration().also { it["economy.min-reward"] = 1.0 })
        for ((player, id) in listOf(creditor to creditorId, debtor to debtorId)) {
            `when`(player.uniqueId).thenReturn(id)
            `when`(player.name).thenReturn(if (id == creditorId) "Creditor" else "Debtor")
            `when`(player.hasPermission("contract.create")).thenReturn(true)
            `when`(player.hasPermission("contract.accept")).thenReturn(true)
            `when`(player.hasPermission("contract.cancel")).thenReturn(true)
            `when`(player.hasPermission("contract.loan.repay")).thenReturn(true)
        }
        `when`(invited.uniqueId).thenReturn(debtorId)
        `when`(invited.name).thenReturn("Debtor")
        `when`(invited.hasPlayedBefore()).thenReturn(true)
        `when`(economy.has(creditor, principal)).thenReturn(true)
        `when`(economy.has(debtor, repayment)).thenReturn(true)
        `when`(economy.withdraw(creditor, principal)).thenReturn(EconomyService.TransactionResult.ok())
        `when`(economy.withdraw(debtor, repayment)).thenReturn(EconomyService.TransactionResult.ok())
        `when`(economy.deposit(debtorId, principal)).thenReturn(EconomyService.TransactionResult.ok())
        `when`(economy.deposit(creditorId, principal)).thenReturn(EconomyService.TransactionResult.ok())
        `when`(economy.deposit(creditorId, repayment)).thenReturn(EconomyService.TransactionResult.ok())
        storage = ContractStorage(directory.resolve("contract.yml").toFile(), logger)
        transfers = LoanTransferStore(directory.resolve("loan-transfers.yml").toFile())
        pending = PendingTransactionStore(directory.resolve("pending-transactions.yml").toFile(), logger)
        service = LoanService(plugin, storage, economy, transfers, pending, events, null)
    }

    private fun offer(): Contract {
        val result = service.create(creditor, invited, principal, repayment, 1, "Loan", "Signed repayment")
        assertTrue(result.success(), result.reason())
        return requireNotNull(result.contract())
    }

    @Test
    fun reserveDisburseAndRepayPersistOnceAndConserveActualTransfers() {
        val contract = offer()
        assertEquals(ContractStatus.PENDING_ACCEPT, contract.status())
        assertEquals(principal, contract.loanAgreement()?.escrowedPrincipal())
        assertTrue(service.accept(debtor, contract).success())
        assertEquals(LoanAgreement.State.ACTIVE, contract.loanAgreement()?.state)
        assertFalse(service.accept(debtor, contract).success())
        assertTrue(service.repay(debtor, contract).success())
        assertEquals(ContractStatus.COMPLETED, contract.status())
        assertFalse(service.repay(debtor, contract).success())
        transfers.load()
        storage.load()
        service.recover()
        verify(economy, times(1)).withdraw(creditor, principal)
        verify(economy, times(1)).deposit(debtorId, principal)
        verify(economy, times(1)).withdraw(debtor, repayment)
        verify(economy, times(1)).deposit(creditorId, repayment)
        assertTrue(transfers.all().all { it.phase == LoanTransfer.Phase.DONE })
    }

    @Test
    fun uncertainDisbursementIsNotReplayedRefundedOrDefaulted() {
        val contract = offer()
        `when`(economy.deposit(debtorId, principal)).thenReturn(EconomyService.TransactionResult.fail("possible partial credit"))
        assertFalse(service.accept(debtor, contract).success())
        assertTrue(service.held(contract))
        transfers.load()
        storage.load()
        service.recover()
        val reloaded = storage.findById(contract.id()).orElseThrow()
        assertFalse(service.cancel(creditor, reloaded).success())
        assertEquals(0, service.cleanup(Long.MAX_VALUE))
        verify(economy, times(1)).deposit(debtorId, principal)
        verify(economy, never()).deposit(creditorId, principal)
        assertEquals(LoanTransfer.Phase.PAYING, transfers.unresolved(contract.id()).single().phase)
    }

    @Test
    fun unpaidOfferRefundsReservedPrincipalOnce() {
        val contract = offer()
        assertTrue(service.cancel(debtor, contract).success())
        assertEquals(LoanAgreement.State.CANCELLED, contract.loanAgreement()?.state)
        assertFalse(service.cancel(creditor, contract).success())
        service.recover()
        verify(economy, times(1)).deposit(creditorId, principal)
        verify(economy, never()).deposit(debtorId, principal)
    }

    @Test
    fun overdueUnsecuredLoanDoesNotInventAnEscrowRefund() {
        val contract = offer()
        assertTrue(service.accept(debtor, contract).success())
        assertEquals(1, service.cleanup(requireNotNull(contract.loanAgreement()?.dueAt())))
        assertEquals(LoanAgreement.State.DEFAULTED, contract.loanAgreement()?.state)
        assertEquals(ContractStatus.EXPIRED, contract.status())
        assertEquals(0, service.cleanup(Long.MAX_VALUE))
        verify(economy, never()).deposit(creditorId, principal)
        verify(economy, never()).withdraw(debtor, repayment)
    }

    @Test
    fun confirmedReserveResumesAfterContractSaveWithoutASecondWithdrawal() {
        val contract = offer()
        val reserve = transfers.all().single()
        // Simulate disk after the reserve anchor save, before advancing the receipt to DONE.
        val yaml = YamlConfiguration.loadConfiguration(directory.resolve("loan-transfers.yml").toFile())
        yaml["transfers.${reserve.id}.phase"] = "WITHDRAWN"
        yaml.save(directory.resolve("loan-transfers.yml").toFile())
        transfers.load()
        service.recover()
        verify(economy, times(1)).withdraw(creditor, principal)
        assertEquals(LoanTransfer.Phase.DONE, transfers.find(reserve.id)?.phase)
        assertEquals(ContractStatus.PENDING_ACCEPT, contract.status())
    }

    @Test
    fun permissionWrongParticipantAndInsufficientRepaymentFailBeforeMoneyMovement() {
        val contract = offer()
        assertFalse(service.accept(creditor, contract).success())
        `when`(debtor.hasPermission("contract.accept")).thenReturn(false)
        assertFalse(service.accept(debtor, contract).success())
        `when`(debtor.hasPermission("contract.accept")).thenReturn(true)
        assertTrue(service.accept(debtor, contract).success())
        `when`(economy.has(debtor, repayment)).thenReturn(false)
        assertFalse(service.repay(debtor, contract).success())
        verify(economy, never()).withdraw(debtor, repayment)
        assertEquals(LoanAgreement.State.ACTIVE, contract.loanAgreement()?.state)
    }

    @Test
    fun confirmedCreditWithFailedFinalAuditResumesWithoutPayingAgain() {
        val contract = offer()
        val operation = LoanTransfer.prepare(contract.id(), LoanTransfer.Kind.DISBURSE, debtorId, debtorId, principal, 1_000)
        doThrow(IOException("audit unavailable")).`when`(events).appendRequired(contract.id(), "LOAN_DISBURSE_CONFIRMED", operation.id)
        assertFalse(service.accept(debtor, contract).success())
        assertEquals(LoanTransfer.Phase.PAID, transfers.find(operation.id)?.phase)
        assertEquals(LoanAgreement.State.OFFERED, contract.loanAgreement()?.state)
        doNothing().`when`(events).appendRequired(contract.id(), "LOAN_DISBURSE_CONFIRMED", operation.id)
        service.recover()
        assertEquals(LoanAgreement.State.ACTIVE, contract.loanAgreement()?.state)
        assertEquals(LoanTransfer.Phase.DONE, transfers.find(operation.id)?.phase)
        verify(economy, times(1)).deposit(debtorId, principal)
    }

    @Test
    fun unreadableReceiptJournalBlocksAutomaticDefaultAndRetainsAllLoanState() {
        val contract = offer()
        assertTrue(service.accept(debtor, contract).success())
        directory.resolve("loan-transfers.yml").toFile().writeText("version: 2\ntransfers: {}\n")
        assertThrows(IllegalArgumentException::class.java) { transfers.load() }
        assertEquals(0, service.cleanup(Long.MAX_VALUE))
        assertEquals(LoanAgreement.State.ACTIVE, contract.loanAgreement()?.state)
        assertTrue(service.held(contract))
    }

    @Test
    fun uncertainWithdrawalIsRetainedAndCannotBeReplayed() {
        `when`(economy.withdraw(creditor, principal)).thenReturn(EconomyService.TransactionResult.fail("unknown debit"))
        assertFalse(service.create(creditor, invited, principal, repayment, 1, "Loan", "Terms").success())
        assertEquals(LoanTransfer.Phase.WITHDRAWING, transfers.all().single().phase)
        service.recover()
        verify(economy, times(1)).withdraw(creditor, principal)
        verify(economy, never()).deposit(debtorId, principal)
        verify(economy, never()).deposit(creditorId, principal)
    }

    @Test
    fun confirmedCreditWithContractSaveFailureSurvivesNewStorageInstances() {
        val contract = offer()
        val failingStorage = spy(storage)
        doAnswer {
            if (contract.status() == ContractStatus.IN_PROGRESS) throw IOException("contract disk unavailable")
            it.callRealMethod()
        }.`when`(failingStorage).save()
        val failingService = LoanService(plugin, failingStorage, economy, transfers, pending, events, null)
        assertFalse(failingService.accept(debtor, contract).success())
        assertEquals(LoanAgreement.State.OFFERED, contract.loanAgreement()?.state)
        assertEquals(LoanTransfer.Phase.PAID, transfers.unresolved(contract.id()).single().phase)

        val logger = CubexLogger(Logger.getAnonymousLogger())
        val newStorage = ContractStorage(directory.resolve("contract.yml").toFile(), logger).also { it.load() }
        val newTransfers = LoanTransferStore(directory.resolve("loan-transfers.yml").toFile()).also { it.load() }
        LoanService(plugin, newStorage, economy, newTransfers, pending, events, null).recover()
        assertEquals(LoanAgreement.State.ACTIVE, newStorage.findById(contract.id()).orElseThrow().loanAgreement()?.state)
        verify(economy, times(1)).deposit(debtorId, principal)
    }
}
