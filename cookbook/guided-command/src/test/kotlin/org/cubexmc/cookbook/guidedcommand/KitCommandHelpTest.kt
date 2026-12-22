package org.cubexmc.cookbook.guidedcommand

import org.bukkit.command.CommandSender
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class KitCommandHelpTest {

    private val sent = ArrayList<String>()
    private val help = KitCommandHelp { key, values -> KitTexts.render(key, values) }

    @Test
    fun `a typo is corrected and keeps the arguments`() {
        assertFalse(help.accepts(sender("kit.use"), listOf("gte", "starter")))
        assertEquals("&7你是不是想输入 &e/kit get starter&7？", sent.last())
    }

    @Test
    fun `help and corrections hide commands the sender may not run`() {
        help.accepts(sender("kit.use"), listOf("help"))
        assertFalse(sent.any { it.contains("reload") }, sent.toString())

        sent.clear()
        help.accepts(sender("kit.use"), listOf("relaod"))
        assertFalse(sent.last().contains("reload"), sent.toString())
    }

    @Test
    fun `a missing argument shows the usage of that command only`() {
        assertFalse(help.accepts(sender("kit.use"), listOf("get"), requiredArguments = 1))
        assertEquals(listOf("&e用法：", "&e/kit get <礼包> &7- 领取一个礼包"), sent)
    }

    @Test
    fun `a complete command passes silently`() {
        assertTrue(help.accepts(sender("kit.use"), listOf("get", "starter"), requiredArguments = 1))
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `every documented command has a text`() {
        val admin = sender("kit.use", "kit.admin")
        assertTrue(help.guide.visibleTo(admin).all { it.textKey in KitTexts.MESSAGES })
    }

    private fun sender(vararg permissions: String): CommandSender {
        val sender = mock(CommandSender::class.java)
        permissions.forEach { `when`(sender.hasPermission(it)).thenReturn(true) }
        doAnswer { sent.add(it.getArgument(0)); null }.`when`(sender).sendMessage(anyString())
        return sender
    }
}
