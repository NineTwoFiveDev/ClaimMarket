package dev.ninetwofive.claimmarket.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmarket.util.ServerPlatform;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The cancellation and bookkeeping rules every platform scheduler relies on, checked against a manual
 * scheduler that queues tasks until the test runs them.
 */
class TrackedTaskTest {

    /** Queues "platform" tasks; {@link #tick()} runs whatever is queued. */
    private static final class ManualScheduler extends AbstractTaskScheduler {

        private final Deque<Runnable> queue = new ArrayDeque<>();
        private final Deque<Runnable> retirements = new ArrayDeque<>();

        ManualScheduler() {
            super((Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[] {Plugin.class},
                    (proxy, method, args) -> method.getName().equals("hashCode") ? 0 : null));
        }

        void tick() {
            int size = queue.size();
            for (int i = 0; i < size; i++) {
                queue.poll().run();
            }
        }

        void retireEntity() {
            while (!retirements.isEmpty()) {
                retirements.poll().run();
            }
        }

        private TaskHandle queue(boolean repeating, Runnable task) {
            TrackedTask tracked = track(repeating);
            Runnable body = tracked.wrap(task);
            return schedule(tracked, () -> {
                Runnable[] self = new Runnable[1];
                self[0] = repeating ? () -> { body.run(); if (!tracked.isDone()) queue.add(self[0]); } : body;
                queue.add(self[0]);
                tracked.bind(() -> queue.remove(self[0]));
            });
        }

        @Override public @NotNull ServerPlatform platform() { return ServerPlatform.PAPER; }
        @Override public @NotNull TaskHandle runGlobal(@NotNull Runnable task) { return queue(false, task); }
        @Override public @NotNull TaskHandle runGlobalLater(@NotNull Runnable task, long d) { return queue(false, task); }
        @Override public @NotNull TaskHandle runGlobalTimer(@NotNull Runnable task, long d, long p) { return queue(true, task); }
        @Override public @NotNull TaskHandle runAsync(@NotNull Runnable task) { return queue(false, task); }
        @Override public @NotNull TaskHandle runAsyncLater(@NotNull Runnable task, long d, @NotNull TimeUnit u) { return queue(false, task); }
        @Override public @NotNull TaskHandle runAsyncTimer(@NotNull Runnable task, long d, long p, @NotNull TimeUnit u) { return queue(true, task); }
        @Override public @NotNull TaskHandle runAtLocation(@NotNull Location l, @NotNull Runnable task) { return queue(false, task); }
        @Override public @NotNull TaskHandle runAtLocationLater(@NotNull Location l, @NotNull Runnable task, long d) { return queue(false, task); }
        @Override public @NotNull TaskHandle runAtLocationTimer(@NotNull Location l, @NotNull Runnable task, long d, long p) { return queue(true, task); }
        @Override public @NotNull TaskHandle runAtChunk(@NotNull World w, int x, int z, @NotNull Runnable task) { return queue(false, task); }
        @Override public @NotNull TaskHandle runAtChunkLater(@NotNull World w, int x, int z, @NotNull Runnable task, long d) { return queue(false, task); }
        @Override public @NotNull TaskHandle runAtChunkTimer(@NotNull World w, int x, int z, @NotNull Runnable task, long d, long p) { return queue(true, task); }

        @Override
        public @NotNull TaskHandle runAtEntity(@NotNull Entity e, @NotNull Runnable task, @Nullable Runnable retired) {
            TrackedTask tracked = track(false);
            Runnable body = tracked.wrap(task);
            Runnable onRetired = tracked.wrapRetired(retired);
            return schedule(tracked, () -> {
                queue.add(body);
                retirements.add(() -> {
                    queue.remove(body);
                    onRetired.run();
                });
                tracked.bind(() -> queue.remove(body));
            });
        }

        @Override public @NotNull TaskHandle runAtEntityLater(@NotNull Entity e, @NotNull Runnable t, @Nullable Runnable r, long d) { return runAtEntity(e, t, r); }
        @Override public @NotNull TaskHandle runAtEntityTimer(@NotNull Entity e, @NotNull Runnable t, @Nullable Runnable r, long d, long p) { throw new UnsupportedOperationException(); }
        @Override public boolean isGlobalThread() { return true; }
        @Override public boolean isOwnedByCurrentRegion(@NotNull Location l) { return true; }
        @Override public boolean isOwnedByCurrentRegion(@NotNull World w, int x, int z) { return true; }
        @Override public boolean isOwnedByCurrentRegion(@NotNull Entity e) { return true; }
    }

    private static Entity fakeEntity() {
        java.util.UUID id = java.util.UUID.randomUUID();
        return (Entity) Proxy.newProxyInstance(Entity.class.getClassLoader(), new Class<?>[] {Entity.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    @Test
    void oneShotRunsOnceAndDeregisters() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger runs = new AtomicInteger();
        TaskHandle handle = scheduler.runGlobal(runs::incrementAndGet);
        assertEquals(1, scheduler.liveTaskCount());
        assertFalse(handle.isDone());
        scheduler.tick();
        scheduler.tick();
        assertEquals(1, runs.get());
        assertTrue(handle.isDone());
        assertFalse(handle.isCancelled());
        assertEquals(0, scheduler.liveTaskCount());
    }

    @Test
    void cancelledBeforeRunNeverRuns() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger runs = new AtomicInteger();
        TaskHandle handle = scheduler.runGlobal(runs::incrementAndGet);
        handle.cancel();
        handle.cancel();
        scheduler.tick();
        assertEquals(0, runs.get());
        assertTrue(handle.isCancelled());
        assertEquals(0, scheduler.liveTaskCount());
    }

    @Test
    void timerRepeatsUntilCancelledFromInside() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger runs = new AtomicInteger();
        TaskHandle[] handle = new TaskHandle[1];
        handle[0] = scheduler.runGlobalTimer(() -> {
            if (runs.incrementAndGet() == 3) {
                handle[0].cancel();
            }
        }, 1, 1);
        assertTrue(handle[0].isRepeating());
        for (int i = 0; i < 10; i++) {
            scheduler.tick();
        }
        assertEquals(3, runs.get());
        assertEquals(0, scheduler.liveTaskCount());
    }

    @Test
    void shutdownCancelsEverything() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger runs = new AtomicInteger();
        TaskHandle a = scheduler.runGlobal(runs::incrementAndGet);
        TaskHandle b = scheduler.runAsyncTimer(runs::incrementAndGet, 0, 1, TimeUnit.SECONDS);
        scheduler.shutdown();
        scheduler.tick();
        assertEquals(0, runs.get());
        assertTrue(a.isCancelled() && b.isCancelled());
        assertEquals(0, scheduler.liveTaskCount());
    }

    @Test
    void retiredEntityRunsFallbackInsteadOfTask() {
        ManualScheduler scheduler = new ManualScheduler();
        AtomicInteger runs = new AtomicInteger();
        AtomicInteger retired = new AtomicInteger();
        TaskHandle handle = scheduler.runAtEntity(fakeEntity(), runs::incrementAndGet, retired::incrementAndGet);
        scheduler.retireEntity();
        scheduler.tick();
        assertEquals(0, runs.get());
        assertEquals(1, retired.get());
        assertTrue(handle.isDone());
        assertEquals(0, scheduler.liveTaskCount());
    }

    @Test
    void supplyAtEntityCompletesOrReportsRetirement() {
        ManualScheduler scheduler = new ManualScheduler();
        var ok = scheduler.supplyAtEntity(fakeEntity(), () -> "done");
        scheduler.tick();
        assertEquals("done", ok.join());

        Entity gone = fakeEntity();
        var lost = scheduler.supplyAtEntity(gone, () -> "never");
        scheduler.retireEntity();
        scheduler.tick();
        assertTrue(lost.isCompletedExceptionally());
        Throwable cause = lost.handle((value, error) -> error).join();
        assertTrue(cause instanceof EntityRetiredException);
        assertEquals(gone.getUniqueId(), ((EntityRetiredException) cause).entityId());
    }
}
