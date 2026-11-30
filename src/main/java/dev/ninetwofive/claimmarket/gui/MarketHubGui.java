package dev.ninetwofive.claimmarket.gui;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code /market} menu: one button for each part of the market.
 */
public final class MarketHubGui extends Menu {

    /**
     * Creates the menu.
     *
     * @param menus  the menu services
     * @param viewer the player
     */
    public MarketHubGui(@NotNull MenuService menus, @NotNull Player viewer) {
        super(menus, viewer);
    }

    @Override
    protected @NotNull Component title() {
        return menus.messages().component("gui.market.title");
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    protected void draw() {
        if (menus.settings().auction().enabled()) {
            set(slot(1, 1), new Button(Icons.icon(Material.GOLD_INGOT,
                    menus.messages().component("gui.controls.auction-house"),
                    menus.messages().lines("gui.market.auction-house-lore")),
                    click -> menus.openAuctionHouse(viewer)));
            set(slot(1, 3), new Button(Icons.icon(Material.ENDER_CHEST,
                    menus.messages().component("gui.controls.my-listings"),
                    menus.messages().lines("gui.market.my-listings-lore")),
                    click -> menus.openAuctionHouse(viewer, null, true)));
        }
        if (menus.settings().orders().enabled() && viewer.hasPermission(MenuService.ORDERS)) {
            set(slot(1, 5), new Button(Icons.icon(Material.WRITABLE_BOOK,
                    menus.messages().component("gui.controls.buy-orders"),
                    menus.messages().lines("gui.market.buy-orders-lore")),
                    click -> menus.openBuyOrders(viewer)));
        }
        set(slot(1, 7), new Button(Icons.icon(Material.CHEST_MINECART,
                menus.messages().component("gui.controls.collection-bin"),
                menus.messages().lines("gui.market.collection-bin-lore")),
                click -> menus.openCollectionBin(viewer)));
        for (int row = 0; row < rows(); row++) {
            fillRow(row);
        }
    }
}
