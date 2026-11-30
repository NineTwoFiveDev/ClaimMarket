package dev.ninetwofive.claimmarket.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds menu icons. Names and lore are shown without Minecraft's default italics unless the message asks
 * for them.
 */
public final class Icons {

    private Icons() {
    }

    /**
     * Creates an icon.
     *
     * @param material the item type
     * @param name     the display name
     * @param lore     lore lines
     * @return the item
     */
    public static @NotNull ItemStack icon(@NotNull Material material, @NotNull Component name,
                                          @NotNull List<Component> lore) {
        Objects.requireNonNull(material, "material");
        ItemStack item = new ItemStack(material.isItem() && !material.isAir() ? material : Material.PAPER);
        item.editMeta(meta -> {
            meta.displayName(plain(name));
            meta.lore(plain(lore));
            meta.addItemFlags(ItemFlag.values());
        });
        return item;
    }

    /**
     * Creates an icon with a name and no lore.
     *
     * @param material the item type
     * @param name     the display name
     * @return the item
     */
    public static @NotNull ItemStack icon(@NotNull Material material, @NotNull Component name) {
        return icon(material, name, List.of());
    }

    /**
     * Creates the blank filler used in empty control slots.
     *
     * @param material the filler material
     * @return the item
     */
    public static @NotNull ItemStack filler(@NotNull Material material) {
        ItemStack item = new ItemStack(material.isItem() && !material.isAir() ? material : Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(meta -> meta.setHideTooltip(true));
        return item;
    }

    /**
     * Returns a copy of a traded item with extra lore lines below its own.
     *
     * @param item  the item
     * @param extra lines to add
     * @return the decorated copy
     */
    public static @NotNull ItemStack withLore(@NotNull ItemStack item, @NotNull List<Component> extra) {
        ItemStack copy = item.clone();
        copy.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            @Nullable List<Component> existing = meta.lore();
            if (existing != null) {
                lore.addAll(existing);
            }
            lore.addAll(plain(extra));
            meta.lore(lore);
        });
        return copy;
    }

    private static @NotNull Component plain(@NotNull Component component) {
        return component.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static @NotNull List<Component> plain(@NotNull List<Component> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (Component line : lines) {
            out.add(plain(line));
        }
        return out;
    }
}
