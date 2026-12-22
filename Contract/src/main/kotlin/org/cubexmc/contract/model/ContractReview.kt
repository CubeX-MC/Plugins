package org.cubexmc.contract.model

import java.nio.charset.StandardCharsets
import java.util.UUID

/** A permanent, directed review of another participant in one completed contract. */
data class ContractReview(
    val contractId: String,
    val reviewer: UUID,
    val reviewerName: String,
    val target: UUID,
    val targetName: String,
    val rating: Int,
    val comment: String,
    val createdAt: Long,
) {
    init {
        require(contractId.isNotBlank() && contractId.length <= 200)
        require(reviewer != target)
        require(reviewerName.isNotBlank() && targetName.isNotBlank())
        require(rating in 1..5)
        require(comment.length <= MAX_COMMENT_LENGTH && comment.none { it.isISOControl() })
        require(createdAt > 0)
    }

    val id: String get() = key(contractId, reviewer, target)
    val points: Int get() = rating - 3

    companion object {
        const val MAX_COMMENT_LENGTH: Int = 200

        @JvmStatic
        fun key(contractId: String, reviewer: UUID, target: UUID): String = UUID.nameUUIDFromBytes(
            "$contractId\u0000$reviewer\u0000$target".toByteArray(StandardCharsets.UTF_8),
        ).toString()
    }
}

data class ReviewSummary(val count: Long, val total: Long, val points: Long) {
    val average: Double get() = if (count == 0L) 0.0 else total.toDouble() / count
}

/** Reviews affect only the existing publishing limit; no provider, tiers, or historical import. */
object ReviewLimitPolicy {
    @JvmStatic
    fun effectiveLimit(base: Int, points: Long, pointsPerSlot: Int, maxBonus: Int, maxPenalty: Int): Int {
        if (base <= 0) return 0
        val change = (points / pointsPerSlot.coerceAtLeast(1))
            .coerceIn(-maxPenalty.coerceAtLeast(0).toLong(), maxBonus.coerceAtLeast(0).toLong())
        return (base.toLong() + change).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }
}
