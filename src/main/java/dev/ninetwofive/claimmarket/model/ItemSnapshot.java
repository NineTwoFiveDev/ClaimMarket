package dev.ninetwofive.claimmarket.model;

import java.util.Arrays;
import java.util.Objects;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

/**
 * An immutable copy of an item stack, as stored in the database.
 *
 * <p>Bukkit {@link ItemStack}s are mutable and must only be touched on the thread that owns the inventory
 * they came from. A snapshot holds Paper's versioned binary form instead, so listings, orders and bin
 * entries can be passed between async database threads and region threads freely. The material, amount
 * and plain-text name are kept alongside for sorting, searching and display without decoding the item.</p>
 *
 * @param material  the item's material
 * @param amount    the stack size, at least 1
 * @param plainName the item's display name as plain text, or the material's name if it has none
 * @param data      Paper's serialised item bytes ({@link ItemStack#serializeAsBytes()})
 */
public record ItemSnapshot(@NotNull Material material, int amount, @NotNull String plainName, byte @NotNull [] data) {

    /** Validates the record components and copies the item bytes. */
    public ItemSnapshot {
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(plainName, "plainName");
        Objects.requireNonNull(data, "data");
        if (amount < 1) {
            throw new IllegalArgumentException("amount must be at least 1: " + amount);
        }
        if (data.length == 0) {
            throw new IllegalArgumentException("item data must not be empty");
        }
        data = data.clone();
    }

    /**
     * Captures an item stack. Call on the thread that owns the inventory the item is in.
     *
     * @param item a non-empty item stack
     * @return the snapshot
     * @throws IllegalArgumentException if the item is air or empty
     */
    public static @NotNull ItemSnapshot of(@NotNull ItemStack item) {
        Objects.requireNonNull(item, "item");
        if (item.isEmpty()) {
            throw new IllegalArgumentException("Cannot snapshot an empty item");
        }
        String name = item.getType().name();
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            net.kyori.adventure.text.Component displayName = meta.displayName();
            if (displayName != null) {
                name = PlainTextComponentSerializer.plainText().serialize(displayName);
            }
        }
        return new ItemSnapshot(item.getType(), item.getAmount(), name, item.serializeAsBytes());
    }

    /**
     * Decodes a fresh, independent item stack. Item data from older Minecraft versions is upgraded by
     * the server.
     *
     * @return a new item stack each call
     */
    public @NotNull ItemStack toItemStack() {
        return ItemStack.deserializeBytes(data);
    }

    /**
     * Returns a copy of the serialised item bytes.
     *
     * @return the bytes
     */
    @Override
    public byte @NotNull [] data() {
        return data.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ItemSnapshot that
                && material == that.material
                && amount == that.amount
                && plainName.equals(that.plainName)
                && Arrays.equals(data, that.data);
    }

    @Override
    public int hashCode() {
        return Objects.hash(material, amount, plainName, Arrays.hashCode(data));
    }

    @Override
    public @NotNull String toString() {
        return "ItemSnapshot[" + amount + "x " + material + " '" + plainName + "', " + data.length + " bytes]";
    }
}
