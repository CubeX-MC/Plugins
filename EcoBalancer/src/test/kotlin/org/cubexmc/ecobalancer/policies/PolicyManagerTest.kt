package org.cubexmc.ecobalancer.policies

import org.bukkit.configuration.file.YamlConfiguration
import org.cubexmc.ecobalancer.EcoBalancer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.logging.Logger

class PolicyManagerTest {
    @TempDir
    lateinit var folder: File

    @Test
    fun `a manual-only policy stays manual after it is saved and loaded again`() {
        write("night.yml", "name: night\nroutine: false\ncomposition: [base]\nsettings:\n  max-deduction: 5.0\n")
        val policies = load()

        assertTrue(policies.savePolicy("night"))

        val reloaded = load().getPolicy("night")
        assertFalse(reloaded!!.isRoutine)
        assertEquals(listOf("base"), reloaded.composition)
    }

    @Test
    fun `saving one policy of a shared file keeps the others`() {
        write("default.yml", "policies:\n  default:\n    settings:\n      max-deduction: 1.0\n  manual_check:\n    routine: false\n    settings:\n      max-deduction: 500.0\n")
        val policies = load()
        policies.getPolicy("default")!!.maxDeductionPerPlayer = 2.0

        assertTrue(policies.savePolicy("default"))

        val reloaded = load()
        assertEquals(2.0, reloaded.getPolicy("default")!!.maxDeductionPerPlayer)
        assertNotNull(reloaded.getPolicy("manual_check"))
        assertEquals(500.0, reloaded.getPolicy("manual_check")!!.maxDeductionPerPlayer)
        assertFalse(reloaded.getPolicy("manual_check")!!.isRoutine)
    }

    @Test
    fun `the file a policy was saved to wins over its older copy`() {
        write("a-pack.yml", "policies:\n  zeta:\n    settings:\n      max-deduction: 1.0\n  other:\n    settings: {}\n")
        val policies = load()
        policies.getPolicy("zeta")!!.maxDeductionPerPlayer = 9.0
        policies.savePolicy("zeta")

        assertEquals(9.0, load().getPolicy("zeta")!!.maxDeductionPerPlayer)
    }

    private fun write(name: String, text: String) {
        val directory = File(folder, "policies").apply { mkdirs() }
        File(directory, name).writeText(text)
    }

    private fun load(): PolicyManager {
        val plugin = mock(EcoBalancer::class.java)
        `when`(plugin.dataFolder).thenReturn(folder)
        `when`(plugin.logger).thenReturn(Logger.getAnonymousLogger())
        `when`(plugin.config).thenReturn(YamlConfiguration())
        return PolicyManager(plugin).also(PolicyManager::initialize)
    }
}
