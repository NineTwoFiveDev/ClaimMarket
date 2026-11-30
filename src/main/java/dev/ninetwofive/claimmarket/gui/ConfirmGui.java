package dev.ninetwofive.claimmarket.gui;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * A yes/no menu shown before an expensive action. Each answer runs at most once.
 */
public final class ConfirmGui extends Menu {

    private final ItemStack preview;
    private final Runnable onYes;
    private final Runnable onNo;
    private boolean answered;

    /**
     * Creates the menu.
     *
     * @param menus   the menu services
     * @param viewer  the player
     * @param preview the item shown between the buttons
     * @param onYes   runs on the player's thread when they confirm
     * @param onNo    runs on the player's thread when they decline
     */
    public ConfirmGui(@NotNull MenuService menus, @NotNull Player viewer, @NotNull ItemStack preview,
                      @NotNull Runnable onYes, @NotNull Runnable onNo) {
        super(menus, viewer);
        this.preview = Objects.requireNonNull(preview, "preview").clone();
        this.onYes = Objects.requireNonNull(onYes, "onYes");
        this.onNo = Objects.requireNonNull(onNo, "onNo");
    }

    @Override
    protected @NotNull Component title() {
        return menus.messages().component("gui.confirm.title");
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    protected void draw() {
        set(slot(1, 4), preview);
        set(slot(1, 2), new Button(Icons.icon(Material.LIME_CONCRETE, menus.messages().component("gui.confirm.yes")),
                click -> answer(onYes)));
        set(slot(1, 6), new Button(Icons.icon(Material.RED_CONCRETE, menus.messages().component("gui.confirm.no")),
                click -> answer(onNo)));
        for (int row = 0; row < rows(); row++) {
            fillRow(row);
        }
    }

    private void answer(@NotNull Runnable choice) {
        if (answered) {
            return;
        }
        answered = true;
        choice.run();
    }
}
