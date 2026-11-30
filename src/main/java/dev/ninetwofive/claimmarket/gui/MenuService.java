package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.ClaimMarketPlugin;
import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.config.MessageService;
import dev.ninetwofive.claimmarket.hook.claimme.ClaimPerks;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import dev.ninetwofive.claimmarket.service.Cooldowns;
import dev.ninetwofive.claimmarket.service.TradeService;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import dev.ninetwofive.claimmarket.util.Durations;
import dev.ninetwofive.claimmarket.util.PermissionLimits;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Everything the market menus share: the plugin's services, message and money formatting, sounds,
 * claim checks, cooldowns, and the entry points that open each menu.
 */
public final class MenuService {

    /** Lets a player skip listing and order cooldowns. */
    public static final String BYPASS_COOLDOWN = "claimmarket.bypass.cooldown";
    /** Lets a player skip listing and order fees. */
    public static final String BYPASS_FEES = "claimmarket.bypass.fees";
    /** Lets a player ignore the ClaimMe "stand in a claim" rules. */
    public static final String BYPASS_CLAIM = "claimmarket.bypass.claim";
    /** Lets a player list items. */
    public static final String SELL = "claimmarket.sell";
    /** Lets a player create and fill buy orders. */
    public static final String ORDERS = "claimmarket.orders";

    private final ClaimMarketPlugin plugin;
    private final TradeService trades;
    private final ItemTransfers transfers;
    private final ChatPrompts prompts;
    private final Clock clock;
    private final Cooldowns listingCooldowns;
    private final Cooldowns orderCooldowns;

    /**
     * Creates the menu services.
     *
     * @param plugin    the plugin
     * @param trades    the trade service
     * @param transfers the inventory helper
     * @param prompts   chat prompts
     * @param clock     the clock
     */
    public MenuService(@NotNull ClaimMarketPlugin plugin, @NotNull TradeService trades,
                       @NotNull ItemTransfers transfers, @NotNull ChatPrompts prompts, @NotNull Clock clock) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.trades = Objects.requireNonNull(trades, "trades");
        this.transfers = Objects.requireNonNull(transfers, "transfers");
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.listingCooldowns = new Cooldowns(clock);
        this.orderCooldowns = new Cooldowns(clock);
    }

    // ================================================================== entry points

    /**
     * Opens the auction house, after the feature and claim checks. Any thread.
     *
     * @param player the player
     */
    public void openAuctionHouse(@NotNull Player player) {
        scheduler().runAtEntity(player, () -> {
            if (!settings().auction().enabled()) {
                send(player, "general.feature-disabled");
            } else if (mayOpen(player)) {
                new AuctionHouseGui(this, player).open();
            }
        }, null);
    }

    /**
     * Opens the sell menu for the item in the player's main hand. Any thread.
     *
     * @param player the player
     * @param price  a price typed with the command, or {@code null} to ask in the menu
     */
    public void openCreateListing(@NotNull Player player, @Nullable BigDecimal price) {
        scheduler().runAtEntity(player, () -> {
            if (!settings().auction().enabled()) {
                send(player, "general.feature-disabled");
                return;
            }
            if (!player.hasPermission(SELL)) {
                send(player, "general.no-permission");
                return;
            }
            if (!maySell(player)) {
                return;
            }
            CreateListingGui.forHeldItem(this, player, price).ifPresent(Menu::open);
        }, null);
    }

    /**
     * Opens the buy orders board. Any thread.
     *
     * @param player the player
     */
    public void openBuyOrders(@NotNull Player player) {
        scheduler().runAtEntity(player, () -> {
            if (!settings().orders().enabled()) {
                send(player, "general.feature-disabled");
            } else if (!player.hasPermission(ORDERS)) {
                send(player, "general.no-permission");
            } else if (mayOpen(player)) {
                new BuyOrdersGui(this, player, false).open();
            }
        }, null);
    }

    /**
     * Opens the collection bin. Not subject to claim rules, so players can always get their items back.
     * Any thread.
     *
     * @param player the player
     */
    public void openCollectionBin(@NotNull Player player) {
        new CollectionBinGui(this, player).open();
    }

    // ================================================================== claim rules and limits

    /**
     * Evaluates ClaimMe rules and perks where the player stands. Player's thread.
     *
     * @param player the player
     * @return the context; players with the claim bypass may always open and sell
     */
    public @NotNull ClaimPerks.Context perks(@NotNull Player player) {
        Location at = player.getLocation();
        ClaimPerks.Context context = plugin.claimPerks().evaluate(player.getUniqueId(), at.getWorld().getUID(),
                at.getBlockX() >> 4, at.getBlockZ() >> 4);
        if (player.hasPermission(BYPASS_CLAIM)) {
            return new ClaimPerks.Context(context.standing(), context.ownedChunks(), true, true,
                    context.taxDiscount(), context.bonusListings());
        }
        return context;
    }

    /**
     * Checks the "stand in a claim to open" rule and tells the player if it fails. Player's thread.
     *
     * @param player the player
     * @return {@code true} if they may open the market here
     */
    public boolean mayOpen(@NotNull Player player) {
        if (perks(player).mayOpen()) {
            return true;
        }
        send(player, "claimme.need-claim-to-open");
        return false;
    }

    /**
     * Checks the "stand in your claim to sell" rule and tells the player if it fails. Player's thread.
     *
     * @param player the player
     * @return {@code true} if they may sell here
     */
    public boolean maySell(@NotNull Player player) {
        if (perks(player).maySell()) {
            return true;
        }
        send(player, "claimme.need-claim-to-sell");
        return false;
    }

    /**
     * Returns how many listings the player may have: the configured limit or their best
     * {@code claimmarket.listings.<n>} permission, plus ClaimMe bonus slots.
     *
     * @param player the player
     * @param perks  their claim context
     * @return the limit
     */
    public int listingLimit(@NotNull Player player, @NotNull ClaimPerks.Context perks) {
        int base = PermissionLimits.highest(player, "claimmarket.listings.", settings().auction().maxListings());
        long total = (long) base + Math.max(0, perks.bonusListings());
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /**
     * Returns how many buy orders the player may have.
     *
     * @param player the player
     * @return the limit
     */
    public int orderLimit(@NotNull Player player) {
        return PermissionLimits.highest(player, "claimmarket.orders.", settings().orders().maxOrders());
    }

    /**
     * Starts the listing cooldown, telling the player if they are still on it.
     *
     * @param player the player
     * @return {@code true} if they may list now
     */
    public boolean tryListingCooldown(@NotNull Player player) {
        return tryCooldown(player, listingCooldowns, settings().auction().listingCooldown());
    }

    /**
     * Starts the order cooldown, telling the player if they are still on it.
     *
     * @param player the player
     * @return {@code true} if they may create an order now
     */
    public boolean tryOrderCooldown(@NotNull Player player) {
        return tryCooldown(player, orderCooldowns, settings().orders().orderCooldown());
    }

    /**
     * Ends a player's listing cooldown because the listing did not go through.
     *
     * @param player the player
     */
    public void clearListingCooldown(@NotNull Player player) {
        listingCooldowns.clear(player.getUniqueId());
    }

    /**
     * Ends a player's order cooldown because the order did not go through.
     *
     * @param player the player
     */
    public void clearOrderCooldown(@NotNull Player player) {
        orderCooldowns.clear(player.getUniqueId());
    }

    /** Drops expired cooldown entries. */
    public void pruneCooldowns() {
        listingCooldowns.prune();
        orderCooldowns.prune();
    }

    private boolean tryCooldown(@NotNull Player player, @NotNull Cooldowns cooldowns, @NotNull Duration length) {
        if (player.hasPermission(BYPASS_COOLDOWN)) {
            return true;
        }
        Optional<Duration> left = cooldowns.tryStart(player.getUniqueId(), length);
        if (left.isEmpty()) {
            return true;
        }
        Duration rounded = Duration.ofSeconds(Math.max(1, (left.get().toMillis() + 999) / 1000));
        send(player, "general.on-cooldown", Placeholder.unparsed("time", Durations.format(rounded)));
        return false;
    }

    // ================================================================== formatting and feedback

    /**
     * Sends a message, from the player's thread.
     *
     * @param player    the player
     * @param key       the message key
     * @param resolvers placeholders
     */
    public void send(@NotNull Player player, @NotNull String key, @NotNull TagResolver... resolvers) {
        messages().send(player, key, resolvers);
    }

    /**
     * Formats money with the economy plugin's format.
     *
     * @param amount the amount
     * @return the text
     */
    public @NotNull String money(@NotNull BigDecimal amount) {
        return plugin.escrow().economy().format(amount);
    }

    /**
     * Returns a placeholder for an amount of money.
     *
     * @param name   the placeholder name
     * @param amount the amount
     * @return the placeholder
     */
    public @NotNull TagResolver moneyTag(@NotNull String name, @NotNull BigDecimal amount) {
        return Placeholder.unparsed(name, money(amount));
    }

    /**
     * Returns {@code <item>} and {@code <amount>} placeholders for an item.
     *
     * @param item the item
     * @return the placeholders
     */
    public @NotNull TagResolver itemTags(@NotNull ItemSnapshot item) {
        return TagResolver.resolver(Placeholder.unparsed("item", item.plainName()),
                Placeholder.unparsed("amount", Integer.toString(item.amount())));
    }

    /**
     * Plays the menu click sound, if one is configured.
     *
     * @param player the player
     */
    public void playClick(@NotNull Player player) {
        play(player, settings().gui().clickSound());
    }

    /**
     * Plays the page turn sound, if one is configured.
     *
     * @param player the player
     */
    public void playPage(@NotNull Player player) {
        play(player, settings().gui().pageSound());
    }

    private static void play(@NotNull Player player, @Nullable Key sound) {
        if (sound != null) {
            player.playSound(Sound.sound(sound, Sound.Source.MASTER, 1.0f, 1.0f), Sound.Emitter.self());
        }
    }

    // ================================================================== services

    /** @return the plugin scheduler */
    public @NotNull TaskScheduler scheduler() {
        return plugin.scheduler();
    }

    /** @return the plugin logger */
    public @NotNull Logger logger() {
        return plugin.getLogger();
    }

    /** @return the current settings */
    public @NotNull MarketSettings settings() {
        return plugin.configManager().settings();
    }

    /** @return the current messages */
    public @NotNull MessageService messages() {
        return plugin.configManager().messages();
    }

    /** @return the market database */
    public @NotNull MarketRepository repository() {
        return plugin.repository();
    }

    /** @return the trade service */
    public @NotNull TradeService trades() {
        return trades;
    }

    /** @return the inventory helper */
    public @NotNull ItemTransfers transfers() {
        return transfers;
    }

    /** @return the chat prompts */
    public @NotNull ChatPrompts prompts() {
        return prompts;
    }

    /** @return the clock */
    public @NotNull Clock clock() {
        return clock;
    }
}
