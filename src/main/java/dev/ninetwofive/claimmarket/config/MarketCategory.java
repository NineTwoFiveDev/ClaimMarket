package dev.ninetwofive.claimmarket.config;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * One auction house category tab from {@code auction-house.categories}. The built-in {@link #ALL_KEY} tab
 * shows every item and is not part of the configured list.
 *
 * <p>The config rules (materials, name fragments, "every block", "every food") are resolved into a fixed
 * set of materials once, when the config loads, so sorting a listing into its tab is a set lookup.</p>
 *
 * @param key            the config key, also used for the {@code gui.categories.<key>} display name
 * @param icon           the tab icon
 * @param rules          every item material this category's rules match
 * @param everythingElse whether this category catches items no other category matched
 */
public record MarketCategory(@NotNull String key, @NotNull Material icon, @NotNull Set<Material> rules,
                             boolean everythingElse) {

    /** The key of the built-in tab that shows every listing. */
    public static final String ALL_KEY = "all";

    private static final Pattern KEY = Pattern.compile("[a-z0-9_\\-]{1,32}");

    /** Validates and copies the record components. */
    public MarketCategory {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(icon, "icon");
        if (!isValidKey(key)) {
            throw new IllegalArgumentException("Invalid category key: " + key);
        }
        rules = Set.copyOf(rules);
    }

    /**
     * Returns whether this category's own rules match a material. "Everything else" is not considered here;
     * {@link Categories#categoryOf(Material)} applies it after every other category.
     *
     * @param material the item material
     * @return {@code true} if the material matches
     */
    public boolean matches(@NotNull Material material) {
        return rules.contains(Objects.requireNonNull(material, "material"));
    }

    static @NotNull MarketCategory read(@NotNull SettingsReader category, @NotNull String key,
                                        @NotNull MaterialInfo info) {
        Set<Material> listed = category.materialSet("materials");
        List<String> fragments = category.stringList("contains", List.of()).stream()
                .map(s -> s.trim().toUpperCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .toList();
        boolean blocks = category.bool("block-items", false);
        boolean edible = category.bool("edible", false);

        Set<Material> rules = EnumSet.noneOf(Material.class);
        rules.addAll(listed);
        if (!fragments.isEmpty() || blocks || edible) {
            for (Material material : Material.values()) {
                if (!info.isItem(material)) {
                    continue;
                }
                if ((blocks && info.isBlock(material)) || (edible && info.isEdible(material))
                        || containsAny(material.name(), fragments)) {
                    rules.add(material);
                }
            }
        }
        return new MarketCategory(key, category.material("icon", Material.CHEST), rules,
                category.bool("everything-else", false));
    }

    /**
     * Returns whether a string is usable as a category key.
     *
     * @param key the candidate
     * @return {@code true} if valid
     */
    static boolean isValidKey(@NotNull String key) {
        return KEY.matcher(key).matches() && !key.equals(ALL_KEY);
    }

    private static boolean containsAny(@NotNull String name, @NotNull List<String> fragments) {
        for (String fragment : fragments) {
            if (name.contains(fragment)) {
                return true;
            }
        }
        return false;
    }
}
