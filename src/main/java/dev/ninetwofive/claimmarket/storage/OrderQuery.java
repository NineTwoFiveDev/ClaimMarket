package dev.ninetwofive.claimmarket.storage;

import java.util.Objects;
import java.util.UUID;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Which active buy orders to show.
 *
 * @param material only orders for this material, or {@code null} for every material
 * @param buyer    only this buyer's orders, or {@code null} for everyone
 * @param sort     the order
 * @param offset   how many matches to skip, at least 0
 * @param limit    how many to return, 1 to {@link ListingQuery#MAX_LIMIT}
 */
public record OrderQuery(@Nullable Material material, @Nullable UUID buyer, @NotNull Sort sort, int offset,
                         int limit) {

    /** Validates the record components. */
    public OrderQuery {
        Objects.requireNonNull(sort, "sort");
        if (offset < 0 || limit < 1 || limit > ListingQuery.MAX_LIMIT) {
            throw new IllegalArgumentException("Invalid page: offset " + offset + ", limit " + limit);
        }
    }

    /** Buy order sort orders. */
    public enum Sort {
        /** Most recently created first. */
        NEWEST,
        /** Highest price per item first, which is what a seller wants to see. */
        UNIT_PRICE_HIGH,
        /** Closest to expiring first. */
        ENDING_SOON
    }
}
