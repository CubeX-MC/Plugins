package org.cubexmc.metro.service

import org.cubexmc.metro.Metro
import org.cubexmc.metro.manager.LineManager
import org.cubexmc.metro.runtime.ServiceRuntime
import org.cubexmc.scheduler.CubexScheduler
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.ArrayDeque

/**
 * The async quiesce split used by the Folia reload path: on Paper every service shuts down
 * inline; on Folia with no services the manager completes immediately without touching the
 * global scheduler. The full Folia chain is exercised by the real-server matrix.
 */
class LineServiceManagerQuiesceTest {
    private fun manager(runtime: ServiceRuntime): LineServiceManager {
        val plugin = mock(Metro::class.java)
        val lineManager = mock(LineManager::class.java)
        `when`(plugin.name).thenReturn("railway")
        `when`(plugin.lineManager).thenReturn(lineManager)
        `when`(lineManager.getAllLines()).thenReturn(emptyList())
        `when`(plugin.serviceModeRaw).thenReturn("local")
        return LineServiceManager(plugin, runtime)
    }

    @Test
    fun `paper quiesce shuts every service down inline then completes`() {
        val lineServiceManager = manager(ServiceRuntime.synchronous())
        val first = mock(LineService::class.java)
        val second = mock(LineService::class.java)
        lineServiceManager.registerService("a", first)
        lineServiceManager.registerService("b", second)
        var completed = false

        lineServiceManager.quiesceAsync { completed = true }

        verify(first).shutdown()
        verify(second).shutdown()
        assertTrue(completed)
        assertTrue(lineServiceManager.getService("a") == null)
    }

    @Test
    fun `folia quiesce without services completes immediately`() {
        val scheduler = mock(CubexScheduler::class.java)
        `when`(scheduler.isFolia).thenReturn(true)
        val globalActions = ArrayDeque<Runnable>()
        `when`(scheduler.runGlobal(any(Runnable::class.java) ?: Runnable {}))
            .thenAnswer { globalActions.add(it.getArgument(0)); null }
        val lineServiceManager = manager(ServiceRuntime.forScheduler(scheduler))
        var completed = false

        lineServiceManager.quiesceAsync { completed = true }

        assertTrue(completed)
        assertFalse(globalActions.isNotEmpty())
    }
}
