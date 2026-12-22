package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.data.Rail
import org.bukkit.util.Vector
import org.cubexmc.metro.util.LocationUtil
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*

class RailGeometryFrameTest {
    @Test fun snapshotsWalkAcrossChunkBoundariesWithoutAnyWorldRead() {
        val world = mock(World::class.java)
        val source = (-20..35).map { RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(it, 64, 0)) }.toMutableList()
        val topology = RailTopologySnapshot(source)
        source.clear()
        RailGeometryFrame(mapOf(world to topology)).plan {
            val start = Location(world, -0.5, 64.0625, 0.5)
            val path = ConnectedRailPath.walk(start, Vector(1, 0, 0), 33.0, true)
            assertTrue(path.complete)
            assertEquals(32.5, path.location.x, 1e-9)
            assertEquals(33.0, ConnectedRailPath.distance(start, path.location, Vector(1, 0, 0), 34.0)!!, 1e-9)
            assertEquals(LocationUtil.RailType.STRAIGHT, LocationUtil.getRailType(start))
            assertTrue(LocationUtil.isRail(start))
            assertEquals(Vector(1, 0, 0), RailPathUtil.computeDirection(start, Vector(1, 0, 0)))
        }
        verifyNoInteractions(world)
    }

    @Test fun missingOrOtherWorldCellsNeverReadLiveBlocksOrJumpToParallelRail() {
        val world = mock(World::class.java)
        val other = mock(World::class.java)
        val pieces = listOf(RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(0, 64, 0)),
            RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(1, 64, 1)))
        RailGeometryFrame(mapOf(world to RailTopologySnapshot(pieces))).plan {
            assertFalse(ConnectedRailPath.walk(Location(world, 0.5, 64.0625, 0.5), Vector(1, 0, 0), 2.0, true).complete)
            assertFalse(LocationUtil.isRail(Location(other, 0.5, 64.0625, 0.5)))
            assertEquals(LocationUtil.RailType.UNKNOWN, LocationUtil.getRailType(Location(other, 0.5, 64.0625, 0.5)))
        }
        verifyNoInteractions(world, other)
    }

    @Test fun nestedAndThrowingPlansRestorePreviousFrame() {
        val world = mock(World::class.java)
        val outer = RailGeometryFrame(mapOf(world to RailTopologySnapshot(listOf(
            RailPathUtil.pieceFor(Rail.Shape.ASCENDING_EAST, RailCell(0, 64, 0), true)))))
        val inner = RailGeometryFrame(emptyMap())
        outer.plan {
            assertThrows(IllegalStateException::class.java) { inner.plan { error("aborted plan") } }
            assertSame(outer, RailGeometryFrame.current())
            assertTrue(LocationUtil.isPoweredAscendingRailPowered(Location(world, 0.5, 64.5625, 0.5)))
            assertEquals(LocationUtil.RailType.ASCENDING, LocationUtil.getRailType(Location(world, 0.5, 64.5625, 0.5)))
        }
        assertNull(RailGeometryFrame.current())
        verifyNoInteractions(world)
    }
}
