package org.cubexmc.core

import java.util.Locale

/** Shared, platform-neutral guards for Bukkit- and Paper-style command completion callbacks. */
public object CubexCommandSuggestions {
    /**
     * Completes the root argument when the platform supplies zero or one argument.
     *
     * Paper's [BasicCommand][io.papermc.paper.command.brigadier.BasicCommand] may supply an empty
     * argument array, while Bukkit normally represents the same cursor position as one empty
     * argument. This method deliberately has no Paper dependency and normalizes both shapes.
     * It returns `null` once deeper arguments are present so the caller can continue routing.
     */
    @JvmStatic
    public fun root(arguments: Array<out String>, candidates: Iterable<String>): List<String>? {
        if (arguments.size > 1) return null
        return matching(candidates, arguments.firstOrNull().orEmpty())
    }

    @JvmStatic
    public fun matching(candidates: Iterable<String>, prefix: String): List<String> {
        val normalizedPrefix = prefix.lowercase(Locale.ROOT)
        return candidates.filter { it.lowercase(Locale.ROOT).startsWith(normalizedPrefix) }
    }

    /**
     * Finds the [candidates] a mistyped [input] most likely meant, best match first.
     *
     * Case-insensitive. An unfinished word (`rel` for `reload`) counts as a match; otherwise typos
     * are measured with swapped neighbours as a single mistake, so `hlep` still finds `help`.
     * Returns an empty list instead of a far-fetched guess.
     */
    @JvmStatic
    @JvmOverloads
    public fun closest(input: String, candidates: Iterable<String>, limit: Int = 1): List<String> {
        val typed = input.lowercase(Locale.ROOT)
        if (typed.isEmpty()) return emptyList()
        val tolerance = (typed.length + TYPO_RATIO - 1) / TYPO_RATIO
        return candidates.distinct()
            .mapNotNull { candidate ->
                val target = candidate.lowercase(Locale.ROOT)
                val mistakes = when {
                    typed.length >= MIN_PREFIX && target.startsWith(typed) -> 0
                    else -> typoDistance(typed, target)
                }
                if (mistakes <= tolerance && mistakes < target.length) candidate to mistakes else null
            }
            .sortedBy { it.second }
            .take(limit)
            .map { it.first }
    }

    /** Optimal string alignment distance: insert, delete, replace and swap-neighbours each cost 1. */
    private fun typoDistance(left: String, right: String): Int {
        val rows = Array(left.length + 1) { row -> IntArray(right.length + 1) { column -> if (row == 0) column else row } }
        for (row in 1..left.length) {
            for (column in 1..right.length) {
                val replace = rows[row - 1][column - 1] + if (left[row - 1] == right[column - 1]) 0 else 1
                rows[row][column] = minOf(rows[row - 1][column] + 1, rows[row][column - 1] + 1, replace)
                val swapped = row > 1 && column > 1 &&
                    left[row - 1] == right[column - 2] && left[row - 2] == right[column - 1]
                if (swapped) rows[row][column] = minOf(rows[row][column], rows[row - 2][column - 2] + 1)
            }
        }
        return rows[left.length][right.length]
    }

    /** One tolerated mistake per started group of this many typed characters. */
    private const val TYPO_RATIO = 4
    private const val MIN_PREFIX = 2
}
