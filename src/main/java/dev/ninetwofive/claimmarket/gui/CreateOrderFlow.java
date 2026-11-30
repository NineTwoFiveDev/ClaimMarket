package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.economy.MarketPricing;
import dev.ninetwofive.claimmarket.service.TradeService;
import dev.ninetwofive.claimmarket.util.Durations;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * Creating a buy order from {@code /orders create}: checks the request, shows the cost in a confirmation
 * menu, then takes the money into escrow and saves the order.
 */
final class CreateOrderFlow {

    private CreateOrderFlow() {
    }

    /**
     * Checks a buy order request and asks the player to confirm it. Player's thread.
     *
     * @param menus     the menu services
     * @param player    the buyer
     * @param material  the item wanted
     * @param quantity  how many
     * @param unitPrice price per item
     * @param duration  how long it stays open
     */
    static void start(@NotNull MenuService menus, @NotNull Player player, @NotNull Material material, int quantity,
                      @NotNull BigDecimal unitPrice, @NotNull Duration duration) {
        Objects.requireNonNull(material, "material");
        if (!menus.maySell(player)) {
            return;
        }
        MarketPricing pricing = new MarketPricing(menus.settings());
        boolean chargeFee = !player.hasPermission(MenuService.BYPASS_FEES);
        MarketPricing.OrderCost full = pricing.orderCost(unitPrice, quantity);
        BigDecimal fee = chargeFee ? full.fee() : BigDecimal.ZERO;
        Component itemName = Component.translatable(material.translationKey());
        TagResolver tags = TagResolver.resolver(
                Placeholder.component("item", itemName),
                Placeholder.unparsed("amount", Integer.toString(quantity)),
                menus.moneyTag("unit-price", unitPrice),
                menus.moneyTag("total", full.escrow()),
                menus.moneyTag("fee", fee),
                Placeholder.unparsed("duration", Durations.format(duration)));
        ItemStack preview = Icons.icon(material, itemName, menus.messages().lines("gui.create-order.summary-lore",
                tags));
        preview.setAmount(Math.max(1, Math.min(quantity, preview.getMaxStackSize())));
        new ConfirmGui(menus, player, preview,
                () -> submit(menus, player, material, quantity, unitPrice, duration, chargeFee, tags),
                player::closeInventory).open();
    }

    private static void submit(@NotNull MenuService menus, @NotNull Player player, @NotNull Material material,
                               int quantity, @NotNull BigDecimal unitPrice, @NotNull Duration duration,
                               boolean chargeFee, @NotNull TagResolver tags) {
        player.closeInventory();
        if (!menus.maySell(player) || !menus.tryOrderCooldown(player)) {
            return;
        }
        int limit = menus.orderLimit(player);
        menus.trades().createOrder(player.getUniqueId(), player.getName(), material, quantity, unitPrice, duration,
                limit, chargeFee).whenComplete((outcome, error) -> menus.scheduler().runAtEntity(player, () -> {
                    if (error != null || outcome == null) {
                        menus.clearOrderCooldown(player);
                        menus.send(player, "general.storage-error");
                        return;
                    }
                    if (outcome.status() != TradeService.Status.OK || outcome.cost() == null) {
                        menus.clearOrderCooldown(player);
                        BigDecimal asked = outcome.cost() == null ? unitPrice : outcome.cost().total();
                        Feedback.failure(menus, player, Feedback.Area.ORDERS, outcome.status(), asked, limit);
                        return;
                    }
                    menus.traded(player.getUniqueId(), null);
                    menus.send(player, "orders.created", tags);
                    if (outcome.cost().fee().signum() > 0) {
                        menus.send(player, "orders.creation-fee-paid", menus.moneyTag("fee", outcome.cost().fee()));
                    }
                }, null));
    }
}
