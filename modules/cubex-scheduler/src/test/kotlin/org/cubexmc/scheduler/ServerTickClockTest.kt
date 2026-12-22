package org.cubexmc.scheduler

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ServerTickClockTest {
    @Test
    fun readsServerTicksWithoutSchedulingAnotherClock() {
        var tick = 42L
        val clock = ServerTickClock({ tick }) { error("server tick needs no heartbeat") }
        clock.ensureStarted()
        assertEquals(42L, clock.currentTick)
        tick = 43L
        assertEquals(43L, clock.currentTick)
    }

    @Test
    fun failedSchedulingCanBeRetriedAndReadsNeverStartTasks() {
        val attempts = AtomicInteger()
        val handle = mock(CubexTask::class.java)
        val clock = ServerTickClock({ null }) {
            if (attempts.incrementAndGet() == 1) throw IllegalStateException("temporarily unavailable")
            handle
        }
        assertEquals(0L, clock.currentTick)
        assertEquals(0, attempts.get())
        assertThrows(IllegalStateException::class.java) { clock.ensureStarted() }
        clock.ensureStarted()
        clock.ensureStarted()
        assertEquals(2, attempts.get())
    }

    @Test
    fun concurrentStartsScheduleExactlyOneHeartbeat() {
        val starts = AtomicInteger()
        val handle = mock(CubexTask::class.java)
        val clock = ServerTickClock({ null }) { starts.incrementAndGet(); handle }
        val executor = Executors.newFixedThreadPool(4)
        try {
            val futures = executor.invokeAll((1..32).map { Callable { clock.ensureStarted() } })
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
        assertEquals(1, starts.get())
    }

    @Test
    fun cancelledCounterRestartsWithoutResettingElapsedTicks() {
        val handles = mutableListOf<CubexTask>()
        val callbacks = mutableListOf<Runnable>()
        val clock = ServerTickClock({ null }) { callback ->
            callbacks.add(callback)
            mock(CubexTask::class.java).also { handles.add(it) }
        }
        clock.ensureStarted()
        repeat(3) { callbacks[0].run() }
        `when`(handles[0].isCancelled()).thenReturn(true)
        clock.ensureStarted()
        callbacks[1].run()
        assertEquals(4L, clock.currentTick)
        assertEquals(2, handles.size)
    }
}
