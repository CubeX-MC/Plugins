package org.cubexmc.command

import net.md_5.bungee.api.chat.BaseComponent
import net.md_5.bungee.api.chat.ClickEvent
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.atLeast
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class CommandGuideTest {
    private val guide = CommandGuide(
        "demo",
        listOf(
            CommandTopic("list", "list", null),
            CommandTopic("info", "info", null, takesArguments = true),
            CommandTopic("admin give", "give", "demo.admin", takesArguments = true, detailKeys = listOf("give-detail")),
            CommandTopic("admin reload", "reload", "demo.admin"),
        ),
    )
    private val keys = CommandGuideKeys("header", "unknown", "mean", "usage", "hint", "page")

    @Test
    fun `literals follow permission and depth`() {
        assertEquals(listOf("list", "info"), guide.literals(console()))
        assertEquals(listOf("list", "info", "admin"), guide.literals(console("demo.admin")))
        assertEquals(listOf("give", "reload"), guide.literals(console("demo.admin"), listOf("ADMIN")))
    }

    @Test
    fun `resolve prefers the exact command and expands a group`() {
        val admin = console("demo.admin")
        assertEquals(listOf("admin give"), guide.resolve(admin, listOf("admin", "give", "Steve")).map { it.path })
        assertEquals(listOf("admin give", "admin reload"), guide.resolve(admin, listOf("admin")).map { it.path })
        assertEquals(emptyList<String>(), guide.resolve(console(), listOf("admin")).map { it.path })
    }

    @Test
    fun `correction keeps the other arguments and never leaks hidden commands`() {
        assertEquals("/demo info AbC", guide.correct(console(), listOf("ifno", "AbC")))
        assertEquals("/demo admin reload", guide.correct(console("demo.admin"), listOf("admin", "relaod")))
        assertNull(guide.correct(console(), listOf("admni")))
        assertNull(guide.correct(console(), listOf("zzzzzz")))
    }

    @Test
    fun `a mistyped help is corrected although no topic documents it`() {
        assertEquals("/demo help", guide.correct(console(), listOf("hlep")))
        assertNull(guide.correct(console(), listOf("help", "zzzzzz")))
    }

    @Test
    fun `a forgotten group word is added back`() {
        assertEquals("/demo admin give Steve", guide.correct(console("demo.admin"), listOf("give", "Steve")))
        assertNull(guide.correct(console(), listOf("give", "Steve")))
    }

    @Test
    fun `usage shows only the command that was typed`() {
        val sender = console()
        view().sendUsage(sender, listOf("info"))
        assertEquals(listOf("usage", "info"), sent(sender))
    }

    @Test
    fun `details appear for one command but not in lists`() {
        val single = console("demo.admin")
        view().sendUsage(single, listOf("admin", "give"))
        assertEquals(listOf("usage", "give", "give-detail"), sent(single))

        val group = console("demo.admin")
        view().sendUsage(group, listOf("admin"))
        assertEquals(listOf("usage", "give", "reload"), sent(group))
    }

    @Test
    fun `help accepts a command name and falls back to a correction`() {
        val known = console()
        view().sendHelp(known, listOf("info"))
        assertEquals(listOf("info"), sent(known))

        val unknown = console()
        view().sendHelp(unknown, listOf("lsit"))
        assertEquals(listOf("unknown{input=lsit}", "mean{command=/demo list}"), sent(unknown))
    }

    @Test
    fun `unknown input without a close match points at help`() {
        val sender = console()
        view().sendUnknown(sender, listOf("zzzzzz"))
        assertEquals(listOf("unknown{input=zzzzzz}", "mean{command=/demo help}"), sent(sender))
    }

    @Test
    fun `players get a clickable suggestion while console stays plain text`() {
        val player = mock(Player::class.java)
        val spigot = mock(Player.Spigot::class.java)
        `when`(player.spigot()).thenReturn(spigot)

        view().sendUsage(player, listOf("info"))

        val captor = ArgumentCaptor.forClass(BaseComponent::class.java)
        verify(spigot).sendMessage(captor.capture())
        assertEquals(ClickEvent.Action.SUGGEST_COMMAND, captor.value.clickEvent.action)
        assertEquals("/demo info ", captor.value.clickEvent.value)
        assertEquals("info", captor.value.toPlainText())
        assertTrue(captor.value.hoverEvent.contents.isNotEmpty())
    }

    @Test
    fun `long help is paged for players and complete for console`() {
        val many = CommandGuide("demo", (1..20).map { CommandTopic("cmd$it", "cmd$it", null) })
        val view = CommandGuideView(many, keys) { _, key, values -> key + if (values.isEmpty()) "" else values }

        val console = console()
        view.sendHelp(console)
        assertEquals(21, sent(console).size)

        val player = mock(Player::class.java)
        val spigot = mock(Player.Spigot::class.java)
        `when`(player.spigot()).thenReturn(spigot)
        view.sendHelp(player, listOf("99"))
        val captor = ArgumentCaptor.forClass(BaseComponent::class.java)
        verify(spigot, atLeast(1)).sendMessage(captor.capture())
        val lines = captor.allValues.map { it.toPlainText() }
        assertEquals(listOf("cmd17", "cmd18", "cmd19", "cmd20"), lines.dropLast(1))
        assertEquals("/demo help 1", captor.allValues.last().clickEvent.value)
        assertEquals(ClickEvent.Action.RUN_COMMAND, captor.allValues.last().clickEvent.action)
    }

    private fun view() = CommandGuideView(guide, keys) { _, key, values -> key + if (values.isEmpty()) "" else values }

    private fun console(vararg permissions: String): CommandSender =
        mock(CommandSender::class.java).also { sender ->
            permissions.forEach { `when`(sender.hasPermission(it)).thenReturn(true) }
        }

    private fun sent(sender: CommandSender): List<String> {
        val captor = ArgumentCaptor.forClass(String::class.java)
        verify(sender, atLeast(1)).sendMessage(captor.capture())
        verify(sender, never()).spigot()
        return captor.allValues
    }
}
