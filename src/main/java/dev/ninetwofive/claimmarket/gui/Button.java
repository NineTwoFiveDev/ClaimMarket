package dev.ninetwofive.claimmarket.gui;

import java.util.Objects;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * An item in a menu slot and what clicking it does.
 *
 * @param icon   the item shown
 * @param action what a click does; runs on the viewer's thread
 */
public record Button(@NotNull ItemStack icon, @NotNull Action action) {

    /** A slot that shows an item and does nothing when clicked. */
    public static final Action NOTHING = click -> { };

    /** Validates the record components. */
    public Button {
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(action, "action");
    }

    /**
     * Creates a button that only displays an item.
     *
     * @param icon the item
     * @return the button
     */
    public static @NotNull Button display(@NotNull ItemStack icon) {
        return new Button(icon, NOTHING);
    }

    /** What happens when a button is clicked. */
    @FunctionalInterface
    public interface Action {
        /**
         * Handles a click.
         *
         * @param click how the player clicked
         */
        void onClick(@NotNull ClickType click);
    }
}
