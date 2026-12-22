package org.cubexmc.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NativeTickCounterTest {
    @Test
    void nativeAndLegacyViewsShareOneCounterAndCancellationStopsIt() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            Plugin plugin = mock(Plugin.class);
            BukkitScheduler backend = mock(BukkitScheduler.class);
            BukkitTask first = mock(BukkitTask.class);
            BukkitTask second = mock(BukkitTask.class);
            ArgumentCaptor<Runnable> callbacks = ArgumentCaptor.forClass(Runnable.class);
            bukkit.when(Bukkit::getScheduler).thenReturn(backend);
            when(backend.runTaskTimer(eq(plugin), callbacks.capture(), eq(1L), eq(1L)))
                .thenReturn(first, second);
            CubexScheduler scheduler = CubexScheduler.create(plugin);
            LegacySchedulerAdapter legacy = LegacySchedulerAdapter.builder(scheduler).tickAccessEnabled(true).build();

            scheduler.ensureTickCounter();
            legacy.ensureTickCounter();
            callbacks.getValue().run();
            assertEquals(1L, scheduler.getCurrentTick());
            assertEquals(scheduler.getCurrentTick(), legacy.getCurrentTick());
            verify(backend, times(1)).runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L));

            scheduler.cancelAll();
            callbacks.getValue().run();
            assertEquals(1L, scheduler.getCurrentTick(), "cancelled callbacks must not advance the clock");
            verify(first).cancel();
            scheduler.ensureTickCounter();
            callbacks.getValue().run();
            assertEquals(2L, scheduler.getCurrentTick());
            scheduler.cancelAll();
            verify(second).cancel();
        }
    }
}
