package org.cubexmc.metro.service

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.data.Rail
import org.bukkit.entity.Minecart
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.Portal
import org.cubexmc.metro.manager.PortalManager
import org.cubexmc.metro.config.ConfigFacade
import org.cubexmc.metro.train.TrainConsist
import org.cubexmc.metro.train.TrainInstance
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.util.UUID
import java.util.logging.Logger

class ServicePortalTransferTest {
    private class Fixture {
        val world = mock(World::class.java)
        val plugin = mock(Metro::class.java)
        val service = mock(LineService::class.java)
        val train = mock(TrainInstance::class.java)
        val portal = mock(Portal::class.java)
        val first = mock(Minecart::class.java)
        val second = mock(Minecart::class.java)
        val destination = Location(world, 0.5, 64.0625, 0.5)
        init {
            `when`(world.name).thenReturn("destination")
            `when`(world.minHeight).thenReturn(-64)
            `when`(world.maxHeight).thenReturn(320)
            `when`(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true)
            `when`(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer { call ->
                val x = call.getArgument<Int>(0); val y = call.getArgument<Int>(1); val z = call.getArgument<Int>(2)
                val block = mock(Block::class.java)
                `when`(block.x).thenReturn(x); `when`(block.y).thenReturn(y); `when`(block.z).thenReturn(z)
                if (y == 64 && z == 0 && x in -2..5) {
                    val data = mock(Rail::class.java)
                    `when`(data.shape).thenReturn(Rail.Shape.EAST_WEST)
                    `when`(block.blockData).thenReturn(data)
                }
                block
            }
            `when`(plugin.logger).thenReturn(Logger.getLogger("PortalTransferTest"))
            `when`(service.plugin).thenReturn(plugin)
            `when`(service.trainSpacing).thenReturn(1.6)
            `when`(service.blockSectionManager).thenReturn(BlockSectionManager())
            `when`(train.service).thenReturn(service)
            `when`(train.id).thenReturn(UUID.randomUUID())
            `when`(train.line).thenReturn(Line("red", "Red").apply { addPortal("gate") })
            `when`(train.consist).thenReturn(TrainConsist().apply { addCar(first); addCar(second) })
            `when`(portal.id).thenReturn("gate")
            `when`(portal.destYaw).thenReturn(90f)
            `when`(portal.getDestination()).thenReturn(destination)
            for (cart in listOf(first, second)) {
                `when`(cart.uniqueId).thenReturn(UUID.randomUUID())
                `when`(cart.teleport(any(Location::class.java))).thenReturn(true)
            }
        }
    }

    @Test fun movesEveryCarThenResumesOnceWithoutCreatingAnotherConsist() {
        val f = Fixture()
        assertTrue(ServicePortalTransfer.transfer(f.train, f.portal, 100))
        verify(f.first).teleport(any(Location::class.java))
        verify(f.second).teleport(any(Location::class.java))
        verify(f.train).beginPortalTransfer(100)
        verify(f.train).completePortalTransfer(any(org.bukkit.util.Vector::class.java) ?: org.bukkit.util.Vector(), eq(100L))
        verify(f.train, never()).cleanup()
    }

    @Test fun partialFailureRetiresWholeTrainWithoutResumingOrDuplicatingPayment() {
        val f = Fixture()
        `when`(f.second.teleport(any(Location::class.java))).thenReturn(false)
        assertFalse(ServicePortalTransfer.transfer(f.train, f.portal, 100))
        verify(f.first).teleport(any(Location::class.java))
        verify(f.train).finishImmediately()
        verify(f.train).cleanup()
        verify(f.train, never()).completePortalTransfer(any(org.bukkit.util.Vector::class.java) ?: org.bukkit.util.Vector(), anyLong())
        verify(f.plugin, never()).ticketService
    }

    @Test fun missingDestinationRetiresBeforeAnyEntityMove() {
        val f = Fixture()
        `when`(f.portal.getDestination()).thenReturn(null)
        assertFalse(ServicePortalTransfer.transfer(f.train, f.portal, 100))
        verify(f.first, never()).teleport(any(Location::class.java))
        verify(f.train, never()).beginPortalTransfer(anyLong())
        verify(f.train).cleanup()
    }

    @Test fun cooldownIgnoresRepeatedTriggerWithoutTouchingDestination() {
        val f = Fixture()
        `when`(f.train.portalCooldownUntil).thenReturn(140)
        assertFalse(ServicePortalTransfer.transfer(f.train, f.portal, 100))
        verify(f.portal, never()).getDestination()
        verify(f.train, never()).cleanup()
    }

    @Test fun configuredDelayPausesBeforeMovingAndCancelledGenerationNeverTransfers() {
        val f = Fixture()
        val config = mock(ConfigFacade::class.java)
        `when`(f.plugin.configFacade).thenReturn(config)
        `when`(config.getPortalTeleportDelay()).thenReturn(20)
        `when`(f.train.pauseForPortal(100)).thenReturn(7)
        var callback: Runnable? = null
        val handle = mock(org.cubexmc.scheduler.CubexTask::class.java)
        val nativeScheduler = mock(org.cubexmc.scheduler.CubexScheduler::class.java)
        `when`(f.plugin.taskScheduler).thenReturn(nativeScheduler)
        `when`(nativeScheduler.runGlobalLater(any(Runnable::class.java) ?: Runnable {}, eq(20L)))
            .thenAnswer { call -> callback = call.getArgument(0); handle }
        assertTrue(ServicePortalTransfer.request(f.train, f.portal, 100))
        verify(f.train).installPortalTask(7, handle)
        verify(f.first, never()).teleport(any(Location::class.java))
        `when`(f.train.releasePortalPause(7)).thenReturn(false)
        callback!!.run()
        verify(f.portal, never()).getDestination()
        `when`(f.train.releasePortalPause(7)).thenReturn(true)
        callback!!.run()
        verify(f.first).teleport(any(Location::class.java))
        verify(f.train).beginPortalTransfer(120)
    }

    @Test fun cosmeticEffectsFailureDoesNotRetireSuccessfulTransfer() {
        val f = Fixture()
        val effects = mock(PortalManager::class.java)
        `when`(f.plugin.portalManager).thenReturn(effects)
        doThrow(IllegalStateException("Particle unavailable")).`when`(effects).playEffects(any(Location::class.java))
        assertTrue(ServicePortalTransfer.transfer(f.train, f.portal, 100))
        verify(f.train, never()).cleanup()
    }
}
