package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.config.MarketCategory;
import dev.ninetwofive.claimmarket.model.BinSource;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.service.TradeService;
import dev.ninetwofive.claimmarket.storage.ListingQuery;
import dev.ninetwofive.claimmarket.storage.Page;
import dev.ninetwofive.claimmarket.util.Durations;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The auction house: every active listing, with category tabs, sorting, search and paging.
 *
 * <p>Click a listing to buy it (with a confirmation above the configured price), or shift-click one of
 * your own to cancel it. A purchase charges the price the buyer saw; if the listing sold or changed in the
 * meantime, nothing is charged.</p>
 */
public final class AuctionHouseGui extends PagedMenu<Listing> {

    private static final ListingQuery.Sort[] SORTS = ListingQuery.Sort.values();

    private int categoryIndex;
    private int sortIndex;
    private @Nullable String search;
    private boolean mineOnly;

    /**
     * Creates the menu on the "all" tab, newest first.
     *
     * @param menus  the menu services
     * @param viewer the player
     */
    public AuctionHouseGui(@NotNull MenuService menus, @NotNull Player viewer) {
        super(menus, viewer);
    }

    /**
     * Shows only the viewer's own listings. Call before {@link #open()}.
     *
     * @return this menu
     */
    public @NotNull AuctionHouseGui mineOnly() {
        this.mineOnly = true;
        return this;
    }

    /**
     * Starts with a search. Call before {@link #open()}.
     *
     * @param text the search text
     * @return this menu
     */
    public @NotNull AuctionHouseGui search(@Nullable String text) {
        this.search = text == null || text.isBlank() ? null : text.strip();
        return this;
    }

    private @NotNull List<String> categoryKeys() {
        List<String> keys = new ArrayList<>();
        keys.add(MarketCategory.ALL_KEY);
        for (MarketCategory category : menus.settings().auction().categories().list()) {
            keys.add(category.key());
        }
        return keys;
    }

    private @NotNull String categoryKey() {
        List<String> keys = categoryKeys();
        return keys.get(Math.floorMod(categoryIndex, keys.size()));
    }

    private @NotNull Component categoryName(@NotNull String key) {
        String messageKey = "gui.categories." + key;
        return menus.messages().has(messageKey) ? menus.messages().component(messageKey) : Component.text(key);
    }

    private @NotNull ListingQuery.Sort sort() {
        return SORTS[Math.floorMod(sortIndex, SORTS.length)];
    }

    @Override
    protected @NotNull CompletableFuture<Page<Listing>> load(int offset, int limit) {
        String category = categoryKey();
        ListingQuery query = new ListingQuery(category.equals(MarketCategory.ALL_KEY) ? null : category, search,
                mineOnly ? viewer.getUniqueId() : null, sort(), offset, limit);
        return menus.repository().listings(query, menus.clock().instant());
    }

    @Override
    protected @NotNull Component title() {
        return menus.messages().component("gui.auction-house.title", pagePlaceholders(),
                Placeholder.component("category", categoryName(categoryKey())));
    }

    @Override
    protected @NotNull Button entry(@NotNull Listing listing) {
        Instant now = menus.clock().instant();
        Duration left = listing.timeLeft(now);
        TagResolver tags = TagResolver.resolver(
                Placeholder.unparsed("seller", listing.sellerName()),
                menus.moneyTag("price", listing.price()),
                Placeholder.unparsed("time-left", Durations.format(left.isNegative() ? Duration.ZERO : left)));
        boolean own = listing.sellerId().equals(viewer.getUniqueId());
        boolean admin = viewer.hasPermission(MenuService.ADMIN_REMOVE);
        List<Component> lore = new ArrayList<>(menus.messages().lines(
                own ? "gui.auction-house.own-listing-lore" : "gui.auction-house.listing-lore", tags));
        if (admin) {
            lore.addAll(menus.messages().lines("gui.admin-remove-lore"));
        }
        ItemStack icon = Icons.withLore(listing.item().toItemStack(), lore);
        return new Button(icon, click -> {
            if (admin && (click == ClickType.DROP || click == ClickType.CONTROL_DROP)) {
                adminRemove(listing);
            } else if (own) {
                if (click.isShiftClick()) {
                    cancel(listing);
                }
            } else {
                startPurchase(listing, icon);
            }
        });
    }

    @Override
    protected void drawControls(int row) {
        List<String> keys = categoryKeys();
        String key = categoryKey();
        Material categoryIcon = menus.settings().auction().categories().byKey(key)
                .map(MarketCategory::icon).orElse(Material.COMPASS);
        set(slot(row, 1), new Button(Icons.icon(categoryIcon, menus.messages().component("gui.controls.category",
                Placeholder.component("category", categoryName(key)))), click -> {
                    categoryIndex = Math.floorMod(categoryIndex + (click.isRightClick() ? -1 : 1), keys.size());
                    goTo(0);
                }));
        String sortKey = "gui.sort." + sort().name().toLowerCase(Locale.ROOT).replace('_', '-');
        set(slot(row, 2), new Button(Icons.icon(Material.HOPPER, menus.messages().component("gui.controls.sort",
                Placeholder.component("sort", menus.messages().component(sortKey)))), click -> {
                    sortIndex = Math.floorMod(sortIndex + (click.isRightClick() ? -1 : 1), SORTS.length);
                    goTo(0);
                }));
        Component searchLabel = search == null
                ? menus.messages().component("gui.controls.search")
                : menus.messages().component("gui.controls.search-active", Placeholder.unparsed("query", search));
        set(slot(row, 3), new Button(Icons.icon(Material.OAK_SIGN, searchLabel), this::searchClicked));
        set(slot(row, 4), new Button(Icons.icon(Material.BARRIER, menus.messages().component("gui.controls.close")),
                click -> viewer.closeInventory()));
        set(slot(row, 5), new Button(Icons.icon(mineOnly ? Material.CHEST : Material.ENDER_CHEST,
                menus.messages().component(mineOnly ? "gui.controls.back" : "gui.controls.my-listings")), click -> {
                    mineOnly = !mineOnly;
                    goTo(0);
                }));
        set(slot(row, 6), new Button(Icons.icon(Material.CHEST_MINECART,
                menus.messages().component("gui.controls.collection-bin")),
                click -> menus.openCollectionBin(viewer)));
        if (menus.settings().orders().enabled() && viewer.hasPermission(MenuService.ORDERS)) {
            set(slot(row, 7), new Button(Icons.icon(Material.WRITABLE_BOOK,
                    menus.messages().component("gui.controls.buy-orders")), click -> menus.openBuyOrders(viewer)));
        }
    }

    private void searchClicked(@NotNull ClickType click) {
        if (click.isRightClick() && search != null) {
            search = null;
            goTo(0);
            return;
        }
        viewer.closeInventory();
        menus.send(viewer, "gui.controls.search-prompt");
        menus.prompts().ask(viewer, text -> {
            search(text);
            setPage(0);
            open();
        }, this::open);
    }

    // ================================================================== actions

    private void cancel(@NotNull Listing listing) {
        await(menus.trades().cancelListing(viewer.getUniqueId(), listing.id()), cancelled -> {
            if (cancelled.isPresent()) {
                menus.traded(viewer.getUniqueId(), null);
                menus.send(viewer, "auction.cancelled", menus.itemTags(listing.item()));
            } else {
                menus.send(viewer, "auction.already-sold");
            }
            reload();
        });
    }

    private void adminRemove(@NotNull Listing listing) {
        await(menus.repository().removeListing(listing.id(), menus.clock().instant()), removed -> {
            if (removed.isPresent()) {
                menus.traded(viewer.getUniqueId(), listing.sellerId());
                menus.send(viewer, "admin.listing-removed", menus.itemTags(listing.item()),
                        Placeholder.unparsed("seller", listing.sellerName()));
            } else {
                menus.send(viewer, "auction.already-sold");
            }
            reload();
        });
    }

    private void startPurchase(@NotNull Listing listing, @NotNull ItemStack icon) {
        BigDecimal threshold = menus.settings().auction().confirmPurchaseAbove();
        if (threshold.signum() == 0 || listing.price().compareTo(threshold) >= 0) {
            new ConfirmGui(menus, viewer, icon, () -> purchase(listing, true), this::open).open();
        } else {
            purchase(listing, false);
        }
    }

    /**
     * Buys a listing, then shows the auction house again: reopened if the purchase came from the
     * confirmation menu, refreshed in place otherwise.
     */
    private void purchase(@NotNull Listing listing, boolean reopen) {
        await(menus.trades().buy(viewer.getUniqueId(), viewer.getName(), listing), outcome -> {
            if (outcome.status() != TradeService.Status.OK) {
                Feedback.failure(menus, viewer, Feedback.Area.AUCTION, outcome.status(), listing.price(), 0);
                afterPurchase(reopen);
                return;
            }
            menus.traded(viewer.getUniqueId(), listing.sellerId());
            menus.send(viewer, "auction.purchased", menus.itemTags(listing.item()),
                    Placeholder.unparsed("seller", listing.sellerName()), menus.moneyTag("price", listing.price()));
            if (outcome.binEntry() != null) {
                handOver(outcome.binEntry(), listing);
            }
            afterPurchase(reopen);
        });
    }

    private void afterPurchase(boolean reopen) {
        if (reopen) {
            open();
        } else {
            reload();
        }
    }

    /**
     * Moves the bought item from the buyer's collection bin into their inventory. If it does not fit it
     * goes back to the bin.
     */
    private void handOver(@NotNull UUID entryId, @NotNull Listing listing) {
        CompletableFuture<Integer> binned = menus.repository().takeBinEntry(entryId, viewer.getUniqueId())
                .thenCompose(entry -> entry
                        .map(e -> menus.transfers().giveOrBin(viewer, List.of(e.item()), BinSource.PURCHASE,
                                listing.id()))
                        .orElseGet(() -> CompletableFuture.completedFuture(0)));
        binned.whenComplete((count, error) -> {
            if (error != null) {
                menus.logger().log(Level.WARNING, "Could not hand a bought item to " + viewer.getName()
                        + "; it stays in their collection bin", error);
            } else if (count > 0) {
                menus.scheduler().runAtEntity(viewer, () -> menus.send(viewer, "general.inventory-full"), null);
            }
        });
    }
}
