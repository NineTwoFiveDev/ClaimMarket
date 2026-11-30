package dev.ninetwofive.claimmarket.command;

import dev.ninetwofive.claimmarket.ClaimMarketPlugin;
import dev.ninetwofive.claimmarket.config.MessageService;
import dev.ninetwofive.claimmarket.gui.MenuService;
import dev.ninetwofive.claimmarket.util.Durations;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * {@code /ah}: opens the auction house, or {@code sell}, {@code search}, {@code listings} and {@code bin}.
 */
public final class AuctionCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("sell", "search", "listings", "bin");

    private final ClaimMarketPlugin plugin;

    /**
     * Creates the command handler.
     *
     * @param plugin the plugin
     */
    public AuctionCommand(@NotNull ClaimMarketPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        MessageService messages = plugin.configManager().messages();
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.players-only");
            return true;
        }
        MenuService menus = plugin.menus();
        if (args.length == 0) {
            menus.openAuctionHouse(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "sell" -> sell(player, label, args);
            case "search" -> {
                if (args.length < 2) {
                    usage(messages, player, "/" + label + " search <text>");
                } else {
                    menus.openAuctionHouse(player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)), false);
                }
            }
            case "listings", "mine" -> menus.openAuctionHouse(player, null, true);
            case "bin", "collect" -> menus.openCollectionBin(player);
            default -> messages.send(player, "general.unknown-subcommand",
                    Placeholder.unparsed("usage", "/" + label + " [sell <price> [duration]|search <text>|listings|bin]"));
        }
        return true;
    }

    private void sell(@NotNull Player player, @NotNull String label, @NotNull String[] args) {
        MessageService messages = plugin.configManager().messages();
        if (args.length > 3) {
            usage(messages, player, "/" + label + " sell [price] [duration]");
            return;
        }
        BigDecimal price = null;
        if (args.length >= 2) {
            Optional<BigDecimal> parsed = CommandInput.money(messages, player, args[1],
                    plugin.configManager().settings().decimalPlaces());
            if (parsed.isEmpty()) {
                return;
            }
            price = parsed.get();
        }
        Duration duration = null;
        if (args.length == 3) {
            Optional<Duration> parsed = CommandInput.duration(messages, player, args[2],
                    plugin.configManager().settings().auction().durations());
            if (parsed.isEmpty()) {
                return;
            }
            duration = parsed.get();
        }
        plugin.menus().openCreateListing(player, price, duration);
    }

    private static void usage(@NotNull MessageService messages, @NotNull CommandSender sender, @NotNull String usage) {
        messages.send(sender, "general.usage", Placeholder.unparsed("usage", usage));
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return CommandInput.matching(SUBCOMMANDS, args[0]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("sell")) {
            return CommandInput.matching(plugin.configManager().settings().auction().durations().stream()
                    .map(Durations::format).toList(), args[2]);
        }
        return List.of();
    }
}
