package dev.ninetwofive.claimmarket.economy;

import java.util.Locale;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Picks the economy gateway for the running server without loading NineTwoFiveBanking classes when it is absent.
 */
public final class EconomyGateways {

    private EconomyGateways() {
    }

    /**
     * Returns a NineTwoFiveBanking gateway if it is enabled, otherwise {@link UnavailableEconomy}.
     *
     * @param plugin        ClaimMarket
     * @param locale        locale for formatting when no economy is available
     * @param decimalPlaces the economy's decimal places
     * @return the gateway
     */
    public static @NotNull EconomyGateway create(@NotNull Plugin plugin, @NotNull Locale locale, int decimalPlaces) {
        Objects.requireNonNull(plugin, "plugin");
        if (plugin.getServer().getPluginManager().isPluginEnabled("NineTwoFiveBanking")) {
            // Referenced only on this branch, so BankingEconomyGateway (and the banking API) load only here.
            return new BankingEconomyGateway();
        }
        return new UnavailableEconomy(locale, decimalPlaces);
    }
}
