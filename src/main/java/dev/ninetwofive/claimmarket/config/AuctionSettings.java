package dev.ninetwofive.claimmarket.config;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code auction-house} section of {@code config.yml}.
 *
 * @param enabled              whether the auction house is available
 * @param minPrice             lowest price of one listing
 * @param maxPrice             highest price of one listing
 * @param durations            durations players may choose; the first is the default
 * @param maxListings          listings per player without a {@code claimmarket.listings.<n>} permission
 * @param listingFee           fee paid when listing
 * @param salesTaxPercent      percent of the sale price taken from the seller
 * @param listingCooldown      minimum time between two listings by one player
 * @param confirmPurchaseAbove purchases at or above this price ask for confirmation; zero confirms all
 * @param broadcastNewListings whether new listings are announced in chat
 * @param blacklist            items that may not be listed
 * @param categories           category tabs, in order, with their material index
 */
public record AuctionSettings(boolean enabled, @NotNull BigDecimal minPrice, @NotNull BigDecimal maxPrice,
                              @NotNull List<Duration> durations, int maxListings, @NotNull Fee listingFee,
                              @NotNull BigDecimal salesTaxPercent, @NotNull Duration listingCooldown,
                              @NotNull BigDecimal confirmPurchaseAbove, boolean broadcastNewListings,
                              @NotNull Blacklist blacklist, @NotNull Categories categories) {

    /** Shortest duration a listing may run. */
    public static final Duration MIN_DURATION = Duration.ofMinutes(1);

    private static final List<Duration> DEFAULT_DURATIONS = List.of(
            Duration.ofHours(12), Duration.ofDays(1), Duration.ofDays(2), Duration.ofDays(3), Duration.ofDays(7));

    /** Validates and copies the record components. */
    public AuctionSettings {
        Objects.requireNonNull(minPrice, "minPrice");
        Objects.requireNonNull(maxPrice, "maxPrice");
        Objects.requireNonNull(listingFee, "listingFee");
        Objects.requireNonNull(salesTaxPercent, "salesTaxPercent");
        Objects.requireNonNull(listingCooldown, "listingCooldown");
        Objects.requireNonNull(confirmPurchaseAbove, "confirmPurchaseAbove");
        Objects.requireNonNull(blacklist, "blacklist");
        durations = List.copyOf(durations);
        Objects.requireNonNull(categories, "categories");
        if (durations.isEmpty()) {
            throw new IllegalArgumentException("durations must not be empty");
        }
        if (minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("minPrice is above maxPrice");
        }
    }

    /**
     * Returns the duration preselected when a player lists an item.
     *
     * @return the first configured duration
     */
    public @NotNull Duration defaultDuration() {
        return durations.getFirst();
    }

    /**
     * Items that may never be listed.
     *
     * @param materials    blocked materials
     * @param nameContains lower-case words; an item whose plain display name contains one is blocked
     * @param damagedItems whether damaged items are blocked
     */
    public record Blacklist(@NotNull Set<Material> materials, @NotNull List<String> nameContains,
                            boolean damagedItems) {

        /** Validates and copies the record components. */
        public Blacklist {
            materials = Set.copyOf(materials);
            nameContains = nameContains.stream()
                    .map(s -> s.toLowerCase(Locale.ROOT).trim())
                    .filter(s -> !s.isEmpty())
                    .toList();
        }

        /**
         * Returns whether a plain-text display name contains a blocked word.
         *
         * @param plainName the item's display name as plain text
         * @return {@code true} if blocked
         */
        public boolean isNameBlocked(@NotNull String plainName) {
            String lower = plainName.toLowerCase(Locale.ROOT);
            for (String word : nameContains) {
                if (lower.contains(word)) {
                    return true;
                }
            }
            return false;
        }
    }

    static @NotNull AuctionSettings read(@NotNull SettingsReader reader, @NotNull MaterialInfo info) {
        BigDecimal ceiling = new BigDecimal("1000000000000");
        BigDecimal minPrice = reader.decimalBetween("min-price", BigDecimal.ONE, BigDecimal.ZERO, ceiling);
        BigDecimal maxPrice = reader.decimalBetween("max-price", new BigDecimal("1000000000"), BigDecimal.ZERO, ceiling);
        if (maxPrice.compareTo(minPrice) < 0) {
            reader.warn("max-price", "is below min-price, using " + minPrice.toPlainString());
            maxPrice = minPrice;
        }

        List<MarketCategory> categories = new ArrayList<>();
        for (String key : reader.childKeys("categories")) {
            if (!MarketCategory.isValidKey(key)) {
                reader.warn("categories." + key, "category names may only use a-z, 0-9, _ and - and cannot be '"
                        + MarketCategory.ALL_KEY + "', skipping it");
                continue;
            }
            categories.add(MarketCategory.read(reader.section("categories." + key), key, info));
        }

        return new AuctionSettings(
                reader.bool("enabled", true),
                minPrice,
                maxPrice,
                reader.durationList("durations", DEFAULT_DURATIONS, MIN_DURATION),
                reader.intBetween("max-listings", 10, 0, 10_000),
                new Fee(reader.percent("listing-fee.percent", BigDecimal.ZERO),
                        reader.decimalBetween("listing-fee.flat", BigDecimal.ZERO, BigDecimal.ZERO, ceiling)),
                reader.percent("sales-tax-percent", BigDecimal.valueOf(5)),
                reader.duration("listing-cooldown", Duration.ofSeconds(3), Duration.ZERO),
                reader.decimalBetween("confirm-purchase-above", BigDecimal.ZERO, BigDecimal.ZERO, ceiling),
                reader.bool("broadcast-new-listings", false),
                new Blacklist(
                        reader.materialSet("blacklist.materials"),
                        reader.stringList("blacklist.name-contains", List.of()),
                        reader.bool("blacklist.damaged-items", false)),
                new Categories(categories));
    }
}
