package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link EconomyGateway} backed by Vault. Only loaded when the Vault plugin is enabled, because it links
 * against Vault classes; see {@link EconomyGateways#create}.
 *
 * <p>The economy provider is looked up on every call rather than once at startup. Economy plugins such as
 * EssentialsX register with Vault in their own {@code onEnable}, which can run after ClaimMarket's, and a
 * provider can be swapped by a reload. Looking it up each time always uses the current one.</p>
 *
 * <p>Vault works in {@code double}. Amounts are converted at this boundary only; ClaimMarket's own
 * arithmetic stays in {@link BigDecimal}. A withdrawal checks the balance first and then withdraws, which is
 * safe because every call comes from the single {@link EscrowService} thread.</p>
 */
public final class VaultEconomyGateway implements EconomyGateway {

    private final Server server;
    private final int decimalPlaces;

    /**
     * Creates the gateway.
     *
     * @param server        the server, for the services manager and offline players
     * @param decimalPlaces decimal places amounts are rounded to before reaching Vault
     */
    public VaultEconomyGateway(@NotNull Server server, int decimalPlaces) {
        this.server = Objects.requireNonNull(server, "server");
        this.decimalPlaces = decimalPlaces;
    }

    @Override
    public boolean isAvailable() {
        return economy() != null;
    }

    @Override
    public @NotNull String providerName() {
        Economy economy = economy();
        return economy == null ? "none" : economy.getName();
    }

    @Override
    public @NotNull BigDecimal balance(@NotNull UUID playerId) {
        Economy economy = requireEconomy();
        return BigDecimal.valueOf(economy.getBalance(player(playerId)));
    }

    @Override
    public @NotNull EconomyResult withdraw(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        double value = toVault(amount);
        Economy economy = economy();
        if (economy == null) {
            return EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, "No economy plugin is registered with Vault");
        }
        OfflinePlayer player = player(playerId);
        try {
            if (!economy.has(player, value)) {
                return EconomyResult.failure(EconomyResult.Status.INSUFFICIENT_FUNDS, null);
            }
            return result(economy.withdrawPlayer(player, value));
        } catch (RuntimeException e) {
            return EconomyResult.failure(EconomyResult.Status.FAILED, economy.getName() + " threw " + e);
        }
    }

    @Override
    public @NotNull EconomyResult deposit(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        double value = toVault(amount);
        Economy economy = economy();
        if (economy == null) {
            return EconomyResult.failure(EconomyResult.Status.UNAVAILABLE, "No economy plugin is registered with Vault");
        }
        try {
            return result(economy.depositPlayer(player(playerId), value));
        } catch (RuntimeException e) {
            return EconomyResult.failure(EconomyResult.Status.FAILED, economy.getName() + " threw " + e);
        }
    }

    @Override
    public @NotNull String format(@NotNull BigDecimal amount) {
        Economy economy = economy();
        if (economy == null) {
            return amount.setScale(decimalPlaces, java.math.RoundingMode.HALF_UP).toPlainString();
        }
        return economy.format(amount.doubleValue());
    }

    private @Nullable Economy economy() {
        RegisteredServiceProvider<Economy> registration = server.getServicesManager().getRegistration(Economy.class);
        return registration == null ? null : registration.getProvider();
    }

    private @NotNull Economy requireEconomy() {
        Economy economy = economy();
        if (economy == null) {
            throw new EconomyException(EconomyResult.Status.UNAVAILABLE, "No economy plugin is registered with Vault");
        }
        return economy;
    }

    private @NotNull OfflinePlayer player(@NotNull UUID playerId) {
        return server.getOfflinePlayer(Objects.requireNonNull(playerId, "playerId"));
    }

    private double toVault(@NotNull BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive: " + amount);
        }
        return amount.setScale(decimalPlaces, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    private static @NotNull EconomyResult result(@NotNull EconomyResponse response) {
        if (response.transactionSuccess()) {
            return EconomyResult.SUCCESS;
        }
        return EconomyResult.failure(EconomyResult.Status.FAILED, response.errorMessage);
    }
}
