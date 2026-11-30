package dev.ninetwofive.claimmarket.gui;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.jetbrains.annotations.NotNull;

/**
 * Locks ClaimMarket menus: no item can be moved into, out of or around a menu by any click, shift-click,
 * number key, double-click collect or drag. Clicks on a menu's own slots are passed to its buttons after
 * the click guard, unless the menu is busy.
 */
public final class MenuListener implements Listener {

    private final MenuService menus;
    private final ClickGuard guard;

    /**
     * Creates the listener.
     *
     * @param menus the menu services
     * @param guard the click guard
     */
    public MenuListener(@NotNull MenuService menus, @NotNull ClickGuard guard) {
        this.menus = Objects.requireNonNull(menus, "menus");
        this.guard = Objects.requireNonNull(guard, "guard");
    }

    /**
     * Cancels every click while a menu is open and routes clicks on its slots.
     *
     * @param event the click
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(@NotNull InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Menu menu)) {
            return;
        }
        // Cancel first, whatever happens next: a menu never gives or takes items through clicks.
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() != top) {
            return;
        }
        if (menu.isBusy() || !guard.tryClick(player.getUniqueId(), menus.settings().gui().clickCooldownTicks())) {
            return;
        }
        menu.click(event.getRawSlot(), event.getClick());
    }

    /**
     * Cancels drags that touch a menu.
     *
     * @param event the drag
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(@NotNull InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu) {
            event.setCancelled(true);
        }
    }

    /**
     * Tells a menu it was closed.
     *
     * @param event the close
     */
    @EventHandler
    public void onClose(@NotNull InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu menu) {
            menu.notifyClosed();
        }
    }

    /**
     * Forgets a leaving player's click history.
     *
     * @param event the quit
     */
    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        guard.forget(event.getPlayer().getUniqueId());
    }
}
