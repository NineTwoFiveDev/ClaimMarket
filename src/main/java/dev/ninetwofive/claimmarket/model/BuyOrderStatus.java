package dev.ninetwofive.claimmarket.model;

/**
 * Where a buy order is in its life. Only {@link #ACTIVE} orders can change; every other state is final.
 */
public enum BuyOrderStatus {
    /** Accepting deliveries. */
    ACTIVE,
    /** Every requested item was delivered. */
    COMPLETED,
    /** Ran out of time; unspent escrow was refunded. */
    EXPIRED,
    /** Cancelled by the buyer; unspent escrow was refunded. */
    CANCELLED,
    /** Removed by an admin; unspent escrow was refunded. */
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
