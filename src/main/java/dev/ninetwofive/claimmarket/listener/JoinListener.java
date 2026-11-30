package dev.ninetwofive.claimmarket.listener;

import dev.ninetwofive.claimmarket.notification.NotificationService;
import dev.ninetwofive.claimmarket.placeholder.MarketStatsCache;
import java.util.Objects;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Tells players what happened in the market while they were away, shortly after they join, and keeps
 * their placeholder counts loaded while they are online.
 */
public final class JoinListener implements Listener {

    private final NotificationService notifications;
    private final MarketStatsCache stats;

    /**
     * Creates the listener.
     *
     * @param notifications the notification service
     * @param stats         the placeholder counts cache
     */
    public JoinListener(@NotNull NotificationService notifications, @NotNull MarketStatsCache stats) {
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.stats = Objects.requireNonNull(stats, "stats");
    }

    /**
     * Schedules the player's market notices.
     *
     * @param event the join
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(@NotNull PlayerJoinEvent event) {
        notifications.onJoin(event.getPlayer());
        stats.refresh(event.getPlayer().getUniqueId());
    }

    /**
     * Drops a leaving player's cached counts.
     *
     * @param event the quit
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(@NotNull PlayerQuitEvent event) {
        stats.forget(event.getPlayer().getUniqueId());
    }
}
