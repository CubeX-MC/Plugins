package org.cubexmc.metro.manager

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.data.Rail
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.RoutePoint
import org.cubexmc.scheduler.CubexScheduler
import org.cubexmc.scheduler.CubexTask
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.util.ArrayDeque
import java.util.logging.Logger

class RegionalRailProtectionTest {
    private class Fixture {
        val plugin = mock(Metro::class.java)
        val lines = mock(LineManager::class.java)
        val world = mock(World::class.java)
        val scheduler = mock(CubexScheduler::class.java)
        val regions = ArrayDeque<Runnable>()
        val global = ArrayDeque<Runnable>()
        val manager: RailProtectionManager
        init {
            `when`(plugin.lineManager).thenReturn(lines)
            `when`(plugin.logger).thenReturn(Logger.getLogger("RegionalRailProtectionTest"))
            `when`(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true)
            `when`(world.minHeight).thenReturn(-64); `when`(world.maxHeight).thenReturn(320)
            `when`(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer {
                val x = it.getArgument<Int>(0); val y = it.getArgument<Int>(1); val z = it.getArgument<Int>(2)
                val block = mock(Block::class.java)
                if (y == 64 && z == 0 && (x in 0..2 || x in 16..18)) {
                    val rail = mock(Rail::class.java)
                    `when`(rail.shape).thenReturn(Rail.Shape.EAST_WEST)
                    `when`(block.blockData).thenReturn(rail)
                }
                block
            }
            `when`(scheduler.ownsLocation(any(Location::class.java) ?: Location(world, 0.0, 0.0, 0.0))).thenReturn(true)
            `when`(scheduler.runAtLocation(any(Location::class.java) ?: Location(world, 0.0, 0.0, 0.0),
                any(Runnable::class.java) ?: Runnable {})).thenAnswer { regions.add(it.getArgument(1)); mock(CubexTask::class.java) }
            `when`(scheduler.runGlobal(any(Runnable::class.java) ?: Runnable {}))
                .thenAnswer { global.add(it.getArgument(0)); mock(CubexTask::class.java) }
            manager = RailProtectionManager(plugin, scheduler)
            clearInvocations(world)
        }
        fun line(id: String, x: Int) = Line(id, id).apply {
            worldName = "world"; isRailProtected = true
            setRoutePoints(listOf(
                RoutePoint("world", x + 0.5, 64.0, 0.5),
                RoutePoint("world", x + 2.5, 64.0, 0.5),
            ))
        }
        fun drain() {
            while (regions.isNotEmpty()) regions.removeFirst().run()
            while (global.isNotEmpty()) global.removeFirst().run()
        }
    }

    @Test fun publicationWaitsForEveryRegionAndMatchesTheExistingInterpolatedIndex() {
        val f = Fixture()
        val line = f.line("red", 0)
        `when`(f.lines.getAllLines()).thenReturn(listOf(line))
        mockStatic(Bukkit::class.java).use { bukkit ->
            bukkit.`when`<World> { Bukkit.getWorld("world") }.thenReturn(f.world)
            f.manager.rebuildAll()
            verifyNoInteractions(f.world)
            assertEquals(0, f.manager.getProtectedBlockCount("red"))
            f.drain()
            assertEquals(3, f.manager.getProtectedBlockCount("red"))
            assertEquals(RailProtectionManager.ProtectionIndexStats(5, 3, 0, 0, 0), f.manager.getProtectionIndexStats("red"))
        }
    }

    @Test fun aSupersededLineCannotAbortOtherLinesOrRestoreItsOldProtection() {
        val f = Fixture()
        val red = f.line("red", 0); val green = f.line("green", 16)
        `when`(f.lines.getAllLines()).thenReturn(listOf(red, green))
        `when`(f.lines.getLine("red")).thenReturn(red)
        mockStatic(Bukkit::class.java).use { bukkit ->
            bukkit.`when`<World> { Bukkit.getWorld("world") }.thenReturn(f.world)
            f.manager.rebuildAll()
            red.isRailProtected = false
            f.manager.rebuildLine("red")
            f.drain()
            assertEquals(0, f.manager.getProtectedBlockCount("red"))
            assertEquals(RailProtectionManager.ProtectionIndexStats.empty(), f.manager.getProtectionIndexStats("red"))
            assertEquals(3, f.manager.getProtectedBlockCount("green"))
        }
    }

    @Test fun closingDuringCaptureDiscardsEveryLateResultBeforeReadingWorldState() {
        val f = Fixture()
        `when`(f.lines.getAllLines()).thenReturn(listOf(f.line("red", 0)))
        mockStatic(Bukkit::class.java).use { bukkit ->
            bukkit.`when`<World> { Bukkit.getWorld("world") }.thenReturn(f.world)
            f.manager.rebuildAll()
            f.manager.close()
            f.drain()
            verifyNoInteractions(f.world)
            assertEquals(0, f.manager.getProtectedBlockCount("red"))
            assertThrows(IllegalStateException::class.java) { f.manager.rebuildAll() }
        }
    }
}
