package dev.ninetwofive.claimmarket.placeholder;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.util.PermissionLimits;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * PlaceholderAPI placeholders. Only loaded when PlaceholderAPI is enabled.
 *
 * <ul>
 *     <li>{@code %claimmarket_listings%}: the player's active listings</li>
 *     <li>{@code %claimmarket_listings_max%}: their listing limit from config and permissions</li>
 *     <li>{@code %claimmarket_orders%}: their active buy orders</li>
 *     <li>{@code %claimmarket_orders_max%}: their buy order limit</li>
 *     <li>{@code %claimmarket_bin%}: entries waiting in their collection bin</li>
 * </ul>
 *
 * <p>Counts come from {@link MarketStatsCache} and can be up to 30 seconds old, so placeholders never
 * wait for the database.</p>
 */
public final class MarketExpansion extends PlaceholderExpansion {

    private final Plugin plugin;
    private final MarketStatsCache cache;
    private final Supplier<MarketSettings> settings;

    /**
     * Creates the expansion.
     *
     * @param plugin   the plugin
     * @param cache    the counts cache
     * @param settings supplies the current settings
     */
    public MarketExpansion(@NotNull Plugin plugin, @NotNull MarketStatsCache cache,
                           @NotNull Supplier<MarketSettings> settings) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public @NotNull String getIdentifier() {
        return "claimmarket";
    }

    @Override
    public @NotNull String getAuthor() {
        List<String> authors = plugin.getPluginMeta().getAuthors();
        return authors.isEmpty() ? "NineTwoFiveDev" : String.join(", ", authors);
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        // Survive /papi reload; the plugin unregisters it on disable.
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, @NotNull String params) {
        if (player == null) {
            return "";
        }
        MarketStatsCache.Stats stats = cache.get(player.getUniqueId());
        return switch (params.toLowerCase(Locale.ROOT)) {
            case "listings" -> Integer.toString(stats.listings());
            case "orders" -> Integer.toString(stats.orders());
            case "bin" -> Integer.toString(stats.binItems());
            case "listings_max" -> limit(player, "claimmarket.listings", settings.get().auction().maxListings());
            case "orders_max" -> limit(player, "claimmarket.orders", settings.get().orders().maxOrders());
            default -> null;
        };
    }

    private static @NotNull String limit(@NotNull OfflinePlayer player, @NotNull String key, int configured) {
        int limit = player instanceof Player online ? PermissionLimits.limit(online, key, configured)
                : PermissionLimits.offlineLimit(player.getUniqueId(), key, configured);
        return limit == Integer.MAX_VALUE ? "∞" : Integer.toString(limit);
    }
}
