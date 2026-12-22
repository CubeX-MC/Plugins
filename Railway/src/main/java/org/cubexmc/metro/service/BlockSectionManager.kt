package org.cubexmc.metro.service

/**
 * Owner-scoped reservations over shared physical track keys.
 */
class BlockSectionManager {

    private data class Reservation(val owner: java.util.UUID, val keys: Set<String>)
    private val occupiedKeys = HashMap<String, Reservation>()
    private val legacyOwner = java.util.UUID(0L, 0L)

    @Synchronized
    fun tryEnter(sectionKey: String): Boolean = tryEnter(sectionKey, legacyOwner, setOf(sectionKey))

    @Synchronized
    fun tryEnter(sectionKey: String, owner: java.util.UUID, keys: Set<String>): Boolean {
        occupiedKeys[sectionKey]?.let { return it.owner == owner }
        if (occupiedKeys.values.any { reservation -> reservation.owner != owner && overlaps(reservation.keys, keys) }) return false
        occupiedKeys[sectionKey] = Reservation(owner, HashSet(keys))
        return true
    }

    @Synchronized
    fun leave(sectionKey: String) = leave(sectionKey, legacyOwner)

    @Synchronized
    fun leave(sectionKey: String, owner: java.util.UUID) {
        if (occupiedKeys[sectionKey]?.owner == owner) occupiedKeys.remove(sectionKey)
    }

    @Synchronized
    fun isOccupied(sectionKey: String): Boolean = occupiedKeys.containsKey(sectionKey)

    private fun overlaps(first: Set<String>, second: Set<String>): Boolean {
        if (first.any { second.contains(it) }) return true
        fun wildcardMatches(wildcards: Set<String>, candidates: Set<String>): Boolean = wildcards.any { key ->
            key.startsWith("track:") && key.endsWith(":*") && candidates.any { it.startsWith(key.dropLast(1)) }
        }
        return wildcardMatches(first, second) || wildcardMatches(second, first)
    }
}
