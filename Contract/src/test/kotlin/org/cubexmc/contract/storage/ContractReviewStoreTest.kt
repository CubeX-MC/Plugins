package org.cubexmc.contract.storage

import org.cubexmc.contract.model.ContractReview
import org.cubexmc.contract.model.ReviewLimitPolicy
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ContractReviewStoreTest {
    @TempDir lateinit var directory: Path
    private val reviewer = UUID.randomUUID()
    private val target = UUID.randomUUID()
    private fun review(id: String = "contract", stars: Int = 5, from: UUID = reviewer, to: UUID = target): ContractReview =
        ContractReview(id, from, "Alice", to, "Bob", stars, "Custom comment 中文 <red>", 1_000L)
    private fun store(): ContractReviewStore = ContractReviewStore(directory.resolve("reviews.yml").toFile())

    @Test
    fun newStoreReadsExistingVotesBeforeWritingAndAFailedReloadBlocksWrites() {
        val first = store()
        assertTrue(first.add(review("first")))
        val second = store()
        assertTrue(second.add(review("second")))
        assertEquals(2, second.all().size)
        val file = directory.resolve("reviews.yml").toFile()
        val future = "version: 2\nreviews: {}\n"
        file.writeText(future)
        assertThrows(IllegalArgumentException::class.java) { second.load() }
        assertThrows(java.io.IOException::class.java) { second.add(review("third")) }
        assertEquals(2, second.all().size)
        assertEquals(future, file.readText())
    }

    @Test
    fun reviewAndOriginalTextSurviveReloadWithoutChangingLegacyCounters() {
        val legacy = Files.writeString(directory.resolve("reputation.yml"), "$target:\n  completed: 7\n")
        val original = Files.readString(legacy)
        val store = store()
        assertTrue(store.add(review()))
        val reloaded = store().also { it.load() }
        assertEquals(listOf(review()), reloaded.all())
        assertEquals(1, reloaded.summary(target).count)
        assertEquals(5.0, reloaded.summary(target).average)
        assertEquals(2, reloaded.summary(target).points)
        assertFalse(reloaded.add(review(stars = 1)))
        assertEquals(original, Files.readString(legacy))
    }

    @Test
    fun directedVotesAndDifferentContractsAreIndependent() {
        val store = store()
        assertTrue(store.add(review()))
        assertTrue(store.add(review(from = target, to = reviewer, stars = 2)))
        assertTrue(store.add(review(id = "another", stars = 1)))
        assertEquals(2, store.summary(target).count)
        assertEquals(0, store.summary(target).points)
        assertEquals(-1, store.summary(reviewer).points)
    }

    @Test
    fun malformedOrFutureStorageCannotReplaceTheLoadedVotes() {
        val store = store()
        store.add(review())
        val file = directory.resolve("reviews.yml")
        Files.writeString(file, "version: 2\nreviews: {}\n")
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        assertEquals(1, store.all().size)
        Files.writeString(file, "reviews: {unterminated")
        assertThrows(Exception::class.java) { store.load() }
        assertEquals(1, store.all().size)
        assertEquals("reviews: {unterminated", Files.readString(file))
    }

    @Test
    fun saveFailureDoesNotConsumeTheVote() {
        val blockingParent = Files.writeString(directory.resolve("blocked"), "keep")
        val store = ContractReviewStore(blockingParent.resolve("reviews.yml").toFile())
        assertThrows(java.io.IOException::class.java) { store.add(review()) }
        assertTrue(store.all().isEmpty())
        assertEquals("keep", Files.readString(blockingParent))
    }

    @Test
    fun concurrentSubmissionCommitsOneVote() {
        val store = store()
        val executor = Executors.newFixedThreadPool(4)
        try {
            val results = executor.invokeAll((1..16).map { Callable { store.add(review()) } })
            assertEquals(1, results.count { it.get(10, TimeUnit.SECONDS) })
        } finally { executor.shutdownNow() }
        assertEquals(1, store().also { it.load() }.all().size)
    }

    @Test
    fun publishingLimitUsesNetPointsAndKeepsConfiguredBounds() {
        assertEquals(3, ReviewLimitPolicy.effectiveLimit(3, 9, 10, 5, 2))
        assertEquals(4, ReviewLimitPolicy.effectiveLimit(3, 10, 10, 5, 2))
        assertEquals(2, ReviewLimitPolicy.effectiveLimit(3, -10, 10, 5, 2))
        assertEquals(1, ReviewLimitPolicy.effectiveLimit(3, Long.MIN_VALUE, 10, 5, 2))
        assertEquals(8, ReviewLimitPolicy.effectiveLimit(3, Long.MAX_VALUE, 10, 5, 2))
        assertEquals(0, ReviewLimitPolicy.effectiveLimit(0, 50, 10, 5, 2))
        assertEquals(Int.MAX_VALUE, ReviewLimitPolicy.effectiveLimit(Int.MAX_VALUE, 50, 10, 5, 2))
    }
}
