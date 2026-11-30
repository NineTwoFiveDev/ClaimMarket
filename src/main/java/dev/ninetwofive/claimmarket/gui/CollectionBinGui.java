package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.model.BinEntry;
import dev.ninetwofive.claimmarket.storage.Page;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * The collection bin: items from expired or cancelled listings, purchases that did not fit, and
 * deliveries to the player's buy orders. Click an item to take it, or collect a whole page at once.
 *
 * <p>Each entry is deleted from the database before the item is handed over, so it can only be collected
 * once; anything that does not fit goes straight back into the bin.</p>
 */
public final class CollectionBinGui extends PagedMenu<BinEntry> {

    /**
     * Creates the menu.
     *
     * @param menus  the menu services
     * @param viewer the player
     */
    public CollectionBinGui(@NotNull MenuService menus, @NotNull Player viewer) {
        super(menus, viewer);
    }

    @Override
    protected @NotNull CompletableFuture<Page<BinEntry>> load(int offset, int limit) {
        return menus.repository().binEntries(viewer.getUniqueId(), offset, limit);
    }

    @Override
    protected @NotNull Component title() {
        return menus.messages().component("gui.collection-bin.title", pagePlaceholders());
    }

    @Override
    protected @NotNull Button entry(@NotNull BinEntry entry) {
        return new Button(entry.item().toItemStack(), click -> collect(List.of(entry)));
    }

    @Override
    protected void drawControls(int row) {
        set(slot(row, 3), new Button(Icons.icon(Material.GOLD_INGOT,
                menus.messages().component("gui.controls.auction-house")), click -> menus.openAuctionHouse(viewer)));
        set(slot(row, 4), new Button(Icons.icon(Material.HOPPER,
                menus.messages().component("gui.collection-bin.collect-all")), click -> collectPage()));
        set(slot(row, 5), new Button(Icons.icon(Material.BARRIER, menus.messages().component("gui.controls.close")),
                click -> viewer.closeInventory()));
    }

    private void collectPage() {
        List<BinEntry> entries = current().items();
        if (entries.isEmpty()) {
            menus.send(viewer, "bin.empty");
            return;
        }
        collect(entries);
    }

    /**
     * Collects entries one at a time, stopping at the first that does not fit completely.
     */
    private void collect(@NotNull List<BinEntry> entries) {
        await(collectFrom(entries, 0, new int[2]), totals -> {
            int collected = totals[0];
            int returned = totals[1];
            menus.traded(viewer.getUniqueId(), null);
            if (collected == 0 && returned == 0) {
                menus.send(viewer, "bin.empty");
            } else if (returned > 0) {
                menus.send(viewer, "bin.partly-collected", Placeholder.unparsed("count", Integer.toString(collected)));
            } else {
                menus.send(viewer, "bin.collected", Placeholder.unparsed("count", Integer.toString(collected)));
            }
            reload();
        });
    }

    /**
     * @param totals running totals: items collected, items that went back to the bin
     */
    private @NotNull CompletableFuture<int[]> collectFrom(@NotNull List<BinEntry> entries, int index,
                                                         int @NotNull [] totals) {
        if (index >= entries.size()) {
            return CompletableFuture.completedFuture(totals);
        }
        BinEntry wanted = entries.get(index);
        return menus.repository().takeBinEntry(wanted.id(), viewer.getUniqueId()).thenCompose(taken -> {
            if (taken.isEmpty()) {
                // Already collected, for example from another server sharing the database.
                return collectFrom(entries, index + 1, totals);
            }
            BinEntry entry = taken.get();
            return menus.transfers().giveOrBin(viewer, List.of(entry.item()), entry.source(), entry.referenceId())
                    .thenCompose(binned -> {
                        totals[0] += entry.item().amount() - binned;
                        totals[1] += binned;
                        return binned > 0 ? CompletableFuture.completedFuture(totals)
                                : collectFrom(entries, index + 1, totals);
                    });
        });
    }
}
