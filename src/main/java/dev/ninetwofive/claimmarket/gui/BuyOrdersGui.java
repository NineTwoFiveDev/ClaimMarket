package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.model.BinSource;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.BuyOrderStatus;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.service.TradeService;
import dev.ninetwofive.claimmarket.storage.OrderQuery;
import dev.ninetwofive.claimmarket.storage.Page;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * The buy order board: open orders, best paying first. Click an order to deliver matching items from your
 * inventory and be paid at once; shift-click one of your own to cancel it and get the unspent money back.
 *
 * <p>Items are taken from the inventory before the delivery is saved and handed back if it does not go
 * through, so an item can never be both delivered and kept.</p>
 */
public final class BuyOrdersGui extends PagedMenu<BuyOrder> {

    private boolean mineOnly;

    /**
     * Creates the board.
     *
     * @param menus    the menu services
     * @param viewer   the player
     * @param mineOnly whether to show only the viewer's own orders
     */
    public BuyOrdersGui(@NotNull MenuService menus, @NotNull Player viewer, boolean mineOnly) {
        super(menus, viewer);
        this.mineOnly = mineOnly;
    }

    @Override
    protected @NotNull CompletableFuture<Page<BuyOrder>> load(int offset, int limit) {
        OrderQuery query = new OrderQuery(null, mineOnly ? viewer.getUniqueId() : null,
                OrderQuery.Sort.UNIT_PRICE_HIGH, offset, limit);
        return menus.repository().orders(query, menus.clock().instant());
    }

    @Override
    protected @NotNull Component title() {
        return menus.messages().component("gui.buy-orders.title", pagePlaceholders());
    }

    @Override
    protected @NotNull Button entry(@NotNull BuyOrder order) {
        boolean own = order.buyerId().equals(viewer.getUniqueId());
        TagResolver tags = TagResolver.resolver(
                Placeholder.unparsed("buyer", order.buyerName()),
                menus.moneyTag("unit-price", order.unitPrice()),
                Placeholder.unparsed("filled", Integer.toString(order.delivered())),
                Placeholder.unparsed("amount", Integer.toString(order.quantity())),
                Placeholder.unparsed("remaining", Integer.toString(order.remaining())));
        boolean admin = viewer.hasPermission(MenuService.ADMIN_REMOVE);
        List<Component> lore = new ArrayList<>(menus.messages().lines(
                own ? "gui.buy-orders.own-order-lore" : "gui.buy-orders.order-lore", tags));
        if (admin) {
            lore.addAll(menus.messages().lines("gui.admin-remove-lore"));
        }
        ItemStack icon = Icons.icon(order.material(), Component.translatable(order.material().translationKey()),
                lore);
        icon.setAmount(Math.max(1, Math.min(order.remaining(), icon.getMaxStackSize())));
        return new Button(icon, click -> {
            if (admin && (click == ClickType.DROP || click == ClickType.CONTROL_DROP)) {
                adminRemove(order);
            } else if (own) {
                if (click.isShiftClick()) {
                    cancel(order);
                }
            } else {
                deliver(order);
            }
        });
    }

    @Override
    protected void drawControls(int row) {
        set(slot(row, 3), new Button(Icons.icon(Material.GOLD_INGOT,
                menus.messages().component("gui.controls.auction-house")), click -> menus.openAuctionHouse(viewer)));
        set(slot(row, 4), new Button(Icons.icon(Material.BARRIER, menus.messages().component("gui.controls.close")),
                click -> viewer.closeInventory()));
        set(slot(row, 5), new Button(Icons.icon(mineOnly ? Material.CHEST : Material.WRITABLE_BOOK,
                menus.messages().component(mineOnly ? "gui.controls.back" : "gui.controls.my-orders")), click -> {
                    mineOnly = !mineOnly;
                    goTo(0);
                }));
        set(slot(row, 6), new Button(Icons.icon(Material.CHEST_MINECART,
                menus.messages().component("gui.controls.collection-bin")),
                click -> menus.openCollectionBin(viewer)));
    }

    private void adminRemove(@NotNull BuyOrder order) {
        await(menus.repository().closeOrder(order.id(), BuyOrderStatus.REMOVED, null, menus.clock().instant()),
                closure -> {
                    if (closure.isPresent()) {
                        menus.traded(viewer.getUniqueId(), order.buyerId());
                        menus.send(viewer, "admin.order-removed", Placeholder.unparsed("buyer", order.buyerName()),
                                menus.moneyTag("total", closure.get().refund()));
                    } else {
                        menus.send(viewer, "orders.already-filled");
                    }
                    reload();
                });
    }

    private void cancel(@NotNull BuyOrder order) {
        await(menus.trades().cancelOrder(viewer.getUniqueId(), order.id()), closure -> {
            if (closure.isPresent()) {
                menus.traded(viewer.getUniqueId(), null);
                menus.send(viewer, "orders.cancelled", menus.moneyTag("total", closure.get().refund()));
            } else {
                menus.send(viewer, "orders.already-filled");
            }
            reload();
        });
    }

    private void deliver(@NotNull BuyOrder order) {
        if (!viewer.hasPermission(MenuService.ORDERS) || !menus.maySell(viewer)) {
            if (!viewer.hasPermission(MenuService.ORDERS)) {
                menus.send(viewer, "general.no-permission");
            }
            return;
        }
        boolean plainOnly = menus.settings().orders().plainItemsOnly();
        Component itemName = Component.translatable(order.material().translationKey());
        int available = menus.transfers().countMatching(viewer, order.material(), plainOnly);
        if (available == 0 || order.remaining() == 0) {
            menus.send(viewer, "orders.nothing-to-deliver", Placeholder.component("item", itemName));
            return;
        }
        List<ItemSnapshot> taken = menus.transfers().takeMatching(viewer, order.material(),
                Math.min(available, order.remaining()), plainOnly);
        if (taken.isEmpty()) {
            menus.send(viewer, "orders.nothing-to-deliver", Placeholder.component("item", itemName));
            return;
        }
        int units = taken.stream().mapToInt(ItemSnapshot::amount).sum();
        await(menus.trades().deliver(viewer.getUniqueId(), viewer.getName(), order, taken), outcome -> {
            if (outcome.status() == TradeService.Status.OK && outcome.earnings() != null) {
                menus.traded(viewer.getUniqueId(), order.buyerId());
                menus.send(viewer, "orders.filled-by-you", Placeholder.unparsed("amount", Integer.toString(units)),
                        Placeholder.component("item", itemName), Placeholder.unparsed("buyer", order.buyerName()),
                        menus.moneyTag("total", outcome.earnings().net()),
                        menus.moneyTag("tax", outcome.earnings().tax()));
            } else {
                menus.transfers().giveOrBin(viewer, taken, BinSource.RETURNED, order.id()).thenAccept(binned -> {
                    if (binned > 0) {
                        menus.scheduler().runAtEntity(viewer, () -> menus.send(viewer, "general.inventory-full"),
                                null);
                    }
                });
                Feedback.failure(menus, viewer, Feedback.Area.ORDERS, outcome.status(), order.unitPrice(), 0);
            }
            reload();
        });
    }
}
