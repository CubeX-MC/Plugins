package org.cubexmc.contract.storage

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.model.ContractReview
import org.cubexmc.contract.model.ReviewSummary
import org.cubexmc.core.Reloadable
import org.cubexmc.core.Terminable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Strict, atomic review storage. Never recover a stale snapshot that would permit a second vote. */
class ContractReviewStore(private val file: File) : Reloadable, Terminable {
    private val reviews: MutableMap<String, ContractReview> = LinkedHashMap()
    private var loaded = false
    private var writable = true

    constructor(plugin: ContractPlugin) : this(File(plugin.dataFolder, "reviews.yml"))

    @Synchronized
    fun load() {
        loaded = true
        writable = false
        val loaded = LinkedHashMap<String, ContractReview>()
        if (file.exists()) {
            val yaml = YamlConfiguration()
            yaml.load(file)
            require(yaml["version"]?.toString() == "1") { "Unsupported review storage version" }
            val root = requireNotNull(yaml.getConfigurationSection("reviews")) { "Review records are missing" }
            for (id in root.getKeys(false)) {
                val row = requireNotNull(root.getConfigurationSection(id)) { "Malformed review $id" }
                val review = ContractReview(
                    requireNotNull(row.getString("contract-id")),
                    UUID.fromString(row.getString("reviewer-uuid")), requireNotNull(row.getString("reviewer-name")),
                    UUID.fromString(row.getString("target-uuid")), requireNotNull(row.getString("target-name")),
                    requireNotNull(row["rating"]?.toString()?.toIntOrNull()), row.getString("comment", "") ?: "",
                    requireNotNull(row["created-at"]?.toString()?.toLongOrNull()),
                )
                require(id == review.id && loaded.put(id, review) == null) { "Invalid review identity $id" }
            }
        }
        reviews.clear()
        reviews.putAll(loaded)
        writable = true
    }

    @Synchronized
    fun all(): List<ContractReview> = reviews.values.toList()

    @Synchronized
    fun contains(contractId: String, reviewer: UUID, target: UUID): Boolean =
        reviews.containsKey(ContractReview.key(contractId, reviewer, target))

    @Synchronized
    fun summary(player: UUID): ReviewSummary {
        val received = reviews.values.filter { it.target == player }
        return ReviewSummary(received.size.toLong(), received.sumOf { it.rating.toLong() }, received.sumOf { it.points.toLong() })
    }

    @Synchronized
    fun findTarget(name: String): UUID? = reviews.values.filter { it.targetName.equals(name, ignoreCase = true) }
        .map { it.target }.distinct().singleOrNull()

    /** Commit before publishing in memory. A failed write cannot consume a player's only vote. */
    @Synchronized
    @Throws(IOException::class)
    fun add(review: ContractReview): Boolean {
        if (!loaded) {
            try { load() } catch (ex: Exception) { throw IOException("Review data cannot be read safely", ex) }
        }
        if (!writable) throw IOException("Review storage is held after a failed load")
        if (reviews.containsKey(review.id)) return false
        val next = LinkedHashMap(reviews)
        next[review.id] = review
        val yaml = YamlConfiguration()
        yaml["version"] = 1
        val root = yaml.createSection("reviews")
        for ((id, entry) in next) {
            val row = root.createSection(id)
            row["contract-id"] = entry.contractId
            row["reviewer-uuid"] = entry.reviewer.toString()
            row["reviewer-name"] = entry.reviewerName
            row["target-uuid"] = entry.target.toString()
            row["target-name"] = entry.targetName
            row["rating"] = entry.rating
            row["comment"] = entry.comment
            row["created-at"] = entry.createdAt
        }
        val target = file.toPath().toAbsolutePath()
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, "reviews", ".tmp")
        try {
            yaml.save(temp.toFile())
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
        reviews.putAll(next)
        return true
    }

    override fun reload(): Unit = load()
    override fun close() { /* Every accepted review is already saved synchronously. */ }
}
