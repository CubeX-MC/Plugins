package org.cubexmc.contract.service

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.economy.EconomyService
import org.cubexmc.contract.model.*
import org.cubexmc.contract.model.LoanTransfer.Kind
import org.cubexmc.contract.model.LoanTransfer.Phase
import org.cubexmc.contract.storage.*
import java.math.BigDecimal
import java.util.UUID

/** Called only under ContractService's monitor, shared with claims and all legacy mutations. */
internal class LoanService(
    private val plugin: ContractPlugin,
    private val storage: ContractStorage,
    private val economy: EconomyService,
    private val transfers: LoanTransferStore,
    private val pending: PendingTransactionStore,
    private val events: EventLog,
    private val reviews: ContractReviewStore?,
) {
    fun create(creditor: Player, debtor: OfflinePlayer, principal: BigDecimal, repayment: BigDecimal,
               days: Int, title: String, description: String): ServiceResult {
        if (!creditor.hasPermission("contract.create")) return fail("review-no-permission")
        if (creditor.uniqueId == debtor.uniqueId || (!debtor.isOnline && !debtor.hasPlayedBefore())) return fail("loan-invalid")
        val config = plugin.config
        val maxOpen = OpenContractLimits.forPlayer(config, reviews, creditor.uniqueId)
        if (!creditor.hasPermission("contract.bypass.limit") && maxOpen > 0 &&
            storage.all().count { it.ownerUuid() == creditor.uniqueId && it.status().countsAsOwnerActive() } >= maxOpen) return fail("loan-limit")
        if (days !in config.getInt("limits.min-deadline-days", 1)..config.getInt("limits.max-deadline-days", 7) ||
            title.isBlank() || title.length > config.getInt("limits.max-title-length", 80) ||
            description.length > config.getInt("limits.max-description-length", 500)) return fail("loan-invalid")
        if (principal < BigDecimal.valueOf(config.getDouble("economy.min-reward", 100.0)) ||
            principal > BigDecimal.valueOf(config.getDouble("economy.max-reward", 100_000.0)) ||
            repayment > BigDecimal.valueOf(config.getDouble("economy.max-reward", 100_000.0))) return fail("loan-invalid")
        val now = System.currentTimeMillis()
        val contract = try {
            val term = Math.multiplyExact(days.toLong(), 86_400_000L)
            Contract.createLoan(UUID.randomUUID().toString(),
                Participant(ParticipantRole.CREDITOR, creditor.uniqueId, creditor.name, listOf(Asset.money(principal))),
                Participant(ParticipantRole.DEBTOR, debtor.uniqueId, debtor.name ?: debtor.uniqueId.toString(), emptyList()),
                title, description, repayment, term, false, now, Math.addExact(now, term))
        } catch (ex: Exception) { return fail("loan-invalid") }
        if (!economy.has(creditor, principal)) return fail("loan-funds")
        return try {
            val operation = transfers.begin(LoanTransfer.prepare(contract.id(), Kind.RESERVE, creditor.uniqueId, null, principal, now))
            contract.metadata[anchor(Kind.RESERVE)] = operation.id
            contract.status(ContractStatus.DISPUTED) // Not available until reserve is durably confirmed.
            events.appendRequired(contract.id(), "LOAN_RESERVE_PREPARED", operation.id)
            storage.put(contract)
            try { storage.save() } catch (ex: Exception) { storage.remove(contract.id()); throw ex }
            execute(operation, creditor)
        } catch (ex: Exception) { review(contract.id(), ex) }
    }

    fun accept(player: Player, contract: Contract): ServiceResult {
        if (!player.hasPermission("contract.accept")) return fail("review-no-permission")
        if (!current(contract) || player.uniqueId != contract.contractorUuid()) return fail("loan-party")
        if (contract.status() != ContractStatus.PENDING_ACCEPT || contract.isExpired(System.currentTimeMillis())) return fail("loan-state")
        if (held(contract) || !reserved(contract)) return fail("loan-review")
        val cap = plugin.config.getInt("limits.max-active-accepted-contracts", 3)
        if (!player.hasPermission("contract.bypass.limit") && cap > 0 && storage.all().count {
            it.contractorUuid() == player.uniqueId && it.status().countsAsContractorActive()
        } >= cap) return fail("loan-limit")
        // Collateral offers stay disabled until their inventory handoff has its own recovery gate.
        if (terms(contract).collateralRequired) return fail("loan-review")
        return prepareAndExecute(contract, Kind.DISBURSE, player.uniqueId, player.uniqueId, terms(contract).principal, player)
    }

    fun repay(player: Player, contract: Contract): ServiceResult {
        if (!player.hasPermission("contract.loan.repay")) return fail("review-no-permission")
        if (!current(contract) || player.uniqueId != contract.contractorUuid()) return fail("loan-party")
        val agreement = terms(contract)
        if (agreement.state != LoanAgreement.State.ACTIVE || agreement.overdue(System.currentTimeMillis())) return fail("loan-state")
        if (held(contract)) return fail("loan-review")
        if (!economy.has(player, agreement.repayment)) return fail("loan-funds")
        return prepareAndExecute(contract, Kind.REPAY, player.uniqueId, requireNotNull(contract.ownerUuid()), agreement.repayment, player)
    }

    fun cancel(player: Player, contract: Contract): ServiceResult {
        if (!player.hasPermission("contract.cancel")) return fail("review-no-permission")
        if (!current(contract) || !contract.relatedTo(player.uniqueId)) return fail("loan-party")
        if (terms(contract).state != LoanAgreement.State.OFFERED || held(contract) || !reserved(contract)) return fail("loan-state")
        return prepareAndExecute(contract, Kind.CANCEL, player.uniqueId, requireNotNull(contract.ownerUuid()), terms(contract).principal, player)
    }

    fun held(contract: Contract): Boolean = try {
        transfers.unresolved(contract.id()).isNotEmpty() || pending.loadAll().any { it.contractId() == contract.id() }
    } catch (ex: Exception) { true }

    fun recover() {
        for (operation in transfers.all().filter { it.phase != Phase.DONE }) execute(operation, null)
    }

    fun cleanup(now: Long): Int {
        var changed = 0
        for (contract in storage.all().filter { it.type() == ContractType.LOAN && !it.status().isFinal() }) {
            if (held(contract)) continue
            val agreement = terms(contract)
            if (agreement.state == LoanAgreement.State.OFFERED && contract.isExpired(now) && reserved(contract)) {
                if (prepareAndExecute(contract, Kind.CANCEL, requireNotNull(contract.ownerUuid()), requireNotNull(contract.ownerUuid()),
                    agreement.principal, null).success()) changed++
            } else if (agreement.overdue(now) && contract.status() == ContractStatus.IN_PROGRESS) {
                val oldStatus = contract.status()
                val oldCompleted = contract.completedAt()
                val oldClaims = contract.itemClaims()
                try {
                    events.appendRequired(contract.id(), "LOAN_DEFAULTED", "Repayment deadline passed; principal is not refunded from escrow")
                    contract.status(ContractStatus.EXPIRED)
                    contract.completedAt(now)
                    contract.loanAgreement(agreement.default(now))
                    val collateral = contract.escrowedItems(ParticipantRole.DEBTOR)
                    if (collateral.isNotEmpty()) contract.itemClaims(mapOf(ParticipantRole.CREDITOR to mapOf(ParticipantRole.DEBTOR to collateral)))
                    storage.save()
                    changed++
                } catch (ex: Exception) {
                    contract.status(oldStatus)
                    contract.completedAt(oldCompleted)
                    contract.itemClaims(oldClaims)
                    contract.loanAgreement(agreement)
                    review(contract.id(), ex)
                }
            }
        }
        return changed
    }

    private fun prepareAndExecute(contract: Contract, kind: Kind, actor: UUID, recipient: UUID, amount: BigDecimal,
                                  player: Player?): ServiceResult = try {
        val operation = transfers.begin(LoanTransfer.prepare(contract.id(), kind, actor, recipient, amount, System.currentTimeMillis()))
        val oldStatus = contract.status()
        val key = anchor(kind)
        val previous = contract.metadata[key]
        contract.metadata[key] = operation.id
        contract.status(ContractStatus.DISPUTED)
        try { storage.save() } catch (ex: Exception) {
            contract.status(oldStatus)
            if (previous == null) contract.metadata.remove(key) else contract.metadata[key] = previous
            throw ex
        }
        events.appendRequired(contract.id(), "LOAN_${kind.name}_PREPARED", operation.id)
        execute(operation, player)
    } catch (ex: Exception) { review(contract.id(), ex) }

    private fun execute(initial: LoanTransfer, actor: Player?): ServiceResult {
        var operation = initial
        val contract = storage.findById(operation.contractId).orElse(null) ?: return review(operation.contractId, IllegalStateException("Missing loan contract"))
        return try {
            validate(operation, contract)
            if (operation.uncertain()) return review(contract.id(), IllegalStateException("Uncertain Vault ${operation.phase}; reconcile before resuming"))
            if (pending.loadAll().any { it.contractId() == contract.id() }) return fail("loan-review")
            if (operation.phase == Phase.READY && operation.kind in setOf(Kind.RESERVE, Kind.REPAY)) {
                val player = actor?.takeIf { it.uniqueId == operation.actor } ?: Bukkit.getPlayer(operation.actor)
                    ?: return fail("loan-offline")
                if (!economy.has(player, operation.amount)) return fail("loan-funds")
                events.appendRequired(contract.id(), "LOAN_WITHDRAW_CALL", operation.id)
                operation = transfers.advance(operation.id, Phase.READY, Phase.WITHDRAWING, System.currentTimeMillis())
                val response = economy.withdraw(player, operation.amount)
                if (!response.success()) return review(contract.id(), IllegalStateException(response.reason()))
                operation = transfers.advance(operation.id, Phase.WITHDRAWING, Phase.WITHDRAWN, System.currentTimeMillis())
            }
            if (operation.kind == Kind.RESERVE && operation.phase == Phase.WITHDRAWN) {
                finalizeConfirmed(contract, operation)
                transfers.advance(operation.id, Phase.WITHDRAWN, Phase.DONE, System.currentTimeMillis())
                return ServiceResult.ok(contract, operation.amount)
            }
            if (operation.phase == Phase.READY || operation.phase == Phase.WITHDRAWN) {
                events.appendRequired(contract.id(), "LOAN_DEPOSIT_CALL", operation.id)
                operation = transfers.advance(operation.id, operation.phase, Phase.PAYING, System.currentTimeMillis())
                val response = economy.deposit(requireNotNull(operation.recipient), operation.amount)
                if (!response.success()) return review(contract.id(), IllegalStateException(response.reason()))
                operation = transfers.advance(operation.id, Phase.PAYING, Phase.PAID, System.currentTimeMillis())
            }
            if (operation.phase == Phase.PAID) {
                finalizeConfirmed(contract, operation)
                transfers.advance(operation.id, Phase.PAID, Phase.DONE, System.currentTimeMillis())
            }
            ServiceResult.ok(contract, operation.amount)
        } catch (ex: Exception) { review(contract.id(), ex) }
    }

    private fun validate(operation: LoanTransfer, contract: Contract) {
        require(current(contract) && contract.metadata[anchor(operation.kind)] == operation.id)
        val agreement = terms(contract)
        val creditor = requireNotNull(contract.ownerUuid())
        val debtor = requireNotNull(contract.contractorUuid())
        require(operation.amount.compareTo(if (operation.kind == Kind.REPAY) agreement.repayment else agreement.principal) == 0)
        when (operation.kind) {
            Kind.RESERVE -> require(operation.actor == creditor && operation.recipient == null && agreement.state == LoanAgreement.State.OFFERED)
            Kind.DISBURSE -> require(operation.actor == debtor && operation.recipient == debtor && reserved(contract) &&
                operation.startedAt < contract.expiresAt() && agreement.state in setOf(LoanAgreement.State.OFFERED, LoanAgreement.State.ACTIVE))
            Kind.REPAY -> require(operation.actor == debtor && operation.recipient == creditor &&
                agreement.state in setOf(LoanAgreement.State.ACTIVE, LoanAgreement.State.REPAID) && operation.startedAt < requireNotNull(agreement.dueAt()))
            Kind.CANCEL -> require(operation.actor in setOf(creditor, debtor) && operation.recipient == creditor && reserved(contract) &&
                agreement.state in setOf(LoanAgreement.State.OFFERED, LoanAgreement.State.CANCELLED))
        }
        require(transfers.unresolved(contract.id()).all { it.id == operation.id }) { "Conflicting loan operations" }
    }

    private fun finalizeConfirmed(contract: Contract, operation: LoanTransfer) {
        val previous = terms(contract)
        val oldStatus = contract.status()
        val oldAccepted = contract.acceptedAt()
        val oldCompleted = contract.completedAt()
        val oldClaims = contract.itemClaims()
        val paidAt = operation.paidAt ?: operation.startedAt
        val target = when (operation.kind) {
            Kind.RESERVE -> LoanAgreement.State.OFFERED
            Kind.DISBURSE -> LoanAgreement.State.ACTIVE
            Kind.REPAY -> LoanAgreement.State.REPAID
            Kind.CANCEL -> LoanAgreement.State.CANCELLED
        }
        if (previous.state == target && (operation.kind != Kind.RESERVE || oldStatus == ContractStatus.PENDING_ACCEPT)) {
            if (operation.kind == Kind.DISBURSE) require(previous.disbursedAt == operation.paidAt)
            if (operation.kind == Kind.REPAY || operation.kind == Kind.CANCEL) require(previous.endedAt == operation.paidAt)
            return
        }
        try {
            when (operation.kind) {
                Kind.RESERVE -> contract.status(ContractStatus.PENDING_ACCEPT)
                Kind.DISBURSE -> {
                    contract.status(ContractStatus.IN_PROGRESS)
                    contract.acceptedAt(paidAt)
                    contract.loanAgreement(previous.activate(paidAt))
                }
                Kind.REPAY -> {
                    contract.status(ContractStatus.COMPLETED)
                    contract.completedAt(paidAt)
                    // The repayment was authorized before the deadline; a delayed confirmed credit remains valid.
                    contract.loanAgreement(previous.repay(operation.startedAt, paidAt))
                    val collateral = contract.escrowedItems(ParticipantRole.DEBTOR)
                    if (collateral.isNotEmpty()) contract.itemClaims(mapOf(ParticipantRole.DEBTOR to mapOf(ParticipantRole.DEBTOR to collateral)))
                }
                Kind.CANCEL -> {
                    contract.status(ContractStatus.CANCELLED)
                    contract.completedAt(paidAt)
                    contract.loanAgreement(previous.cancel(paidAt))
                }
            }
            events.appendRequired(contract.id(), "LOAN_${operation.kind.name}_CONFIRMED", operation.id)
            storage.save()
        } catch (ex: Exception) {
            contract.status(oldStatus)
            contract.acceptedAt(oldAccepted)
            contract.completedAt(oldCompleted)
            contract.itemClaims(oldClaims)
            contract.loanAgreement(previous)
            throw ex
        }
    }

    private fun reserved(contract: Contract): Boolean = contract.metadata[anchor(Kind.RESERVE)]?.let { transfers.find(it) }?.let {
        it.kind == Kind.RESERVE && it.contractId == contract.id() && it.actor == contract.ownerUuid() && it.phase == Phase.DONE &&
            it.amount.compareTo(terms(contract).principal) == 0
    } == true
    private fun current(contract: Contract): Boolean = contract.type() == ContractType.LOAN && storage.findById(contract.id()).orElse(null) === contract
    private fun terms(contract: Contract): LoanAgreement = requireNotNull(contract.loanAgreement()).also { it.validate(contract) }
    private fun anchor(kind: Kind): String = "loan-${kind.name.lowercase(java.util.Locale.ROOT)}-op"
    private fun fail(key: String): ServiceResult = ServiceResult.fail(plugin.lang().ui(key))
    private fun review(id: String, ex: Exception): ServiceResult {
        plugin.log().warn("Loan $id remains held for recovery: ${ex.message}")
        return fail("loan-review")
    }
}
