package dev.ninetwofive.claimmarket.model;

/** What a {@link TransactionRecord} records. */
public enum TransactionType {
    /** A player bought an auction house listing. */
    LISTING_SALE,
    /** A player delivered items to a buy order. */
    ORDER_DELIVERY,
    /** A seller paid the fee for listing an item. */
    LISTING_FEE,
    /** A buyer paid the fee for creating an order. */
    ORDER_FEE,
    /** A buyer put money into escrow for a new order. */
    ORDER_ESCROW,
    /** Unspent escrow went back to a buyer when an order closed early. */
    ORDER_REFUND
}
