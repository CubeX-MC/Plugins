package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.data.Rail
import org.cubexmc.scheduler.CubexScheduler
import org.cubexmc.scheduler.CubexTask
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.util.ArrayDeque

class RegionalRailCaptureTest {
    @Test fun eachChunkPublishesOnlyItsOwnedCellsBeforeSnapshotsAreJoined() {
        val scheduler = mock(CubexScheduler::class.java)
        val world = mock(World::class.java)
        val jobs = ArrayDeque<Pair<Location, Runnable>>()
        var owner: Pair<Int, Int>? = null
        `when`(scheduler.ownsLocation(any(Location::class.java) ?: Location(world, 0.0, 0.0, 0.0))).thenReturn(true)
        `when`(scheduler.runAtLocation(any(Location::class.java) ?: Location(world, 0.0, 0.0, 0.0),
            any(Runnable::class.java) ?: Runnable {})).thenAnswer {
            jobs.add(it.getArgument<Location>(0) to it.getArgument<Runnable>(1)); mock(CubexTask::class.java)
        }
        `when`(world.minHeight).thenReturn(-64)
        `when`(world.maxHeight).thenReturn(320)
        `when`(world.isChunkLoaded(anyInt(), anyInt())).thenAnswer {
            assertEquals(owner, it.getArgument<Int>(0) to it.getArgument<Int>(1)); true
        }
        `when`(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer {
            val x = it.getArgument<Int>(0); val z = it.getArgument<Int>(2)
            assertEquals(owner, (x shr 4) to (z shr 4))
            val block = mock(Block::class.java)
            val rail = mock(Rail::class.java)
            `when`(rail.shape).thenReturn(Rail.Shape.EAST_WEST)
            `when`(block.blockData).thenReturn(rail)
            block
        }
        clearInvocations(world)
        val cells = listOf(RailCell(-1, 64, 0), RailCell(0, 64, 0), RailCell(16, 64, 0)).toMutableList()
        val result = RegionalRailCapture(scheduler).capture(world, cells) { true }
        cells.clear()
        assertFalse(result.isDone)
        assertEquals(3, jobs.size)
        verifyNoInteractions(world)
        while (jobs.isNotEmpty()) {
            val (location, action) = jobs.removeFirst()
            owner = (location.blockX shr 4) to (location.blockZ shr 4)
            action.run()
        }
        assertNotNull(result.join().piece(RailCell(-1, 64, 0)))
        assertNotNull(result.join().piece(RailCell(16, 64, 0)))
        assertNull(result.join().piece(RailCell(1, 64, 0)))
        verify(world, times(3)).getBlockAt(anyInt(), anyInt(), anyInt())
    }

    @Test fun cancelledGenerationDoesNotReadBlocksOrPublishPartialTopology() {
        val scheduler = mock(CubexScheduler::class.java)
        val world = mock(World::class.java)
        var action: Runnable? = null
        `when`(scheduler.runAtLocation(any(Location::class.java) ?: Location(world, 0.0, 0.0, 0.0),
            any(Runnable::class.java) ?: Runnable {})).thenAnswer { action = it.getArgument(1); mock(CubexTask::class.java) }
        val result = RegionalRailCapture(scheduler).capture(world, listOf(RailCell(0, 64, 0))) { false }
        action!!.run()
        assertTrue(result.isCompletedExceptionally)
        verifyNoInteractions(world)
    }
}
