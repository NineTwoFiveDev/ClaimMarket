package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;

/**
 * Money already taken from a player, waiting for the market change it pays for to be saved.
 *
 * <p>Every paid action follows the same steps: take the money ({@link EscrowService#hold}), save the change
 * to the database, then either {@link #capture()} the hold if the save worked or {@link #release()} it to
 * refund the player if it did not (for example because another player bought the listing first). A hold is
 * settled exactly once: capturing a released hold, or releasing a captured one, is refused, and releasing
 * twice refunds once. That rules out both lost money and double refunds, whatever order threads race in.</p>
 */
public final class EscrowHold {

    /** Where a hold is in its life. */
    public enum State {
        /** Money taken, not yet settled. */
        PENDING,
        /** The change was saved; the money stays spent. */
        CAPTURED,
        /** The change was not saved; the money was given back. */
        RELEASED
    }

    private final EscrowService service;
    private final UUID playerId;
    private final BigDecimal amount;
    private final String reason;
    private final AtomicReference<State> state = new AtomicReference<>(State.PENDING);
    private final CompletableFuture<Void> refund = new CompletableFuture<>();

    EscrowHold(@NotNull EscrowService service, @NotNull UUID playerId, @NotNull BigDecimal amount,
               @NotNull String reason) {
        this.service = Objects.requireNonNull(service, "service");
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * Returns the player the money was taken from.
     *
     * @return the player's UUID
     */
    public @NotNull UUID playerId() {
        return playerId;
    }

    /**
     * Returns the amount held.
     *
     * @return the amount, possibly zero
     */
    public @NotNull BigDecimal amount() {
        return amount;
    }

    /**
     * Returns what the money is for, as used in logs.
     *
     * @return the reason
     */
    public @NotNull String reason() {
        return reason;
    }

    /**
     * Returns the current state.
     *
     * @return the state
     */
    public @NotNull State state() {
        return state.get();
    }

    /**
     * Keeps the money spent, because the change it paid for was saved.
     *
     * @throws IllegalStateException if the hold was already released
     */
    public void capture() {
        if (!state.compareAndSet(State.PENDING, State.CAPTURED) && state.get() != State.CAPTURED) {
            throw new IllegalStateException("Hold for " + reason + " was already released");
        }
    }

    /**
     * Gives the money back, because the change it paid for was not saved. Safe to call more than once and
     * from several threads: the player is refunded once and every call returns the same future.
     *
     * @return a future that completes when the refund is paid, or exceptionally with
     *         {@link EconomyException} if the economy refused it (the failure is also logged for admins)
     * @throws IllegalStateException if the hold was already captured
     */
    public @NotNull CompletableFuture<Void> release() {
        if (state.compareAndSet(State.PENDING, State.RELEASED)) {
            service.pay(playerId, amount, "refund: " + reason).whenComplete((ignored, error) -> {
                if (error == null) {
                    refund.complete(null);
                } else {
                    refund.completeExceptionally(error);
                }
            });
            return refund;
        }
        if (state.get() == State.CAPTURED) {
            throw new IllegalStateException("Hold for " + reason + " was already captured");
        }
        return refund;
    }

    @Override
    public @NotNull String toString() {
        return "EscrowHold[" + playerId + ", " + amount.toPlainString() + ", " + reason + ", " + state.get() + "]";
    }
}
