package org.cubexmc.contract.service

import org.bukkit.configuration.ConfigurationSection
import org.cubexmc.contract.model.ReviewLimitPolicy
import org.cubexmc.contract.storage.ContractReviewStore
import java.util.UUID

object OpenContractLimits {
    @JvmStatic
    fun forPlayer(config: ConfigurationSection, reviews: ContractReviewStore?, player: UUID): Int =
        ReviewLimitPolicy.effectiveLimit(config.getInt("limits.max-open-contracts", 3), reviews?.summary(player)?.points ?: 0L,
            config.getInt("reviews.points-per-slot", 10), config.getInt("reviews.max-bonus-slots", 5),
            config.getInt("reviews.max-penalty-slots", 2))
}
