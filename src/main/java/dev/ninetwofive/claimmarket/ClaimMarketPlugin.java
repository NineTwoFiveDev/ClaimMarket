package dev.ninetwofive.claimmarket;

import dev.ninetwofive.claimmarket.command.AdminCommand;
import dev.ninetwofive.claimmarket.command.AuctionCommand;
import dev.ninetwofive.claimmarket.command.MarketCommand;
import dev.ninetwofive.claimmarket.command.OrdersCommand;
import dev.ninetwofive.claimmarket.config.ConfigException;
import dev.ninetwofive.claimmarket.config.ConfigManager;
import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.config.StorageSettings;
import dev.ninetwofive.claimmarket.economy.EconomyGateway;
import dev.ninetwofive.claimmarket.economy.EconomyGateways;
import dev.ninetwofive.claimmarket.economy.EscrowService;
import dev.ninetwofive.claimmarket.economy.MarketPricing;
import dev.ninetwofive.claimmarket.hook.claimme.ClaimHook;
import dev.ninetwofive.claimmarket.hook.claimme.ClaimHooks;
import dev.ninetwofive.claimmarket.hook.claimme.ClaimPerks;
import dev.ninetwofive.claimmarket.hook.permissions.PermissionsHook;
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import dev.ninetwofive.claimmarket.gui.ChatPrompts;
import dev.ninetwofive.claimmarket.gui.ClickGuard;
import dev.ninetwofive.claimmarket.gui.ItemTransfers;
import dev.ninetwofive.claimmarket.gui.Menu;
import dev.ninetwofive.claimmarket.gui.MenuListener;
import dev.ninetwofive.claimmarket.gui.MenuService;
import dev.ninetwofive.claimmarket.listener.JoinListener;
import dev.ninetwofive.claimmarket.notification.NotificationService;
import dev.ninetwofive.claimmarket.placeholder.PlaceholderHook;
import dev.ninetwofive.claimmarket.placeholder.MarketStatsCache;
import dev.ninetwofive.claimmarket.service.MarketMaintenance;
import dev.ninetwofive.claimmarket.service.PayoutProcessor;
import dev.ninetwofive.claimmarket.service.TradeService;
import dev.ninetwofive.claimmarket.storage.MarketRepositories;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import dev.ninetwofive.claimmarket.storage.StorageException;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * ClaimMarket entry point.
 *
 * <p>Wires up configuration, messages, the platform scheduler, the economy and escrow service, and the
 * ClaimMe hook. Later phases add the database, menus and player commands on top of these.</p>
 */
public final class ClaimMarketPlugin extends JavaPlugin {

    private static final long NOTICE_POLL_SECONDS = 30L;

    private @Nullable TaskScheduler scheduler;
    private @Nullable ConfigManager configManager;
    private @Nullable StorageSettings storageSettings;
    private @Nullable EscrowService escrow;
    private @Nullable ClaimHook claimHook;
    private @Nullable MarketRepository repository;
    private @Nullable PayoutProcessor payouts;
    private @Nullable MarketMaintenance maintenance;
    private @Nullable TradeService trades;
    private @Nullable MenuService menus;
    private @Nullable Runnable unregisterPlaceholders;

    @Override
    public void onEnable() {
        ConfigManager config = new ConfigManager(this);
        try {
            config.load();
        } catch (ConfigException e) {
            getLogger().log(Level.SEVERE, e.getMessage() + ". Fix the file (or delete it to regenerate it) and restart.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.configManager = config;
        // Storage settings are read once: switching databases needs a restart, not a reload.
        this.storageSettings = config.settings().storage();
        this.scheduler = TaskScheduler.create(this);

        MarketSettings settings = config.settings();
        EconomyGateway economy = EconomyGateways.create(this, settings.locale(), settings.decimalPlaces());
        this.escrow = new EscrowService(economy, getLogger());
        if (!economy.isAvailable()) {
            getLogger().warning("No economy found. Install NineTwoFiveBanking to enable trading; "
                    + "players can still browse.");
        }
        this.claimHook = ClaimHooks.create(this);

        if (!openDatabase()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        this.payouts = new PayoutProcessor(repository, escrow, getLogger());
        this.maintenance = new MarketMaintenance(repository, payouts, () -> configManager().settings(),
                Clock.systemUTC(), getLogger());
        maintenance.start(scheduler);

        Clock clock = Clock.systemUTC();
        this.trades = new TradeService(repository, escrow, payouts, () -> configManager().settings(), clock,
                getLogger());
        ChatPrompts prompts = new ChatPrompts(scheduler);
        MarketStatsCache stats = new MarketStatsCache(repository);
        NotificationService notifications = new NotificationService(getServer(), scheduler, repository,
                () -> configManager().settings(), () -> configManager().messages(),
                amount -> escrow().economy().format(amount), getLogger());
        this.menus = new MenuService(this, trades, new ItemTransfers(scheduler, repository, clock, getLogger()),
                prompts, clock, notifications, stats);
        getServer().getPluginManager().registerEvents(new MenuListener(menus, new ClickGuard()), this);
        getServer().getPluginManager().registerEvents(prompts, this);
        getServer().getPluginManager().registerEvents(new JoinListener(notifications, stats), this);
        // Notices written by the expiry sweep or by other servers sharing the database.
        scheduler.runAsyncTimer(notifications::pollOnline, NOTICE_POLL_SECONDS, NOTICE_POLL_SECONDS, TimeUnit.SECONDS);
        registerPlaceholders(stats);
        MenuService activeMenus = menus;
        scheduler.runAsyncTimer(activeMenus::pruneCooldowns, 5L, 5L, TimeUnit.MINUTES);

        registerCommand("claimmarketadmin", new AdminCommand(this));
        registerCommand("auctionhouse", new AuctionCommand(this));
        registerCommand("market", new MarketCommand(this));
        registerCommand("orders", new OrdersCommand(this));

        getLogger().info("Running on " + scheduler.platform().displayName()
                + " with " + storageSettings.type().configName() + " storage, economy "
                + economy.providerName() + ", claims " + claimHook.describe() + ".");
    }

    /**
     * Connects to the configured database and brings its tables up to date. Startup waits for this, so
     * no player can trade before the market is ready.
     *
     * @return {@code true} on success; on failure the reason is logged
     */
    private boolean openDatabase() {
        MarketRepository opened;
        try {
            opened = MarketRepositories.create(storageSettings(), getDataFolder().toPath(), getLogger());
        } catch (StorageException e) {
            getLogger().log(Level.SEVERE, e.getMessage() + ". Check the storage section of config.yml.", e);
            return false;
        }
        try {
            opened.initialize().join();
        } catch (CompletionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            getLogger().log(Level.SEVERE, "Could not prepare the database tables: " + cause.getMessage(), cause);
            opened.close();
            return false;
        }
        this.repository = opened;
        return true;
    }

    @Override
    public void onDisable() {
        closeOpenMenus();
        PermissionsHook.clearCache();
        Runnable unregister = unregisterPlaceholders;
        if (unregister != null) {
            unregister.run();
            unregisterPlaceholders = null;
        }
        MarketMaintenance activeMaintenance = maintenance;
        if (activeMaintenance != null) {
            activeMaintenance.stop();
        }
        maintenance = null;
        menus = null;
        trades = null;
        payouts = null;
        TaskScheduler active = scheduler;
        if (active != null) {
            active.shutdown();
        }
        scheduler = null;
        // Last, so refunds and payouts queued by the shutdown above are still paid.
        EscrowService activeEscrow = escrow;
        if (activeEscrow != null) {
            activeEscrow.close();
        }
        escrow = null;
        // After the escrow service, whose final refunds may still be writing payout rows.
        MarketRepository activeRepository = repository;
        if (activeRepository != null) {
            activeRepository.close();
        }
        repository = null;
    }

    /**
     * Registers the PlaceholderAPI expansion when PlaceholderAPI is installed and placeholders are on. The
     * expansion class is only loaded in that case, so ClaimMarket runs without PlaceholderAPI.
     */
    private void registerPlaceholders(@NotNull MarketStatsCache stats) {
        if (!configManager().settings().placeholderApi()
                || !getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return;
        }
        Optional<Runnable> registered = PlaceholderHook.register(this, stats, () -> configManager().settings());
        if (registered.isPresent()) {
            this.unregisterPlaceholders = registered.get();
            getLogger().info("Registered PlaceholderAPI placeholders (%claimmarket_...%).");
        } else {
            getLogger().warning("PlaceholderAPI refused the %claimmarket_...% placeholders.");
        }
    }

    /**
     * Closes every ClaimMarket menu still open. Once the plugin's listeners are gone nothing would stop a
     * player taking the display items out of a menu, so they must not stay open.
     */
    private void closeOpenMenus() {
        for (Player player : getServer().getOnlinePlayers()) {
            try {
                if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) {
                    player.closeInventory();
                }
            } catch (RuntimeException e) {
                // Folia: this player belongs to another region thread. Folia only disables plugins at
                // shutdown, when every player is being disconnected anyway.
                getLogger().fine("Could not close a market menu for " + player.getName() + ": " + e.getMessage());
            }
        }
    }

    /**
     * Returns the scheduler. Every task ClaimMarket runs goes through it.
     *
     * @return the scheduler
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull TaskScheduler scheduler() {
        return requireEnabled(scheduler, "scheduler");
    }

    /**
     * Returns the configuration manager, which holds the active settings and messages.
     *
     * @return the configuration manager
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ConfigManager configManager() {
        return requireEnabled(configManager, "configuration");
    }

    /**
     * Returns the storage settings the plugin started with. These do not change on reload.
     *
     * @return the startup storage settings
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull StorageSettings storageSettings() {
        return requireEnabled(storageSettings, "storage settings");
    }

    /**
     * Returns the escrow service, through which every payment, payout and refund goes.
     *
     * @return the escrow service
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull EscrowService escrow() {
        return requireEnabled(escrow, "escrow service");
    }

    /**
     * Returns the market database.
     *
     * @return the repository
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull MarketRepository repository() {
        return requireEnabled(repository, "database");
    }

    /**
     * Returns the payout processor, which pays sellers and refunds buyers from the pending payouts table.
     *
     * @return the processor
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull PayoutProcessor payouts() {
        return requireEnabled(payouts, "payout processor");
    }

    /**
     * Returns the trade service, through which every purchase, listing and buy order goes.
     *
     * @return the trade service
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull TradeService trades() {
        return requireEnabled(trades, "trade service");
    }

    /**
     * Returns the menu service, which opens the auction house, buy orders and collection bin.
     *
     * @return the menu service
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull MenuService menus() {
        return requireEnabled(menus, "menus");
    }

    /**
     * Returns the claim plugin hook, {@link ClaimHook#NONE} without ClaimMe.
     *
     * @return the hook
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ClaimHook claimHook() {
        return requireEnabled(claimHook, "claim hook");
    }

    /**
     * Returns the ClaimMe rules and perks for the active settings.
     *
     * @return the perks
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ClaimPerks claimPerks() {
        return new ClaimPerks(claimHook(), configManager().settings().claimMe());
    }

    /**
     * Returns the price, fee and tax calculator for the active settings.
     *
     * @return the calculator
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull MarketPricing pricing() {
        return new MarketPricing(configManager().settings());
    }

    private void registerCommand(@NotNull String name, @NotNull TabExecutor handler) {
        PluginCommand command = Objects.requireNonNull(getCommand(name), () -> "plugin.yml is missing /" + name);
        command.setExecutor(handler);
        command.setTabCompleter(handler);
    }

    private static <T> @NotNull T requireEnabled(@Nullable T value, @NotNull String what) {
        if (value == null) {
            throw new IllegalStateException("ClaimMarket is not enabled, so its " + what + " is unavailable");
        }
        return value;
    }
}
