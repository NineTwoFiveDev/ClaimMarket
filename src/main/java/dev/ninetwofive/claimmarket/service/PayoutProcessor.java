package dev.ninetwofive.claimmarket.service;

import dev.ninetwofive.claimmarket.economy.EscrowService;
import dev.ninetwofive.claimmarket.model.PendingPayout;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Pays the money the market owes: sellers' earnings and buy order refunds.
 *
 * <p>Every sale, delivery and closed order writes a {@link PendingPayout} row in the same transaction as the
 * trade, so money owed survives a crash or an economy outage. This processor drains those rows one at a
 * time with claim-then-pay: it deletes the row (only one server can win that delete), deposits the money,
 * and puts the row back if the deposit fails. A payout is therefore never paid twice, even with several
 * servers sharing a MySQL database.</p>
 */
public final class PayoutProcessor {

    private static final int BATCH_SIZE = 100;

    private final MarketRepository repository;
    private final EscrowService escrow;
    private final Logger logger;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean rerun = new AtomicBoolean();

    /**
     * Creates a processor.
     *
     * @param repository the market database
     * @param escrow     the escrow service that makes deposits
     * @param logger     the plugin logger
     */
    public PayoutProcessor(@NotNull MarketRepository repository, @NotNull EscrowService escrow,
                           @NotNull Logger logger) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.escrow = Objects.requireNonNull(escrow, "escrow");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Pays every pending payout, in batches, unless a drain is already running; in that case the running
     * drain goes round once more so nothing written meanwhile waits for the next sweep. Does nothing while
     * no economy is available.
     *
     * @return a future that completes when this drain ends, never exceptionally
     */
    public @NotNull CompletableFuture<Void> drain() {
        if (!escrow.economy().isAvailable()) {
            return CompletableFuture.completedFuture(null);
        }
        if (!running.compareAndSet(false, true)) {
            rerun.set(true);
            return CompletableFuture.completedFuture(null);
        }
        rerun.set(false);
        return drainBatch().handle((ignored, error) -> {
            if (error != null) {
                logger.log(Level.WARNING, "Paying pending payouts failed; retrying on the next sweep", error);
            }
            running.set(false);
            if (rerun.getAndSet(false)) {
                drain();
            }
            return null;
        });
    }

    private @NotNull CompletableFuture<Void> drainBatch() {
        return repository.pendingPayouts(BATCH_SIZE).thenCompose(batch -> {
            CompletableFuture<Integer> chain = CompletableFuture.completedFuture(0);
            for (PendingPayout payout : batch) {
                chain = chain.thenCompose(failures -> payOne(payout).thenApply(paid -> paid ? failures : failures + 1));
            }
            return chain.thenCompose(failures -> {
                // A full batch with no failures means more may be waiting. Failures stop the loop so a
                // refusing economy is not hammered; the next sweep retries.
                if (batch.size() == BATCH_SIZE && failures == 0) {
                    return drainBatch();
                }
                return CompletableFuture.completedFuture(null);
            });
        });
    }

    /**
     * Claims and pays one payout.
     *
     * @return a future with {@code true} when it was paid or another server took it, {@code false} on failure
     */
    private @NotNull CompletableFuture<Boolean> payOne(@NotNull PendingPayout payout) {
        return repository.claimPayout(payout.id()).thenCompose(claimed -> {
            if (!claimed) {
                return CompletableFuture.completedFuture(true);
            }
            return escrow.pay(payout.playerId(), payout.amount(), payout.reason())
                    .thenApply(ignored -> true)
                    .exceptionallyCompose(error -> repository.restorePayout(payout)
                            .handle((restored, restoreError) -> {
                                if (restoreError != null) {
                                    logger.log(Level.SEVERE, "Could not pay or re-queue " + payout.amount()
                                            + " owed to " + payout.playerId() + " (" + payout.reason()
                                            + "); pay it manually", restoreError);
                                }
                                return false;
                            }));
        });
    }
}
