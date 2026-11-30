package dev.ninetwofive.claimmarket.service;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.scheduler.TaskHandle;
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The background sweep: expires listings and buy orders that ran out (their items go to the collection bin
 * and their escrow is refunded), deletes collection bin items older than the retention, and pays pending
 * payouts. Runs off the main thread every minute.
 */
public final class MarketMaintenance {

    private static final long PERIOD_SECONDS = 60L;
    private static final long FIRST_RUN_SECONDS = 5L;
    private static final int EXPIRY_BATCH = 200;

    private final MarketRepository repository;
    private final PayoutProcessor payouts;
    private final Supplier<MarketSettings> settings;
    private final Clock clock;
    private final Logger logger;
    private final AtomicBoolean running = new AtomicBoolean();
    private @Nullable TaskHandle task;

    /**
     * Creates the sweep.
     *
     * @param repository the market database
     * @param payouts    the payout processor
     * @param settings   supplies the current settings, so a reload changes the retention
     * @param clock      the clock
     * @param logger     the plugin logger
     */
    public MarketMaintenance(@NotNull MarketRepository repository, @NotNull PayoutProcessor payouts,
                             @NotNull Supplier<MarketSettings> settings, @NotNull Clock clock,
                             @NotNull Logger logger) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.payouts = Objects.requireNonNull(payouts, "payouts");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Schedules the sweep. Calling it again has no effect.
     *
     * @param scheduler the plugin scheduler
     */
    public synchronized void start(@NotNull TaskScheduler scheduler) {
        if (task == null) {
            task = scheduler.runAsyncTimer(this::runOnce, FIRST_RUN_SECONDS, PERIOD_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** Cancels the sweep. A sweep already running finishes its current database call. */
    public synchronized void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /**
     * Runs one sweep now, unless one is already running.
     *
     * @return a future that completes when the sweep ends, never exceptionally
     */
    public @NotNull CompletableFuture<Void> runOnce() {
        if (!running.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(null);
        }
        Instant now = clock.instant();
        Duration retention = settings.get().collectionBin().retention();
        CompletableFuture<Void> sweep = expireAll(() -> repository.expireListings(now, EXPIRY_BATCH))
                .thenCompose(ignored -> expireAll(() -> repository.expireOrders(now, EXPIRY_BATCH)))
                .thenCompose(ignored -> retention.isZero()
                        ? CompletableFuture.completedFuture(0)
                        : repository.purgeBin(now.minus(retention)))
                .thenAccept(purged -> {
                    if (purged > 0) {
                        logger.info("Deleted " + purged + " collection bin item(s) older than "
                                + retention.toDays() + " days.");
                    }
                })
                .thenCompose(ignored -> payouts.drain());
        return sweep.handle((ignored, error) -> {
            if (error != null) {
                logger.log(Level.WARNING, "Market maintenance failed; it runs again in a minute", error);
            }
            running.set(false);
            return null;
        });
    }

    private @NotNull CompletableFuture<Void> expireAll(@NotNull Supplier<CompletableFuture<? extends List<?>>> batch) {
        return batch.get().thenCompose(done -> {
            if (done.size() >= EXPIRY_BATCH) {
                return expireAll(batch);
            }
            return CompletableFuture.completedFuture(null);
        });
    }
}
