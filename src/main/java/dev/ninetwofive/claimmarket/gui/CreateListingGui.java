package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.config.AuctionSettings;
import dev.ninetwofive.claimmarket.economy.MarketPricing;
import dev.ninetwofive.claimmarket.hook.claimme.ClaimPerks;
import dev.ninetwofive.claimmarket.model.BinSource;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.Money;
import dev.ninetwofive.claimmarket.service.TradeService;
import dev.ninetwofive.claimmarket.util.Durations;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The sell menu for the item in the player's main hand: set a price, pick a duration, review the fee and
 * tax, and confirm.
 *
 * <p>The item stays in the player's hand until they confirm. On confirm it must still be exactly the same
 * item; it is then taken from the hand before the listing is saved, and handed back (or put in the
 * collection bin) if the listing does not go through. An item can never be both listed and kept.</p>
 */
public final class CreateListingGui extends Menu {

    private final ItemSnapshot item;
    private @Nullable BigDecimal price;
    private int durationIndex;

    private CreateListingGui(@NotNull MenuService menus, @NotNull Player viewer, @NotNull ItemSnapshot item,
                             @Nullable BigDecimal price) {
        super(menus, viewer);
        this.item = Objects.requireNonNull(item, "item");
        this.price = price;
    }

    /**
     * Builds the menu for what the player holds, or tells them why it cannot be sold. Player's thread.
     *
     * @param menus  the menu services
     * @param player the player
     * @param price    a price typed with the command, or {@code null}
     * @param duration a duration typed with the command, or {@code null}; must be one of the configured ones
     * @return the menu, or empty if the held item cannot be sold
     */
    static @NotNull Optional<CreateListingGui> forHeldItem(@NotNull MenuService menus, @NotNull Player player,
                                                           @Nullable BigDecimal price, @Nullable Duration duration) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.isEmpty()) {
            menus.send(player, "auction.hold-item");
            return Optional.empty();
        }
        AuctionSettings.Blacklist blacklist = menus.settings().auction().blacklist();
        ItemSnapshot snapshot = ItemSnapshot.of(held);
        if (blacklist.materials().contains(held.getType()) || blacklist.isNameBlocked(snapshot.plainName())) {
            menus.send(player, "auction.item-blacklisted");
            return Optional.empty();
        }
        if (blacklist.damagedItems() && held.getItemMeta() instanceof Damageable damageable
                && damageable.hasDamage() && damageable.getDamage() > 0) {
            menus.send(player, "auction.item-damaged");
            return Optional.empty();
        }
        if (price != null && !checkPrice(menus, player, price)) {
            price = null;
        }
        CreateListingGui menu = new CreateListingGui(menus, player, snapshot, price);
        if (duration != null) {
            menu.durationIndex = Math.max(0, menus.settings().auction().durations().indexOf(duration));
        }
        return Optional.of(menu);
    }

    private static boolean checkPrice(@NotNull MenuService menus, @NotNull Player player, @NotNull BigDecimal price) {
        MarketPricing.PriceCheck check = new MarketPricing(menus.settings()).checkListingPrice(price);
        TradeService.Status status = switch (check) {
            case OK -> TradeService.Status.OK;
            case TOO_LOW -> TradeService.Status.PRICE_TOO_LOW;
            case TOO_HIGH -> TradeService.Status.PRICE_TOO_HIGH;
            case TOO_PRECISE -> TradeService.Status.INVALID_PRICE;
        };
        Feedback.failure(menus, player, Feedback.Area.AUCTION, status, price, 0);
        return status == TradeService.Status.OK;
    }

    private @NotNull Duration duration() {
        List<Duration> durations = menus.settings().auction().durations();
        return durations.get(Math.floorMod(durationIndex, durations.size()));
    }

    @Override
    protected @NotNull Component title() {
        return menus.messages().component("gui.create-listing.title");
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    protected void draw() {
        ClaimPerks.Context perks = menus.perks(viewer);
        MarketPricing pricing = new MarketPricing(menus.settings());
        BigDecimal fee = price == null || viewer.hasPermission(MenuService.BYPASS_FEES)
                ? BigDecimal.ZERO : pricing.listingFee(price);
        BigDecimal taxPercent = pricing.salesTaxPercent(perks.taxDiscount());
        TagResolver summary = TagResolver.resolver(
                Placeholder.unparsed("price", price == null ? "-" : menus.money(price)),
                Placeholder.unparsed("duration", Durations.format(duration())),
                menus.moneyTag("fee", fee),
                Placeholder.unparsed("tax", taxPercent.stripTrailingZeros().toPlainString() + "%"));
        List<Component> summaryLore = menus.messages().lines("gui.create-listing.summary-lore", summary);

        set(slot(1, 4), item.toItemStack());
        set(slot(1, 2), new Button(Icons.icon(Material.GOLD_INGOT,
                menus.messages().component("gui.create-listing.set-price"), summaryLore), click -> askPrice()));
        set(slot(1, 6), new Button(Icons.icon(Material.CLOCK, menus.messages().component(
                "gui.create-listing.set-duration", Placeholder.unparsed("duration", Durations.format(duration())))),
                click -> {
                    durationIndex += click.isRightClick() ? -1 : 1;
                    show();
                }));
        set(slot(2, 4), new Button(Icons.icon(price == null ? Material.GRAY_CONCRETE : Material.LIME_CONCRETE,
                menus.messages().component("gui.create-listing.confirm"), summaryLore), click -> confirm()));
        set(slot(2, 0), new Button(Icons.icon(Material.BARRIER, menus.messages().component("gui.controls.close")),
                click -> viewer.closeInventory()));
        for (int row = 0; row < rows(); row++) {
            fillRow(row);
        }
    }

    private void askPrice() {
        viewer.closeInventory();
        menus.send(viewer, "gui.create-listing.price-prompt");
        menus.prompts().ask(viewer, text -> {
            Optional<BigDecimal> parsed = Money.parse(text, menus.settings().decimalPlaces());
            if (parsed.isEmpty()) {
                menus.send(viewer, "general.invalid-number", Placeholder.unparsed("input", text));
            } else if (checkPrice(menus, viewer, parsed.get())) {
                price = parsed.get();
            }
            open();
        }, this::open);
    }

    private void confirm() {
        BigDecimal chosen = price;
        if (chosen == null) {
            askPrice();
            return;
        }
        if (!menus.maySell(viewer) || !menus.tryListingCooldown(viewer)) {
            return;
        }
        ClaimPerks.Context perks = menus.perks(viewer);
        int limit = menus.listingLimit(viewer, perks);
        if (!menus.transfers().takeHeld(viewer, item)) {
            menus.clearListingCooldown(viewer);
            menus.send(viewer, "auction.hold-item");
            viewer.closeInventory();
            return;
        }
        Duration duration = duration();
        boolean chargeFee = !viewer.hasPermission(MenuService.BYPASS_FEES);
        await(menus.trades().createListing(viewer.getUniqueId(), viewer.getName(), item, chosen, duration, limit,
                perks.taxDiscount(), chargeFee), outcome -> {
                    if (outcome.status() == TradeService.Status.OK && outcome.listing() != null) {
                        listed(outcome.listing(), outcome.fee(), duration, perks);
                        menus.traded(viewer.getUniqueId(), null);
                        return;
                    }
                    giveBack();
                    menus.clearListingCooldown(viewer);
                    Feedback.failure(menus, viewer, Feedback.Area.AUCTION, outcome.status(), outcome.fee(), limit);
                    viewer.closeInventory();
                });
    }

    private void listed(@NotNull Listing listing, @NotNull BigDecimal fee, @NotNull Duration duration,
                        @NotNull ClaimPerks.Context perks) {
        menus.send(viewer, "auction.listed", menus.itemTags(item), menus.moneyTag("price", listing.price()),
                Placeholder.unparsed("duration", Durations.format(duration)));
        if (fee.signum() > 0) {
            menus.send(viewer, "auction.listing-fee-paid", menus.moneyTag("fee", fee));
        }
        if (perks.taxDiscount().signum() > 0) {
            menus.send(viewer, "claimme.tax-discount-applied", Placeholder.unparsed("discount",
                    perks.taxDiscount().stripTrailingZeros().toPlainString() + "%"));
        }
        if (menus.settings().auction().broadcastNewListings()) {
            menus.messages().render("auction.broadcast", menus.itemTags(item),
                    Placeholder.unparsed("seller", viewer.getName()), menus.moneyTag("price", listing.price()))
                    .ifPresent(message -> viewer.getServer().broadcast(message));
        }
        viewer.closeInventory();
    }

    private void giveBack() {
        menus.transfers().giveOrBin(viewer, List.of(item), BinSource.RETURNED, null).thenAccept(binned -> {
            if (binned > 0) {
                menus.scheduler().runAtEntity(viewer, () -> menus.send(viewer, "general.inventory-full"), null);
            }
        });
    }
}
