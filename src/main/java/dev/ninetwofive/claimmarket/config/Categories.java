package dev.ninetwofive.claimmarket.config;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * The configured auction house categories, in order, with a precomputed index from material to the tab it
 * belongs to: the first category whose rules match, else the first "everything else" category.
 */
public final class Categories {

    /** No categories: only the built-in "all" tab is shown. */
    public static final Categories NONE = new Categories(List.of());

    private final List<MarketCategory> list;
    private final Map<Material, MarketCategory> index;
    private final Optional<MarketCategory> fallback;

    /**
     * Builds the index.
     *
     * @param categories the categories, in display order; keys must be unique
     */
    public Categories(@NotNull List<MarketCategory> categories) {
        this.list = List.copyOf(categories);
        long distinct = list.stream().map(MarketCategory::key).distinct().count();
        if (distinct != list.size()) {
            throw new IllegalArgumentException("Category keys must be unique");
        }
        Map<Material, MarketCategory> map = new EnumMap<>(Material.class);
        for (MarketCategory category : list) {
            for (Material material : category.rules()) {
                map.putIfAbsent(material, category);
            }
        }
        this.index = map;
        this.fallback = list.stream().filter(MarketCategory::everythingElse).findFirst();
    }

    /**
     * Returns the categories in display order.
     *
     * @return an immutable list
     */
    public @NotNull List<MarketCategory> list() {
        return list;
    }

    /**
     * Returns the tab an item is shown under.
     *
     * @param material the item material
     * @return the category, or empty if nothing matches and there is no "everything else" category
     */
    public @NotNull Optional<MarketCategory> categoryOf(@NotNull Material material) {
        MarketCategory category = index.get(Objects.requireNonNull(material, "material"));
        return category != null ? Optional.of(category) : fallback;
    }

    /**
     * Looks up a category by key.
     *
     * @param key the config key
     * @return the category, or empty if there is none with that key
     */
    public @NotNull Optional<MarketCategory> byKey(@NotNull String key) {
        Objects.requireNonNull(key, "key");
        return list.stream().filter(c -> c.key().equals(key)).findFirst();
    }

    @Override
    public @NotNull String toString() {
        return "Categories" + list.stream().map(MarketCategory::key).toList();
    }
}
