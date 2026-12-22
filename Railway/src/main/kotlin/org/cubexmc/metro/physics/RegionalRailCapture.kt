package org.cubexmc.metro.physics

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.data.Powerable
import org.bukkit.block.data.Rail
import org.cubexmc.scheduler.CubexScheduler
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Partition block reads by chunk before submitting them; callbacks publish immutable geometry only. */
internal class RegionalRailCapture(private val scheduler: CubexScheduler) {
    @JvmOverloads
    fun capture(world: World, requested: Collection<RailCell>, loadChunks: Boolean = false,
                current: () -> Boolean): CompletableFuture<RailTopologySnapshot> {
        val chunks = requested.toSet().groupBy { (it.x shr 4) to (it.z shr 4) }
        val reads = chunks.map { (chunk, cells) ->
            val result = CompletableFuture<List<RailPiece>>()
            try {
                val location = Location(world, chunk.first * 16.0, 0.0, chunk.second * 16.0)
                scheduler.runAtLocation(location, Runnable {
                    if (result.isDone) return@Runnable
                    try {
                        check(current()) { "Stale rail capture generation" }
                        check(scheduler.ownsLocation(location)) { "Rail capture outside its owning region" }
                        val pieces = ArrayList<RailPiece>()
                        val loaded = world.isChunkLoaded(chunk.first, chunk.second) ||
                            (loadChunks && world.getChunkAt(chunk.first, chunk.second).load())
                        if (loaded) for (cell in cells) {
                            if (cell.y < world.minHeight || cell.y >= world.maxHeight) continue
                            val rail = world.getBlockAt(cell.x, cell.y, cell.z).blockData as? Rail ?: continue
                            pieces.add(RailPathUtil.pieceFor(rail.shape, cell, rail is Powerable && rail.isPowered))
                        }
                        result.complete(pieces)
                    } catch (ex: Exception) { result.completeExceptionally(ex) }
                })
            } catch (ex: Exception) { result.completeExceptionally(ex) }
            result.orTimeout(10L, TimeUnit.SECONDS)
        }
        return CompletableFuture.allOf(*reads.toTypedArray()).thenApply {
            check(current()) { "Stale rail capture generation" }
            RailTopologySnapshot(reads.flatMap { it.join() })
        }
    }
}
