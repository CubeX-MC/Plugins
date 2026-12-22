package org.cubexmc.scheduler;

import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EntityRetirementTest {
    public interface NativeEntity { FakeScheduler getScheduler(); }
    public static final class FakeTask { public void cancel() {} }
    public static final class FakeScheduler {
        Consumer<Object> action;
        Runnable retired;
        boolean reject;
        public FakeTask runDelayed(Plugin plugin, Consumer<Object> action, Runnable retired, long delay) {
            this.action = action; this.retired = retired;
            return reject ? null : new FakeTask();
        }
    }
    private Entity entity(FakeScheduler scheduler) {
        Entity entity = mock(Entity.class, withSettings().extraInterfaces(NativeEntity.class));
        when(((NativeEntity) entity).getScheduler()).thenReturn(scheduler);
        return entity;
    }
    @Test void retiredEntityCompletesOnceWithoutExecutingAction() {
        FakeScheduler nativeScheduler = new FakeScheduler();
        AtomicInteger action = new AtomicInteger(), retired = new AtomicInteger();
        CubexTask task = CubexScheduler.create(mock(Plugin.class)).runAtEntityLater(entity(nativeScheduler), action::incrementAndGet, retired::incrementAndGet, 1);
        nativeScheduler.retired.run(); nativeScheduler.retired.run(); nativeScheduler.action.accept(new FakeTask());
        assertEquals(0, action.get()); assertEquals(1, retired.get()); assertTrue(task.isCancelled());
    }
    @Test void successfulActionCannotAlsoRetire() {
        FakeScheduler nativeScheduler = new FakeScheduler();
        AtomicInteger action = new AtomicInteger(), retired = new AtomicInteger();
        CubexScheduler.create(mock(Plugin.class)).runAtEntityLater(entity(nativeScheduler), action::incrementAndGet, retired::incrementAndGet, 1);
        nativeScheduler.action.accept(new FakeTask()); nativeScheduler.retired.run();
        assertEquals(1, action.get()); assertEquals(0, retired.get());
    }
    @Test void nullHandleImmediatelyReportsRetirement() {
        FakeScheduler nativeScheduler = new FakeScheduler(); nativeScheduler.reject = true;
        AtomicInteger retired = new AtomicInteger();
        CubexTask task = CubexScheduler.create(mock(Plugin.class)).runAtEntityLater(entity(nativeScheduler), () -> fail("Rejected entity ran"), retired::incrementAndGet, 1);
        assertTrue(task.isCancelled()); assertEquals(1, retired.get());
    }
    @Test void cancellationDoesNotInvokeEitherCallback() {
        FakeScheduler nativeScheduler = new FakeScheduler();
        AtomicInteger action = new AtomicInteger(), retired = new AtomicInteger();
        CubexTask task = CubexScheduler.create(mock(Plugin.class)).runAtEntityLater(entity(nativeScheduler), action::incrementAndGet, retired::incrementAndGet, 1);
        task.cancel(); nativeScheduler.retired.run(); nativeScheduler.action.accept(new FakeTask());
        assertEquals(0, action.get()); assertEquals(0, retired.get());
    }
}
