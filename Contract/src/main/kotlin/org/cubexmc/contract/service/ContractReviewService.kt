package org.cubexmc.contract.service

import org.bukkit.entity.Player
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.integration.reputation.ReputationDeltaSink
import org.cubexmc.contract.model.Contract
import org.cubexmc.contract.model.ContractReview
import org.cubexmc.contract.model.ContractStatus
import org.cubexmc.contract.model.ContractType
import org.cubexmc.contract.model.Participant
import org.cubexmc.contract.model.ParticipantRole
import org.cubexmc.contract.storage.ContractReviewStore
import org.cubexmc.contract.storage.ContractStorage
import org.cubexmc.contract.storage.PendingTransactionStore
import java.io.IOException
import java.util.UUID

/** Eligibility and exactly-once local commitment; optional reputation mirroring follows the commit. */
class ContractReviewService @JvmOverloads constructor(
    private val plugin: ContractPlugin,
    private val storage: ContractStorage,
    private val reviews: ContractReviewStore,
    private val pending: PendingTransactionStore,
    private val mirror: ReputationDeltaSink = ReputationDeltaSink.NONE,
) {
    fun targets(player: Player, contract: Contract): List<Participant> {
        if (!player.hasPermission(PERMISSION) || !completed(contract) ||
            contract.participantByUuid(player.uniqueId).filter { it.role() != ParticipantRole.MEDIATOR }.isEmpty) return emptyList()
        return contract.participants().filter { participant ->
            val id = participant.uuid()
            participant.role() != ParticipantRole.MEDIATOR && id != null && id != player.uniqueId &&
                !reviews.contains(contract.id(), player.uniqueId, id)
        }
    }

    @Synchronized
    fun validate(player: Player, contractId: String, target: UUID, rating: Int, comment: String): ServiceResult {
        fun fail(key: String): ServiceResult = ServiceResult.fail(plugin.lang().ui(key))
        if (!player.hasPermission(PERMISSION)) return fail("review-no-permission")
        val contract = storage.findById(contractId).orElse(null) ?: return fail("review-contract-missing")
        if (!completed(contract)) return fail("review-completed-only")
        val reviewer = contract.participantByUuid(player.uniqueId).orElse(null)
        val recipient = contract.participantByUuid(target).orElse(null)
        if (reviewer == null || reviewer.role() == ParticipantRole.MEDIATOR || recipient == null ||
            recipient.role() == ParticipantRole.MEDIATOR || target == player.uniqueId) return fail("review-participants-only")
        if (rating !in 1..5) return fail("review-invalid-rating")
        if (comment.length > ContractReview.MAX_COMMENT_LENGTH || comment.any { it.isISOControl() }) return fail("review-invalid-comment")
        if (reviews.contains(contract.id(), player.uniqueId, target)) return fail("review-duplicate")
        try {
            if (pending.loadAll().any { it.contractId() == contract.id() }) return fail("review-unresolved")
        } catch (ex: Exception) {
            plugin.log().warn("Cannot verify review settlement journal", ex)
            return fail("review-unresolved")
        }
        return ServiceResult.ok(contract)
    }

    @Synchronized
    fun submit(player: Player, contractId: String, target: UUID, rating: Int, comment: String): ServiceResult {
        val validation = validate(player, contractId, target, rating, comment)
        if (!validation.success()) return validation
        val contract = requireNotNull(validation.contract())
        val recipient = contract.participantByUuid(target).orElseThrow()
        val entry = ContractReview(contract.id(), player.uniqueId, player.name, target,
            recipient.displayName() ?: target.toString(), rating, comment, System.currentTimeMillis())
        try {
            if (!reviews.add(entry)) return ServiceResult.fail(plugin.lang().ui("review-duplicate"))
        } catch (ex: IOException) {
            plugin.log().warn("Could not persist contract review", ex)
            return ServiceResult.fail(plugin.lang().ui("review-save-failed"))
        }
        try {
            mirror.add(target, "review-count", 1.0)
            mirror.add(target, "review-total", rating.toDouble())
            mirror.add(target, "review-points", entry.points.toDouble())
        } catch (ex: Exception) {
            plugin.log().warn("Review committed locally; optional reputation mirror failed", ex)
        } catch (ex: LinkageError) {
            plugin.log().warn("Review committed locally; optional reputation mirror is incompatible", ex)
        }
        return ServiceResult.ok(contract)
    }

    private fun completed(contract: Contract): Boolean = contract.status() == ContractStatus.COMPLETED &&
        (contract.type() != ContractType.ALLIANCE || contract.allianceAgreement()?.allAccepted() == true)

    companion object { const val PERMISSION: String = "contract.review.submit" }
}
