package dev.ninetwofive.claimmarket.gui;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNull;

/**
 * Drops menu clicks that come faster than a configured gap, so a double click or a click macro cannot
 * fire one button twice. Thread-safe; on Folia each player's clicks arrive on their own region thread.
 */
public final class ClickGuard {

    private static final long NANOS_PER_TICK = 50_000_000L;

    private final LongSupplier nanoTime;
    private final Map<UUID, Long> lastAccepted = new ConcurrentHashMap<>();

    /** Creates a guard using {@link System#nanoTime()}. */
    public ClickGuard() {
        this(System::nanoTime);
    }

    /**
     * Creates a guard with a custom clock, for tests.
     *
     * @param nanoTime monotonic nanosecond clock
     */
    ClickGuard(@NotNull LongSupplier nanoTime) {
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    /**
     * Records a click and says whether to handle it.
     *
     * @param playerId      the clicking player
     * @param cooldownTicks minimum gap between handled clicks, in server ticks; 0 accepts every click
     * @return {@code true} if the click should be handled
     */
    public boolean tryClick(@NotNull UUID playerId, int cooldownTicks) {
        Objects.requireNonNull(playerId, "playerId");
        long now = nanoTime.getAsLong();
        if (cooldownTicks <= 0) {
            lastAccepted.put(playerId, now);
            return true;
        }
        long gap = cooldownTicks * NANOS_PER_TICK;
        boolean[] accepted = new boolean[1];
        lastAccepted.compute(playerId, (id, last) -> {
            if (last == null || now - last >= gap) {
                accepted[0] = true;
                return now;
            }
            return last;
        });
        return accepted[0];
    }

    /**
     * Forgets a player, when they log out.
     *
     * @param playerId the player
     */
    public void forget(@NotNull UUID playerId) {
        lastAccepted.remove(playerId);
    }
}
