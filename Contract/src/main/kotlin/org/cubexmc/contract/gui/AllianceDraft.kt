package org.cubexmc.contract.gui

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Mutable draft for creating an ALLIANCE contract, shared by `/contract alliance` and the hall's
 * create wizard.
 *
 * This class is deliberately pure: it never touches Bukkit, Vault, or a locale. It validates the
 * roster and returns translatable [DraftProblem]s, and [fingerprint] lets the signing confirmation
 * prove that the player is still confirming the exact roster they previewed. Any roster or amount
 * edit between preview and confirmation changes the fingerprint, so the confirmation fails closed
 * instead of funding a different contract.
 */
class AllianceDraft {
    private var title: String? = null
    private var description: String? = null
    private var days: Int? = null
    private var creatorStake: Double? = null
    private val allies: MutableMap<String, Double> = LinkedHashMap()

    fun title(): String? = title

    fun title(title: String?) {
        this.title = title
    }

    fun description(): String? = description

    fun description(description: String?) {
        this.description = description
    }

    fun days(): Int? = days

    fun days(days: Int?) {
        this.days = days
    }

    fun creatorStake(): Double? = creatorStake

    fun creatorStake(creatorStake: Double?) {
        this.creatorStake = creatorStake
    }

    /** Adds an invited ally. A duplicate name (case-insensitive) is rejected without changing the roster. */
    fun addAlly(name: String?, stake: Double?): Boolean {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty() || stake == null) {
            return false
        }
        if (allies.keys.any { it.equals(clean, ignoreCase = true) }) {
            return false
        }
        allies[clean] = stake
        return true
    }

    /** Removes an invited ally by name. Returns whether the roster changed. */
    fun removeAlly(name: String?): Boolean {
        val clean = name?.trim() ?: return false
        val key = allies.keys.firstOrNull { it.equals(clean, ignoreCase = true) } ?: return false
        allies.remove(key)
        return true
    }

    fun allies(): List<AllyEntry> = allies.entries.map { AllyEntry(it.key, it.value) }

    fun hasAlly(name: String?): Boolean {
        val clean = name?.trim() ?: return false
        return allies.keys.any { it.equals(clean, ignoreCase = true) }
    }

    /**
     * A stable identity for "the roster the player just previewed". Includes order because the
     * confirmation shows the roster in insertion order and a swapped roster is a different intent.
     */
    fun fingerprint(): String {
        val builder = StringBuilder()
        builder.append("title=").append(title ?: "").append('\u0001')
        builder.append("description=").append(description ?: "").append('\u0001')
        builder.append("days=").append(days ?: "").append('\u0001')
        builder.append("creator=").append(creatorStake?.let(::stableNumber) ?: "").append('\u0001')
        for (entry in allies.entries) {
            builder.append(entry.key).append(':').append(stableNumber(entry.value)).append('\u0002')
        }
        return builder.toString()
    }

    /** Immutable copy captured at preview time; the service call is built from this only. */
    fun snapshot(): Snapshot? {
        val currentTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val currentDays = days ?: return null
        val stake = creatorStake ?: return null
        return Snapshot(
            currentTitle,
            description?.trim().orEmpty(),
            currentDays,
            toMoney(stake),
            allies().map { Member(it.name, toMoney(it.stake)) },
        )
    }

    /**
     * Returns the first violated rule as a translatable [DraftProblem], or `null` when the draft is
     * ready to open the signing confirmation. Mirrors the service rules, which still re-check
     * everything: this only keeps players from signing a roster the service would reject.
     */
    fun validate(
        minAmount: Double,
        maxAmount: Double,
        minDays: Int,
        maxDays: Int,
        maxDescriptionLength: Int,
    ): DraftProblem? {
        if (title.isNullOrBlank()) {
            return DraftProblem("draft-need-title")
        }
        val currentDays = days ?: return DraftProblem("draft-need-days")
        if (currentDays < minDays || currentDays > maxDays) {
            return DraftProblem("draft-days-range", mapOf("min" to minDays.toString(), "max" to maxDays.toString()))
        }
        val stake = creatorStake ?: return DraftProblem("draft-need-amount")
        if (!stake.isFinite() || stake < minAmount || stake > maxAmount) {
            return DraftProblem("draft-amount-range", mapOf("min" to trim(minAmount), "max" to trim(maxAmount)))
        }
        val roster = allies()
        if (roster.size < MIN_ALLIES) {
            return DraftProblem("err-alliance-roster")
        }
        for (ally in roster) {
            val allyStake = ally.stake
            if (!allyStake.isFinite() || allyStake < minAmount || allyStake > maxAmount) {
                return DraftProblem(
                    "draft-ally-stake-range",
                    mapOf("name" to ally.name, "min" to trim(minAmount), "max" to trim(maxAmount)),
                )
            }
        }
        if ((description?.length ?: 0) > maxDescriptionLength) {
            return DraftProblem("err-description-too-long", mapOf("max" to maxDescriptionLength.toString()))
        }
        return null
    }

    data class AllyEntry(val name: String, val stake: Double)

    data class Member(val name: String, val stake: BigDecimal)

    data class Snapshot(
        val title: String,
        val description: String,
        val days: Int,
        val creatorStake: BigDecimal,
        val allies: List<Member>,
    ) {
        fun memberCount(): Int = allies.size + 1
        fun total(): BigDecimal = allies.fold(creatorStake) { sum, ally -> sum.add(ally.stake) }
        fun allyStakes(): Map<String, BigDecimal> = allies.associateTo(LinkedHashMap()) { it.name to it.stake }
    }

    companion object {
        const val MIN_ALLIES = 2

        /**
         * Parses the chat/tab shorthand for one ally: `Name:20.00` or `Name 20.00`. Returns `null`
         * when the shape is wrong; range checks stay in [validate] so the player sees one rule at a
         * time. Player names cannot contain a colon, so the last colon is the stake separator.
         */
        @JvmStatic
        fun parseAllyEntry(text: String?): AllyEntry? {
            val trimmed = text?.trim().orEmpty()
            if (trimmed.isEmpty()) {
                return null
            }
            val colon = trimmed.lastIndexOf(':')
            val name: String
            val stakeText: String
            if (colon > 0) {
                name = trimmed.substring(0, colon).trim()
                stakeText = trimmed.substring(colon + 1).trim()
            } else {
                val split = trimmed.split(Regex("\\s+"))
                if (split.size < 2) {
                    return null
                }
                stakeText = split.last()
                name = trimmed.substring(0, trimmed.length - stakeText.length).trim()
            }
            if (name.isEmpty() || stakeText.isEmpty()) {
                return null
            }
            val stake = stakeText.toDoubleOrNull() ?: return null
            if (!stake.isFinite()) {
                return null
            }
            return AllyEntry(name, stake)
        }

        private fun stableNumber(value: Double): String = toMoney(value).toPlainString()

        private fun toMoney(value: Double): BigDecimal =
            BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)

        private fun trim(value: Double): String =
            if (value == Math.floor(value) && !value.isInfinite()) value.toLong().toString() else value.toString()
    }
}
