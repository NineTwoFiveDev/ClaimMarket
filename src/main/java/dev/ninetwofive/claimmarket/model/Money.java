package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Exact money arithmetic. Every amount ClaimMarket stores or pays is a {@link BigDecimal} rounded to the
 * economy's decimal places, so fees, taxes and payouts always add up to the price to the last cent.
 */
public final class Money {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Money() {
    }

    /**
     * Rounds an amount half-up to the economy's decimal places.
     *
     * @param amount        the amount
     * @param decimalPlaces decimal places, 0 or more
     * @return the rounded amount
     */
    public static @NotNull BigDecimal round(@NotNull BigDecimal amount, int decimalPlaces) {
        return Objects.requireNonNull(amount, "amount").setScale(decimalPlaces, RoundingMode.HALF_UP);
    }

    /**
     * Returns {@code percent}% of an amount, rounded half-up.
     *
     * @param amount        the base amount
     * @param percent       the percentage, 0 to 100
     * @param decimalPlaces decimal places
     * @return the share
     */
    public static @NotNull BigDecimal percentOf(@NotNull BigDecimal amount, @NotNull BigDecimal percent,
                                                int decimalPlaces) {
        Objects.requireNonNull(percent, "percent");
        return round(amount.multiply(percent).divide(HUNDRED), decimalPlaces);
    }

    /**
     * Parses an amount a player typed, such as {@code 1500}, {@code 1,500.50} or {@code 2.5k}.
     *
     * <p>Commas are thousands separators. The suffixes {@code k}, {@code m} and {@code b} multiply by a
     * thousand, million and billion. Amounts with more decimals than the economy allows are refused rather
     * than silently rounded, so a player is never charged a price they did not type.</p>
     *
     * @param input         the typed text
     * @param decimalPlaces the economy's decimal places
     * @return the amount at the economy's scale, or empty if the text is not a valid non-negative amount
     */
    public static @NotNull Optional<BigDecimal> parse(@NotNull String input, int decimalPlaces) {
        Objects.requireNonNull(input, "input");
        String text = input.trim().replace(",", "").replace("_", "").toLowerCase(java.util.Locale.ROOT);
        if (text.isEmpty() || text.length() > 32) {
            return Optional.empty();
        }
        BigDecimal multiplier = BigDecimal.ONE;
        char last = text.charAt(text.length() - 1);
        switch (last) {
            case 'k' -> multiplier = BigDecimal.valueOf(1_000L);
            case 'm' -> multiplier = BigDecimal.valueOf(1_000_000L);
            case 'b' -> multiplier = BigDecimal.valueOf(1_000_000_000L);
            default -> {
            }
        }
        if (multiplier.compareTo(BigDecimal.ONE) != 0) {
            text = text.substring(0, text.length() - 1);
        }
        if (!text.matches("\\d+(\\.\\d+)?|\\.\\d+")) {
            return Optional.empty();
        }
        BigDecimal value = new BigDecimal(text).multiply(multiplier).stripTrailingZeros();
        if (value.scale() > decimalPlaces) {
            return Optional.empty();
        }
        return Optional.of(value.setScale(decimalPlaces, RoundingMode.UNNECESSARY));
    }
}
