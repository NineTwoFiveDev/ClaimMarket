package dev.ninetwofive.claimmarket.config;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code claimme} section of {@code config.yml}. Has no effect unless ClaimMe is installed.
 *
 * @param enabled            whether the ClaimMe hook is used at all
 * @param requireClaimToOpen whether players must stand in a claim they belong to to open the market
 * @param requireClaimToSell whether players must stand in their own claim to list items or create orders
 * @param taxDiscounts       sales tax discount in percentage points, by total chunks owned; empty if off
 * @param bonusListings      extra listing slots, by total chunks owned; empty if off
 */
public record ClaimMeSettings(boolean enabled, boolean requireClaimToOpen, boolean requireClaimToSell,
                              @NotNull NavigableMap<Integer, BigDecimal> taxDiscounts,
                              @NotNull NavigableMap<Integer, Integer> bonusListings) {

    /** Validates and copies the record components. */
    public ClaimMeSettings {
        taxDiscounts = Collections.unmodifiableNavigableMap(new TreeMap<>(taxDiscounts));
        bonusListings = Collections.unmodifiableNavigableMap(new TreeMap<>(bonusListings));
    }

    /**
     * Returns the tax discount for a player owning {@code ownedChunks} claimed chunks: the tier with the
     * largest threshold that the player reaches.
     *
     * @param ownedChunks total chunks the player owns across all claims
     * @return the discount in percentage points, zero if no tier applies
     */
    public @NotNull BigDecimal taxDiscountFor(int ownedChunks) {
        Map.Entry<Integer, BigDecimal> tier = taxDiscounts.floorEntry(ownedChunks);
        return tier == null ? BigDecimal.ZERO : tier.getValue();
    }

    /**
     * Returns the extra listing slots for a player owning {@code ownedChunks} claimed chunks.
     *
     * @param ownedChunks total chunks the player owns across all claims
     * @return the bonus, zero if no tier applies
     */
    public int bonusListingsFor(int ownedChunks) {
        Map.Entry<Integer, Integer> tier = bonusListings.floorEntry(ownedChunks);
        return tier == null ? 0 : tier.getValue();
    }

    static @NotNull ClaimMeSettings read(@NotNull SettingsReader reader) {
        NavigableMap<Integer, BigDecimal> discounts = new TreeMap<>();
        if (reader.bool("tax-discounts.enabled", false)) {
            for (Map.Entry<Integer, String> tier : tiers(reader, "tax-discounts.tiers").entrySet()) {
                String route = "tax-discounts.tiers." + tier.getKey();
                try {
                    BigDecimal value = new BigDecimal(tier.getValue().trim());
                    if (value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                        reader.warn(route, "must be 0-100, skipping it");
                    } else {
                        discounts.put(tier.getKey(), value);
                    }
                } catch (NumberFormatException e) {
                    reader.warn(route, "'" + tier.getValue() + "' is not a number, skipping it");
                }
            }
        }
        NavigableMap<Integer, Integer> bonus = new TreeMap<>();
        if (reader.bool("bonus-listings.enabled", false)) {
            for (Map.Entry<Integer, String> tier : tiers(reader, "bonus-listings.tiers").entrySet()) {
                String route = "bonus-listings.tiers." + tier.getKey();
                try {
                    int value = Integer.parseInt(tier.getValue().trim());
                    if (value < 0) {
                        reader.warn(route, "must be at least 0, skipping it");
                    } else {
                        bonus.put(tier.getKey(), value);
                    }
                } catch (NumberFormatException e) {
                    reader.warn(route, "'" + tier.getValue() + "' is not a whole number, skipping it");
                }
            }
        }
        return new ClaimMeSettings(
                reader.bool("enabled", true),
                reader.bool("require-claim-to-open", false),
                reader.bool("require-claim-to-sell", false),
                discounts,
                bonus);
    }

    /** Reads a {@code chunks: value} map, keeping only positive whole-number thresholds. */
    private static @NotNull NavigableMap<Integer, String> tiers(@NotNull SettingsReader reader, @NotNull String route) {
        NavigableMap<Integer, String> result = new TreeMap<>();
        for (Map.Entry<String, String> entry : reader.stringMap(route).entrySet()) {
            try {
                int chunks = Integer.parseInt(entry.getKey().trim());
                if (chunks < 1) {
                    reader.warn(route + "." + entry.getKey(), "chunk thresholds start at 1, skipping it");
                } else {
                    result.put(chunks, entry.getValue());
                }
            } catch (NumberFormatException e) {
                reader.warn(route + "." + entry.getKey(), "is not a whole number of chunks, skipping it");
            }
        }
        return result;
    }
}
