package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Every money movement ClaimMarket makes: taking payments into {@link EscrowHold}s, paying sellers and
 * refunding buyers.
 *
 * <p>All calls run on one dedicated thread, in the order they were made. That keeps them off region
 * threads (economy plugins may do database I/O), makes Vault's check-then-withdraw atomic as far as
 * ClaimMarket is concerned, and means a refund queued before shutdown is still paid: {@link #close()}
 * waits for queued work to finish.</p>
 *
 * <p>Methods return futures and are safe to call from any thread. Zero amounts complete immediately
 * without calling the economy, so free listings work even when an economy plugin rejects zero.</p>
 */
public final class EscrowService implements AutoCloseable {

    private static final long SHUTDOWN_WAIT_SECONDS = 10L;

    private final EconomyGateway economy;
    private final Logger logger;
    private final ExecutorService thread;

    /**
     * Creates the service and starts its thread.
     *
     * @param economy the economy
     * @param logger  where failed payouts are reported
     */
    public EscrowService(@NotNull EconomyGateway economy, @NotNull Logger logger) {
        this.economy = Objects.requireNonNull(economy, "economy");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.thread = Executors.newSingleThreadExecutor(runnable -> {
            Thread worker = new Thread(runnable, "ClaimMarket-Economy");
            worker.setDaemon(true);
            return worker;
        });
    }

    /**
     * Returns the economy this service moves money through.
     *
     * @return the gateway
     */
    public @NotNull EconomyGateway economy() {
        return economy;
    }

    /**
     * Takes money from a player and holds it until the caller settles the hold.
     *
     * @param playerId the player paying
     * @param amount   the amount, at least 0
     * @param reason   what it is for, for logs (for example {@code "listing fee 3f2a…"})
     * @return a future with the pending hold, or failed with {@link EconomyException} if nothing was taken
     */
    public @NotNull CompletableFuture<EscrowHold> hold(@NotNull UUID playerId, @NotNull BigDecimal amount,
                                                       @NotNull String reason) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(reason, "reason");
        requireNotNegative(amount);
        if (amount.signum() == 0) {
            return CompletableFuture.completedFuture(new EscrowHold(this, playerId, amount, reason));
        }
        return submit(() -> {
            EconomyResult result = economy.withdraw(playerId, amount);
            if (!result.succeeded()) {
                throw new EconomyException(result.status(), describe(result, "withdraw", playerId, amount, reason));
            }
            return new EscrowHold(this, playerId, amount, reason);
        });
    }

    /**
     * Pays a player, online or offline: a seller's earnings or a refund.
     *
     * <p>If the economy refuses, the future fails and a SEVERE line naming the player, amount and reason is
     * logged so an admin can pay it by hand. The market change that owed the money has already been
     * saved by then and is not undone.</p>
     *
     * @param playerId the player
     * @param amount   the amount, at least 0
     * @param reason   what it is for, for logs
     * @return a future that completes when paid
     */
    public @NotNull CompletableFuture<Void> pay(@NotNull UUID playerId, @NotNull BigDecimal amount,
                                                @NotNull String reason) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(reason, "reason");
        requireNotNegative(amount);
        if (amount.signum() == 0) {
            return CompletableFuture.completedFuture(null);
        }
        return submit(() -> {
            EconomyResult result = economy.deposit(playerId, amount);
            if (!result.succeeded()) {
                String message = describe(result, "deposit", playerId, amount, reason);
                logger.severe("Payment not delivered, pay it manually: " + message);
                throw new EconomyException(result.status(), message);
            }
            return null;
        });
    }

    /**
     * Reads a player's balance.
     *
     * @param playerId the player
     * @return a future with the balance, or failed with {@link EconomyException}
     */
    public @NotNull CompletableFuture<BigDecimal> balance(@NotNull UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return submit(() -> economy.balance(playerId));
    }

    /**
     * Stops accepting work and waits up to ten seconds for queued payments and refunds to finish.
     */
    @Override
    public void close() {
        thread.shutdown();
        try {
            if (!thread.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
                logger.severe("Economy work was still running " + SHUTDOWN_WAIT_SECONDS
                        + "s after shutdown began; any payment logged as not delivered must be paid manually.");
                thread.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            thread.shutdownNow();
        }
    }

    private <T> @NotNull CompletableFuture<T> submit(@NotNull Supplier<T> work) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            thread.execute(() -> {
                try {
                    future.complete(work.get());
                } catch (EconomyException e) {
                    future.completeExceptionally(e);
                } catch (RuntimeException e) {
                    logger.log(Level.SEVERE, "Economy call failed", e);
                    future.completeExceptionally(new EconomyException(EconomyResult.Status.FAILED,
                            economy.providerName() + " threw " + e));
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(new EconomyException(EconomyResult.Status.UNAVAILABLE,
                    "ClaimMarket is shutting down"));
        }
        return future;
    }

    private static void requireNotNegative(@NotNull BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("amount must be at least 0: " + amount);
        }
    }

    private @NotNull String describe(@NotNull EconomyResult result, @NotNull String action, @NotNull UUID playerId,
                                     @NotNull BigDecimal amount, @NotNull String reason) {
        return action + " " + amount.toPlainString() + " for " + playerId + " (" + reason + ") via "
                + economy.providerName() + ": " + result.status()
                + (result.error() == null ? "" : " - " + result.error());
    }
}
