package dev.ninetwofive.claimmarket.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Every setting in {@code config.yml}, parsed and validated into immutable values. Safe to share between
 * threads. A reload builds a new instance; see {@link ConfigManager}.
 *
 * @param locale          locale for number and money formatting
 * @param storage         database settings (startup only)
 * @param decimalPlaces   decimal places money is rounded to
 * @param auction         auction house settings
 * @param orders          buy order settings
 * @param collectionBin   collection bin settings
 * @param claimMe         ClaimMe integration settings
 * @param notifications   player notification settings
 * @param gui             menu settings
 * @param placeholderApi  whether PlaceholderAPI placeholders are registered when it is installed
 * @param logTransactions whether trades are also logged to the console
 */
public record MarketSettings(@NotNull Locale locale, @NotNull StorageSettings storage, int decimalPlaces,
                             @NotNull AuctionSettings auction, @NotNull OrderSettings orders,
                             @NotNull CollectionBin collectionBin, @NotNull ClaimMeSettings claimMe,
                             @NotNull Notifications notifications, @NotNull Gui gui, boolean placeholderApi,
                             boolean logTransactions) {

    /** Validates the record components. */
    public MarketSettings {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(auction, "auction");
        Objects.requireNonNull(orders, "orders");
        Objects.requireNonNull(collectionBin, "collectionBin");
        Objects.requireNonNull(claimMe, "claimMe");
        Objects.requireNonNull(notifications, "notifications");
        Objects.requireNonNull(gui, "gui");
        if (decimalPlaces < 0 || decimalPlaces > 4) {
            throw new IllegalArgumentException("decimalPlaces must be 0-4: " + decimalPlaces);
        }
    }

    /**
     * The {@code collection-bin} section.
     *
     * @param retention how long uncollected items are kept; {@link Duration#ZERO} keeps them forever
     * @param maxItems  most entries a player's bin may hold before new listings are refused
     */
    public record CollectionBin(@NotNull Duration retention, int maxItems) {

        /** Validates the record components. */
        public CollectionBin {
            Objects.requireNonNull(retention, "retention");
        }

        /**
         * Returns whether uncollected items are ever deleted.
         *
         * @return {@code true} if a retention period is set
         */
        public boolean expires() {
            return !retention.isZero();
        }
    }

    /**
     * The {@code notifications} section.
     *
     * @param joinDelay        delay after joining before the summary is sent
     * @param instant          whether online players are told about sales and fills immediately
     * @param saleSound        sound for a sale, or {@code null}
     * @param orderFilledSound sound for a filled order, or {@code null}
     * @param errorSound       sound for a refused action, or {@code null}
     */
    public record Notifications(@NotNull Duration joinDelay, boolean instant, @Nullable Key saleSound,
                                @Nullable Key orderFilledSound, @Nullable Key errorSound) {

        /** Validates the record components. */
        public Notifications {
            Objects.requireNonNull(joinDelay, "joinDelay");
        }
    }

    /**
     * The {@code gui} section.
     *
     * @param rows               menu height in rows, 3 to 6
     * @param filler             item used to fill empty control slots
     * @param clickCooldownTicks minimum ticks between handled clicks
     * @param clickSound         sound for button clicks, or {@code null}
     * @param pageSound          sound for page turns, or {@code null}
     */
    public record Gui(int rows, @NotNull Material filler, int clickCooldownTicks, @Nullable Key clickSound,
                      @Nullable Key pageSound) {

        /** Validates the record components. */
        public Gui {
            Objects.requireNonNull(filler, "filler");
            if (rows < 3 || rows > 6) {
                throw new IllegalArgumentException("rows must be 3-6: " + rows);
            }
        }

        /**
         * Returns how many listing slots a page has: every row except the control row.
         *
         * @return slots per page
         */
        public int contentSlots() {
            return (rows - 1) * 9;
        }
    }

    /**
     * Parses a loaded {@code config.yml}. Invalid values are replaced with defaults and logged.
     *
     * @param document the loaded document
     * @param logger   where to log invalid values
     * @return the settings
     */
    public static @NotNull MarketSettings from(@NotNull YamlDocument document, @NotNull Logger logger) {
        return from(document, logger, MaterialInfo.SERVER);
    }

    /**
     * Parses a loaded {@code config.yml} with the given material facts.
     *
     * @param document  the loaded document
     * @param logger    where to log invalid values
     * @param materials material facts; {@link MaterialInfo#SERVER} on a running server
     * @return the settings
     */
    public static @NotNull MarketSettings from(@NotNull YamlDocument document, @NotNull Logger logger,
                                               @NotNull MaterialInfo materials) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(logger, "logger");
        SettingsReader root = new SettingsReader(document, logger, ConfigManager.CONFIG_FILE, materials);

        SettingsReader bin = root.section("collection-bin");
        CollectionBin collectionBin = new CollectionBin(
                bin.duration("retention", Duration.ofDays(30), Duration.ZERO),
                bin.intBetween("max-items", 270, 1, 100_000));

        SettingsReader notify = root.section("notifications");
        Notifications notifications = new Notifications(
                notify.duration("join-delay", Duration.ofSeconds(3), Duration.ZERO),
                notify.bool("instant", true),
                notify.soundKey("sounds.sale", "entity.experience_orb.pickup"),
                notify.soundKey("sounds.order-filled", "entity.player.levelup"),
                notify.soundKey("sounds.error", "block.note_block.bass"));

        SettingsReader menus = root.section("gui");
        Gui gui = new Gui(
                menus.intBetween("rows", 6, 3, 6),
                menus.material("filler", Material.GRAY_STAINED_GLASS_PANE),
                menus.intBetween("click-cooldown-ticks", 4, 0, 40),
                menus.soundKey("sounds.click", "ui.button.click"),
                menus.soundKey("sounds.page", "item.book.page_turn"));

        return new MarketSettings(
                root.locale("locale", Locale.US),
                StorageSettings.read(root.section("storage")),
                root.intBetween("economy.decimal-places", 2, 0, 4),
                AuctionSettings.read(root.section("auction-house"), materials),
                OrderSettings.read(root.section("buy-orders")),
                collectionBin,
                ClaimMeSettings.read(root.section("claimme")),
                notifications,
                gui,
                root.bool("placeholderapi.enabled", true),
                root.bool("log-transactions", false));
    }
}
