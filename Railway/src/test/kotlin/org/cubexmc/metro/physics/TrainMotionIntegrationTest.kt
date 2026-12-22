package org.cubexmc.metro.physics

import org.bukkit.*
import org.bukkit.block.Block
import org.bukkit.block.data.Rail
import org.bukkit.entity.Minecart
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.util.Vector
import org.cubexmc.metro.Metro
import org.cubexmc.metro.control.TrainControlMode
import org.cubexmc.metro.manager.StopManager
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.service.LineService
import org.cubexmc.metro.service.LineServiceManager
import org.cubexmc.metro.train.TrainConsist
import org.cubexmc.metro.train.TrainInstance
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.util.UUID
import java.util.logging.Logger

class TrainMotionIntegrationTest {
    @Test fun unlaunchedKinematicConsistsSeedConnectedHistoryInEverySpawnerHeading() {
        for ((yaw, direction) in listOf(-90f to Vector(1, 0, 0), 90f to Vector(-1, 0, 0),
            0f to Vector(0, 0, 1), 180f to Vector(0, 0, -1))) {
            val (train, _) = train(TrainControlMode.KINEMATIC, 4)
            train.navigator.travelDirection = null
            val world = mock(World::class.java)
            val geometry = RailGeometryFrame(mapOf(world to RailTopologySnapshot((-30..30).map {
                if (direction.x != 0.0) RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(it, 64, 0))
                else RailPathUtil.pieceFor(Rail.Shape.NORTH_SOUTH, RailCell(0, 64, it))
            })))
            val cars = train.consist.getCars()
            var observations = cars.mapIndexed { index, cart -> cart to CartObservation(world,
                RailPoint(0.5 - index * 1.6 * direction.x, 64.0625, 0.5 - index * 1.6 * direction.z),
                RailPoint.ZERO, 0f, 0f, 0.4, false) }.toMap() // Bukkit can discard the requested yaw.
            geometry.plan { CartMotionFrame(observations).plan { train.physicsEngine.init(train) } }
            assertFalse(train.isFinished, "stationary constructor heading $yaw")
            repeat(20) { index ->
                val frame = CartMotionFrame(observations)
                geometry.plan { frame.plan { train.physicsEngine.tick(train, 1.0, index.toLong() + 1) } }
                assertFalse(train.isFinished, "heading $yaw tick $index")
                observations = observations.mapValues { (cart, before) ->
                    val command = frame.commands()[cart]!!
                    before.copy(position = command.position!!.point, velocity = command.velocity!!,
                        yaw = command.position.yaw, pitch = command.position.pitch, maximumSpeed = command.maximumSpeed!!)
                }
            }
            val lead = observations[cars.first()]!!.position
            assertEquals(8.0, (lead.x - 0.5) * direction.x + (lead.z - 0.5) * direction.z, 1e-8)
            verifyNoInteractions(world)
        }
    }

    @Test fun waitingKinematicConsistUsesSpawnedGeometryBeforeDepartureDirectionExists() {
        val (train, lead) = train(TrainControlMode.KINEMATIC, 4, west = true)
        assertFalse(train.isFinished, "constructor must retain a stationary west-facing consist")
        for (tick in 1L..20L) train.update(tick)
        assertFalse(train.isFinished)
        assertEquals(-7.5, lead.location.x, 1e-9)
        val cars = train.consist.getCars()
        for (index in 1 until cars.size) assertEquals(1.6, cars[index].location.x - cars[index - 1].location.x, 0.03)
    }

    @Test fun zeroNativeVelocityCannotReverseAnIntegratedLeadTowardItsOldDepartureHeading() {
        val direction = KinematicLeadDirection.resolveRailDirection(Vector(-1, 0, 0), Vector(-1, 0, 0),
            Vector(-1, 0, 0), Vector(1, 0, 0), 0.0, org.cubexmc.metro.util.LocationUtil.RailType.STRAIGHT)
        assertEquals(-1.0, direction.x, 1e-9)
    }

    @Test fun integratedKinematicConsistSurvivesEveryCornerAcrossTwoClosedLoops() {
        val (train, _) = train(TrainControlMode.KINEMATIC, 4)
        val world = mock(World::class.java)
        val pieces = buildList {
            for (x in 1..29) {
                add(RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(x, 64, 0)))
                add(RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(x, 64, 30)))
            }
            for (z in 1..29) {
                add(RailPathUtil.pieceFor(Rail.Shape.NORTH_SOUTH, RailCell(0, 64, z)))
                add(RailPathUtil.pieceFor(Rail.Shape.NORTH_SOUTH, RailCell(30, 64, z)))
            }
            add(RailPathUtil.pieceFor(Rail.Shape.SOUTH_EAST, RailCell(0, 64, 0)))
            add(RailPathUtil.pieceFor(Rail.Shape.SOUTH_WEST, RailCell(30, 64, 0)))
            add(RailPathUtil.pieceFor(Rail.Shape.NORTH_WEST, RailCell(30, 64, 30)))
            add(RailPathUtil.pieceFor(Rail.Shape.NORTH_EAST, RailCell(0, 64, 30)))
        }
        val geometry = RailGeometryFrame(mapOf(world to RailTopologySnapshot(pieces)))
        val cars = train.consist.getCars()
        var observations = cars.mapIndexed { index, cart -> cart to CartObservation(world,
            RailPoint(10.5 - index * 1.6, 64.0625, 0.5), RailPoint.ZERO, -90f, 0f, 0.4, false) }.toMap()
        geometry.plan { CartMotionFrame(observations).plan { train.physicsEngine.init(train) } }
        repeat(800) { index ->
            val frame = CartMotionFrame(observations)
            geometry.plan { frame.plan { train.physicsEngine.tick(train, 1.0, index.toLong() + 1) } }
            assertFalse(train.isFinished, "closed-loop tick ${index + 1}")
            val commands = frame.commands()
            assertEquals(4, commands.size)
            observations = observations.mapValues { (cart, before) ->
                val command = commands[cart]!!
                before.copy(position = command.position!!.point, velocity = command.velocity!!,
                    yaw = command.position.yaw, pitch = command.position.pitch, maximumSpeed = command.maximumSpeed!!)
            }
            for (car in 1 until cars.size) {
                val rear = observations[cars[car]]!!.position
                val front = observations[cars[car - 1]]!!.position
                val gap = geometry.plan { ConnectedRailPath.distance(
                    Location(world, rear.x, rear.y, rear.z), Location(world, front.x, front.y, front.z),
                    Vector(front.x - rear.x, front.y - rear.y, front.z - rear.z), 10.0) }
                assertEquals(1.6, gap!!, 0.03, "closed-loop tick ${index + 1} car $car front=$front rear=$rear")
            }
        }
        verifyNoInteractions(world)
    }

    @Test fun reactiveBrakingAtHighConfiguredCapKeepsSpacingAcrossDelayedUpdates() {
        for (period in listOf(1L, 2L, 5L)) {
            val (train, lead) = train(TrainControlMode.REACTIVE, 4)
            `when`(train.service.cartSpeed).thenReturn(8.0)
            val stop = org.cubexmc.metro.model.Stop("b", "B").apply {
                stopPointLocation = Location(lead.world, 60.5, 64.0625, 0.5)
            }
            `when`(train.service.stopManager.getStop("b")).thenReturn(stop)
            `when`(train.service.blockSectionManager).thenReturn(org.cubexmc.metro.service.BlockSectionManager())
            var tick = period
            while (tick <= 500 && train.isMoving) {
                train.update(tick)
                assertFalse(train.isFinished, "period $period tick $tick")
                val cars = train.consist.getCars()
                for (index in 1 until cars.size) assertEquals(1.6,
                    cars[index - 1].location.x - cars[index].location.x, 0.35, "period $period tick $tick car $index")
                tick += period
            }
            assertEquals(1, train.navigator.currentIndex, "period $period must reach its target")
            assertEquals(60.5, lead.location.x, 1e-9)
        }
    }

    @Test fun reactiveFeedForwardDoesNotAddAnAccelerationKickOrOvershootDesiredSpacing() {
        for (delta in listOf(1.0, 2.0, 5.0)) {
            assertEquals(3.46, ReactiveSpacingDecisions.followerTargetAlongSpeed(3.46, 0.0, 1.6, delta, 8.0, 1.6), 1e-9)
            assertEquals(3.0, ReactiveSpacingDecisions.followerTargetAlongSpeed(3.0, 3.46, 1.6, delta, 8.0, 1.6, 3.46), 1e-9)
            val speed = ReactiveSpacingDecisions.followerTargetAlongSpeed(3.0, 0.0, 2.6, delta, 8.0, 1.6)
            assertTrue(speed * delta <= 3.0 * delta + 1.0 + 1e-9)
            assertTrue(speed > 3.0)
        }
    }

    @Test fun existingControllersPlanDetachedConsistsWithoutReadingOrMutatingLiveCarts() {
        for (mode in listOf(TrainControlMode.KINEMATIC, TrainControlMode.REACTIVE)) for (count in listOf(1, 4, 32)) {
            val (train, _) = train(mode, count)
            val world = mock(World::class.java)
            val cars = train.consist.getCars()
            var observations = cars.mapIndexed { index, cart -> cart to CartObservation(world,
                RailPoint(0.5 - index * 1.6, 64.0625, 0.5), RailPoint.ZERO, 0f, 0f, 0.4, false) }.toMap()
            val geometry = RailGeometryFrame(mapOf(world to RailTopologySnapshot((-70..140).map {
                RailPathUtil.pieceFor(Rail.Shape.EAST_WEST, RailCell(it, 64, 0))
            })))
            clearInvocations(*cars.toTypedArray())
            val first = CartMotionFrame(observations)
            geometry.plan { first.plan { train.physicsEngine.init(train) } }
            for (tick in 1L..100L) {
                val frame = CartMotionFrame(observations)
                geometry.plan { frame.plan { train.physicsEngine.tick(train, 1.0, tick) } }
                val commands = frame.commands()
                assertEquals(count, commands.size, "$mode $count tick $tick")
                observations = observations.mapValues { (cart, before) ->
                    val command = commands[cart]!!
                    assertTrue(command.integrated)
                    val point = command.position!!
                    assertEquals(0.0, command.velocity!!.length(), 1e-9)
                    before.copy(position = point.point, velocity = command.velocity,
                        yaw = point.yaw, pitch = point.pitch, maximumSpeed = command.maximumSpeed!!)
                }
            }
            assertEquals(40.5, observations[cars.first()]!!.position.x, 0.03, "$mode $count")
            for (index in 1 until count) assertEquals(1.6,
                observations[cars[index - 1]]!!.position.x - observations[cars[index]]!!.position.x, 0.03)
            verifyNoInteractions(world)
            for (cart in cars) {
                verify(cart, never()).location
                verify(cart, never()).world
                verify(cart, never()).velocity
                verify(cart, never()).isDead
                verify(cart, never()).teleport(any(Location::class.java))
                verify(cart, never()).velocity = any(Vector::class.java)
                verify(cart, never()).setGravity(anyBoolean())
            }
        }
    }

    private fun train(mode: TrainControlMode, cars: Int = 1, integrated: Boolean = true, bends: Boolean = false, west: Boolean = false): Pair<TrainInstance, Minecart> {
        val world = mock(World::class.java, withSettings().stubOnly())
        val blocks = HashMap<Triple<Int, Int, Int>, Block>()
        val railShapes = HashMap<Triple<Int, Int, Int>, Rail.Shape>()
        for (x in -110..220) railShapes[Triple(x, 64, 0)] = Rail.Shape.EAST_WEST
        if (bends) {
            for (x in 10..220) railShapes.remove(Triple(x, 64, 0))
            railShapes[Triple(10, 64, 0)] = Rail.Shape.SOUTH_WEST
            railShapes[Triple(10, 64, 1)] = Rail.Shape.NORTH_SOUTH
            railShapes[Triple(10, 64, 2)] = Rail.Shape.NORTH_EAST
            for (x in 11..39) railShapes[Triple(x, 64, 2)] = Rail.Shape.EAST_WEST
            for (x in 40..47) railShapes[Triple(x, 64 + x - 40, 2)] = Rail.Shape.ASCENDING_EAST
            for (x in 48..70) railShapes[Triple(x, 72, 2)] = Rail.Shape.EAST_WEST
            for (x in 71..78) railShapes[Triple(x, 71 - (x - 71), 2)] = Rail.Shape.ASCENDING_WEST
            for (x in 79..220) railShapes[Triple(x, 64, 2)] = Rail.Shape.EAST_WEST
        }
        `when`(world.minHeight).thenReturn(-64)
        `when`(world.maxHeight).thenReturn(320)
        `when`(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true)
        `when`(world.getBlockAt(any(Location::class.java))).thenAnswer { call ->
            val point = call.getArgument<Location>(0)
            world.getBlockAt(point.blockX, point.blockY, point.blockZ)
        }
        `when`(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer { call ->
            val x = call.getArgument<Int>(0); val y = call.getArgument<Int>(1); val z = call.getArgument<Int>(2)
            blocks.getOrPut(Triple(x, y, z)) {
                val block = mock(Block::class.java, withSettings().stubOnly())
                `when`(block.x).thenReturn(x); `when`(block.y).thenReturn(y); `when`(block.z).thenReturn(z)
                `when`(block.world).thenReturn(world)
                val shape = railShapes[Triple(x, y, z)]
                `when`(block.type).thenReturn(if (shape != null) Material.RAIL else Material.AIR)
                if (shape != null) {
                    val data = mock(Rail::class.java, withSettings().stubOnly())
                    `when`(data.shape).thenReturn(shape)
                    `when`(block.blockData).thenReturn(data)
                } else `when`(block.blockData).thenReturn(mock(org.bukkit.block.data.BlockData::class.java, withSettings().stubOnly()))
                `when`(block.getRelative(anyInt(), anyInt(), anyInt())).thenAnswer { relative ->
                    world.getBlockAt(x + relative.getArgument<Int>(0), y + relative.getArgument<Int>(1), z + relative.getArgument<Int>(2))
                }
                block
            }
        }
        val plugin = mock(Metro::class.java)
        `when`(plugin.logger).thenReturn(Logger.getLogger("TrainMotionTest"))
        `when`(plugin.isPhysicsLeadKinematic).thenReturn(integrated)
        `when`(plugin.isSafeSpeedMode).thenReturn(bends)
        `when`(plugin.physicsLookaheadBlocks).thenReturn(if (bends) 4 else 0)
        `when`(plugin.lineServiceManager).thenReturn(mock(LineServiceManager::class.java))
        val service = mock(LineService::class.java)
        `when`(service.plugin).thenReturn(plugin)
        `when`(service.cartSpeed).thenReturn(0.4)
        `when`(service.trainSpacing).thenReturn(1.6)
        `when`(service.stopManager).thenReturn(mock(StopManager::class.java))
        `when`(service.trainKey).thenReturn(NamespacedKey.fromString("railway:train-id"))
        fun cartAt(x: Double): Minecart {
        val cart = mock(Minecart::class.java)
        var location = Location(world, x, 64.0625, 0.5, if (west) 90f else -90f, 0f)
        var velocity = Vector()
        `when`(cart.uniqueId).thenReturn(UUID.randomUUID())
        `when`(cart.world).thenReturn(world)
        `when`(cart.location).thenAnswer { location.clone() }
        `when`(cart.velocity).thenAnswer { velocity.clone() }
        doAnswer { call -> velocity = call.getArgument<Vector>(0).clone(); null }.`when`(cart).velocity = any(Vector::class.java)
        `when`(cart.teleport(any(Location::class.java))).thenAnswer { call -> location = call.getArgument<Location>(0).clone(); true }
        `when`(cart.persistentDataContainer).thenReturn(mock(PersistentDataContainer::class.java))
        return cart
        }
        val consist = TrainConsist().apply { for (i in 0 until cars) addCar(cartAt(0.5 + (if (west) 1 else -1) * 1.6 * i)) }
        val cart = consist.getLeadCar()!!
        val line = Line("red", "Red").apply { controlMode = mode }
        val train = TrainInstance(service, line, consist, listOf("a", "b"), 0, 20)
        train.navigator.targetIndex = 1
        train.navigator.travelDirection = Vector(if (west) -1 else 1, 0, 0)
        train.setState(TrainInstance.TrainState.MOVING, 0)
        train.onSegmentStart(0)
        return train to cart
    }

    @Test fun reactiveUsesElapsedTicksButCommitsOnlyOnePositionPerUpdate() {
        val (train, cart) = train(TrainControlMode.REACTIVE)
        train.update(2)
        assertEquals(1.3, cart.location.x, 1e-9)
        verify(cart, times(1)).teleport(any(Location::class.java))
        train.update(2)
        verify(cart, times(1)).teleport(any(Location::class.java))
    }

    @Test fun kinematicAlsoUsesElapsedTicksWithoutNativeDoubleAdvance() {
        val (train, cart) = train(TrainControlMode.KINEMATIC)
        train.update(2)
        assertEquals(1.3, cart.location.x, 1e-9)
        assertEquals(0.0, cart.velocity.length(), 1e-9)
        verify(cart, times(1)).teleport(any(Location::class.java))
        verify(cart, atLeastOnce()).maxSpeed = 0.0
    }

    @Test fun reactiveExternalMoveResumesFromLivePosition() {
        val (train, cart) = train(TrainControlMode.REACTIVE)
        train.update(1)
        cart.teleport(Location(cart.world, 10.0, 64.0625, 0.5))
        train.update(2)
        assertEquals(10.4, cart.location.x, 1e-9)
    }

    @Test fun sequentialFollowerCommandsKeepConfiguredSpacingWithoutDoubleFeedForward() {
        val (train, lead) = train(TrainControlMode.REACTIVE, 2)
        for (tick in 1L..20L) train.update(tick)
        val follower = train.consist.getCars()[1]
        assertEquals(1.6, lead.location.x - follower.location.x, 0.03)
        verify(lead, times(20)).teleport(any(Location::class.java))
        verify(follower, times(20)).teleport(any(Location::class.java))
    }

    @Test fun kinematicConsistKeepsInitialSpacingDuringContinuousRun() {
        val (train, lead) = train(TrainControlMode.KINEMATIC, 2)
        for (tick in 1L..20L) train.update(tick)
        assertFalse(train.isFinished)
        assertEquals(1.6, lead.location.x - train.consist.getCars()[1].location.x, 0.03)
    }

    @Test fun oneThrowingCartCleanupDoesNotSkipRestOfConsistOrRepeatWork() {
        val (train, lead) = train(TrainControlMode.REACTIVE, 2)
        val tail = train.consist.getCars()[1]
        doThrow(IllegalStateException("retired handle")).`when`(lead).remove()
        train.cleanup()
        assertTrue(train.consist.getCars().isEmpty())
        verify(tail).remove()
        train.cleanup()
        verify(lead, times(1)).remove()
        verify(tail, times(1)).remove()
    }

    @Test fun nativeLeadUsesObservedMotionWithoutPublishingAnExtraPositionCommand() {
        val (train, lead) = train(TrainControlMode.KINEMATIC, 2, false)
        val observed = lead.location.clone().add(0.8, 0.0, 0.0)
        lead.teleport(observed)
        train.update(2)
        assertEquals(observed.x, lead.location.x, 1e-9)
        assertEquals(0.4, lead.velocity.length(), 1e-9)
        verify(lead, times(1)).teleport(any(Location::class.java))
        assertEquals(1.6, lead.location.x - train.consist.getCars()[1].location.x, 0.03)
        assertFalse(train.isFinished)
    }

    @Test fun reactiveKeepsArcSpacingThroughPerpendicularBendsAndSlopes() {
        val (train, lead) = train(TrainControlMode.REACTIVE, 4, bends = true)
        for (tick in 1L..300L) {
            train.update(tick)
            assertFalse(train.isFinished, "tick $tick")
            val cars = train.consist.getCars()
            for (index in 1 until cars.size) {
                val rear = cars[index].location; val front = cars[index - 1].location
                val gap = ConnectedRailPath.distance(rear, front, front.toVector().subtract(rear.toVector()), 8.0)
                assertNotNull(gap, "tick $tick cart $index")
                assertEquals(1.6, gap!!, 0.35, "tick $tick cart $index")
            }
        }
        assertTrue(lead.location.x > 79, "The consist must finish both bends and slopes")
    }

    @Test fun nativeCornerObservationUsesProjectedTrackWithoutInvalidatingValidHistory() {
        val (train, lead) = train(TrainControlMode.KINEMATIC, 2, integrated = false, bends = true)
        for (tick in 1L..27L) {
            lead.teleport(Location(lead.world, 0.5 + tick * 0.35, 64.0625, 0.5))
            train.update(tick)
        }
        val observed = Location(lead.world, 10.351239669421483, 64.0625, 0.5)
        lead.teleport(observed)
        train.update(28)
        assertFalse(train.isFinished)
        assertEquals(observed, lead.location)
        val rear = train.consist.getCars()[1].location
        val projected = RailPathUtil.projectRequired(lead.location)
        assertEquals(1.6, ConnectedRailPath.distance(rear, projected, projected.toVector().subtract(rear.toVector()), 8.0)!!, 0.03)
        val field = TrainInstance::class.java.getDeclaredField("segmentStartTick").apply { isAccessible = true }
        assertEquals(0L, field.getLong(train), "A valid native corner must not invalidate the section sample")
        verify(lead, times(28)).teleport(any(Location::class.java))
    }
}
