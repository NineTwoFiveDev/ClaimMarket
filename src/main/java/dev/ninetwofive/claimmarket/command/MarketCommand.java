package dev.ninetwofive.claimmarket.command;

import dev.ninetwofive.claimmarket.ClaimMarketPlugin;
import java.util.List;
import java.util.Objects;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * {@code /market}: opens the market hub with the auction house, buy orders and collection bin.
 */
public final class MarketCommand implements TabExecutor {

    private final ClaimMarketPlugin plugin;

    /**
     * Creates the command handler.
     *
     * @param plugin the plugin
     */
    public MarketCommand(@NotNull ClaimMarketPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        if (sender instanceof Player player) {
            plugin.menus().openMarket(player);
        } else {
            plugin.configManager().messages().send(sender, "general.players-only");
        }
        return true;
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
