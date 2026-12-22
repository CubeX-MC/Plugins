package org.cubexmc.ecobalancer.commands

import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.command.CommandGuide
import org.cubexmc.ecobalancer.EcoBalancer
import org.cubexmc.ecobalancer.policies.PolicyManager
import org.cubexmc.ecobalancer.policies.TaxPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.io.File

class EcoCommandGuideTest {
    private val sent = ArrayList<String>()
    private val command = mock(Command::class.java)
    private val policies = mock(PolicyManager::class.java)
    private val plugin = mock(EcoBalancer::class.java).also { plugin ->
        // Renders as "key{placeholders}", so assertions name the message instead of its wording.
        `when`(plugin.getFormattedMessage(anyString(), any())).thenAnswer { call ->
            call.getArgument<String>(0) + (call.getArgument<Map<String, String>?>(1) ?: emptyMap<String, String>())
        }
        `when`(plugin.policyManager).thenReturn(policies)
        `when`(plugin.config).thenReturn(YamlConfiguration())
    }

    @Test
    fun `an unknown subcommand names the typo and offers one correction`() {
        run(sender("ecobalancer.command.interval"), "intervl", "balance")

        assertEquals(
            listOf("messages.unknown_command{input=intervl balance}", "messages.did_you_mean{command=/ecobal interval balance}"),
            sent,
        )
    }

    @Test
    fun `a mistyped filter never taxes everybody`() {
        val sender = sender("ecobalancer.command.checkall")

        run(sender, "checkall", "d30")

        verify(plugin, never()).checkAll(any(), any())
        assertEquals("messages.invalid_filter{input=d30}", sent.first())
    }

    @Test
    fun `help and completion hide what the sender may not run`() {
        val sender = sender("ecobalancer.command.health")

        run(sender, "help")
        assertEquals(
            listOf("messages.help_header{}", "messages.commands.health{}", "messages.help_footer{}"),
            sent,
        )
        assertEquals(listOf("health", "help"), complete(sender, "").sorted())
        assertTrue(complete(sender, "tax", "").isEmpty())
    }

    @Test
    fun `missing arguments show only that command`() {
        run(sender("ecobalancer.command.restore"), "restore")

        assertEquals(listOf("messages.usage{}", "messages.commands.restore{}"), sent)
    }

    @Test
    fun `tax without arguments opens the tax list and typos are corrected there`() {
        val sender = sender("ecobalancer.command.tax")

        run(sender, "tax")
        assertTrue("messages.tax.commands.schedule{}" in sent)

        sent.clear()
        run(sender, "tax", "shedule", "daily")
        assertEquals("messages.did_you_mean{command=/ecobal tax schedule daily}", sent.last())

        sent.clear()
        run(sender, "policy", "exeute", "default")
        assertEquals("messages.did_you_mean{command=/ecobal tax policy execute default}", sent.last())
    }

    @Test
    fun `save writes every edited policy, not just the active one`() {
        val summer = TaxPolicy("summer")
        `when`(policies.getPolicy("summer")).thenReturn(summer)
        `when`(policies.savePolicy("summer")).thenReturn(true)
        val sender = sender("ecobalancer.command.tax")
        val root = UtilCommand(plugin)

        root.onCommand(sender, command, "ecobal", arrayOf("policy", "edit", "summer", "time", "6:30"))
        root.onCommand(sender, command, "ecobal", arrayOf("tax", "save"))

        assertEquals("06:30", summer.checkTime)
        verify(policies).savePolicy("summer")
        assertEquals("messages.tax.saved{policies=summer}", sent.last())
    }

    @Test
    fun `every guide line exists in both languages and names its own command`() {
        val guides = listOf(EcoCommandHelp.ROOT, EcoCommandHelp.TAX, EcoCommandHelp.POLICY)
        val everyone = mock(CommandSender::class.java).also { `when`(it.hasPermission(anyString())).thenReturn(true) }
        for (locale in listOf("en_US", "zh_CN")) {
            val lang = YamlConfiguration.loadConfiguration(resource("lang/$locale.yml"))
            for (guide in guides) checkTexts(guide, everyone, lang, locale)
            assertFalse(lang.getString("messages.unknown_command").isNullOrBlank())
        }
    }

    private fun checkTexts(guide: CommandGuide, sender: CommandSender, lang: YamlConfiguration, locale: String) {
        for (topic in guide.visibleTo(sender)) {
            val text = lang.getString(topic.textKey)
            assertTrue(text?.startsWith("<white>/${guide.label} ${topic.path} ") == true, "$locale ${topic.textKey}: $text")
            topic.detailKeys.forEach { assertTrue(lang.isString(it), "$locale $it") }
        }
    }

    private fun run(sender: CommandSender, vararg args: String) {
        assertTrue(UtilCommand(plugin).onCommand(sender, command, "ecobal", arrayOf(*args)))
    }

    private fun complete(sender: CommandSender, vararg args: String) =
        EcoTabCompleter(plugin).onTabComplete(sender, command, "ecobal", arrayOf(*args))

    private fun sender(vararg permissions: String): CommandSender = mock(CommandSender::class.java).also { sender ->
        permissions.forEach { `when`(sender.hasPermission(it)).thenReturn(true) }
        `when`(sender.sendMessage(anyString())).thenAnswer { sent.add(it.getArgument(0)); null }
    }

    private fun resource(path: String): File =
        listOf(File("src/main/resources/$path"), File("EcoBalancer/src/main/resources/$path")).first(File::exists)
}
