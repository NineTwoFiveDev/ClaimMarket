package dev.ninetwofive.claimmarket.model;

/** What a {@link MarketNotice} tells a player about. */
public enum NoticeType {
    /** One of their listings sold. */
    LISTING_SOLD,
    /** One of their listings expired; the item is in their collection bin. */
    LISTING_EXPIRED,
    /** An admin removed one of their listings; the item is in their collection bin. */
    LISTING_REMOVED,
    /** Someone delivered items to their buy order. */
    ORDER_DELIVERED,
    /** Their buy order received its last item. */
    ORDER_COMPLETED,
    /** Their buy order expired; unspent escrow was refunded. */
    ORDER_EXPIRED,
    /** An admin removed their buy order; unspent escrow was refunded. */
    ORDER_REMOVED
}
