package org.cubexmc.regions.command

import io.papermc.paper.command.brigadier.CommandSourceStack
import java.io.InputStreamReader
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.cubexmc.regions.RegionsPlugin
import org.cubexmc.regions.config.LanguageManager
import org.cubexmc.regions.service.RegionAuthorityService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** 玩家与服主实际看到的指令体验：纠错、按权限过滤的帮助与补全、单独授权的节点。 */
class RegionsCommandGuidanceTest {
    private val sent = ArrayList<String>()
    private val nobody = mock(CommandSender::class.java)
    private val lang = mock(LanguageManager::class.java)
    private val plugin = mock(RegionsPlugin::class.java).also { plugin ->
        val authority = authorityOf(plugin)
        `when`(plugin.authority()).thenReturn(authority)
        `when`(plugin.lang()).thenReturn(lang)
        `when`(lang.playerLocaleEnabled()).thenReturn(true)
        `when`(lang.messageFor(anySender(), anyString(), anyMap())).thenAnswer { shown(it.getArgument(1), it.getArgument(2)) }
        doAnswer { sent.add(shown(it.getArgument(1), it.getArgument(2))); null }
            .`when`(lang).send(anySender(), anyString(), anyMap())
    }
    private val command = RegionsCommand(plugin)

    @Test
    fun `a typo gets one correction instead of the whole help`() {
        run(player(RULER), "pubish", "arena")
        assertEquals(
            listOf("command-guide.unknown{input=pubish arena}", "command-guide.did-you-mean{command=/regions publish arena}"),
            sent,
        )
    }

    @Test
    fun `corrections never reveal management commands to players`() {
        run(player(RegionsCommand.USE_PERMISSION), "pubish")
        assertEquals("command-guide.did-you-mean{command=/regions help}", sent.last())
    }

    @Test
    fun `players are told why a management command is refused`() {
        run(player(RegionsCommand.USE_PERMISSION), "publish", "arena")
        assertEquals(listOf("authority-not-ruler"), sent)
    }

    @Test
    fun `player help starts with how to play and lists only player commands`() {
        run(player(RegionsCommand.USE_PERMISSION, RegionsCommandHelp.LANGUAGE_PERMISSION), "help")
        assertEquals(
            listOf("help-player", "command-guide.header", "command-help.lobby", "command-help.game", "command-help.language", "command-help.help"),
            sent,
        )
    }

    @Test
    fun `help for one command shows just that command, aliases included`() {
        run(player(RULER), "help", "delete")
        assertEquals(listOf("command-help.remove"), sent)
    }

    @Test
    fun `completion shows every usable command and nothing else`() {
        // Paper 在光标紧跟根指令时可能传空数组，而不是一个空参数。
        assertEquals(listOf("game", "help"), complete(player(RegionsCommand.USE_PERMISSION)))
        assertEquals(listOf("game", "help"), complete(player(RegionsCommand.USE_PERMISSION), ""))
        assertEquals(listOf("game"), complete(player(RegionsCommand.USE_PERMISSION), "GA"))

        val ruler = complete(player(RULER), "")
        assertTrue(ruler.containsAll(listOf("archive", "publish", "validate", "withdraw")), ruler.toString())
        assertFalse(ruler.any { it in listOf("freeze", "reload", "cleanup", "doctor") }, ruler.toString())
    }

    @Test
    fun `players can complete their language`() {
        val player = player(RegionsCommand.USE_PERMISSION, RegionsCommandHelp.LANGUAGE_PERMISSION)
        assertEquals(listOf("en_US"), complete(player, "language", "en"))
    }

    @Test
    fun `a separately granted global node works without being a ruler`() {
        val moderator = player(RegionsCommand.INSPECT_PERMISSION)
        assertTrue("inspect" in complete(moderator, ""))
        run(moderator, "inspect")
        assertEquals(listOf("invalid-usage{usage=/regions inspect <player>}"), sent)

        sent.clear()
        run(moderator, "reload")
        assertEquals(listOf("authority-superadmin-required"), sent)
    }

    @Test
    fun `every documented command has a line in both languages and vice versa`() {
        val admin = player(RULER, SUPER_ADMIN)
        val help = RegionsCommandHelp(plugin)
        help.sendHelp(admin)
        repeat(10) { page -> help.sendHelp(admin, listOf("${page + 1}")) }
        val used = sent.map { it.substringBefore('{') }.filter { it.startsWith("command-help.") }.toSet()
        for (path in listOf("/lang/zh_CN.yml", "/lang/en_US.yml")) {
            val yaml = requireNotNull(javaClass.getResourceAsStream(path))
                .use { YamlConfiguration.loadConfiguration(InputStreamReader(it, Charsets.UTF_8)) }
            val written = yaml.getConfigurationSection("command-help")?.getKeys(false).orEmpty().map { "command-help.$it" }
            assertEquals(written.toSet(), used, path)
        }
        assertTrue(help.visibleNames(admin).all { help.knows(it) })
    }

    private fun authorityOf(plugin: RegionsPlugin): RegionAuthorityService {
        val authority = mock(RegionAuthorityService::class.java, org.mockito.Mockito.CALLS_REAL_METHODS)
        doAnswer { it.getArgument<CommandSender>(0).hasPermission(RULER) }.`when`(authority).isRuler(anySender())
        doAnswer { it.getArgument<CommandSender>(0).hasPermission(SUPER_ADMIN) }.`when`(authority).isSuperAdmin(anySender())
        return authority
    }

    /** 渲染成 `键{占位符}`，断言认消息而不是文案。 */
    private fun shown(key: String, values: Map<*, *>?): String = key + if (values.isNullOrEmpty()) "" else values.toString()

    /** Mockito 的 `any()` 返回 null，Kotlin 的非空参数不接受。 */
    private fun anySender(): CommandSender = org.mockito.ArgumentMatchers.any<CommandSender>() ?: nobody

    private fun run(sender: CommandSender, vararg args: String) = command.execute(stack(sender), arrayOf(*args))

    private fun complete(sender: CommandSender, vararg args: String): List<String> =
        command.suggest(stack(sender), arrayOf(*args)).toList()

    private fun stack(sender: CommandSender): CommandSourceStack =
        mock(CommandSourceStack::class.java).also { `when`(it.sender).thenReturn(sender) }

    private fun player(vararg permissions: String): Player {
        val player = mock(Player::class.java)
        permissions.forEach { `when`(player.hasPermission(it)).thenReturn(true) }
        doAnswer { sent.add(it.getArgument(0)); null }.`when`(player).sendMessage(anyString())
        val chat = mock(Player.Spigot::class.java)
        doAnswer { sent.add(it.getArgument<net.md_5.bungee.api.chat.BaseComponent>(0).toPlainText()); null }
            .`when`(chat).sendMessage(org.mockito.ArgumentMatchers.any<net.md_5.bungee.api.chat.BaseComponent>())
        `when`(player.spigot()).thenReturn(chat)
        return player
    }

    private companion object {
        const val RULER = "regions.admin"
        const val SUPER_ADMIN = "regions.superadmin"
    }
}
