package org.cubexmc.metro.runtime

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.cubexmc.metro.Metro
import org.cubexmc.scheduler.CubexScheduler
import java.util.concurrent.CompletableFuture

/**
 * Thread-ownership boundary for Railway's service runtime.
 *
 * Bukkit/Paper keeps the historical behaviour: every callback runs inline on the
 * server thread, so the synchronous service heartbeat and all existing tests work
 * unchanged. On Folia there is no single server thread: service state therefore has
 * to be owned by one region thread at a time and entity work has to be dispatched to
 * the region currently owning the entity.
 *
 * The runtime never touches Bukkit state itself. It only answers "is this entity owned
 * by the calling thread?" and moves callbacks to the correct scheduler. Every caller
 * that receives `false` from [onEntity]/[atLocation] must be prepared for the work to
 * happen after the current method returned.
 */
class ServiceRuntime internal constructor(
    private val scheduler: CubexScheduler?,
) {
    val isFolia: Boolean
        get() = scheduler?.isFolia == true

    /** True when the calling thread may read/write this entity right now. */
    fun owns(entity: Entity): Boolean {
        val current = scheduler ?: return true
        return !current.isFolia || current.ownsEntity(entity)
    }

    /** True when the calling thread may read/write the region containing this location. */
    fun owns(location: Location): Boolean {
        val current = scheduler ?: return true
        return !current.isFolia || current.ownsLocation(location)
    }

    /**
     * Runs [action] now when the caller already owns [entity]; otherwise schedules it on
     * that entity's scheduler (Folia) or the plugin scheduler (Paper, delayed callers only).
     *
     * @return true when the action ran inline.
     */
    fun onEntity(entity: Entity, action: Runnable): Boolean {
        if (!isFolia) {
            action.run()
            return true
        }
        val current = scheduler ?: run { action.run(); return true }
        if (current.ownsEntity(entity)) {
            action.run()
            return true
        }
        current.runAtEntity(entity, action)
        return false
    }

    /**
     * Runs [action] on the entity scheduler after [delayTicks]. Inline on Paper only when
     * there is no plugin scheduler (unit tests without a mocked Metro).
     */
    fun onEntityLater(entity: Entity, delayTicks: Long, action: Runnable) {
        val current = scheduler
        if (current == null) {
            action.run()
            return
        }
        if (!isFolia) {
            if (delayTicks <= 0L) action.run() else current.runAtEntityLater(entity, action, delayTicks)
            return
        }
        current.runAtEntityLater(entity, action, maxOf(1L, delayTicks))
    }

    /**
     * Runs [action] in the region owning [location] when on Folia; inline otherwise.
     *
     * @return true when the action ran inline.
     */
    fun atLocation(location: Location, action: Runnable): Boolean {
        if (!isFolia) {
            action.run()
            return true
        }
        val current = scheduler ?: run { action.run(); return true }
        if (current.ownsLocation(location)) {
            action.run()
            return true
        }
        current.runAtLocation(location, action)
        return false
    }

    /** Runs [action] on the global region thread (Folia) or inline on the server thread. */
    fun global(action: Runnable) {
        val current = scheduler
        if (current == null || !isFolia) {
            action.run()
            return
        }
        current.runGlobal(action)
    }

    /** Runs [action] later on the global region thread / server thread. */
    fun globalLater(delayTicks: Long, action: Runnable) {
        val current = scheduler
        if (current == null || !isFolia) {
            if (current == null || delayTicks <= 0L) action.run() else current.runGlobalLater(action, delayTicks)
            return
        }
        current.runGlobalLater(action, maxOf(1L, delayTicks))
    }

    /** True when currently running on the global region thread (always true off Folia). */
    fun isGlobalThread(): Boolean = !isFolia

    /**
     * Teleports an entity, honouring Folia's "call teleportAsync from the entity's owner
     * thread" rule. Paper teleports inline. The returned future completes exactly once;
     * a retired entity completes with `false` instead of leaving the caller hanging.
     */
    fun teleport(entity: Entity, location: Location): CompletableFuture<Boolean> {
        if (!isFolia) {
            return try {
                CompletableFuture.completedFuture(entity.teleport(location))
            } catch (t: Throwable) {
                CompletableFuture<Boolean>().also { it.completeExceptionally(t) }
            }
        }
        val current = scheduler
            ?: return CompletableFuture.completedFuture(false)
        val result = CompletableFuture<Boolean>()
        val move = Runnable {
            try {
                current.teleportAsync(entity, location).whenComplete { success, failure ->
                    if (failure != null) result.completeExceptionally(failure)
                    else result.complete(success == true)
                }
            } catch (t: Throwable) {
                result.completeExceptionally(t)
            }
        }
        return try {
            if (current.ownsEntity(entity)) {
                move.run()
            } else {
                current.runAtEntityLater(entity, move, Runnable { result.complete(false) }, 1L)
            }
            result
        } catch (t: Throwable) {
            result.completeExceptionally(t)
            result
        }
    }

    internal fun schedulerOrNull(): CubexScheduler? = scheduler

    companion object {
        /** Runtime bound to the real plugin schedulers. */
        fun of(plugin: Metro): ServiceRuntime = ServiceRuntime(plugin.taskScheduler)

        /** Synchronous runtime used by unit tests and by callers that explicitly opt out. */
        @JvmStatic
        fun synchronous(): ServiceRuntime = ServiceRuntime(null)

        /** Test seam: build a runtime around a mocked [CubexScheduler]. */
        internal fun forScheduler(scheduler: CubexScheduler): ServiceRuntime = ServiceRuntime(scheduler)
    }
}
