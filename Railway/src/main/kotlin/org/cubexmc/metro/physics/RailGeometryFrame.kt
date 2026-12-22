package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.util.Vector
import java.util.IdentityHashMap

/** A scoped planning frame. A missing cell stays missing; it never falls back to a world read. */
internal class RailGeometryFrame(topology: Map<World, RailLookup>) {
    private val topology = IdentityHashMap(topology)
    fun lookup(world: World): RailLookup = topology[world] ?: RailLookup { null }

    fun piece(location: Location): RailPiece? {
        val world = location.world ?: return null
        val cell = RailCell(location.blockX, location.blockY, location.blockZ)
        return lookup(world).piece(cell) ?: lookup(world).piece(cell.copy(y = cell.y - 1))
    }

    fun project(location: Location, direction: Vector = Vector(1, 0, 0)): ConnectedRailWalker.Walk {
        val world = location.world
        return ConnectedRailWalker.walk(RailPoint(location.x, location.y, location.z),
            RailPoint(direction.x, direction.y, direction.z), 0.0, world?.let(::lookup) ?: RailLookup { null })
    }

    fun <T> plan(action: () -> T): T {
        val previous = current.get()
        current.set(this)
        try { return action() } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    companion object {
        private val current = ThreadLocal<RailGeometryFrame>()
        fun current(): RailGeometryFrame? = current.get()
    }
}
