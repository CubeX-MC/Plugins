package org.cubexmc.statecharge.config

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.config.MigrationPlan
import org.cubexmc.config.MigrationRunner
import org.cubexmc.config.MigrationStep
import org.cubexmc.core.CubexLogger
import org.cubexmc.statecharge.StateChargePlugin
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.*
import java.nio.file.Path
import java.util.logging.Logger

class StateChargeMigrationTest {
    @TempDir lateinit var directory: Path

    @Test
    fun `v1 migration keeps state prices and backs up the original file`() {
        val file = directory.resolve("config.yml").toFile()
        val old = "states:\n  fly:\n    price: 17.25\n"
        file.writeText(old)
        val (runner, plan) = migration()
        val report = runner.run(plan)
        assertTrue(report.migrated())
        assertEquals(old, requireNotNull(report.backupFile()).readText())
        val result = YamlConfiguration.loadConfiguration(file)
        assertEquals(2, result.getInt("config-version"))
        assertEquals("", result.getString("economy.account"))
        assertEquals(17.25, result.getDouble("states.fly.price"))
        assertTrue(runner.run(plan).skipped())
    }

    @Test
    fun `migration retains an explicitly configured destination`() {
        val file = directory.resolve("config.yml").toFile()
        file.writeText("config-version: 1\neconomy:\n  account: server-treasury\n")
        val (runner, plan) = migration()
        assertTrue(runner.run(plan).migrated())
        assertEquals("server-treasury", YamlConfiguration.loadConfiguration(file).getString("economy.account"))
    }

    private fun migration(): Pair<MigrationRunner, MigrationPlan> {
        val plugin = mock(StateChargePlugin::class.java)
        `when`(plugin.dataFolder).thenReturn(directory.toFile())
        `when`(plugin.logger).thenReturn(Logger.getAnonymousLogger())
        `when`(plugin.log()).thenReturn(CubexLogger(Logger.getAnonymousLogger()))
        val step = StateChargePlugin::class.java.getDeclaredMethod("economyAccountStep").let {
            it.isAccessible = true
            it.invoke(plugin) as MigrationStep
        }
        return MigrationRunner(plugin) to MigrationPlan.yaml("StateCharge config", "config.yml")
            .versionKey("config-version").missingVersion(1).targetVersion(2).addStep(step)
    }
}
