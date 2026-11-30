package dev.ninetwofive.claimmarket.economy;

import dev.ninetwofive.banking.api.Banking;
import dev.ninetwofive.banking.api.Economy;
import dev.ninetwofive.banking.api.TransactionResult;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link EconomyGateway} backed by NineTwoFiveBanking. Only loaded when NineTwoFiveBanking is enabled, because it
 * links against its API classes; see {@link EconomyGateways#create}.
 *
 * <p>The economy is looked up on every call, so a reload of NineTwoFiveBanking is picked up. Amounts stay in
 * {@link BigDecimal} the whole way, and NineTwoFiveBanking checks the balance and withdraws in one atomic step.</p>
 */
public final class BankingEconomyGateway implements EconomyGateway {

    private static final String MISSING = "NineTwoFiveBanking is not enabled";

    @Override
    public boolean isAvailable() {
        return Banking.isAvailable();
    }

    @Override
    public @NotNull String providerName() {
        return Banking.isAvailable() ? "NineTwoFiveBanking" : "none";
    }

    @Override
    public @NotNull BigDecimal balance(@NotNull UUID playerId) {
        Economy economy = Banking.economyOrNull();
        if (economy == null) {
            throw new EconomyException(EconomyResult.Status.UNAVAILABLE, MISSING);
        }
        return economy.balance(Objects.requireNonNull(playerId, "playerId"));
    }

    @Override
    public @NotNull EconomyResult withdraw(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        requirePositive(amount);
        Economy economy = Banking.economyOrNull();
        if (economy == null) {
            return EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, MISSING);
        }
        return result(economy.withdraw(playerId, amount));
    }

    @Override
    public @NotNull EconomyResult deposit(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        requirePositive(amount);
        Economy economy = Banking.economyOrNull();
        if (economy == null) {
            return EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, MISSING);
        }
        return result(economy.deposit(playerId, amount));
    }

    @Override
    public @NotNull String format(@NotNull BigDecimal amount) {
        Economy economy = Banking.economyOrNull();
        return economy == null ? amount.toPlainString() : economy.format(amount);
    }

    private static void requirePositive(@NotNull BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive: " + amount);
        }
    }

    static @NotNull EconomyResult result(@NotNull TransactionResult result) {
        return switch (result.status()) {
            case SUCCESS -> EconomyResult.SUCCESS;
            case INSUFFICIENT_FUNDS -> EconomyResult.failure(EconomyResult.Status.INSUFFICIENT_FUNDS, null);
            case UNAVAILABLE -> EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, MISSING);
            default -> EconomyResult.failure(EconomyResult.Status.FAILED, describe(result));
        };
    }

    private static @Nullable String describe(@NotNull TransactionResult result) {
        return switch (result.status()) {
            case BALANCE_LIMIT -> "The receiver would go over the maximum balance";
            case INVALID_AMOUNT -> "Invalid amount " + result.amount();
            case SAME_ACCOUNT -> "Payer and receiver are the same player";
            default -> null;
        };
    }
}
