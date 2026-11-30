package dev.ninetwofive.claimmarket.storage;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One page of query results and the total number of matches, for menu pagination.
 *
 * @param items the results on this page
 * @param total every match across all pages
 * @param <T>   the result type
 */
public record Page<T>(@NotNull List<T> items, int total) {

    /** Validates and copies the record components. */
    public Page {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        if (total < items.size()) {
            throw new IllegalArgumentException("total " + total + " is less than the page size " + items.size());
        }
    }

    /**
     * Returns how many pages of {@code pageSize} the total fills, at least 1.
     *
     * @param pageSize items per page, positive
     * @return the page count
     */
    public int pageCount(int pageSize) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("pageSize must be positive");
        }
        return Math.max(1, (total + pageSize - 1) / pageSize);
    }
}
