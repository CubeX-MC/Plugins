package org.cubexmc.contract.service

import org.bukkit.entity.Player
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.config.LanguageManager
import org.cubexmc.contract.integration.reputation.ReputationDeltaSink
import org.cubexmc.contract.model.*
import org.cubexmc.contract.storage.ContractReviewStore
import org.cubexmc.contract.storage.ContractStorage
import org.cubexmc.contract.storage.PendingTransactionStore
import org.cubexmc.core.CubexLogger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.math.BigDecimal
import java.nio.file.Path
import java.util.Optional
import java.util.UUID
import java.util.logging.Logger

class ContractReviewServiceTest {
    @TempDir lateinit var directory: Path
    private val owner = UUID.randomUUID()
    private val target = UUID.randomUUID()
    private val plugin = mock(ContractPlugin::class.java)
    private val storage = mock(ContractStorage::class.java)
    private val pending = mock(PendingTransactionStore::class.java)
    private val player = mock(Player::class.java)
    private lateinit var reviews: ContractReviewStore
    private lateinit var contract: Contract

    @BeforeEach
    fun setup() {
        val language = mock(LanguageManager::class.java)
        `when`(plugin.lang()).thenReturn(language)
        `when`(plugin.log()).thenReturn(CubexLogger(Logger.getAnonymousLogger()))
        `when`(language.ui(anyString(), anyMap())).thenAnswer { it.getArgument<String>(0) }
        `when`(player.uniqueId).thenReturn(owner)
        `when`(player.name).thenReturn("Alice")
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(true)
        contract = Contract.createService("review-contract", owner, "Alice", "Title", "Description",
            BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, 1_000L, 2_000L)
        contract.contractorUuid(target)
        contract.contractorName("Bob")
        contract.status(ContractStatus.COMPLETED)
        `when`(storage.findById(contract.id())).thenReturn(Optional.of(contract))
        reviews = ContractReviewStore(directory.resolve("reviews.yml").toFile())
    }

    private fun service(mirror: ReputationDeltaSink = ReputationDeltaSink.NONE): ContractReviewService =
        ContractReviewService(plugin, storage, reviews, pending, mirror)

    @Test
    fun acceptedReviewPersistsBeforeMirrorAndCannotBeRepeatedAfterReload() {
        val mirror = ReputationDeltaSink { id, field, _ ->
            assertEquals(target, id)
            assertTrue(field.startsWith("review-"))
            assertEquals(1, ContractReviewStore(directory.resolve("reviews.yml").toFile()).also { it.load() }.all().size)
        }
        assertTrue(service(mirror).submit(player, contract.id(), target, 5, "Good work").success())
        reviews.load()
        assertEquals("review-duplicate", service().submit(player, contract.id(), target, 1, "Changed mind").reason())
    }

    @Test
    fun uncompletedCancelledExpiredAndDisputedContractsCannotBeReviewed() {
        for (status in ContractStatus.entries.filter { it != ContractStatus.COMPLETED }) {
            contract.status(status)
            assertEquals("review-completed-only", service().submit(player, contract.id(), target, 5, "").reason())
        }
        assertTrue(reviews.all().isEmpty())
    }

    @Test
    fun permissionMembershipSelfRatingAndCommentAreCheckedInService() {
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(false)
        assertEquals("review-no-permission", service().submit(player, contract.id(), target, 5, "").reason())
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(true)
        assertEquals("review-participants-only", service().submit(player, contract.id(), owner, 5, "").reason())
        assertEquals("review-participants-only", service().submit(player, contract.id(), UUID.randomUUID(), 5, "").reason())
        assertEquals("review-invalid-rating", service().submit(player, contract.id(), target, 6, "").reason())
        assertEquals("review-invalid-comment", service().submit(player, contract.id(), target, 5, "a\nb").reason())
        assertEquals("review-invalid-comment", service().submit(player, contract.id(), target, 5, "x".repeat(201)).reason())
    }

    @Test
    fun pendingOrUnreadableSettlementJournalBlocksReview() {
        val entry = PendingTransactionStore.PendingEntry("pending", PendingTransactionStore.PendingType.SETTLEMENT,
            null, BigDecimal.ZERO, "settlement", 1_000L, contract.id(), null, null)
        `when`(pending.loadAll()).thenReturn(listOf(entry))
        assertEquals("review-unresolved", service().submit(player, contract.id(), target, 5, "").reason())
        `when`(pending.loadAll()).thenThrow(IllegalStateException("corrupt journal"))
        assertEquals("review-unresolved", service().submit(player, contract.id(), target, 5, "").reason())
        assertTrue(reviews.all().isEmpty())
    }

    @Test
    fun optionalMirrorFailureKeepsVoteLocalAndDoesNotPermitRetry() {
        val mirror = ReputationDeltaSink { _, _, _ -> throw LinkageError("provider reloaded") }
        assertTrue(service(mirror).submit(player, contract.id(), target, 2, "").success())
        assertEquals(1, reviews.all().size)
        assertEquals(-1, reviews.summary(target).points)
        assertFalse(service(mirror).submit(player, contract.id(), target, 2, "").success())
    }

    @Test
    fun stalePreviewIsRevalidatedBeforePermanentCommit() {
        val service = service()
        assertTrue(service.validate(player, contract.id(), target, 5, "").success())
        `when`(storage.findById(contract.id())).thenReturn(Optional.empty())
        assertEquals("review-contract-missing", service.submit(player, contract.id(), target, 5, "").reason())
        assertTrue(reviews.all().isEmpty())
    }

    @Test
    fun writeFailureDoesNotPublishAMirrorDeltaOrConsumeTheVote() {
        val occupied = directory.resolve("occupied").toFile().also { it.writeText("not a directory") }
        val failing = ContractReviewStore(java.io.File(occupied, "reviews.yml"))
        val mirror = mock(ReputationDeltaSink::class.java)
        val service = ContractReviewService(plugin, storage, failing, pending, mirror)
        assertEquals("review-save-failed", service.submit(player, contract.id(), target, 5, "").reason())
        verifyNoInteractions(mirror)
        assertTrue(reviews.all().isEmpty())
    }
}
