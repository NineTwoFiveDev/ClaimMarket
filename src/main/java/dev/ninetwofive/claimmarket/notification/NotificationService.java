package dev.ninetwofive.claimmarket.notification;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.config.MessageService;
import dev.ninetwofive.claimmarket.model.MarketNotice;
import dev.ninetwofive.claimmarket.model.NoticeType;
import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells players what happened to their listings and orders: sales, expiries, admin removals, deliveries
 * and refunds.
 *
 * <p>Every such event is stored as a notice row in the same transaction as the trade, so nothing is missed
 * while a player is offline or on another server of the network. Notices are taken (read and deleted) in
 * one transaction and shown once: a few seconds after joining, and straight away for online players when
 * {@code notifications.instant} is on.</p>
 */
public final class NotificationService {

    /** Above this many notices, one summary line is sent instead of one line each. */
    static final int MAX_LINES = 5;

    private final Server server;
    private final TaskScheduler scheduler;
    private final MarketRepository repository;
    private final Supplier<MarketSettings> settings;
    private final Supplier<MessageService> messages;
    private final Function<BigDecimal, String> money;
    private final Logger logger;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    /**
     * Creates the service.
     *
     * @param server     the server, to find online players
     * @param scheduler  the plugin scheduler
     * @param repository the market database
     * @param settings   supplies the current settings
     * @param messages   supplies the current messages
     * @param money      formats money
     * @param logger     the plugin logger
     */
    public NotificationService(@NotNull Server server, @NotNull TaskScheduler scheduler,
                               @NotNull MarketRepository repository, @NotNull Supplier<MarketSettings> settings,
                               @NotNull Supplier<MessageService> messages, @NotNull Function<BigDecimal, String> money,
                               @NotNull Logger logger) {
        this.server = Objects.requireNonNull(server, "server");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.money = Objects.requireNonNull(money, "money");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Schedules the join-time delivery of everything that happened while the player was away.
     *
     * @param player the player who joined
     */
    public void onJoin(@NotNull Player player) {
        long delayTicks = Math.max(1L, settings.get().notifications().joinDelay().toMillis() / 50L);
        scheduler.runAtEntityLater(player, () -> deliver(player), null, delayTicks);
    }

    /**
     * Delivers a player's notices now, if they are online on this server and instant notifications are on.
     * Call after a trade that wrote a notice for someone else. Any thread.
     *
     * @param playerId the player the notice is for
     */
    public void poke(@NotNull UUID playerId) {
        if (!settings.get().notifications().instant()) {
            return;
        }
        Player player = server.getPlayer(playerId);
        if (player != null) {
            deliver(player);
        }
    }

    /**
     * Delivers notices to every online player, for events written by other servers sharing the database or
     * by the expiry sweep. Does nothing unless instant notifications are on. Any thread.
     */
    public void pollOnline() {
        if (!settings.get().notifications().instant()) {
            return;
        }
        for (Player player : server.getOnlinePlayers()) {
            deliver(player);
        }
    }

    /**
     * Takes the player's notices from the database and shows them. At most one delivery per player runs at a
     * time, so a join and a sale at the same moment cannot double up. Any thread.
     *
     * @param player the player
     */
    public void deliver(@NotNull Player player) {
        UUID id = player.getUniqueId();
        if (!inFlight.add(id)) {
            return;
        }
        repository.takeNotices(id).whenComplete((notices, error) -> {
            inFlight.remove(id);
            if (error != null) {
                logger.log(Level.WARNING, "Could not load market notices for " + player.getName(), error);
                return;
            }
            if (!notices.isEmpty()) {
                // The rows are already deleted. If the player left meanwhile the notices are dropped: what
                // they describe is still visible in the collection bin, the balance and /ah listings.
                scheduler.runAtEntity(player, () -> show(player, notices), null);
            }
        });
    }

    private void show(@NotNull Player player, @NotNull List<MarketNotice> notices) {
        MessageService text = messages.get();
        MarketSettings current = settings.get();
        if (notices.size() > MAX_LINES) {
            BigDecimal earned = notices.stream().filter(n -> n.type() == NoticeType.LISTING_SOLD)
                    .map(MarketNotice::money).reduce(BigDecimal.ZERO, BigDecimal::add);
            text.send(player, "notifications.join-summary",
                    Placeholder.unparsed("count", Integer.toString(notices.size())),
                    Placeholder.unparsed("total", money.apply(earned)));
            if (earned.signum() > 0) {
                text.send(player, "bin.earnings-paid", Placeholder.unparsed("total", money.apply(earned)));
            }
        } else {
            for (MarketNotice notice : notices) {
                text.send(player, messageKey(notice.type()), tags(notice));
            }
        }
        boolean sale = notices.stream().anyMatch(n -> n.type() == NoticeType.LISTING_SOLD);
        boolean filled = notices.stream().anyMatch(n -> n.type() == NoticeType.ORDER_DELIVERED
                || n.type() == NoticeType.ORDER_COMPLETED);
        play(player, sale ? current.notifications().saleSound()
                : filled ? current.notifications().orderFilledSound() : null);
    }

    /**
     * Returns the message for a notice type.
     *
     * @param type the type
     * @return the messages.yml key
     */
    static @NotNull String messageKey(@NotNull NoticeType type) {
        return switch (type) {
            case LISTING_SOLD -> "auction.sold";
            case LISTING_EXPIRED -> "auction.expired";
            case LISTING_REMOVED -> "auction.admin-removed";
            case ORDER_DELIVERED -> "orders.filled-for-you";
            case ORDER_COMPLETED -> "orders.completed";
            case ORDER_EXPIRED -> "orders.expired";
            case ORDER_REMOVED -> "orders.admin-removed";
        };
    }

    private @NotNull TagResolver tags(@NotNull MarketNotice notice) {
        String other = notice.otherName() == null ? "?" : notice.otherName();
        String amount = money.apply(notice.money());
        return TagResolver.resolver(
                Placeholder.unparsed("item", notice.itemName()),
                Placeholder.unparsed("amount", Integer.toString(notice.amount())),
                Placeholder.unparsed("filled", Integer.toString(notice.amount())),
                Placeholder.unparsed("price", amount),
                Placeholder.unparsed("total", amount),
                Placeholder.unparsed("buyer", other),
                Placeholder.unparsed("seller", other));
    }

    private static void play(@NotNull Player player, @Nullable Key sound) {
        if (sound != null) {
            player.playSound(Sound.sound(sound, Sound.Source.MASTER, 1.0f, 1.0f), Sound.Emitter.self());
        }
    }
}
