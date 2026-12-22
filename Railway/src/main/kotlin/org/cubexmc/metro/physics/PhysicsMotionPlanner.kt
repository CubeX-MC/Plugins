package org.cubexmc.metro.physics

import org.bukkit.entity.Minecart
import org.cubexmc.metro.train.TrainInstance

/** The same controllers plan from owner-captured observations on Paper and regional transports. */
internal object PhysicsMotionPlanner {
    fun plan(train: TrainInstance, observations: Map<Minecart, CartObservation>, deltaTicks: Double,
             currentTick: Long, geometry: RailGeometryFrame? = null): Map<Minecart, CartMotionCommand> {
        val frame = CartMotionFrame(observations)
        val compute = { frame.plan { train.physicsEngine.tick(train, deltaTicks, currentTick) } }
        if (geometry == null) compute() else geometry.plan(compute)
        return frame.commands()
    }
}
