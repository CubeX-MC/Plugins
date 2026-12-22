package org.cubexmc.metro.runtime

import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Folia support contract after RW-R01: both Paper and Folia startup must be allowed. The gate
 * object is retained as the single audited decision point (and as a hook for build-only probes).
 */
class FoliaStartupGateTest {
    @Test
    fun `allows folia startup`() {
        assertNull(FoliaStartupGate.rejectionReason(true))
    }

    @Test
    fun `allows paper startup`() {
        assertNull(FoliaStartupGate.rejectionReason(false))
    }
}
