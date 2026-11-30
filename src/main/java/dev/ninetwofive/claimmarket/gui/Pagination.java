package dev.ninetwofive.claimmarket.gui;

/**
 * Page arithmetic for paged menus. Pages are numbered from 0 internally and shown from 1.
 */
public final class Pagination {

    private Pagination() {
    }

    /**
     * Returns how many pages {@code total} items fill. An empty list still has one (empty) page.
     *
     * @param total    item count, at least 0
     * @param pageSize items per page, at least 1
     * @return the page count, at least 1
     */
    public static int pageCount(int total, int pageSize) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("pageSize must be positive: " + pageSize);
        }
        if (total <= 0) {
            return 1;
        }
        return (int) ((total + (long) pageSize - 1) / pageSize);
    }

    /**
     * Keeps a page number inside the pages that exist, for when listings sold while a player was browsing.
     *
     * @param page     the requested page
     * @param total    item count
     * @param pageSize items per page
     * @return the nearest existing page
     */
    public static int clamp(int page, int total, int pageSize) {
        return Math.max(0, Math.min(page, pageCount(total, pageSize) - 1));
    }

    /**
     * Returns the offset of a page's first item.
     *
     * @param page     the page, from 0
     * @param pageSize items per page
     * @return the offset
     */
    public static int offset(int page, int pageSize) {
        if (page < 0 || pageSize < 1) {
            throw new IllegalArgumentException("Invalid page " + page + " of size " + pageSize);
        }
        return Math.multiplyExact(page, pageSize);
    }
}
