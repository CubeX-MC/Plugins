package org.cubexmc.metro.runtime

/**
 * Folia startup decision point.
 *
 * RW-R01 (root PLAN §5.7) has completed its isolated Folia 26.1.2-8 evidence matrix: lifecycle /
 * reload, real trains, B4 restart reclaim, physics matrix, real-player fare chain (incl. low TPS and
 * Vault bank routing), chunk tickets, 1/2/4/12/32-car trains, same-world and cross-world portals
 * (incl. 32-car round trip), F7 `/rw board` fallback, 100-cycle loops, F10 reload x10, F11 mode
 * switching and third-party listener-thread assertions. Folia is therefore supported; the release
 * descriptor declares `folia-supported: true` and no startup rejection remains.
 *
 * The object is kept as the single audited decision point (and as a stable hook for build-only
 * probes) instead of being deleted.
 */
object FoliaStartupGate {
    const val REASON: String =
        "Folia support is enabled for Railway (root PLAN RW-R01); see docs/folia-rw-r01-design.md."

    /** @return `null` for both Paper and Folia: no startup rejection remains. */
    @JvmStatic
    fun rejectionReason(isFolia: Boolean): String? = null
}
