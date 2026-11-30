package dev.ninetwofive.claimmarket.model;

/**
 * Where an auction house listing is in its life. Only {@link #ACTIVE} listings can change; every other
 * state is final.
 */
public enum ListingStatus {
    /** On sale. */
    ACTIVE,
    /** Bought by another player. */
    SOLD,
    /** Ran out of time; the item went to the seller's collection bin. */
    EXPIRED,
    /** Taken down by the seller; the item went to their collection bin. */
    CANCELLED,
    /** Taken down by an admin; the item went to the seller's collection bin. */
    REMOVED;

    /**
     * Returns whether no further change is possible.
     *
     * @return {@code true} for every state except {@link #ACTIVE}
     */
    public boolean isFinal() {
        return this != ACTIVE;
    }
}
