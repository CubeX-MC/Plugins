package org.cubexmc.metro.service

import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BlockSectionOwnershipTest {
    @Test fun unrecordedNetworkConflictsWithRecordedTrackButNotAnotherWorld() {
        val sections = BlockSectionManager()
        val first = UUID.randomUUID(); val second = UUID.randomUUID()
        assertTrue(sections.tryEnter("unrecorded", first, setOf("track:world:*")))
        assertFalse(sections.tryEnter("recorded", second, setOf("track:world:2,64,0")))
        assertTrue(sections.tryEnter("elsewhere", second, setOf("track:nether:2,64,0")))
    }
    @Test fun overlappingTrackConflictsAcrossLineAndDirectionAndOnlyOwnerCanRelease() {
        val sections = BlockSectionManager()
        val first = UUID.randomUUID(); val second = UUID.randomUUID()
        assertTrue(sections.tryEnter("red:a->b", first, setOf("world:track1", "world:track2")))
        assertFalse(sections.tryEnter("blue:d->c", second, setOf("world:track2", "world:track3")))
        sections.leave("red:a->b", second)
        assertTrue(sections.isOccupied("red:a->b"))
        sections.leave("red:a->b", first)
        assertTrue(sections.tryEnter("blue:d->c", second, setOf("world:track2", "world:track3")))
    }
}
