package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.util.Vector

/** Bukkit adapter; the connected geometry calculation itself is independent of world access. */
internal object ConnectedRailPath {
    data class Walk(val location: Location, val direction: Vector, val complete: Boolean, val points: List<Vector>)

    fun walk(start: Location, direction: Vector, distance: Double, loadChunks: Boolean = false): Walk {
        val world = start.world ?: return Walk(start.clone(), direction.clone(), false, emptyList())
        val path = ConnectedRailWalker.walk(point(start), point(direction), distance, lookup(world, loadChunks))
        return Walk(Location(world, path.position.x, path.position.y, path.position.z), vector(path.direction),
            path.complete, path.points.map(::vector))
    }

    fun distance(from: Location, to: Location, direction: Vector, maximum: Double): Double? {
        val world = from.world ?: return null
        if (world != to.world) return null
        return ConnectedRailWalker.distance(point(from), point(to), point(direction), maximum, lookup(world, false))
    }

    private fun lookup(world: World, loadChunks: Boolean): RailLookup =
        RailGeometryFrame.current()?.lookup(world) ?: RailLookup { cell ->
        if (cell.y < world.minHeight || cell.y >= world.maxHeight) null
        else if (!world.isChunkLoaded(cell.x shr 4, cell.z shr 4) &&
            (!loadChunks || !world.getChunkAt(cell.x shr 4, cell.z shr 4).load())) null
        else RailPathUtil.pointsFor(world.getBlockAt(cell.x, cell.y, cell.z))?.let { points ->
            RailPiece(cell, points.map(::point))
        }
    }
    private fun point(location: Location) = RailPoint(location.x, location.y, location.z)
    private fun point(vector: Vector) = RailPoint(vector.x, vector.y, vector.z)
    private fun vector(point: RailPoint) = Vector(point.x, point.y, point.z)
}
