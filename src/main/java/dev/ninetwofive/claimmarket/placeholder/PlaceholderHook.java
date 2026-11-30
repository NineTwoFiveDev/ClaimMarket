package dev.ninetwofive.claimmarket.placeholder;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import java.util.Optional;
import java.util.function.Supplier;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Registers {@link MarketExpansion}. This is the only class the plugin calls that touches PlaceholderAPI
 * types, and it is only loaded after checking that PlaceholderAPI is enabled.
 */
public final class PlaceholderHook {

    private PlaceholderHook() {
    }

    /**
     * Registers the expansion.
     *
     * @param plugin   the plugin
     * @param stats    the counts cache
     * @param settings supplies the current settings
     * @return a task that unregisters it, or empty if PlaceholderAPI refused it
     */
    public static @NotNull Optional<Runnable> register(@NotNull Plugin plugin, @NotNull MarketStatsCache stats,
                                                       @NotNull Supplier<MarketSettings> settings) {
        MarketExpansion expansion = new MarketExpansion(plugin, stats, settings);
        return expansion.register() ? Optional.of(expansion::unregister) : Optional.empty();
    }
}
