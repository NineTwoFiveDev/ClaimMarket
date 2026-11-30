package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Money the market owes a player: a seller's earnings or a buyer's refund.
 *
 * <p>A payout is written in the same database transaction as the sale or refund that creates it, then paid
 * through the economy afterwards. Because the debt is saved first, a crash or an economy outage between the
 * sale and the payment never loses the money: unpaid payouts are retried on the next pass.</p>
 *
 * @param id          unique id
 * @param playerId    who is owed
 * @param amount      how much, positive
 * @param reason      what for, for logs
 * @param referenceId the listing or order it came from
 * @param createdAt   when it was owed
 */
public record PendingPayout(@NotNull UUID id, @NotNull UUID playerId, @NotNull BigDecimal amount,
                            @NotNull String reason, @NotNull UUID referenceId, @NotNull Instant createdAt) {

    /** Validates the record components. */
    public PendingPayout {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(referenceId, "referenceId");
        Objects.requireNonNull(createdAt, "createdAt");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("a payout is positive: " + amount);
        }
    }

    /**
     * Creates a payout with a fresh id.
     *
     * @param playerId    who is owed
     * @param amount      how much, positive
     * @param reason      what for
     * @param referenceId the listing or order
     * @param now         when it was owed
     * @return the payout
     */
    public static @NotNull PendingPayout create(@NotNull UUID playerId, @NotNull BigDecimal amount,
                                                @NotNull String reason, @NotNull UUID referenceId,
                                                @NotNull Instant now) {
        return new PendingPayout(UUID.randomUUID(), playerId, amount, reason, referenceId, now);
    }
}
