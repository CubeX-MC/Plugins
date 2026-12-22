package org.cubexmc.metro.physics

import java.util.Collections
import kotlin.math.floor
import kotlin.math.sqrt

/** Immutable geometry values: no world, block or entity access is needed to walk them. */
internal data class RailPoint(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: RailPoint) = RailPoint(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: RailPoint) = RailPoint(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = RailPoint(x * scale, y * scale, z * scale)
    fun dot(other: RailPoint) = x * other.x + y * other.y + z * other.z
    fun squaredLength() = dot(this)
    fun length() = sqrt(squaredLength())
    fun normalized(): RailPoint = length().let { if (it > 1e-8) this * (1.0 / it) else ZERO }
    fun squaredDistance(other: RailPoint) = (this - other).squaredLength()
    fun finite() = x.isFinite() && y.isFinite() && z.isFinite()
    companion object { val ZERO = RailPoint(0.0, 0.0, 0.0) }
}

internal data class RailCell(val x: Int, val y: Int, val z: Int)

internal enum class RailKind { STRAIGHT, CURVE, SLOPE }

internal class RailPiece(val cell: RailCell, points: List<RailPoint>, val kind: RailKind = RailKind.STRAIGHT,
                         val powered: Boolean = false) {
    val points: List<RailPoint> = Collections.unmodifiableList(ArrayList(points))
    init { require(this.points.size >= 2 && this.points.all(RailPoint::finite)) }
}

internal fun interface RailLookup { fun piece(cell: RailCell): RailPiece? }

internal class RailTopologySnapshot(pieces: Collection<RailPiece>) : RailLookup {
    private val pieces = pieces.associateBy { it.cell }
    override fun piece(cell: RailCell): RailPiece? = pieces[cell]
}

internal object ConnectedRailWalker {
    data class Walk(val position: RailPoint, val direction: RailPoint, val complete: Boolean, val points: List<RailPoint>)

    fun walk(start: RailPoint, direction: RailPoint, distance: Double, lookup: RailLookup): Walk {
        if (!distance.isFinite() || distance < 0.0 || !start.finite() || !direction.finite())
            return Walk(start, RailPoint.ZERO, false, emptyList())
        val initial = RailCell(floor(start.x).toInt(), floor(start.y).toInt(), floor(start.z).toInt())
        var piece = lookup.piece(initial) ?: lookup.piece(initial.copy(y = initial.y - 1))
            ?: return Walk(start, direction, false, emptyList())
        var position = start
        var heading = direction
        var remaining = distance
        val trace = ArrayList<RailPoint>()
        repeat(256) {
            val points = piece.points
            var closestSegment = 0
            var closestFraction = 0.0
            var closestDistance = Double.POSITIVE_INFINITY
            for (i in 0 until points.size - 1) {
                val segment = points[i + 1] - points[i]
                val lengthSquared = segment.squaredLength()
                if (lengthSquared < 1e-16) continue
                val fraction = ((position - points[i]).dot(segment) / lengthSquared).coerceIn(0.0, 1.0)
                val error = (points[i] + segment * fraction).squaredDistance(position)
                if (error < closestDistance) {
                    closestDistance = error; closestSegment = i; closestFraction = fraction
                }
            }
            if (!closestDistance.isFinite()) return result(position, heading, false, trace)
            val tangent = (points[closestSegment + 1] - points[closestSegment]).normalized()
            val forward = tangent.dot(heading) >= 0.0
            position = points[closestSegment] + (points[closestSegment + 1] - points[closestSegment]) * closestFraction
            if (trace.isEmpty()) trace.add(position)
            var segmentIndex = closestSegment
            while (segmentIndex >= 0 && segmentIndex < points.size - 1) {
                val end = points[if (forward) segmentIndex + 1 else segmentIndex]
                val segment = end - position
                val length = segment.length()
                if (length > 1e-8) heading = segment * (1.0 / length)
                if (remaining <= length + 1e-8) {
                    if (length > 1e-8) position += segment * (remaining / length)
                    trace.add(position)
                    return result(position, heading, true, trace)
                }
                remaining -= length; position = end; trace.add(position)
                segmentIndex += if (forward) 1 else -1
            }
            piece = nextPiece(piece, position, heading, lookup) ?: return result(position, heading, false, trace)
        }
        return result(position, heading, false, trace)
    }

    fun distance(from: RailPoint, to: RailPoint, direction: RailPoint, maximum: Double, lookup: RailLookup): Double? {
        val path = walk(from, direction, maximum, lookup)
        var traveled = 0.0
        var bestError = Double.POSITIVE_INFINITY
        var bestDistance: Double? = null
        for (i in 0 until path.points.size - 1) {
            val start = path.points[i]
            val vector = path.points[i + 1] - start
            val length = vector.length()
            if (length < 1e-8) continue
            val fraction = ((to - start).dot(vector) / (length * length)).coerceIn(0.0, 1.0)
            val error = (start + vector * fraction).squaredDistance(to)
            if (error < bestError - 1e-10) { bestError = error; bestDistance = traveled + fraction * length }
            traveled += length
        }
        return if (bestError < 0.04) bestDistance else null
    }

    private fun nextPiece(previous: RailPiece, endpoint: RailPoint, heading: RailPoint, lookup: RailLookup): RailPiece? {
        var selected: RailPiece? = null
        var score = -1.0
        val baseX = floor(endpoint.x).toInt(); val baseY = floor(endpoint.y).toInt(); val baseZ = floor(endpoint.z).toInt()
        for (x in baseX - 1..baseX + 1) for (y in baseY - 1..baseY + 1) for (z in baseZ - 1..baseZ + 1) {
            val cell = RailCell(x, y, z)
            if (cell == previous.cell) continue
            val candidate = lookup.piece(cell) ?: continue
            val ends = candidate.points
            val away = when {
                ends.first().squaredDistance(endpoint) < 1e-8 -> ends[1] - ends.first()
                ends.last().squaredDistance(endpoint) < 1e-8 -> ends[ends.size - 2] - ends.last()
                else -> continue
            }
            val alignment = away.normalized().dot(heading)
            if (alignment > score) { selected = candidate; score = alignment }
        }
        return selected
    }

    private fun result(position: RailPoint, heading: RailPoint, complete: Boolean, trace: List<RailPoint>) =
        Walk(position, heading, complete, Collections.unmodifiableList(ArrayList(trace)))
}
