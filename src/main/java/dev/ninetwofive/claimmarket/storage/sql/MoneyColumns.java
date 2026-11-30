package dev.ninetwofive.claimmarket.storage.sql;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Converts money and percentages to and from the {@code BIGINT} columns they are stored in: whole units of
 * 1/10,000. Four places covers every economy ({@code economy.decimal-places} is at most 4) and percentages
 * such as 2.5%, and the largest allowed price (10<sup>12</sup>) fits with room to spare.
 */
final class MoneyColumns {

    /** Decimal places stored. */
    static final int SCALE = 4;

    private MoneyColumns() {
    }

    /**
     * Converts an amount for storage.
     *
     * @param amount the amount, with at most {@link #SCALE} decimal places
     * @return the stored value
     * @throws ArithmeticException if the amount has more decimal places or does not fit
     */
    static long toColumn(@NotNull BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        return amount.setScale(SCALE, RoundingMode.UNNECESSARY).unscaledValue().longValueExact();
    }

    /**
     * Converts a stored value back, without trailing zeros, so {@code 1.50} reads back as {@code 1.5}.
     *
     * @param value the stored value
     * @return the amount
     */
    static @NotNull BigDecimal fromColumn(long value) {
        BigDecimal amount = BigDecimal.valueOf(value, SCALE).stripTrailingZeros();
        return amount.scale() < 0 ? amount.setScale(0) : amount;
    }
}
