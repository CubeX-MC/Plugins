package org.cubexmc.scheduler

import org.bukkit.entity.Entity
import org.bukkit.plugin.Plugin
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/** Reflection keeps the shared module compatible with its Spigot 1.18.2 compile/runtime baseline. */
internal object NativeEntityScheduling {
    fun schedule(plugin: Plugin, entity: Entity, managed: ManagedCubexTask, task: Runnable, retired: Runnable, delay: Long): Boolean {
        val getter = try { entity.javaClass.getMethod("getScheduler") } catch (_: NoSuchMethodException) { return false }
        getter.trySetAccessible()
        val scheduler = requireNotNull(getter.invoke(entity)) { "Entity scheduler is missing" }
        val method = scheduler.javaClass.getMethod("runDelayed", Plugin::class.java, Consumer::class.java, Runnable::class.java, Long::class.javaPrimitiveType)
        method.trySetAccessible()
        val terminal = AtomicBoolean()
        val retiredAction = Runnable {
            if (terminal.compareAndSet(false, true)) {
                val cancelled = managed.isCancelled()
                managed.cancel()
                if (!cancelled) retired.run()
            }
        }
        val action = Consumer<Any> { nativeTask ->
            managed.attach(nativeTask)
            if (terminal.compareAndSet(false, true)) {
                try { if (!managed.isCancelled()) task.run() }
                finally { managed.complete() }
            }
        }
        val handle = method.invoke(scheduler, plugin, action, retiredAction, delay)
        managed.attach(handle)
        // An already retired entity rejects scheduling by returning null; no callback follows.
        if (handle == null) retiredAction.run()
        return true
    }
}
