package dev.ninetwofive.claimmarket;

import dev.ninetwofive.claimmarket.command.AdminCommand;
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
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import java.util.Objects;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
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

    private @Nullable TaskScheduler scheduler;
    private @Nullable ConfigManager configManager;
    private @Nullable StorageSettings storageSettings;
    private @Nullable EscrowService escrow;
    private @Nullable ClaimHook claimHook;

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
            getLogger().warning("No economy found. Install Vault and an economy plugin to enable trading; "
                    + "players can still browse.");
        }
        this.claimHook = ClaimHooks.create(this);

        registerCommand("claimmarketadmin", new AdminCommand(this));

        getLogger().info("Running on " + scheduler.platform().displayName()
                + " with " + storageSettings.type().configName() + " storage, economy "
                + economy.providerName() + ", claims " + claimHook.describe() + ".");
    }

    @Override
    public void onDisable() {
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

    private void registerCommand(@NotNull String name, @NotNull AdminCommand handler) {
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
