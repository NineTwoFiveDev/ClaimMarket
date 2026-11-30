package dev.ninetwofive.claimmarket;

import dev.ninetwofive.claimmarket.command.AdminCommand;
import dev.ninetwofive.claimmarket.config.ConfigException;
import dev.ninetwofive.claimmarket.config.ConfigManager;
import dev.ninetwofive.claimmarket.config.StorageSettings;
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
 * <p>Phase 1 wires up configuration, messages and the platform scheduler. Later phases add the economy
 * and ClaimMe hooks, the database, menus, and player commands on top of these.</p>
 */
public final class ClaimMarketPlugin extends JavaPlugin {

    private @Nullable TaskScheduler scheduler;
    private @Nullable ConfigManager configManager;
    private @Nullable StorageSettings storageSettings;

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

        registerCommand("claimmarketadmin", new AdminCommand(this));

        getLogger().info("Running on " + scheduler.platform().displayName()
                + " with " + storageSettings.type().configName() + " storage.");
    }

    @Override
    public void onDisable() {
        TaskScheduler active = scheduler;
        if (active != null) {
            active.shutdown();
        }
        scheduler = null;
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
