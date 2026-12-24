package org.cubexmc.contract.service

import org.cubexmc.contract.integration.regions.RegionFundingMetadata
import org.cubexmc.contract.model.Contract
import org.cubexmc.contract.model.ContractStatus
import org.cubexmc.contract.model.ContractType
import org.cubexmc.contract.model.ParticipantRole
import org.cubexmc.contract.model.PayoutCondition
import org.cubexmc.contract.model.PayoutRecipient
import org.cubexmc.contract.model.PayoutRule
import java.math.BigDecimal

/**
 * Answers which stakes of a contract are really held and who may still decide about them.
 *
 * A participant's stake is only a promise until they accept. Paying out by role alone would hand
 * a player money that was never collected, so every generic settlement picks its rules here.
 * ALLIANCE and LOAN keep their own funding records and never reach this code.
 */
internal object EscrowGuard {
    /** Written when a payout may or may not have reached a player; see `ContractService.interruptSettlement`. */
    const val INTERRUPTED_EVENT = "SETTLEMENT_INTERRUPTED"
    const val RECOVERY_EVENT = "SETTLEMENT_RECOVERY_REQUIRED"

    private val FULL_SHARE = BigDecimal("100")

    /** The counterparty pays on acceptance; a disputed record without an acceptance time never had that money. */
    fun counterpartyJoined(contract: Contract): Boolean =
        contract.acceptedAt() != null ||
            contract.status() == ContractStatus.IN_PROGRESS ||
            contract.status() == ContractStatus.SUBMITTED

    /** The rules for [condition], or null when they would hand out a stake nobody has paid yet. */
    fun payoutRules(contract: Contract, condition: PayoutCondition): List<PayoutRule>? {
        val returnsStakes = condition == PayoutCondition.FAILURE || condition == PayoutCondition.TIMEOUT
        if (!counterpartyJoined(contract)) {
            return if (returnsStakes) listOf(creatorRefund(contract, condition)) else null
        }
        val stored = contract.payoutsFor(condition)
        // Wagers saved by early builds only listed party A under FAILURE; TIMEOUT always returned both stakes.
        val dropsPartyB = contract.type() == ContractType.WAGER && condition == PayoutCondition.FAILURE &&
            stored.none { it.source() == ParticipantRole.PARTY_B }
        return if (dropsPartyB) contract.payoutsFor(PayoutCondition.TIMEOUT) else stored
    }

    fun creatorRefund(contract: Contract, condition: PayoutCondition): PayoutRule {
        val creator = if (contract.type() == ContractType.SERVICE) ParticipantRole.OWNER else ParticipantRole.PARTY_A
        return PayoutRule(condition, creator, PayoutRecipient.participant(creator), FULL_SHARE)
    }

    /** Only an admin, after comparing balances, may settle again: a player decision could pay twice. */
    fun needsAdminReview(contract: Contract): Boolean =
        contract.events().any { it.type() == INTERRUPTED_EVENT || it.type() == RECOVERY_EVENT }

    /** The match that holds the wager decides it; its players may not pull it out of reach. */
    fun lockedByRegion(contract: Contract): Boolean =
        !contract.metadata[RegionFundingMetadata.REGION_ID].isNullOrBlank()

    /** An arbiter's ruling stays available after a party disputes, otherwise the losing side could block it. */
    fun canRuleOnWager(contract: Contract): Boolean =
        contract.type() == ContractType.WAGER && counterpartyJoined(contract) && !contract.status().isFinal() &&
            !needsAdminReview(contract) && !lockedByRegion(contract)
}
