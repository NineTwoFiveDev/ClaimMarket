package dev.ninetwofive.claimmarket.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;

/**
 * Per-player cooldowns for one action, such as creating a listing. Thread-safe.
 */
public final class Cooldowns {

    private final Clock clock;
    private final Map<UUID, Instant> readyAt = new ConcurrentHashMap<>();

    /**
     * Creates an empty cooldown table.
     *
     * @param clock the clock
     */
    public Cooldowns(@NotNull Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Starts the cooldown for a player if they are not on one.
     *
     * @param playerId the player
     * @param length   the cooldown; zero or negative means no cooldown
     * @return empty if the player may act now (and the cooldown has started), otherwise the time left
     */
    public @NotNull Optional<Duration> tryStart(@NotNull UUID playerId, @NotNull Duration length) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(length, "length");
        if (length.isZero() || length.isNegative()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Duration[] left = new Duration[1];
        readyAt.compute(playerId, (id, until) -> {
            if (until != null && until.isAfter(now)) {
                left[0] = Duration.between(now, until);
                return until;
            }
            return now.plus(length);
        });
        return Optional.ofNullable(left[0]);
    }

    /**
     * Ends a player's cooldown early, for an action that did not go through.
     *
     * @param playerId the player
     */
    public void clear(@NotNull UUID playerId) {
        readyAt.remove(playerId);
    }

    /** Drops expired entries so the table does not grow with every player who ever traded. */
    public void prune() {
        Instant now = clock.instant();
        readyAt.values().removeIf(until -> !until.isAfter(now));
    }
}
