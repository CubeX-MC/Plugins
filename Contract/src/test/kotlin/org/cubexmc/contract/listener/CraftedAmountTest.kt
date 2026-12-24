package org.cubexmc.contract.listener

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.bukkit.inventory.Recipe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class CraftedAmountTest {
    private fun stack(type: Material, amount: Int, max: Int = 64): ItemStack {
        val item = mock(ItemStack::class.java)
        `when`(item.type).thenReturn(type)
        `when`(item.amount).thenReturn(amount)
        `when`(item.maxStackSize).thenReturn(max)
        return item
    }

    private fun click(action: InventoryAction, matrix: List<ItemStack?>, slots: List<ItemStack?>, result: ItemStack): CraftItemEvent {
        val event = mock(CraftItemEvent::class.java)
        val recipe = mock(Recipe::class.java)
        val table = mock(CraftingInventory::class.java)
        val player = mock(Player::class.java)
        val inventory = mock(PlayerInventory::class.java)
        `when`(recipe.result).thenReturn(result)
        `when`(event.recipe).thenReturn(recipe)
        `when`(event.action).thenReturn(action)
        `when`(event.inventory).thenReturn(table)
        `when`(table.matrix).thenReturn(matrix.toTypedArray())
        `when`(event.whoClicked).thenReturn(player)
        `when`(player.inventory).thenReturn(inventory)
        `when`(inventory.storageContents).thenReturn(slots.toTypedArray())
        return event
    }

    @Test
    fun `a normal click counts one craft`() {
        val sticks = stack(Material.STICK, 4)
        val matrix = listOf(stack(Material.OAK_PLANKS, 64))
        assertEquals(4, CraftedAmount.of(click(InventoryAction.PICKUP_ALL, matrix, listOf(null), sticks)))
    }

    @Test
    fun `a click that crafts nothing counts nothing`() {
        val sticks = stack(Material.STICK, 4)
        val matrix = listOf(stack(Material.OAK_PLANKS, 64))
        assertEquals(0, CraftedAmount.of(click(InventoryAction.NOTHING, matrix, listOf(null), sticks)))
        assertEquals(0, CraftedAmount.of(click(InventoryAction.CLONE_STACK, matrix, listOf(null), sticks)))
    }

    @Test
    fun `a shift click counts every craft the ingredients allow`() {
        val sticks = stack(Material.STICK, 4)
        val matrix = listOf(stack(Material.OAK_PLANKS, 10), stack(Material.OAK_PLANKS, 7), null)
        assertEquals(28, CraftedAmount.of(click(InventoryAction.MOVE_TO_OTHER_INVENTORY, matrix, listOf(null, null), sticks)))
    }

    @Test
    fun `a shift click into a full inventory counts nothing`() {
        val sticks = stack(Material.STICK, 4)
        val matrix = listOf(stack(Material.OAK_PLANKS, 64))
        val full = stack(Material.DIRT, 64)
        assertEquals(0, CraftedAmount.of(click(InventoryAction.MOVE_TO_OTHER_INVENTORY, matrix, listOf(full), sticks)))
    }

    @Test
    fun `space limits a shift click to whole crafts`() {
        val sticks = stack(Material.STICK, 4)
        val almostFull = stack(Material.STICK, 58)
        `when`(almostFull.isSimilar(sticks)).thenReturn(true)
        val matrix = listOf(stack(Material.OAK_PLANKS, 64))
        assertEquals(8, CraftedAmount.of(click(InventoryAction.MOVE_TO_OTHER_INVENTORY, matrix, listOf(almostFull), sticks)))
    }
}
