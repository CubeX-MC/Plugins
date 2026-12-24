package org.cubexmc.contract.listener

import org.bukkit.Material
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.inventory.ItemStack

/**
 * How many items a click on a crafting result really produces. The event fires once per click, also
 * for a click that does nothing, and a shift-click crafts until ingredients or inventory space run out.
 */
internal object CraftedAmount {
    fun of(event: CraftItemEvent): Int {
        val result = event.recipe.result
        val perCraft = result.amount.coerceAtLeast(1)
        return when (event.action) {
            InventoryAction.NOTHING, InventoryAction.CLONE_STACK -> 0
            InventoryAction.MOVE_TO_OTHER_INVENTORY -> shiftClick(
                perCraft,
                event.inventory.matrix.filterNotNull().filter { it.type != Material.AIR && it.amount > 0 }.map { it.amount },
                space(event.whoClicked.inventory.storageContents, result),
            )
            else -> perCraft
        }
    }

    /** A craft that only partly fits still happens (the rest drops), so space is rounded up to whole crafts. */
    fun shiftClick(perCraft: Int, ingredientAmounts: List<Int>, space: Int): Int {
        val byIngredients = ingredientAmounts.minOrNull() ?: return 0
        val bySpace = (space + perCraft - 1) / perCraft
        return minOf(byIngredients, bySpace) * perCraft
    }

    private fun space(slots: Array<ItemStack?>, result: ItemStack): Int = slots.sumOf { slot ->
        when {
            slot == null || slot.type == Material.AIR -> result.maxStackSize
            slot.isSimilar(result) -> (slot.maxStackSize - slot.amount).coerceAtLeast(0)
            else -> 0
        }
    }
}
