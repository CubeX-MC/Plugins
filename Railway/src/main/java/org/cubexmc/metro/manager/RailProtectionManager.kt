package org.cubexmc.metro.manager

import java.util.EnumSet
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Minecart
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.cubexmc.core.hasFlag
import org.cubexmc.metro.Metro
import org.cubexmc.metro.model.Line
import org.cubexmc.metro.model.RoutePoint
import org.cubexmc.metro.util.MetroConstants
import org.cubexmc.metro.util.OwnershipUtil
import org.cubexmc.metro.util.VersionUtil
import org.cubexmc.core.Terminable
import org.cubexmc.metro.physics.RailCell
import org.cubexmc.metro.physics.RailTopologySnapshot
import org.cubexmc.metro.physics.RegionalRailCapture
import org.cubexmc.scheduler.CubexScheduler
import java.util.concurrent.CompletableFuture

/**
 * Builds an in-memory rail protection index from recorded route points.
 */
class RailProtectionManager(private val plugin: Metro) : Listener, Terminable {
    private val lineToBlocks: MutableMap<String, MutableSet<BlockKey>> = HashMap()
    private val blockToLines: MutableMap<BlockKey, MutableSet<String>> = HashMap()
    private val lineToStats: MutableMap<String, ProtectionIndexStats> = HashMap()
    private var regionalScheduler: CubexScheduler? = null
    private val lineRevisions = HashMap<String, Long>()
    private var revision = 0L
    private var allRevision = 0L
    private var closed = false

    internal constructor(plugin: Metro, scheduler: CubexScheduler) : this(plugin) { regionalScheduler = scheduler }

    @Synchronized
    fun rebuildAll() {
        check(!closed) { "Rail protection index is closed" }
        if (regionalScheduler != null || VersionUtil.isFolia()) {
            rebuildAllRegional()
            return
        }
        lineToBlocks.clear()
        blockToLines.clear()
        lineToStats.clear()
        for (line in plugin.lineManager.getAllLines()) {
            rebuildLineLocked(line)
        }
    }

    @Synchronized
    fun rebuildLine(lineId: String) {
        check(!closed) { "Rail protection index is closed" }
        if (regionalScheduler != null || VersionUtil.isFolia()) {
            val token = ++revision
            lineRevisions[lineId] = token
            val capture = buildRegional(plugin.lineManager.getLine(lineId), lineId, token)
            publishRegional(capture, { current(lineId, token) }) { index ->
                synchronized(this) {
                    if (!closed && lineRevisions[lineId] == token) replaceIndex(index)
                }
            }
            return
        }
        removeLineLocked(lineId)
        rebuildLineLocked(plugin.lineManager.getLine(lineId))
    }

    @Synchronized
    fun getProtectedBlockCount(lineId: String): Int = lineToBlocks[lineId]?.size ?: 0

    @Synchronized
    fun getProtectionIndexStats(lineId: String): ProtectionIndexStats =
        lineToStats[lineId] ?: ProtectionIndexStats.empty()

    private fun rebuildLineLocked(line: Line?) {
        if (line == null || !line.isRailProtected) {
            return
        }
        val builder = ProtectionIndexBuilder(line.worldName)
        val blocks = collectRailBlocks(line.routePoints, builder)
        val stats = builder.build(blocks.size)
        lineToStats[line.id] = stats
        if (blocks.isEmpty()) {
            return
        }
        lineToBlocks[line.id] = blocks.toMutableSet()
        for (block in blocks) {
            blockToLines.computeIfAbsent(block) { HashSet() }.add(line.id)
        }
    }

    private fun removeLineLocked(lineId: String) {
        lineToStats.remove(lineId)
        val oldBlocks = lineToBlocks.remove(lineId) ?: return
        for (block in oldBlocks) {
            val lineIds = blockToLines[block] ?: continue
            lineIds.remove(lineId)
            if (lineIds.isEmpty()) {
                blockToLines.remove(block)
            }
        }
    }

    private data class RegionalIndex(val lineId: String, val blocks: Set<BlockKey>, val stats: ProtectionIndexStats)

    private fun scheduler(): CubexScheduler = regionalScheduler ?: CubexScheduler.create(plugin).also { regionalScheduler = it }

    private fun rebuildAllRegional() {
        val lines = plugin.lineManager.getAllLines().toList()
        val request = ++revision
        allRevision = request
        lineRevisions.clear()
        val tokens = lines.associate { it.id to ++revision }
        lineRevisions.putAll(tokens)
        val captures = lines.map { line ->
            val token = tokens.getValue(line.id)
            buildRegional(line, line.id, token).handle { index, error ->
                if (error == null) index
                else if (!current(line.id, token)) null
                else throw java.util.concurrent.CompletionException(error)
            }
        }
        val complete = CompletableFuture.allOf(*captures.toTypedArray()).thenApply { captures.mapNotNull { it.join() } }
        publishRegional(complete, { synchronized(this) { !closed && allRevision == request } }) { indexes ->
            synchronized(this) {
                if (!closed && allRevision == request) {
                    for (oldId in (lineToBlocks.keys + lineToStats.keys).toSet()) if (oldId !in lineRevisions) removeLineLocked(oldId)
                    for (index in indexes) if (lineRevisions[index.lineId] == tokens[index.lineId]) replaceIndex(index)
                }
            }
        }
    }

    private fun replaceIndex(index: RegionalIndex) {
        removeLineLocked(index.lineId)
        lineToStats[index.lineId] = index.stats
        if (index.blocks.isEmpty()) return
        lineToBlocks[index.lineId] = index.blocks.toMutableSet()
        for (block in index.blocks) blockToLines.computeIfAbsent(block) { HashSet() }.add(index.lineId)
    }

    private fun current(lineId: String, token: Long): Boolean = synchronized(this) {
        !closed && lineRevisions[lineId] == token
    }

    private fun <T> publishRegional(capture: CompletableFuture<T>, valid: () -> Boolean, publish: (T) -> Unit) {
        capture.whenComplete { result, error ->
            if (!valid()) return@whenComplete
            if (error != null) {
                plugin.logger.warning("Regional rail protection rebuild failed; retaining previous index: ${error.message}")
            } else try { scheduler().runGlobal(Runnable { publish(result) }) }
            catch (ex: Exception) { if (!synchronized(this) { closed }) plugin.logger.warning("Cannot publish rail protection index: ${ex.message}") }
        }
    }

    private fun buildRegional(line: Line?, lineId: String, token: Long): CompletableFuture<RegionalIndex> {
        if (line == null || !line.isRailProtected) return CompletableFuture.completedFuture(
            RegionalIndex(lineId, emptySet(), ProtectionIndexStats.empty()))
        val builder = ProtectionIndexBuilder(line.worldName)
        val samples = ArrayList<RoutePoint>()
        val route = line.routePoints.toList()
        for (index in route.indices) {
            val from = route[index]
            samples.add(from)
            val to = route.getOrNull(index + 1) ?: continue
            if (from.worldName() != to.worldName()) continue
            val dx = to.x() - from.x(); val dy = to.y() - from.y(); val dz = to.z() - from.z()
            val count = maxOf(1, kotlin.math.ceil(kotlin.math.sqrt(dx * dx + dy * dy + dz * dz) / INTERPOLATION_STEP).toInt())
            for (step in 1 until count) {
                val ratio = step.toDouble() / count
                samples.add(RoutePoint(from.worldName(), from.x() + dx * ratio, from.y() + dy * ratio, from.z() + dz * ratio))
            }
        }
        val valid = samples.filter { point ->
            builder.sample(point)
            if (builder.isWorldMismatch(point)) { builder.skippedWorldMismatch(); false } else true
        }
        val reads = valid.groupBy(RoutePoint::worldName).mapNotNull { (worldName, points) ->
            val world = Bukkit.getWorld(worldName)
            if (world == null) { points.forEach { builder.skippedMissingWorld() }; return@mapNotNull null }
            val cells = points.flatMap { point ->
                val x = kotlin.math.floor(point.x()).toInt(); val y = kotlin.math.floor(point.y()).toInt(); val z = kotlin.math.floor(point.z()).toInt()
                (-1..1).flatMap { dx -> (-1..1).flatMap { dz -> listOf(RailCell(x + dx, y, z + dz), RailCell(x + dx, y - 1, z + dz)) } }
            }
            RegionalRailCapture(scheduler()).capture(world, cells, true) { current(lineId, token) }
                .thenApply { topology -> worldName to (points to topology) }
        }
        return CompletableFuture.allOf(*reads.toTypedArray()).thenApply {
            val blocks = HashSet<BlockKey>()
            for (read in reads) {
                val (worldName, source) = read.join()
                val (points, topology) = source
                for (point in points) {
                    val nearest = nearestSnapshot(point, worldName, topology)
                    if (nearest == null) builder.skippedNoRail() else blocks.add(nearest)
                }
            }
            RegionalIndex(lineId, blocks, builder.build(blocks.size))
        }
    }

    private fun nearestSnapshot(point: RoutePoint, worldName: String, topology: RailTopologySnapshot): BlockKey? {
        val x = kotlin.math.floor(point.x()).toInt(); val y = kotlin.math.floor(point.y()).toInt(); val z = kotlin.math.floor(point.z()).toInt()
        var best: BlockKey? = null
        var distance = Double.POSITIVE_INFINITY
        for (dy in intArrayOf(0, -1)) for (dx in -1..1) for (dz in -1..1) {
            val cell = RailCell(x + dx, y + dy, z + dz)
            if (topology.piece(cell) == null) continue
            val candidate = distanceSquaredToBlockCenter(point, cell.x, cell.y, cell.z)
            if (candidate < distance) { best = BlockKey(worldName, cell.x, cell.y, cell.z); distance = candidate }
        }
        return best
    }

    @Synchronized override fun close() {
        closed = true
        revision++
        lineRevisions.clear()
        lineToBlocks.clear(); blockToLines.clear(); lineToStats.clear()
    }

    private fun collectRailBlocks(routePoints: List<RoutePoint>?, builder: ProtectionIndexBuilder): Set<BlockKey> {
        if (routePoints.isNullOrEmpty()) {
            return emptySet()
        }
        val blocks = HashSet<BlockKey>()
        val points = ArrayList(routePoints)
        for (index in points.indices) {
            addNearestRail(blocks, points[index], builder)
            if (index + 1 < points.size) {
                interpolateSegment(blocks, points[index], points[index + 1], builder)
            }
        }
        return blocks
    }

    private fun interpolateSegment(
        blocks: MutableSet<BlockKey>,
        from: RoutePoint?,
        to: RoutePoint?,
        builder: ProtectionIndexBuilder,
    ) {
        if (from == null || to == null || from.worldName() != to.worldName()) {
            return
        }
        val dx = to.x() - from.x()
        val dy = to.y() - from.y()
        val dz = to.z() - from.z()
        val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        val samples = kotlin.math.max(1, kotlin.math.ceil(distance / INTERPOLATION_STEP).toInt())
        for (index in 1 until samples) {
            val ratio = index.toDouble() / samples
            addNearestRail(
                blocks,
                RoutePoint(
                    from.worldName(),
                    from.x() + dx * ratio,
                    from.y() + dy * ratio,
                    from.z() + dz * ratio,
                ),
                builder,
            )
        }
    }

    private fun addNearestRail(blocks: MutableSet<BlockKey>, point: RoutePoint?, builder: ProtectionIndexBuilder) {
        builder.sample(point)
        if (point == null) {
            return
        }
        if (builder.isWorldMismatch(point)) {
            builder.skippedWorldMismatch()
            return
        }
        if (Bukkit.getWorld(point.worldName()) == null) {
            builder.skippedMissingWorld()
            return
        }
        val nearestRail = findNearestRail(point)
        if (nearestRail != null) {
            blocks.add(nearestRail)
        } else {
            builder.skippedNoRail()
        }
    }

    private fun findNearestRail(point: RoutePoint): BlockKey? {
        val world: World = Bukkit.getWorld(point.worldName()) ?: return null
        val baseX = kotlin.math.floor(point.x()).toInt()
        val baseY = kotlin.math.floor(point.y()).toInt()
        val baseZ = kotlin.math.floor(point.z()).toInt()
        var best: BlockKey? = null
        var bestDistance = Double.MAX_VALUE

        for (dy in intArrayOf(0, -1)) {
            for (dx in -1..1) {
                for (dz in -1..1) {
                    val x = baseX + dx
                    val y = baseY + dy
                    val z = baseZ + dz
                    val block = world.getBlockAt(x, y, z)
                    if (!isRail(block)) {
                        continue
                    }
                    val distance = distanceSquaredToBlockCenter(point, x, y, z)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        best = BlockKey(world.name, x, y, z)
                    }
                }
            }
        }
        return best
    }

    private fun distanceSquaredToBlockCenter(point: RoutePoint, x: Int, y: Int, z: Int): Double {
        val dx = point.x() - (x + 0.5)
        val dy = point.y() - (y + 0.5)
        val dz = point.z() - (z + 0.5)
        return dx * dx + dy * dy + dz * dz
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val player = event.player
        val block = event.block

        if (isMetroPassengerBreakingRail(player, block)) {
            event.isCancelled = true
            player.sendMessage(plugin.languageManager.getMessage("protection.passenger_break_denied"))
            return
        }

        val protectedLineIds = getProtectedLines(block)
        if (protectedLineIds.isEmpty() || canBreakProtectedRail(player, protectedLineIds)) {
            return
        }

        event.isCancelled = true
        player.sendMessage(plugin.languageManager.getMessage("protection.rail_break_denied"))
    }

    private fun isMetroPassengerBreakingRail(player: Player, block: Block): Boolean {
        if (!plugin.configFacade.isSafeModePassengerRailBreakProtection() || !isRail(block)) {
            return false
        }
        val minecart = player.vehicle as? Minecart ?: return false
        val minecartKey = MetroConstants.getMinecartKey() ?: return false
        return minecart.persistentDataContainer.hasFlag(minecartKey)
    }

    @Synchronized
    private fun getProtectedLines(block: Block): Set<String> {
        if (!isRail(block)) {
            return emptySet()
        }
        val lineIds = blockToLines[BlockKey.fromBlock(block)]
        return if (lineIds == null) emptySet() else HashSet(lineIds)
    }

    private fun canBreakProtectedRail(player: Player, protectedLineIds: Set<String>): Boolean {
        if (OwnershipUtil.hasAdminBypass(player)) {
            return true
        }
        for (lineId in protectedLineIds) {
            val line = plugin.lineManager.getLine(lineId)
            if (line != null && !OwnershipUtil.canManageLine(player, line)) {
                return false
            }
        }
        return true
    }

    private fun isRail(block: Block?): Boolean = block != null && RAIL_MATERIALS.contains(block.type)

    @JvmRecord
    data class ProtectionIndexStats(
        val sampledPoints: Int,
        val indexedBlocks: Int,
        val skippedWorldMismatch: Int,
        val skippedMissingWorld: Int,
        val skippedNoRail: Int,
    ) {
        fun skippedTotal(): Int = skippedWorldMismatch + skippedMissingWorld + skippedNoRail

        fun hasWarnings(): Boolean = skippedTotal() > 0

        companion object {
            @JvmStatic
            fun empty(): ProtectionIndexStats = ProtectionIndexStats(0, 0, 0, 0, 0)
        }
    }

    private class ProtectionIndexBuilder(private val lineWorldName: String?) {
        private var sampledPoints = 0
        private var skippedWorldMismatch = 0
        private var skippedMissingWorld = 0
        private var skippedNoRail = 0

        fun sample(point: RoutePoint?) {
            if (point != null) {
                sampledPoints++
            }
        }

        fun isWorldMismatch(point: RoutePoint?): Boolean =
            point != null &&
                lineWorldName != null &&
                lineWorldName.isNotBlank() &&
                lineWorldName != point.worldName()

        fun skippedWorldMismatch() {
            skippedWorldMismatch++
        }

        fun skippedMissingWorld() {
            skippedMissingWorld++
        }

        fun skippedNoRail() {
            skippedNoRail++
        }

        fun build(indexedBlocks: Int): ProtectionIndexStats =
            ProtectionIndexStats(
                sampledPoints,
                indexedBlocks,
                skippedWorldMismatch,
                skippedMissingWorld,
                skippedNoRail,
            )
    }

    private data class BlockKey(
        val worldName: String,
        val x: Int,
        val y: Int,
        val z: Int,
    ) {
        companion object {
            fun fromBlock(block: Block): BlockKey =
                BlockKey(block.world.name, block.x, block.y, block.z)
        }
    }

    companion object {
        private const val INTERPOLATION_STEP = 0.5
        private val RAIL_MATERIALS: Set<Material> = EnumSet.of(
            Material.RAIL,
            Material.POWERED_RAIL,
            Material.DETECTOR_RAIL,
            Material.ACTIVATOR_RAIL,
        )
    }
}
