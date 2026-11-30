package dev.ninetwofive.claimmarket.placeholder;

import dev.ninetwofive.claimmarket.storage.MarketRepository;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNull;

/**
 * Per-player market counts for placeholders, which are read on server threads that must never wait for
 * the database. A read returns the cached numbers at once and, if they are older than the refresh
 * interval, starts a background refresh for next time.
 */
public final class MarketStatsCache {

    /** How long counts are served before they are refreshed. */
    static final long REFRESH_NANOS = 30_000_000_000L;

    private final MarketRepository repository;
    private final LongSupplier nanoTime;
    private final Map<UUID, Stats> stats = new ConcurrentHashMap<>();
    private final Set<UUID> refreshing = ConcurrentHashMap.newKeySet();

    /**
     * Counts for one player.
     *
     * @param listings  active listings
     * @param orders    active buy orders
     * @param binItems  entries in the collection bin
     * @param fetchedAt when they were read, in {@link System#nanoTime()} units
     */
    public record Stats(int listings, int orders, int binItems, long fetchedAt) {
        /** Counts for a player not loaded yet. */
        public static final Stats EMPTY = new Stats(0, 0, 0, Long.MIN_VALUE);
    }

    /**
     * Creates the cache.
     *
     * @param repository the market database
     */
    public MarketStatsCache(@NotNull MarketRepository repository) {
        this(repository, System::nanoTime);
    }

    /**
     * Creates the cache with a custom clock, for tests.
     *
     * @param repository the market database
     * @param nanoTime   monotonic nanosecond clock
     */
    MarketStatsCache(@NotNull MarketRepository repository, @NotNull LongSupplier nanoTime) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    /**
     * Returns the cached counts, starting a refresh if they are stale. Never blocks.
     *
     * @param playerId the player
     * @return the counts; zeros until the first load finishes
     */
    public @NotNull Stats get(@NotNull UUID playerId) {
        Stats cached = stats.getOrDefault(playerId, Stats.EMPTY);
        if (cached == Stats.EMPTY || nanoTime.getAsLong() - cached.fetchedAt() > REFRESH_NANOS) {
            refresh(playerId);
        }
        return cached;
    }

    /**
     * Reloads a player's counts in the background, unless a reload is already running.
     *
     * @param playerId the player
     * @return a future that completes when the reload ends, never exceptionally
     */
    public @NotNull CompletableFuture<Void> refresh(@NotNull UUID playerId) {
        if (!refreshing.add(playerId)) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Integer> listings = repository.countActiveListings(playerId);
        CompletableFuture<Integer> orders = repository.countActiveOrders(playerId);
        CompletableFuture<Integer> bin = repository.binEntries(playerId, 0, 1).thenApply(page -> page.total());
        return CompletableFuture.allOf(listings, orders, bin).handle((ignored, error) -> {
            if (error == null) {
                stats.put(playerId, new Stats(listings.join(), orders.join(), bin.join(), nanoTime.getAsLong()));
            }
            refreshing.remove(playerId);
            return null;
        });
    }

    /**
     * Forgets a player, when they log out.
     *
     * @param playerId the player
     */
    public void forget(@NotNull UUID playerId) {
        stats.remove(playerId);
    }
}
