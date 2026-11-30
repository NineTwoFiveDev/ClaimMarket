package dev.ninetwofive.claimmarket.storage;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Which active listings to show in the auction house.
 *
 * @param category only this category key, or {@code null} for every category
 * @param search   only items whose name or material contains this text (case-insensitive), or {@code null}
 * @param seller   only this seller's listings, or {@code null} for everyone
 * @param sort     the order
 * @param offset   how many matches to skip, at least 0
 * @param limit    how many to return, 1 to {@link #MAX_LIMIT}
 */
public record ListingQuery(@Nullable String category, @Nullable String search, @Nullable UUID seller,
                           @NotNull Sort sort, int offset, int limit) {

    /** The most results one query returns. */
    public static final int MAX_LIMIT = 500;

    /** Longest search text accepted. */
    public static final int MAX_SEARCH_LENGTH = 64;

    /** Validates and normalises the record components. */
    public ListingQuery {
        Objects.requireNonNull(sort, "sort");
        if (offset < 0 || limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("Invalid page: offset " + offset + ", limit " + limit);
        }
        if (search != null) {
            search = search.strip();
            if (search.isEmpty()) {
                search = null;
            } else if (search.length() > MAX_SEARCH_LENGTH) {
                search = search.substring(0, MAX_SEARCH_LENGTH);
            }
        }
    }

    /**
     * Returns the first page of every active listing, newest first.
     *
     * @param limit page size
     * @return the query
     */
    public static @NotNull ListingQuery all(int limit) {
        return new ListingQuery(null, null, null, Sort.NEWEST, 0, limit);
    }

    /** Listing sort orders, matching the {@code gui.sort.*} messages. */
    public enum Sort {
        /** Most recently listed first. */
        NEWEST,
        /** Oldest first. */
        OLDEST,
        /** Cheapest first. */
        PRICE_LOW,
        /** Most expensive first. */
        PRICE_HIGH,
        /** Closest to expiring first. */
        ENDING_SOON
    }
}
