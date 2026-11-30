package dev.ninetwofive.claimmarket.command;

import dev.ninetwofive.claimmarket.ClaimMarketPlugin;
import dev.ninetwofive.claimmarket.config.ConfigException;
import dev.ninetwofive.claimmarket.config.MessageService;
import dev.ninetwofive.claimmarket.economy.EconomyGateway;
import dev.ninetwofive.claimmarket.hook.claimme.ClaimHook;
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;

/**
 * {@code /claimmarketadmin <reload|version>}.
 *
 * <p>Reload reads both files on an async thread, so a slow disk never stalls a region, then replies on
 * the sender's own thread. Only one reload runs at a time.</p>
 */
public final class AdminCommand implements TabExecutor {

    private static final String PERMISSION_RELOAD = "claimmarket.admin.reload";
    private static final String PERMISSION_ADMIN = "claimmarket.admin";
    private static final int PAYOUT_REPORT_LIMIT = 500;
    private static final List<String> SUBCOMMANDS = List.of("reload", "version", "payouts");

    private final ClaimMarketPlugin plugin;
    private final AtomicBoolean reloading = new AtomicBoolean();

    /**
     * Creates the command handler.
     *
     * @param plugin the plugin
     */
    public AdminCommand(@NotNull ClaimMarketPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        MessageService messages = plugin.configManager().messages();
        String usage = "/" + label + " <reload|version|payouts>";
        if (args.length != 1) {
            messages.send(sender, "general.usage", Placeholder.unparsed("usage", usage));
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> reload(sender);
            case "version" -> version(sender);
            case "payouts" -> payouts(sender);
            default -> messages.send(sender, "general.unknown-subcommand", Placeholder.unparsed("usage", usage));
        }
        return true;
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String typed = args[0].toLowerCase(Locale.ROOT);
        return SUBCOMMANDS.stream()
                .filter(name -> name.startsWith(typed))
                .filter(name -> !name.equals("reload") || sender.hasPermission(PERMISSION_RELOAD))
                .toList();
    }

    private void reload(@NotNull CommandSender sender) {
        if (!sender.hasPermission(PERMISSION_RELOAD)) {
            plugin.configManager().messages().send(sender, "general.no-permission");
            return;
        }
        if (!reloading.compareAndSet(false, true)) {
            return;
        }
        TaskScheduler scheduler = plugin.scheduler();
        try {
            scheduler.runAsync(() -> {
                try {
                    plugin.configManager().load();
                    replyOnOwnThread(sender, messages -> messages.send(sender, "admin.reloaded"));
                } catch (ConfigException e) {
                    plugin.getLogger().log(Level.WARNING, e.getMessage(), e);
                    String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    replyOnOwnThread(sender, messages -> messages.send(sender, "admin.reload-failed",
                            Placeholder.unparsed("error", error)));
                } finally {
                    reloading.set(false);
                }
            });
        } catch (RuntimeException e) {
            reloading.set(false);
            throw e;
        }
    }

    /**
     * Pays every pending payout now instead of waiting for the next sweep, after an economy outage.
     */
    private void payouts(@NotNull CommandSender sender) {
        if (!sender.hasPermission(PERMISSION_ADMIN)) {
            plugin.configManager().messages().send(sender, "general.no-permission");
            return;
        }
        plugin.repository().pendingPayouts(PAYOUT_REPORT_LIMIT).whenComplete((pending, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Could not read pending payouts", error);
                replyOnOwnThread(sender, messages -> messages.send(sender, "general.storage-error"));
                return;
            }
            plugin.payouts().drain();
            String count = pending.size() >= PAYOUT_REPORT_LIMIT ? PAYOUT_REPORT_LIMIT + "+"
                    : Integer.toString(pending.size());
            replyOnOwnThread(sender, messages -> messages.send(sender, "admin.payouts",
                    Placeholder.unparsed("count", count)));
        });
    }

    private void version(@NotNull CommandSender sender) {
        MessageService messages = plugin.configManager().messages();
        EconomyGateway economy = plugin.escrow().economy();
        ClaimHook claims = plugin.claimHook();
        boolean papi = plugin.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI");
        messages.send(sender, "admin.version",
                Placeholder.unparsed("version", plugin.getPluginMeta().getVersion()),
                Placeholder.unparsed("platform", plugin.scheduler().platform().displayName()),
                Placeholder.unparsed("storage", plugin.storageSettings().type().configName()),
                Placeholder.component("economy", hookState(messages, economy.isAvailable(), economy.providerName())),
                Placeholder.component("claimme", hookState(messages, claims.isAvailable(), claims.describe())),
                Placeholder.component("placeholderapi", hookState(messages, papi, "PlaceholderAPI")));
    }

    private static @NotNull Component hookState(@NotNull MessageService messages, boolean available,
                                                @NotNull String name) {
        return available
                ? messages.component("admin.hooked", Placeholder.unparsed("name", name))
                : messages.component("admin.not-hooked");
    }

    /**
     * Sends a reply on the thread that owns the sender: the player's entity thread, or the global thread
     * for the console and command blocks. A player who logged out in the meantime gets nothing.
     */
    private void replyOnOwnThread(@NotNull CommandSender sender, @NotNull Consumer<MessageService> reply) {
        TaskScheduler scheduler = plugin.scheduler();
        Runnable send = () -> reply.accept(plugin.configManager().messages());
        if (sender instanceof Entity entity) {
            scheduler.runAtEntity(entity, send, null);
        } else {
            scheduler.runGlobal(send);
        }
    }
}
