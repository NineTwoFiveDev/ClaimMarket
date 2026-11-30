package dev.ninetwofive.claimmarket.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A fee made of a percentage of an amount plus a flat part, such as a listing fee.
 *
 * @param percent percentage of the amount, 0 to 100
 * @param flat    flat amount added on top, at least 0
 */
public record Fee(@NotNull BigDecimal percent, @NotNull BigDecimal flat) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** A fee of nothing. */
    public static final Fee NONE = new Fee(BigDecimal.ZERO, BigDecimal.ZERO);

    /** Validates the record components. */
    public Fee {
        Objects.requireNonNull(percent, "percent");
        Objects.requireNonNull(flat, "flat");
        if (percent.signum() < 0 || percent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("percent must be 0-100: " + percent);
        }
        if (flat.signum() < 0) {
            throw new IllegalArgumentException("flat must be at least 0: " + flat);
        }
    }

    /**
     * Returns a percentage-only fee.
     *
     * @param percent 0 to 100
     * @return the fee
     */
    public static @NotNull Fee ofPercent(@NotNull BigDecimal percent) {
        return new Fee(percent, BigDecimal.ZERO);
    }

    /**
     * Returns whether this fee is always zero.
     *
     * @return {@code true} if both parts are zero
     */
    public boolean isFree() {
        return percent.signum() == 0 && flat.signum() == 0;
    }

    /**
     * Calculates the fee on an amount, rounded half-up to the economy's decimal places.
     *
     * @param amount        the amount the percentage applies to, at least 0
     * @param decimalPlaces the economy's decimal places
     * @return the fee, never negative
     */
    public @NotNull BigDecimal on(@NotNull BigDecimal amount, int decimalPlaces) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("amount must be at least 0: " + amount);
        }
        return amount.multiply(percent).divide(HUNDRED).add(flat).setScale(decimalPlaces, RoundingMode.HALF_UP);
    }
}
