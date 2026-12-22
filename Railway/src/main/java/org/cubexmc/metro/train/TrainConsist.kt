package org.cubexmc.metro.train

import org.bukkit.entity.Minecart
import org.bukkit.util.Vector
import java.util.concurrent.CopyOnWriteArrayList
import org.cubexmc.metro.physics.motionDead
import org.cubexmc.metro.physics.motionVelocity
import org.cubexmc.metro.physics.motionMaxSpeed

class TrainConsist {
    var reservationOwner: java.util.UUID? = null
    var spawnReservation: String? = null

    // Consist membership is fixed after spawn and cleared on cleanup. A concurrent list
    // keeps dispatch/registry reads safe while the train thread retires the consist.
    private val cars: MutableList<Minecart> = CopyOnWriteArrayList()

    fun addCar(car: Minecart) {
        cars.add(car)
    }

    fun getCars(): List<Minecart> = cars

    fun getLeadCar(): Minecart? = if (cars.isEmpty()) null else cars[0]

    fun contains(car: Minecart?): Boolean = cars.contains(car)

    fun setVelocity(velocity: Vector) {
        for (car in cars) {
            if (car.motionDead) continue
            car.motionVelocity = velocity
        }
    }

    fun zeroVelocity() {
        setVelocity(Vector(0, 0, 0))
        for (car in cars) if (!car.motionDead) car.motionMaxSpeed = 0.0
    }

    fun clear() {
        cars.clear()
    }
}
