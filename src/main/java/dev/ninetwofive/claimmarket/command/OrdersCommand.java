package dev.ninetwofive.claimmarket.command;

import dev.ninetwofive.claimmarket.ClaimMarketPlugin;
import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.config.MessageService;
import dev.ninetwofive.claimmarket.config.OrderSettings;
import dev.ninetwofive.claimmarket.economy.MarketPricing;
import dev.ninetwofive.claimmarket.util.Durations;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@code /orders}: opens the buy order board, {@code mine} for your own orders, or
 * {@code create <item|hand> <amount> <price-each> [duration]}.
 */
public final class OrdersCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("create", "mine");
    private static final int MAX_MATERIAL_SUGGESTIONS = 50;

    private final ClaimMarketPlugin plugin;

    /**
     * Creates the command handler.
     *
     * @param plugin the plugin
     */
    public OrdersCommand(@NotNull ClaimMarketPlugin plugin) {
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
        if (args.length == 0) {
            plugin.menus().openBuyOrders(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "mine", "my" -> plugin.menus().openBuyOrders(player, true);
            case "create", "new" -> create(player, label, args);
            default -> messages.send(player, "general.unknown-subcommand", Placeholder.unparsed("usage",
                    "/" + label + " [create <item> <amount> <price-each> [duration]|mine]"));
        }
        return true;
    }

    private void create(@NotNull Player player, @NotNull String label, @NotNull String[] args) {
        MessageService messages = plugin.configManager().messages();
        MarketSettings settings = plugin.configManager().settings();
        OrderSettings orders = settings.orders();
        if (args.length < 4 || args.length > 5) {
            messages.send(player, "general.usage", Placeholder.unparsed("usage",
                    "/" + label + " create <item|hand> <amount> <price-each> [duration]"));
            return;
        }
        Material material = material(player, args[1]);
        if (material == null || orders.blacklist().contains(material)) {
            messages.send(player, "orders.item-blacklisted");
            return;
        }
        Optional<Integer> quantity = CommandInput.positiveInt(messages, player, args[2]);
        if (quantity.isEmpty()) {
            return;
        }
        if (quantity.get() > orders.maxQuantity()) {
            messages.send(player, "orders.quantity-invalid",
                    Placeholder.unparsed("max", Integer.toString(orders.maxQuantity())));
            return;
        }
        Optional<BigDecimal> unitPrice = CommandInput.money(messages, player, args[3], settings.decimalPlaces());
        if (unitPrice.isEmpty()) {
            return;
        }
        MarketPricing.PriceCheck check = new MarketPricing(settings).checkUnitPrice(unitPrice.get());
        switch (check) {
            case OK -> {
            }
            case TOO_LOW -> {
                messages.send(player, "orders.price-too-low", Placeholder.unparsed("unit-price",
                        plugin.escrow().economy().format(orders.minUnitPrice())));
                return;
            }
            case TOO_HIGH -> {
                messages.send(player, "orders.price-too-high", Placeholder.unparsed("unit-price",
                        plugin.escrow().economy().format(orders.maxUnitPrice())));
                return;
            }
            case TOO_PRECISE -> {
                messages.send(player, "general.invalid-number", Placeholder.unparsed("input", args[3]));
                return;
            }
        }
        Duration duration = orders.defaultDuration();
        if (args.length == 5) {
            Optional<Duration> parsed = CommandInput.duration(messages, player, args[4], orders.durations());
            if (parsed.isEmpty()) {
                return;
            }
            duration = parsed.get();
        }
        plugin.menus().createOrder(player, material, quantity.get(), unitPrice.get(), duration);
    }

    /**
     * Resolves {@code hand} to the held item's material, or a material name such as {@code oak_log}.
     */
    private static @Nullable Material material(@NotNull Player player, @NotNull String raw) {
        if (raw.equalsIgnoreCase("hand")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            return held.isEmpty() ? null : held.getType();
        }
        Material material = Material.matchMaterial(raw);
        return material == null || !material.isItem() || material.isAir() ? null : material;
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return CommandInput.matching(SUBCOMMANDS, args[0]);
        }
        if (!args[0].equalsIgnoreCase("create")) {
            return List.of();
        }
        OrderSettings orders = plugin.configManager().settings().orders();
        return switch (args.length) {
            case 2 -> materials(args[1], orders);
            case 3 -> CommandInput.matching(List.of("1", "16", "32", "64", "128", "256"), args[2]);
            case 5 -> CommandInput.matching(orders.durations().stream().map(Durations::format).toList(), args[4]);
            default -> List.of();
        };
    }

    private static @NotNull List<String> materials(@NotNull String typed, @NotNull OrderSettings orders) {
        String lower = typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if ("hand".startsWith(lower)) {
            out.add("hand");
        }
        for (Material material : Material.values()) {
            if (out.size() >= MAX_MATERIAL_SUGGESTIONS) {
                break;
            }
            if (material.isLegacy() || !material.isItem() || material.isAir()
                    || orders.blacklist().contains(material)) {
                continue;
            }
            String name = material.name().toLowerCase(Locale.ROOT);
            if (name.startsWith(lower)) {
                out.add(name);
            }
        }
        return out;
    }
}
