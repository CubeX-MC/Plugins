package org.cubexmc.fawereplace.commands

import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.fawereplace.FAWEReplace
import org.cubexmc.fawereplace.LanguageManager
import org.cubexmc.fawereplace.tasks.CleaningTask
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.io.File

class FaweReplaceCommandTest {
    private val sent = ArrayList<String>()
    private val rules = YamlConfiguration()
    private val command = mock(Command::class.java)
    private val task = mock(CleaningTask::class.java)
    private var saves = true

    /** Renders as "key" plus its values, so assertions name the message instead of its wording. */
    private val lang = mock(LanguageManager::class.java) { call ->
        if (call.method.returnType != String::class.java) return@mock null
        val values = call.arguments.drop(1).flatMap { (it as? Array<*>)?.toList() ?: listOf(it) }
        val pairs = values.chunked(2).filter { it.first() != "label" }.map { "${it[0]}=${it[1]}" }
        (listOf(call.arguments[0].toString()) + pairs).joinToString(" ")
    }
    private val plugin = mock(FAWEReplace::class.java).also { plugin ->
        `when`(plugin.getLanguageManager()).thenReturn(lang)
        `when`(plugin.getRulesConfig()).thenReturn(rules)
        `when`(plugin.config).thenReturn(YamlConfiguration())
        `when`(plugin.isWorldConfigured()).thenReturn(true)
        `when`(plugin.isFaweEnabled()).thenReturn(true)
        `when`(plugin.updateRules(anyChange())).thenAnswer { call ->
            call.getArgument<YamlConfiguration.() -> Unit>(0).invoke(rules)
            saves
        }
    }
    private val sender = sender(true)

    @Test
    fun `accepts block names the way the game writes them`() {
        run("addrule", "minecraft:stone", "air")

        assertEquals(listOf(mapOf("origin" to "STONE", "target" to "AIR")), rules.getMapList("blocks"))
        assertEquals(listOf("rule.add_success origin=STONE target=AIR"), sent)
    }

    @Test
    fun `adding a rule for the same block replaces it and removing deletes it`() {
        run("addrule", "stone", "air")
        run("addrule", "stone", "dirt")
        run("addrule", "chest", "air")
        assertEquals(listOf("DIRT", "AIR"), rules.getMapList("blocks").map { it["target"] })

        run("removerule", "Stone")
        assertEquals(listOf("CHEST"), rules.getMapList("blocks").map { it["origin"] })
    }

    @Test
    fun `an item that is no block is refused instead of stored and ignored`() {
        run("addrule", "diamond", "air")
        run("addrule", "stone", "diamond")

        assertTrue(rules.getMapList("blocks").isEmpty())
        assertEquals(listOf("rule.invalid_type type=diamond", "rule.invalid_material material=diamond"), sent)
    }

    @Test
    fun `an entity rule says when entity cleanup is switched off`() {
        run("addrule", "zombie", "AIR")

        assertEquals(listOf("ZOMBIE"), rules.getStringList("entities"))
        assertEquals(listOf("rule.add_success origin=ZOMBIE target=AIR (Entity)", "rule.entities_disabled"), sent)
    }

    @Test
    fun `a failed save is reported, not celebrated`() {
        saves = false
        run("addrule", "stone", "air")
        assertEquals(listOf("rule.save_failed"), sent)
    }

    @Test
    fun `rules cannot change under a running task`() {
        `when`(task.isRunning).thenReturn(true)
        run("addrule", "stone", "air")

        assertEquals(listOf("rule.cannot_while_running"), sent)
        assertTrue(rules.getMapList("blocks").isEmpty())
    }

    @Test
    fun `a mistyped start option does not start the task`() {
        run("start", "fresh")

        verify(task, never()).start(any(), anyBoolean())
        assertEquals(listOf("guide.usage", "help.start", "help.start_desc", "help.start_fresh", "help.start_fresh_desc"), sent)
    }

    @Test
    fun `start refuses to run on plain WorldEdit`() {
        `when`(plugin.isFaweEnabled()).thenReturn(false)
        run("start")

        verify(task, never()).start(any(), anyBoolean())
        assertEquals(listOf("start.fawe_required"), sent)
    }

    @Test
    fun `start warns when no rule is active but still runs`() {
        run("start", "--fresh")

        assertEquals(listOf("start.no_rules"), sent)
        verify(task).start(sender, true)
    }

    @Test
    fun `an unknown subcommand gets one correction and missing arguments one usage`() {
        run("addrul", "stone", "air")
        assertEquals("guide.did_you_mean command=/fawereplace addrule stone air", sent.last())

        sent.clear()
        run("removerule")
        assertEquals(listOf("guide.usage", "help.removerule"), sent)
    }

    @Test
    fun `completion offers only what can be used next`() {
        run("addrule", "stone", "air")
        val completer = FaweReplaceTabCompleter { rules }

        assertEquals(listOf("STONE"), completer.onTabComplete(sender, command, "frl", arrayOf("removerule", "")))
        assertEquals(listOf("AIR"), completer.onTabComplete(sender, command, "frl", arrayOf("addrule", "zombie", "")))
        val blocks = completer.onTabComplete(sender, command, "frl", arrayOf("addrule", ""))
        assertTrue("STONE" in blocks && "ZOMBIE" in blocks)
        assertFalse(blocks.any { it.startsWith("LEGACY_") })
        assertTrue(completer.onTabComplete(sender(false), command, "frl", arrayOf("")).isEmpty())
    }

    @Test
    fun `every guide line exists in both languages`() {
        val keys = FaweCommandHelp.KEYS
        val guideKeys = FaweCommandHelp.GUIDE.visibleTo(sender).flatMap { listOf(it.textKey) + it.detailKeys } +
            listOfNotNull(keys.header, keys.unknown, keys.didYouMean, keys.usage, keys.clickHint, keys.page)
        val languages = listOf("en_US", "zh_CN").associateWith { YamlConfiguration.loadConfiguration(resource("lang/$it.yml")) }

        for ((locale, texts) in languages) guideKeys.forEach { assertTrue(texts.isString(it), "$locale $it") }
        assertEquals(languages.getValue("en_US").getKeys(true), languages.getValue("zh_CN").getKeys(true))
    }

    private fun run(vararg args: String) {
        assertTrue(FaweReplaceCommand(plugin, task).onCommand(sender, command, "frl", arrayOf(*args)))
    }

    private fun sender(allowed: Boolean): CommandSender = mock(CommandSender::class.java).also { sender ->
        `when`(sender.hasPermission(FaweCommandHelp.PERMISSION)).thenReturn(allowed)
        `when`(sender.sendMessage(anyString())).thenAnswer { sent.add(it.getArgument(0)); null }
    }

    private fun anyChange(): YamlConfiguration.() -> Unit {
        any<Any>()
        return {}
    }

    private fun resource(path: String): File =
        listOf(File("src/main/resources/$path"), File("FAWEReplacer/src/main/resources/$path")).first(File::exists)
}
