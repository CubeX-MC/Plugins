package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.data.Rail
import org.bukkit.util.Vector
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.mockito.ArgumentMatchers.anyInt

class ConnectedRailPathTest {
    @Test fun initialKinematicHistoryFollowsBendInsteadOfConsistChord() {
        val world = world(mapOf(Triple(0, 64, 0) to Rail.Shape.EAST_WEST,
            Triple(1, 64, 0) to Rail.Shape.NORTH_WEST, Triple(1, 64, -1) to Rail.Shape.NORTH_SOUTH))
        val tailPosition = Location(world, 0.5, 64.0625, 0.5)
        val leadPosition = ConnectedRailPath.walk(tailPosition, Vector(1, 0, 0), 1.5).location
        val lead = mock(org.bukkit.entity.Minecart::class.java)
        val tail = mock(org.bukkit.entity.Minecart::class.java)
        `when`(lead.location).thenReturn(leadPosition)
        `when`(tail.location).thenReturn(tailPosition)
        val history = KinematicTrailBuffer()
        assertTrue(history.seedConnectedConsist(listOf(lead, tail), Vector(0.0, 0.0, -0.4), 1.5))
        val expected = ConnectedRailPath.walk(tailPosition, Vector(1, 0, 0), 0.75).location
        val sample = history.sampleState(0.75, world, Vector(1, 0, 0))!!
        assertEquals(expected.x, sample.location.x, 1e-8)
        assertEquals(expected.z, sample.location.z, 1e-8)
    }

    private fun world(rails: Map<Triple<Int, Int, Int>, Rail.Shape>): World {
        val world = mock(World::class.java)
        `when`(world.minHeight).thenReturn(-64)
        `when`(world.maxHeight).thenReturn(320)
        `when`(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true)
        `when`(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer { call ->
            val x = call.getArgument<Int>(0); val y = call.getArgument<Int>(1); val z = call.getArgument<Int>(2)
            val block = mock(Block::class.java)
            `when`(block.x).thenReturn(x); `when`(block.y).thenReturn(y); `when`(block.z).thenReturn(z)
            rails[Triple(x, y, z)]?.let { shape ->
                val rail = mock(Rail::class.java)
                `when`(rail.shape).thenReturn(shape)
                `when`(block.blockData).thenReturn(rail)
            }
            block
        }
        return world
    }
    @Test fun consumesDistanceThroughCurveInsteadOfJumpingToParallelTrack() {
        val world = world(mapOf(Triple(0, 64, 0) to Rail.Shape.EAST_WEST,
            Triple(1, 64, 0) to Rail.Shape.NORTH_WEST, Triple(1, 64, -1) to Rail.Shape.NORTH_SOUTH,
            Triple(2, 64, 0) to Rail.Shape.EAST_WEST))
        val start = Location(world, 0.5, 64.0625, 0.5)
        val path = ConnectedRailPath.walk(start, Vector(1, 0, 0), 1.5)
        assertTrue(path.complete)
        assertEquals(1.5, path.location.x, 1e-9)
        assertEquals(-0.2928932188, path.location.z, 1e-8)
        assertEquals(1.5, ConnectedRailPath.distance(start, path.location, Vector(1, 0, 0), 2.0)!!, 1e-8)
    }
    @Test fun missingConnectionStopsAtEndpointInsteadOfSnappingAcrossGap() {
        val world = world(mapOf(Triple(0, 64, 0) to Rail.Shape.EAST_WEST,
            Triple(2, 64, 0) to Rail.Shape.EAST_WEST))
        val path = ConnectedRailPath.walk(Location(world, 0.5, 64.0625, 0.5), Vector(1, 0, 0), 2.0)
        assertFalse(path.complete)
        assertEquals(1.0, path.location.x, 1e-9)
    }
    @Test fun sectionDistanceUsesClosestSegmentRatherThanNearbyPreviousEndpoint() {
        val world = world(mapOf(Triple(0, 64, 0) to Rail.Shape.EAST_WEST,
            Triple(1, 64, 0) to Rail.Shape.EAST_WEST, Triple(2, 64, 0) to Rail.Shape.EAST_WEST))
        assertEquals(1.6, ConnectedRailPath.distance(Location(world, 0.5, 64.0625, 0.5),
            Location(world, 2.1, 64.0625, 0.5), Vector(1, 0, 0), 3.0)!!, 1e-9)
    }
    @Test fun followsAscendingRailIntoRaisedTrack() {
        val world = world(mapOf(Triple(0, 64, 0) to Rail.Shape.ASCENDING_EAST,
            Triple(1, 65, 0) to Rail.Shape.EAST_WEST))
        val path = ConnectedRailPath.walk(Location(world, 0.0, 64.0625, 0.5), Vector(1, 1, 0), 1.5)
        assertTrue(path.complete)
        assertEquals(65.0625, path.location.y, 1e-9)
        assertEquals(1.0 + 1.5 - kotlin.math.sqrt(2.0), path.location.x, 1e-9)
    }
    @Test fun poweredSlopeNeverExceedsLineLimit() {
        assertEquals(0.2, KinematicLeadSpeedPlanner.planTargetSpeed(
            org.cubexmc.metro.util.LocationUtil.RailType.ASCENDING, 0.2, true, true, emptyList()), 1e-9)
    }
    @Test fun configuredSpacingAndRelativeVelocityDampingAreUsed() {
        assertEquals(0.4, ReactiveSpacingDecisions.followerTargetAlongSpeed(0.4, 0.4, 1.6, 1.0, 0.8, 1.6), 1e-9)
        assertTrue(ReactiveSpacingDecisions.followerTargetAlongSpeed(0.4, 0.2, 1.6, 1.0, 0.8, 1.6) > 0.2)
        assertTrue(ReactiveSpacingDecisions.followerTargetAlongSpeed(0.4, 0.6, 1.6, 1.0, 0.8, 1.6) < 0.6)
    }
}
