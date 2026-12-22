package org.cubexmc.ecobalancer.event

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.ecobalancer.tax.DebtMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * `event-tax` 配置解析的回归：未知/非法配置一律 fail closed（拒绝条目），
 * 而且拒绝原因必须可读（会写进 `SEVERE` 日志）。
 */
class EventTaxConfigParserTest {

    private val parser = EventTaxConfigParser { name ->
        name.isNotBlank() && name.none(Char::isWhitespace)
    }

    @Test
    fun `absent section means the framework is off`() {
        val result = parser.parse(null, DebtMode.SKIP)

        assertFalse(result.settings.enabled)
        assertTrue(result.settings.entries.isEmpty())
        assertTrue(result.rejected.isEmpty())
        assertNull(result.frameworkError)
    }

    @Test
    fun `parses a full valid entry`() {
        val result = parse(
            """
            event-tax:
              enabled: true
              dedupe-window-ticks: 10
              notify-player: false
              entries:
                death-tax:
                  source: player_death
                  conditions:
                    keep-inventory: true
                    pvp-only: true
                    worlds: [world, world_nether]
                    ignored-worlds: [world_the_end]
                    permission: 'server.taxed'
                    exempt-permission: 'server.taxfree'
                    min-balance: 10.0
                    max-balance: 1000.0
                  amount:
                    type: percent
                    percent: 0.05
                    min: 2.0
                    max: 50.0
                  destination: system
                  system-account: server_fund
                  debt-mode: drain
                  notify-player: true
            """,
        )

        assertTrue(result.rejected.isEmpty(), result.rejected.toString())
        assertTrue(result.settings.enabled)
        assertEquals(500L, result.settings.dedupeWindowMillis)
        assertFalse(result.settings.notifyPlayer)
        val entry = result.settings.entries.single()
        assertEquals("death-tax", entry.id)
        assertEquals(EventTaxSource.PLAYER_DEATH, entry.source)
        assertEquals(ToggleCondition.TRUE, entry.conditions.keepInventory)
        assertTrue(entry.conditions.pvpOnly)
        assertEquals(setOf("world", "world_nether"), entry.conditions.worlds)
        assertEquals(setOf("world_the_end"), entry.conditions.ignoredWorlds)
        assertEquals("server.taxed", entry.conditions.permission)
        assertEquals("server.taxfree", entry.conditions.exemptPermission)
        assertEquals(10.0, entry.conditions.minBalance, 0.0001)
        assertEquals(1000.0, entry.conditions.maxBalance, 0.0001)
        assertEquals(EventTaxAmountType.PERCENT, entry.amountType)
        assertEquals(0.05, entry.percent, 0.0001)
        assertEquals(2.0, entry.minAmount, 0.0001)
        assertEquals(50.0, entry.maxAmount, 0.0001)
        assertEquals(EventTaxDestination.SYSTEM, entry.destination)
        assertEquals("server_fund", entry.systemAccount)
        assertEquals(DebtMode.DRAIN, entry.debtMode)
        assertEquals(true, entry.notifyPlayer)
    }

    @Test
    fun `unknown event source rejects the entry`() {
        val result = parse(
            entry(
                """
                source: player_join
                amount:
                  type: flat
                  flat: 5.0
                """,
            ),
        )

        assertEquals(1, result.rejected.size)
        assertTrue(result.rejected.single().contains("unknown event source"))
        assertTrue(result.settings.entries.isEmpty())
    }

    @Test
    fun `unknown destination rejects the entry`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: flat
                  flat: 5.0
                destination: void
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("unknown destination 'void'"))
        assertTrue(result.settings.entries.isEmpty())
    }

    @Test
    fun `unknown amount type rejects the entry`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: magic
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("unknown amount type"))
    }

    @Test
    fun `unknown entry key rejects the entry instead of being ignored`() {
        // A typo like `keep-inventory` at entry level must not silently become "no condition".
        val result = parse(
            entry(
                """
                source: player_death
                keep-inventory: true
                amount:
                  type: flat
                  flat: 5.0
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("unknown key"))
        assertTrue(result.settings.entries.isEmpty())
    }

    @Test
    fun `unknown condition key rejects the entry`() {
        val result = parse(
            entry(
                """
                source: player_death
                conditions:
                  keep-inventoryy: true
                amount:
                  type: flat
                  flat: 5.0
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("unknown key"))
    }

    @Test
    fun `unknown amount key rejects the entry`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: flat
                  flat: 5.0
                  rate: 0.1
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("unknown key"))
    }

    @Test
    fun `flat amount must be positive`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: flat
                  flat: 0.0
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("flat"))
    }

    @Test
    fun `percent must stay within one hundred percent`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: percent
                  percent: 2.5
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("percent"))
    }

    @Test
    fun `policy amount requires a policy name`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: policy
                  policy: ''
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("policy"))
    }

    @Test
    fun `system destination requires a usable account name`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: flat
                  flat: 5.0
                destination: system
                system-account: ''
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("system-account"))
        assertTrue(result.settings.entries.isEmpty())
    }

    @Test
    fun `system destination rejects an account name with spaces`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: flat
                  flat: 5.0
                destination: system
                system-account: 'server tax fund'
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("system-account"))
    }

    @Test
    fun `invalid debt mode rejects the entry`() {
        val result = parse(
            entry(
                """
                source: player_death
                amount:
                  type: flat
                  flat: 5.0
                debt-mode: forgive
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("debt-mode"))
    }

    @Test
    fun `inverted balance thresholds reject the entry`() {
        val result = parse(
            entry(
                """
                source: player_death
                conditions:
                  min-balance: 100.0
                  max-balance: 10.0
                amount:
                  type: flat
                  flat: 5.0
                """,
            ),
        )

        assertTrue(result.rejected.single().contains("max-balance"))
    }

    @Test
    fun `entries must be a section or the framework is disabled`() {
        val result = parse(
            """
            event-tax:
              enabled: true
              entries:
                - 'death'
            """,
        )

        assertNotNull(result.frameworkError)
        assertFalse(result.settings.enabled)
        assertTrue(result.settings.entries.isEmpty())
    }

    @Test
    fun `unknown root key is a warning not a rejection`() {
        val result = parse(
            """
            event-tax:
              enabled: true
              notify-players: true
              entries:
                death-tax:
                  source: player_death
                  amount:
                    type: flat
                    flat: 5.0
            """,
        )

        assertTrue(result.rejected.isEmpty())
        assertTrue(result.warnings.single().contains("unknown key"))
        assertEquals(1, result.settings.entries.size)
    }

    @Test
    fun `disabled entry is skipped without being reported as invalid`() {
        val result = parse(
            entry(
                """
                enabled: false
                source: not_a_real_source
                amount:
                  type: flat
                  flat: 5.0
                """,
            ),
        )

        assertTrue(result.rejected.isEmpty())
        assertTrue(result.settings.entries.isEmpty())
    }

    @Test
    fun `invalid dedupe window falls back to the default with a warning`() {
        val result = parse(
            """
            event-tax:
              enabled: true
              dedupe-window-ticks: -5
            """,
        )

        assertEquals(EventTaxSettings.DEFAULT_DEDUPE_WINDOW_TICKS * 50L, result.settings.dedupeWindowMillis)
        assertTrue(result.warnings.single().contains("dedupe-window-ticks"))
    }

    @Test
    fun `bundled config event tax example parses when enabled`() {
        val defaults = YamlConfiguration.loadConfiguration(
            projectPath("src/main/resources/config.yml").toFile(),
        )
        // The shipped example is intentionally disabled; enabling it must not produce invalid config.
        defaults.set("event-tax.enabled", true)
        defaults.set("event-tax.entries.death-keep-inventory.enabled", true)

        val result = parser.parse(defaults.getConfigurationSection("event-tax"), DebtMode.SKIP)

        assertTrue(result.rejected.isEmpty(), result.rejected.toString())
        val entry = result.settings.entries.single()
        assertEquals("death-keep-inventory", entry.id)
        assertEquals(EventTaxSource.PLAYER_DEATH, entry.source)
        assertEquals(ToggleCondition.TRUE, entry.conditions.keepInventory)
        assertEquals(EventTaxAmountType.FLAT, entry.amountType)
        assertEquals(50.0, entry.flatAmount, 0.0001)
        assertEquals(EventTaxDestination.TREASURY, entry.destination)
        assertEquals(DebtMode.INHERIT, entry.debtMode)
    }

    private fun parse(text: String): EventTaxParseResult {
        val config = YamlConfiguration()
        config.loadFromString(text)
        return parser.parse(config.getConfigurationSection("event-tax"), DebtMode.SKIP)
    }

    private fun entry(entryBody: String): String = buildString {
        appendLine("event-tax:")
        appendLine("  enabled: true")
        appendLine("  entries:")
        appendLine("    death-tax:")
        for (line in entryBody.trimIndent().lines()) {
            appendLine("      $line")
        }
    }

    private fun projectPath(relative: String): Path {
        val path = Path.of(relative)
        return if (Files.exists(path)) path else Path.of("EcoBalancer").resolve(relative)
    }
}
