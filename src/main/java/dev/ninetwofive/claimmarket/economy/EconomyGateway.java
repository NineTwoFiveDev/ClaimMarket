package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * The server's economy, seen by ClaimMarket. Wraps NineTwoFiveBanking so the rest of the plugin never touches
 * its classes (which are missing when it is not installed) and so tests can use an in-memory economy.
 *
 * <p>Calls block and may do I/O inside the economy plugin. ClaimMarket only calls a gateway from the
 * {@link EscrowService} thread, one call at a time, so implementations do not need to be thread-safe
 * against ClaimMarket itself.</p>
 */
public interface EconomyGateway {

    /**
     * Returns whether an economy is currently available to take and pay money.
     *
     * @return {@code true} if trading can happen
     */
    boolean isAvailable();

    /**
     * Returns the name of the economy plugin, for {@code /claimmarketadmin version}.
     *
     * @return the provider name, or a placeholder if none is available
     */
    @NotNull String providerName();

    /**
     * Returns a player's balance.
     *
     * @param playerId the player
     * @return the balance
     * @throws EconomyException if no economy is available or it fails
     */
    @NotNull BigDecimal balance(@NotNull UUID playerId);

    /**
     * Takes money from a player. Must fail, taking nothing, if the player cannot afford it.
     *
     * @param playerId the player
     * @param amount   a positive amount
     * @return the result
     */
    @NotNull EconomyResult withdraw(@NotNull UUID playerId, @NotNull BigDecimal amount);

    /**
     * Gives money to a player, online or offline.
     *
     * @param playerId the player
     * @param amount   a positive amount
     * @return the result
     */
    @NotNull EconomyResult deposit(@NotNull UUID playerId, @NotNull BigDecimal amount);

    /**
     * Formats an amount the way the economy plugin does, for example {@code $1,500.00}.
     *
     * @param amount the amount
     * @return the formatted text
     */
    @NotNull String format(@NotNull BigDecimal amount);
}
