package org.cubexmc.contract.gui

import org.bukkit.Material
import org.bukkit.entity.Player
import org.cubexmc.contract.ContractPlugin
import org.cubexmc.contract.model.Contract
import org.cubexmc.gui.Menu
import org.cubexmc.gui.MenuRegistry
import org.cubexmc.gui.Pagination
import org.cubexmc.gui.chat.ChatOutcome
import java.util.UUID

/** A small review flow kept separate from contract creation and settlement. */
internal class ContractReviewGui(
    private val plugin: ContractPlugin,
    private val registry: MenuRegistry,
    private val input: ChatInputService,
    private val dialogs: DialogInputService?,
) {
    fun targets(player: Player, contract: Contract, page: Int, back: () -> Unit) {
        val choices = plugin.reviewService().targets(player, contract)
        if (choices.isEmpty()) {
            player.sendMessage(ui("review-no-targets"))
            back()
            return
        }
        val pages = Pagination.of(choices, 28)
        val current = pages.clamp(page)
        val menu = Menu(ui("review-target-title", mapOf("id" to contract.shortId())), 6)
        fillBorder(menu.inventory)
        for (index in pages.firstIndex(current) until pages.lastIndexExclusive(current)) {
            val member = choices[index]
            val id = member.uuid() ?: continue
            val offset = index - pages.firstIndex(current)
            val slot = 10 + offset / 7 * 9 + offset % 7
            menu.button(slot, button(Material.PLAYER_HEAD, member.displayName() ?: id.toString(), ui("review-target-detail"))) {
                stars(player, contract, id, "") { targets(player, contract, current, back) }
            }
        }
        menu.button(49, button(Material.ARROW, ui("nav-back"))) { back() }
        if (current > 1) menu.button(45, button(Material.ARROW, ui("nav-back"))) { targets(player, contract, current - 1, back) }
        if (current < pages.pageCount()) menu.button(53, button(Material.ARROW, ui("review-next"))) { targets(player, contract, current + 1, back) }
        registry.open(player, menu)
    }

    private fun stars(player: Player, contract: Contract, target: UUID, comment: String, back: () -> Unit) {
        val menu = Menu(ui("review-stars-title"), 3)
        fillBorder(menu.inventory)
        for (rating in 1..5) {
            menu.button(9 + rating, button(Material.GOLD_NUGGET, ui("review-stars", mapOf("rating" to rating.toString())), ui("review-permanent"))) {
                confirm(player, contract, target, rating, comment) { stars(player, contract, target, comment, back) }
            }
        }
        menu.button(16, button(Material.WRITABLE_BOOK, ui("review-comment"), ui("review-comment-value", mapOf("comment" to comment)))) {
            input.promptLine(player, ui("review-comment-prompt"), true, 60_000L) { outcome ->
                val next = when (outcome) {
                    is ChatOutcome.Submitted -> outcome.text
                    ChatOutcome.Cleared -> ""
                    else -> comment
                }
                stars(player, contract, target, next, back)
            }
        }
        menu.button(22, button(Material.ARROW, ui("nav-back"))) { back() }
        registry.open(player, menu)
    }

    fun confirm(player: Player, contract: Contract, target: UUID, rating: Int, comment: String, back: () -> Unit) {
        val preview = plugin.reviewService().validate(player, contract.id(), target, rating, comment)
        if (!preview.success()) { player.sendMessage(preview.reason()); back(); return }
        val member = contract.participantByUuid(target).orElseThrow()
        val lines = listOf(ui("review-preview", mapOf("name" to (member.displayName() ?: target.toString()),
            "rating" to rating.toString(), "id" to contract.shortId())),
            ui("review-comment-value", mapOf("comment" to comment)), ui("review-permanent"))
        val submit = {
            val result = plugin.reviewService().submit(player, contract.id(), target, rating, comment)
            player.sendMessage(if (result.success()) ui("review-success") else result.reason())
            back()
        }
        val dialog = dialogs
        if (dialog != null) { dialog.confirm(player, ui("review-confirm"), lines, submit, back); return }
        val menu = Menu(ui("review-confirm"), 3)
        fillBorder(menu.inventory)
        menu.decoration(13, named(Material.BOOK, ui("review-confirm"), lines))
        menu.button(11, button(Material.LIME_DYE, ui("confirm-sign"))) { submit() }
        menu.button(15, button(Material.RED_DYE, ui("confirm-cancel"))) { back() }
        registry.open(player, menu)
    }

    private fun ui(key: String, values: Map<String, String> = emptyMap()): String = plugin.lang().ui(key, values)
}
