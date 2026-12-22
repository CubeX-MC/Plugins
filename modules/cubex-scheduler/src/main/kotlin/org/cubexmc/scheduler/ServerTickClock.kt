package org.cubexmc.scheduler

import org.bukkit.Bukkit
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/** Server tick when available, otherwise a lifecycle-managed global heartbeat (never wall time). */
internal class ServerTickClock(
    private val serverTick: () -> Long?,
    private val scheduleCounter: (Runnable) -> CubexTask,
) {
    private val counter: AtomicLong = AtomicLong()
    private var task: CubexTask? = null

    internal val currentTick: Long
        get() = serverTick() ?: counter.get()

    @Synchronized
    internal fun ensureStarted(): Unit {
        if (serverTick() != null || task?.isCancelled() == false) return
        // Assign only after scheduling succeeds, so a failed start can be retried. A cancelled
        // scheduler can likewise restart the heartbeat without resetting its monotonic count.
        task = scheduleCounter(Runnable { counter.incrementAndGet() })
    }

    internal companion object {
        private val currentTickMethod: Method? = try {
            Bukkit::class.java.getMethod("getCurrentTick")
        } catch (_: NoSuchMethodException) {
            null
        }

        internal fun readServerTick(): Long? = try {
            (currentTickMethod?.invoke(null) as? Number)?.toLong()
        } catch (_: ReflectiveOperationException) {
            null
        }
    }
}
