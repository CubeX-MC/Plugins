package org.cubexmc.statecharge

import org.cubexmc.scheduler.CubexScheduler
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doCallRealMethod
import org.mockito.Mockito.mock

/**
 * 半初始化关闭回归（2026-10-18 隔离 Paper 26.1.2 实服冒烟发现，`task-5`）：
 *
 * `enablePlugin()` 在 Vault 在、但经济 provider 缺席时调用 `abortEnable`，此时
 * `service` / `cubexScheduler` 都还没构造；Bukkit 随后仍调用 `onDisable`。
 * 旧实现在 `disablePlugin()` 里无条件 `suspendOnlineEffectsForDisable()`，会读出
 * `IllegalStateException: service not initialized`，把一次有意的启动中止放大成
 * `WARN [StateCharge] Failed during plugin disable.` + 栈。
 *
 * [StateChargePlugin] 无法在单测里构造（JavaPlugin 构造器要求 PluginClassLoader），
 * 所以这里 mock 实例后只调用真实的 [StateChargePlugin.runDisableCleanup]，字段保持
 * 未初始化或按需反射注入，验证"没有任何可暂停服务时直接返回"。
 */
class StateChargePluginLifecycleTest {

    @Test
    fun `disable cleanup with nothing initialized does not throw`() {
        val plugin = cleanupPlugin()

        assertDoesNotThrow { plugin.runDisableCleanup() }
    }

    @Test
    fun `disable cleanup after abort with scheduler but no service does not throw`() {
        val plugin = cleanupPlugin()
        // enablePlugin 已经走到 cubexScheduler 赋值、但 service 仍未构造的中途状态。
        setField(plugin, "cubexScheduler", mock(CubexScheduler::class.java))

        assertDoesNotThrow { plugin.runDisableCleanup() }
    }

    private fun cleanupPlugin(): StateChargePlugin {
        val plugin = mock(StateChargePlugin::class.java)
        doCallRealMethod().`when`(plugin).runDisableCleanup()
        return plugin
    }

    private fun setField(plugin: StateChargePlugin, name: String, value: Any?) {
        StateChargePlugin::class.java.getDeclaredField(name).apply {
            isAccessible = true
            set(plugin, value)
        }
    }
}
