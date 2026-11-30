package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Used when NineTwoFiveBanking is not installed. Browsing still works; every money operation fails with
 * {@link EconomyResult.Status#UNAVAILABLE} and nothing is taken or paid.
 */
public final class UnavailableEconomy implements EconomyGateway {

    private final Locale locale;
    private final int decimalPlaces;

    /**
     * Creates the placeholder economy.
     *
     * @param locale        locale for {@link #format(BigDecimal)}
     * @param decimalPlaces decimal places for {@link #format(BigDecimal)}
     */
    public UnavailableEconomy(@NotNull Locale locale, int decimalPlaces) {
        this.locale = Objects.requireNonNull(locale, "locale");
        this.decimalPlaces = decimalPlaces;
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public @NotNull String providerName() {
        return "none";
    }

    @Override
    public @NotNull BigDecimal balance(@NotNull UUID playerId) {
        throw new EconomyException(EconomyResult.Status.UNAVAILABLE, "No economy plugin is installed");
    }

    @Override
    public @NotNull EconomyResult withdraw(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        return EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, "No economy plugin is installed");
    }

    @Override
    public @NotNull EconomyResult deposit(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        return EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, "No economy plugin is installed");
    }

    @Override
    public @NotNull String format(@NotNull BigDecimal amount) {
        NumberFormat format = NumberFormat.getNumberInstance(locale);
        format.setMinimumFractionDigits(decimalPlaces);
        format.setMaximumFractionDigits(decimalPlaces);
        return format.format(amount);
    }
}
