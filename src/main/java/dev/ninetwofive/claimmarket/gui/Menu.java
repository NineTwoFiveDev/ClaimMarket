package dev.ninetwofive.claimmarket.gui;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A chest menu shown to one player.
 *
 * <p>Every method that touches the inventory runs on the viewer's own thread (their region thread on
 * Folia, the main thread on Paper); {@link #open()} and {@link #await} hop there through the plugin's
 * scheduler. Players can never move items into or out of a menu: {@link MenuListener} cancels every click
 * and drag, and hands clicks on the menu's own slots to its buttons.</p>
 *
 * <p>While a menu waits for the database or economy, it is <em>busy</em> and ignores clicks, so a purchase
 * cannot be sent twice however fast the player clicks.</p>
 */
public abstract class Menu implements InventoryHolder {

    /** The shared menu services. */
    protected final MenuService menus;
    /** The player viewing this menu. */
    protected final Player viewer;

    private final Map<Integer, Button> buttons = new HashMap<>();
    private @Nullable Inventory inventory;
    private @Nullable Component shownTitle;
    private volatile boolean busy;
    private boolean openRequested;

    /**
     * Creates a menu.
     *
     * @param menus  the shared menu services
     * @param viewer the player it is for
     */
    protected Menu(@NotNull MenuService menus, @NotNull Player viewer) {
        this.menus = Objects.requireNonNull(menus, "menus");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
    }

    /**
     * Returns the menu title for its current state.
     *
     * @return the title
     */
    protected abstract @NotNull Component title();

    /**
     * Returns the number of rows, 1-6.
     *
     * @return the rows
     */
    protected abstract int rows();

    /**
     * Fills the menu for its current state using {@link #set}. Runs on the viewer's thread.
     */
    protected abstract void draw();

    /**
     * Called on the viewer's thread right before the menu is first shown. Menus that load data start
     * loading here and call {@link #show()} when it arrives. The default shows the menu at once.
     */
    protected void start() {
        show();
    }

    /**
     * Opens the menu for the viewer, from any thread.
     */
    public final void open() {
        menus.scheduler().runAtEntity(viewer, this::startSafely, null);
    }

    private void startSafely() {
        openRequested = true;
        try {
            start();
        } catch (RuntimeException e) {
            menus.logger().log(Level.SEVERE, "Could not open " + getClass().getSimpleName() + " for "
                    + viewer.getName(), e);
        }
    }

    /**
     * Draws the menu and makes sure the viewer sees it. If the title is unchanged and the menu is already
     * open, the contents are redrawn in place so the player's cursor does not jump. Viewer's thread only.
     */
    protected final void show() {
        openRequested = false;
        Component title = title();
        Inventory current = inventory;
        if (current != null && isViewing() && title.equals(shownTitle)) {
            buttons.clear();
            current.clear();
            draw();
            return;
        }
        Inventory created = Bukkit.createInventory(this, rows() * 9, title);
        this.inventory = created;
        this.shownTitle = title;
        buttons.clear();
        draw();
        viewer.openInventory(created);
    }

    /**
     * Returns, once, whether {@link #open()} was called since the menu was last shown. Menus that load
     * data before showing use it to tell an explicit open from a background refresh. Viewer's thread only.
     *
     * @return {@code true} if the menu should be shown even though the viewer is not looking at it
     */
    protected final boolean takeOpenRequest() {
        boolean requested = openRequested;
        openRequested = false;
        return requested;
    }

    /**
     * Redraws the menu only if the viewer is still looking at it. Use after background work, so a player
     * who closed the menu or moved on is not pulled back in. Viewer's thread only.
     */
    protected final void refresh() {
        if (isViewing()) {
            show();
        }
    }

    /**
     * Returns whether this menu is the viewer's open inventory. Viewer's thread only.
     *
     * @return {@code true} if open
     */
    protected final boolean isViewing() {
        Inventory current = inventory;
        return current != null && viewer.getOpenInventory().getTopInventory() == current;
    }

    /**
     * Puts a button in a slot. Only valid inside {@link #draw()}.
     *
     * @param slot   the slot
     * @param button the button
     */
    protected final void set(int slot, @NotNull Button button) {
        Inventory current = Objects.requireNonNull(inventory, "set() outside draw()");
        if (slot < 0 || slot >= current.getSize()) {
            throw new IllegalArgumentException("Slot " + slot + " is outside a " + current.getSize() + "-slot menu");
        }
        buttons.put(slot, button);
        current.setItem(slot, button.icon());
    }

    /**
     * Puts a non-clickable item in a slot. Only valid inside {@link #draw()}.
     *
     * @param slot the slot
     * @param item the item
     */
    protected final void set(int slot, @NotNull ItemStack item) {
        set(slot, Button.display(item));
    }

    /**
     * Fills every empty slot of one row with the filler item. Only valid inside {@link #draw()}.
     *
     * @param row the row, from 0
     */
    protected final void fillRow(int row) {
        ItemStack filler = Icons.filler(menus.settings().gui().filler());
        for (int slot = row * 9; slot < row * 9 + 9; slot++) {
            if (!buttons.containsKey(slot)) {
                set(slot, filler);
            }
        }
    }

    /**
     * Runs background work with the menu locked against clicks, then continues on the viewer's thread.
     * A failure is logged and reported to the player with the storage error message.
     *
     * @param future the background work
     * @param then   what to do with the result, on the viewer's thread
     * @param <T>    the result type
     */
    protected final <T> void await(@NotNull CompletableFuture<T> future, @NotNull Consumer<T> then) {
        busy = true;
        future.whenComplete((value, error) -> menus.scheduler().runAtEntity(viewer, () -> {
            busy = false;
            if (error != null) {
                menus.logger().log(Level.WARNING, "A market menu action failed for " + viewer.getName(), error);
                menus.send(viewer, "general.storage-error");
                return;
            }
            try {
                then.accept(value);
            } catch (RuntimeException e) {
                menus.logger().log(Level.SEVERE, "A market menu failed to update for " + viewer.getName(), e);
            }
        }, () -> busy = false));
    }

    /**
     * Returns whether the menu is waiting for background work.
     *
     * @return {@code true} while busy
     */
    public final boolean isBusy() {
        return busy;
    }

    /**
     * Handles a click on one of the menu's own slots. Called by {@link MenuListener} on the viewer's thread
     * after the click guard.
     *
     * @param slot  the raw slot
     * @param click the click type
     */
    final void click(int slot, @NotNull ClickType click) {
        Button button = buttons.get(slot);
        if (button != null && button.action() != Button.NOTHING) {
            menus.playClick(viewer);
            button.action().onClick(click);
        }
    }

    /**
     * Called when the viewer closes this menu, or opens another one over it. Viewer's thread.
     */
    protected void closed() {
    }

    /** Delivers the close callback; package-private so only the listener calls it. */
    final void notifyClosed() {
        closed();
    }

    @Override
    public final @NotNull Inventory getInventory() {
        Inventory current = inventory;
        if (current == null) {
            throw new IllegalStateException("The menu has not been shown yet");
        }
        return current;
    }

    /**
     * Returns the slot index of a row and column.
     *
     * @param row    row from 0
     * @param column column 0-8
     * @return the slot
     */
    protected static int slot(int row, int column) {
        return row * 9 + column;
    }
}
