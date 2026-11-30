package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.model.BinEntry;
import dev.ninetwofive.claimmarket.model.BinSource;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Moves items between player inventories and the market without ever duplicating or losing them.
 *
 * <p>Items always leave an inventory before the market records them, and leave the market before they
 * enter an inventory. Anything that does not fit, or that cannot be handed over because the player logged
 * out, goes to their collection bin.</p>
 */
public final class ItemTransfers {

    private final TaskScheduler scheduler;
    private final MarketRepository repository;
    private final Clock clock;
    private final Logger logger;

    /**
     * Creates the helper.
     *
     * @param scheduler  the plugin scheduler
     * @param repository the market database
     * @param clock      the clock
     * @param logger     the plugin logger
     */
    public ItemTransfers(@NotNull TaskScheduler scheduler, @NotNull MarketRepository repository,
                         @NotNull Clock clock, @NotNull Logger logger) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Takes the item in the player's main hand if it is still exactly the expected item. Player's thread.
     *
     * @param player   the player
     * @param expected the item they chose
     * @return {@code true} if it was taken
     */
    public boolean takeHeld(@NotNull Player player, @NotNull ItemSnapshot expected) {
        PlayerInventory inventory = player.getInventory();
        ItemStack held = inventory.getItemInMainHand();
        if (held.isEmpty() || !held.equals(expected.toItemStack())) {
            return false;
        }
        inventory.setItemInMainHand(null);
        return true;
    }

    /**
     * Counts the items in a player's inventory that may fill an order for {@code material}. Player's thread.
     *
     * @param player     the player
     * @param material   the material
     * @param plainOnly  whether only items without custom data count
     * @return the count
     */
    public int countMatching(@NotNull Player player, @NotNull Material material, boolean plainOnly) {
        int count = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (matches(item, material, plainOnly)) {
                count += item.getAmount();
            }
        }
        return count;
    }

    /**
     * Removes up to {@code max} matching items from the player's storage slots (not armour or off hand).
     * Player's thread.
     *
     * @param player    the player
     * @param material  the material
     * @param max       the most to take
     * @param plainOnly whether only items without custom data count
     * @return snapshots of what was taken, one per stack, possibly empty
     */
    public @NotNull List<ItemSnapshot> takeMatching(@NotNull Player player, @NotNull Material material, int max,
                                                    boolean plainOnly) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getStorageContents();
        List<ItemSnapshot> taken = new ArrayList<>();
        int left = max;
        for (int slot = 0; slot < contents.length && left > 0; slot++) {
            ItemStack item = contents[slot];
            if (!matches(item, material, plainOnly)) {
                continue;
            }
            int take = Math.min(left, item.getAmount());
            ItemStack part = item.asQuantity(take);
            taken.add(ItemSnapshot.of(part));
            if (take == item.getAmount()) {
                contents[slot] = null;
            } else {
                item.setAmount(item.getAmount() - take);
            }
            left -= take;
        }
        inventory.setStorageContents(contents);
        return taken;
    }

    /**
     * Gives items to a player; whatever does not fit, or everything if they have logged out, goes to their
     * collection bin. Any thread.
     *
     * @param player the player
     * @param items  the items
     * @param source the bin source to record for items that end up in the bin
     * @param ref    the listing or order the items belong to, or {@code null}
     * @return a future with the number of items that went to the bin
     */
    public @NotNull CompletableFuture<Integer> giveOrBin(@NotNull Player player, @NotNull List<ItemSnapshot> items,
                                                         @NotNull BinSource source, @Nullable UUID ref) {
        List<ItemSnapshot> copy = List.copyOf(items);
        if (copy.isEmpty()) {
            return CompletableFuture.completedFuture(0);
        }
        UUID owner = player.getUniqueId();
        return scheduler.supplyAtEntity(player, () -> give(player, copy))
                .exceptionally(error -> copy)
                .thenCompose(leftover -> {
                    if (leftover.isEmpty()) {
                        return CompletableFuture.completedFuture(0);
                    }
                    List<BinEntry> entries = new ArrayList<>(leftover.size());
                    for (ItemSnapshot item : leftover) {
                        entries.add(BinEntry.create(owner, source, item, ref, clock.instant()));
                    }
                    int count = leftover.stream().mapToInt(ItemSnapshot::amount).sum();
                    return repository.addBinEntries(entries).handle((ignored, error) -> {
                        if (error != null) {
                            logger.log(Level.SEVERE, "Could not save " + leftover + " for " + owner
                                    + " to their collection bin; give them back by hand", error);
                        }
                        return count;
                    });
                });
    }

    private static @NotNull List<ItemSnapshot> give(@NotNull Player player, @NotNull List<ItemSnapshot> items) {
        if (!player.isOnline()) {
            return items;
        }
        List<ItemSnapshot> leftover = new ArrayList<>();
        for (ItemSnapshot snapshot : items) {
            Collection<ItemStack> rest = player.getInventory().addItem(snapshot.toItemStack()).values();
            for (ItemStack item : rest) {
                if (!item.isEmpty()) {
                    leftover.add(ItemSnapshot.of(item));
                }
            }
        }
        return leftover;
    }

    private static boolean matches(@Nullable ItemStack item, @NotNull Material material, boolean plainOnly) {
        if (item == null || item.isEmpty() || item.getType() != material) {
            return false;
        }
        return !plainOnly || item.isSimilar(new ItemStack(material));
    }
}
