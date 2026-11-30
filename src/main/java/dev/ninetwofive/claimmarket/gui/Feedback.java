package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.service.TradeService;
import java.math.BigDecimal;
import java.util.Objects;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Tells a player why a trade did not go through, with the message for each {@link TradeService.Status}.
 */
final class Feedback {

    private Feedback() {
    }

    /** Which part of the market the action was in, which decides the wording. */
    enum Area {
        /** The auction house. */
        AUCTION,
        /** Buy orders. */
        ORDERS
    }

    /**
     * Sends the failure message for a status. Does nothing for {@link TradeService.Status#OK}.
     *
     * @param menus  the menu services
     * @param player the player
     * @param area   where the action happened
     * @param status the outcome
     * @param amount the amount the player was asked to pay, for the insufficient funds message
     * @param limit  the player's listing or order limit, for the limit message
     */
    static void failure(@NotNull MenuService menus, @NotNull Player player, @NotNull Area area,
                        @NotNull TradeService.Status status, @NotNull BigDecimal amount, int limit) {
        Objects.requireNonNull(status, "status");
        MarketSettings settings = menus.settings();
        boolean auction = area == Area.AUCTION;
        TagResolver limits = TagResolver.resolver(Placeholder.unparsed("count", Integer.toString(limit)),
                Placeholder.unparsed("max", Integer.toString(limit)));
        switch (status) {
            case OK -> {
            }
            case UNAVAILABLE -> menus.send(player, auction ? "auction.already-sold" : "orders.already-filled");
            case OWN_ITEM -> menus.send(player, auction ? "auction.own-listing" : "orders.own-order");
            case INSUFFICIENT_FUNDS -> menus.send(player, "general.insufficient-funds",
                    menus.moneyTag("amount", amount));
            case NO_ECONOMY -> menus.send(player, "general.economy-missing");
            case LIMIT_REACHED -> menus.send(player, auction ? "auction.limit-reached" : "orders.limit-reached",
                    limits);
            case BIN_FULL -> menus.send(player, "auction.bin-full");
            case PRICE_TOO_LOW -> {
                if (auction) {
                    menus.send(player, "auction.price-too-low", menus.moneyTag("price", settings.auction().minPrice()));
                } else {
                    menus.send(player, "orders.price-too-low",
                            menus.moneyTag("unit-price", settings.orders().minUnitPrice()));
                }
            }
            case PRICE_TOO_HIGH -> {
                if (auction) {
                    menus.send(player, "auction.price-too-high",
                            menus.moneyTag("price", settings.auction().maxPrice()));
                } else {
                    menus.send(player, "orders.price-too-high",
                            menus.moneyTag("unit-price", settings.orders().maxUnitPrice()));
                }
            }
            case INVALID_PRICE -> menus.send(player, "general.invalid-number",
                    Placeholder.unparsed("input", amount.toPlainString()));
            case BAD_QUANTITY -> menus.send(player, "orders.quantity-invalid",
                    Placeholder.unparsed("max", Integer.toString(settings.orders().maxQuantity())));
            case BLACKLISTED -> menus.send(player, auction ? "auction.item-blacklisted" : "orders.item-blacklisted");
            case DISABLED -> menus.send(player, "general.feature-disabled");
            case ERROR -> menus.send(player, "general.storage-error");
        }
    }
}
