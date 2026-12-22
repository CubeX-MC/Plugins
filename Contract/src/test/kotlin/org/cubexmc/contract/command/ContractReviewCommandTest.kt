package org.cubexmc.contract.command

import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.config.LanguageManager
import org.cubexmc.contract.gui.ContractGui
import org.cubexmc.contract.model.Contract
import org.cubexmc.contract.service.ContractReviewService
import org.cubexmc.contract.storage.ContractStorage
import org.cubexmc.core.Messager
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import java.math.BigDecimal
import java.util.Optional
import java.util.UUID

class ContractReviewCommandTest {
    private val plugin = mock(ContractPlugin::class.java)
    private val gui = mock(ContractGui::class.java)
    private val storage = mock(ContractStorage::class.java)
    private val command = mock(Command::class.java)
    private val handler = ContractCommand(plugin)
    private val player = mock(Player::class.java)
    private val target = UUID.randomUUID()
    private lateinit var contract: Contract

    @BeforeEach
    fun setup() {
        val language = mock(LanguageManager::class.java)
        `when`(plugin.lang()).thenReturn(language)
        `when`(language.ui(anyString(), anyMap())).thenAnswer { it.getArgument<String>(0) }
        `when`(language.message(anyString(), anyMap())).thenAnswer { it.getArgument<String>(0) }
        `when`(plugin.messager()).thenReturn(mock(Messager::class.java))
        `when`(plugin.gui()).thenReturn(gui)
        `when`(plugin.storage()).thenReturn(storage)
        `when`(player.uniqueId).thenReturn(UUID.randomUUID())
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(true)
        contract = Contract.createService("review-id", player.uniqueId, "Alice", "Title", "description",
            BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, 1_000L, 2_000L)
        contract.contractorUuid(target)
        contract.contractorName("Bob")
        `when`(storage.findByPrefix("review-id")).thenReturn(Optional.of(contract))
    }

    @Test
    fun namedCommandPreviewsTheExactReviewWithoutCommittingIt() {
        handler.onCommand(player, command, "contract", arrayOf("review", "review-id", "Bob", "5", "Good", "work"))
        verify(gui).confirmReviewCommand(player, contract, target, 5, "Good work")
        verify(plugin, never()).reviewService()
    }

    @Test
    fun missingPermissionAndInvalidStarsNeverOpenConfirmation() {
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(false)
        handler.onCommand(player, command, "contract", arrayOf("review", "review-id", "Bob", "5"))
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(true)
        handler.onCommand(player, command, "contract", arrayOf("review", "review-id", "Bob", "6"))
        verifyNoInteractions(gui)
    }

    @Test
    fun consoleCannotSubmitAndRootCompletionHonorsTheSamePermission() {
        val console = mock(CommandSender::class.java)
        handler.onCommand(console, command, "contract", arrayOf("review", "review-id", "Bob", "5"))
        verifyNoInteractions(gui)
        assertTrue(handler.onTabComplete(player, command, "contract", emptyArray()).contains("review"))
        `when`(player.hasPermission(ContractReviewService.PERMISSION)).thenReturn(false)
        assertFalse(handler.onTabComplete(player, command, "contract", arrayOf("")).contains("review"))
    }
}
