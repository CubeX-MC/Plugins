package org.cubexmc.metro.integration

import org.bukkit.Server
import org.bukkit.plugin.PluginManager
import org.bukkit.plugin.ServicesManager
import org.cubexmc.metro.Metro
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*

class VaultOptionalListenerTest {
    @Test fun missingVaultNeverRegistersHandlersThatReferenceItsAbsentApi() {
        val plugin = mock(Metro::class.java)
        val server = mock(Server::class.java)
        val manager = mock(PluginManager::class.java)
        `when`(plugin.server).thenReturn(server)
        `when`(server.pluginManager).thenReturn(manager)
        val vault = VaultIntegration(plugin)
        assertFalse(vault.isEnabled())
        assertFalse(vault.registerEventsIfAvailable())
        verify(manager, never()).registerEvents(vault, plugin)
        verify(server, never()).servicesManager
    }

    @Test fun installedVaultRegistersHandlersEvenBeforeAnEconomyProviderArrives() {
        val plugin = mock(Metro::class.java)
        val server = mock(Server::class.java)
        val manager = mock(PluginManager::class.java)
        `when`(plugin.server).thenReturn(server)
        `when`(server.pluginManager).thenReturn(manager)
        `when`(manager.isPluginEnabled("Vault")).thenReturn(true)
        `when`(server.servicesManager).thenReturn(mock(ServicesManager::class.java))
        val vault = VaultIntegration(plugin)
        assertFalse(vault.isEnabled())
        assertTrue(vault.registerEventsIfAvailable())
        verify(manager).registerEvents(vault, plugin)
    }
}
