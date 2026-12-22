package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.cubexmc.metro.train.TrainInstance
import org.cubexmc.metro.util.VersionUtil

/** Checked synchronous Bukkit/Paper transfer, retaining the complete passenger tree. */
internal object MountedEntityTeleport {
    fun move(entity: Entity, target: Location, train: TrainInstance?): Boolean {
        if (VersionUtil.isFolia() || target.world == null ||
            !target.x.isFinite() || !target.y.isFinite() || !target.z.isFinite()) return false
        val passengers = try { ArrayList(entity.passengers) } catch (_: Exception) { return false }
        val previous = train?.isRelocating ?: false
        train?.isRelocating = true
        var success = true
        var moved = false
        try {
            for (passenger in passengers) if (!entity.removePassenger(passenger)) success = false
            if (success) {
                moved = entity.teleport(target)
                success = moved
            }
        } catch (_: Exception) {
            success = false
        } finally {
            // Restoration must run even if a server/plugin rejects an operation by
            // throwing. One failed rider must not skip the remaining passenger tree.
            for (passenger in passengers) {
                try {
                    if (moved && passenger.world != target.world && !move(passenger, target, train)) success = false
                    if (passenger.vehicle !== entity && !entity.addPassenger(passenger)) success = false
                } catch (_: Exception) {
                    success = false
                }
            }
            train?.isRelocating = previous
        }
        return success
    }
}
