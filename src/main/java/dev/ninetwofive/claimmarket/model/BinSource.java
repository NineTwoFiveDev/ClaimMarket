package dev.ninetwofive.claimmarket.model;

/** Why an item is waiting in a player's collection bin. */
public enum BinSource {
    /** The player's listing expired unsold. */
    EXPIRED_LISTING,
    /** The player cancelled their listing. */
    CANCELLED_LISTING,
    /** An admin removed the player's listing. */
    REMOVED_LISTING,
    /** The player bought an item but their inventory was full, or they logged out first. */
    PURCHASE,
    /** Items delivered to the player's buy order. */
    ORDER_DELIVERY
}
