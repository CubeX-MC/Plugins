package org.cubexmc.ecobalancer.utils

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AnalysisFiltersTest {
    @Test
    fun `reads every filter in any order`() {
        val result = AnalysisFilters.parse(arrayOf("u:5000", "D:30", "20", "p:0", "lr:10"))

        assertEquals(30, result.criteria.activeWithinDays)
        assertEquals(0, result.criteria.minPlaytimeHours)
        assertEquals(5000.0, result.criteria.maxBalance)
        assertEquals(10.0, result.criteria.minPercentile)
        assertEquals(listOf("20"), result.remainingArgs)
    }

    /** `/ecobal checkall d:-30` must be refused by the caller, not run for everybody. */
    @Test
    fun `values that cannot filter anything are handed back instead of ignored`() {
        val wrong = arrayOf("d:0", "d:-30", "p:-1", "l:NaN", "u:Infinity", "lr:NaN", "d:x", "q:3", "d30")
        val result = AnalysisFilters.parse(wrong)

        assertEquals(wrong.toList(), result.remainingArgs)
        assertNull(result.criteria.activeWithinDays)
        assertNull(result.criteria.minPlaytimeHours)
        assertNull(result.criteria.minBalance)
        assertNull(result.criteria.maxBalance)
        assertNull(result.criteria.minPercentile)
    }
}
