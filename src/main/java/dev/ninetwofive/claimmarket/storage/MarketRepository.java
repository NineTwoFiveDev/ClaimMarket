package dev.ninetwofive.claimmarket.storage;

import dev.ninetwofive.claimmarket.model.BinEntry;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.BuyOrderStatus;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.MarketNotice;
import dev.ninetwofive.claimmarket.model.PendingPayout;
import dev.ninetwofive.claimmarket.model.TransactionRecord;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Everything ClaimMarket stores, behind async, atomic operations.
 *
 * <p><b>Threads.</b> Every method returns at once and does its work on the repository's own database
 * threads, never a server thread. Futures complete on those threads too, so callers hop back to the right
 * region or entity thread with {@link dev.ninetwofive.claimmarket.scheduler.TaskScheduler} before touching
 * the world. A failed future carries a {@link StorageException}, and nothing the operation would have
 * written was saved.</p>
 *
 * <p><b>Atomicity.</b> Each market operation runs in one database transaction that re-reads the rows it
 * changes under a lock and checks them again with the model's own rules ({@link Listing#sold},
 * {@link BuyOrder#deliver} and so on). Everything the operation implies is written in that same transaction:
 * the ledger line, the item placed in a collection bin, the money owed as a {@link PendingPayout}, and the
 * notice for the other player. So when two players buy one listing at once, exactly one transaction sees it
 * still active; the other gets an empty result and must refund its buyer. And a crash at any point leaves
 * either all of a sale or none of it.</p>
 *
 * <p><b>Items.</b> An item leaving the market is always written to a collection bin first and handed to the
 * player by {@link #takeBinEntry}, which deletes the row before the caller gives the item out. A crash can at
 * worst leave the item in the bin, never duplicate it.</p>
 */
public interface MarketRepository extends AutoCloseable {

    /**
     * Creates or updates the schema. Call once after opening, before anything else.
     *
     * @return a future completing when the schema is current
     */
    @NotNull CompletableFuture<Void> initialize();

    /**
     * Returns a description for logs and {@code /claimmarketadmin version}.
     *
     * @return for example {@code SQLite (market.db)}
     */
    @NotNull String describe();

    // ------------------------------------------------------------------ listings

    /**
     * Saves a new listing if the seller is within their limits.
     *
     * @param listing     the new listing, version 0
     * @param maxActive   the seller's listing limit
     * @param maxBinItems the bin size above which new listings are refused
     * @param fee         the listing fee ledger line, or {@code null} for a free listing
     * @return the outcome; on anything but {@code CREATED} nothing was saved
     */
    @NotNull CompletableFuture<Results.Create> createListing(@NotNull Listing listing, int maxActive, int maxBinItems,
                                                             @Nullable TransactionRecord fee);

    /**
     * Looks up a listing in any state.
     *
     * @param id the listing id
     * @return the listing, if it exists
     */
    @NotNull CompletableFuture<Optional<Listing>> findListing(@NotNull UUID id);

    /**
     * Returns a page of active, unexpired listings.
     *
     * @param query the filters, sort and page
     * @param now   the current time; listings past their expiry are left out
     * @return the page
     */
    @NotNull CompletableFuture<Page<Listing>> listings(@NotNull ListingQuery query, @NotNull Instant now);

    /**
     * Counts a seller's active listings, including any past expiry that have not been processed yet, since
     * they still hold a slot.
     *
     * @param sellerId the seller
     * @return the count
     */
    @NotNull CompletableFuture<Integer> countActiveListings(@NotNull UUID sellerId);

    /**
     * Buys a listing. Writes the sale, the ledger line, the seller's payout, the seller's notice, and a bin
     * entry holding the item for the buyer.
     *
     * @param listingId       the listing
     * @param buyerId         the buyer
     * @param buyerName       the buyer's name, for the seller's notice
     * @param expectedVersion the version the buyer saw, so they pay the price they were shown
     * @param tax             the sales tax, from the listing's locked rate
     * @param now             the purchase time
     * @return the purchase, or empty if the listing was no longer for sale at that version (nothing saved)
     */
    @NotNull CompletableFuture<Optional<Results.Purchase>> purchase(@NotNull UUID listingId, @NotNull UUID buyerId,
                                                                   @NotNull String buyerName, long expectedVersion,
                                                                   @NotNull BigDecimal tax, @NotNull Instant now);

    /**
     * Cancels a seller's own listing and puts the item in their bin.
     *
     * @param listingId the listing
     * @param sellerId  who is cancelling; must be the seller
     * @param now       the current time
     * @return the cancelled listing, or empty if it was not this seller's active listing
     */
    @NotNull CompletableFuture<Optional<Listing>> cancelListing(@NotNull UUID listingId, @NotNull UUID sellerId,
                                                                @NotNull Instant now);

    /**
     * Removes any active listing for an admin. The item goes to the seller's bin and they get a notice.
     *
     * @param listingId the listing
     * @param now       the current time
     * @return the removed listing, or empty if it was not active
     */
    @NotNull CompletableFuture<Optional<Listing>> removeListing(@NotNull UUID listingId, @NotNull Instant now);

    /**
     * Expires up to {@code limit} listings past their expiry: each item goes to its seller's bin with a
     * notice. Safe to run on several servers sharing a database at once.
     *
     * @param now   the current time
     * @param limit most listings to process
     * @return the listings expired
     */
    @NotNull CompletableFuture<List<Listing>> expireListings(@NotNull Instant now, int limit);

    // ------------------------------------------------------------------ buy orders

    /**
     * Saves a new buy order if the buyer is within their limit. The caller has already taken the escrow and
     * fee from the buyer.
     *
     * @param order        the new order, version 0, with its full value in escrow
     * @param maxActive    the buyer's order limit
     * @param escrowRecord the escrow ledger line
     * @param fee          the creation fee ledger line, or {@code null} if free
     * @return {@code CREATED} or {@code LIMIT_REACHED}; on {@code LIMIT_REACHED} nothing was saved
     */
    @NotNull CompletableFuture<Results.Create> createOrder(@NotNull BuyOrder order, int maxActive,
                                                           @NotNull TransactionRecord escrowRecord,
                                                           @Nullable TransactionRecord fee);

    /**
     * Looks up an order in any state.
     *
     * @param id the order id
     * @return the order, if it exists
     */
    @NotNull CompletableFuture<Optional<BuyOrder>> findOrder(@NotNull UUID id);

    /**
     * Returns a page of active, unexpired orders.
     *
     * @param query the filters, sort and page
     * @param now   the current time
     * @return the page
     */
    @NotNull CompletableFuture<Page<BuyOrder>> orders(@NotNull OrderQuery query, @NotNull Instant now);

    /**
     * Counts a buyer's active orders.
     *
     * @param buyerId the buyer
     * @return the count
     */
    @NotNull CompletableFuture<Integer> countActiveOrders(@NotNull UUID buyerId);

    /**
     * Delivers items to an order. Writes the order update, the delivered items into the buyer's bin, the
     * ledger line, the deliverer's payout and the buyer's notice. Several players can deliver to one order
     * at once; each delivery that still fits succeeds.
     *
     * @param orderId    the order
     * @param sellerId   who is delivering
     * @param sellerName their name, for the buyer's notice
     * @param items      the items taken from the deliverer, all of the order's material; their amounts sum
     *                   to the units delivered
     * @param tax        the fulfilment tax on this delivery's payout
     * @param now        the delivery time
     * @return the delivery, or empty if the order no longer had room for that many (nothing saved; the
     *         caller gives the items back)
     */
    @NotNull CompletableFuture<Optional<Results.Delivery>> deliver(@NotNull UUID orderId, @NotNull UUID sellerId,
                                                                   @NotNull String sellerName,
                                                                   @NotNull List<ItemSnapshot> items,
                                                                   @NotNull BigDecimal tax, @NotNull Instant now);

    /**
     * Closes an order early and saves its remaining escrow as a refund payout.
     *
     * @param orderId       the order
     * @param reason        {@code CANCELLED} (buyer), {@code REMOVED} (admin) or {@code EXPIRED}
     * @param requiredBuyer for {@code CANCELLED}, the player cancelling, who must be the buyer; otherwise
     *                      {@code null}
     * @param now           the current time
     * @return the closure, or empty if the order was not active (or not the player's)
     */
    @NotNull CompletableFuture<Optional<Results.OrderClosure>> closeOrder(@NotNull UUID orderId,
                                                                         @NotNull BuyOrderStatus reason,
                                                                         @Nullable UUID requiredBuyer,
                                                                         @NotNull Instant now);

    /**
     * Expires up to {@code limit} orders past their expiry, refunding their escrow.
     *
     * @param now   the current time
     * @param limit most orders to process
     * @return the closures
     */
    @NotNull CompletableFuture<List<Results.OrderClosure>> expireOrders(@NotNull Instant now, int limit);

    // ------------------------------------------------------------------ collection bin

    /**
     * Adds items to collection bins, for example items a player could not receive.
     *
     * @param entries the entries
     * @return a future completing when saved
     */
    @NotNull CompletableFuture<Void> addBinEntries(@NotNull List<BinEntry> entries);

    /**
     * Returns a page of a player's bin, oldest first.
     *
     * @param ownerId the player
     * @param offset  entries to skip
     * @param limit   entries to return
     * @return the page
     */
    @NotNull CompletableFuture<Page<BinEntry>> binEntries(@NotNull UUID ownerId, int offset, int limit);

    /**
     * Removes one entry from a player's bin so it can be handed over. Only one caller ever gets a given
     * entry back. If the item cannot be given after all, put it back with {@link #addBinEntries}.
     *
     * @param entryId the entry
     * @param ownerId the player collecting; must own it
     * @return the removed entry, or empty if it was already collected or is not theirs
     */
    @NotNull CompletableFuture<Optional<BinEntry>> takeBinEntry(@NotNull UUID entryId, @NotNull UUID ownerId);

    /**
     * Deletes bin entries older than a cutoff.
     *
     * @param cutoff entries created before this are deleted
     * @return how many were deleted
     */
    @NotNull CompletableFuture<Integer> purgeBin(@NotNull Instant cutoff);

    // ------------------------------------------------------------------ payouts

    /**
     * Returns the oldest unpaid payouts.
     *
     * @param limit most to return
     * @return the payouts
     */
    @NotNull CompletableFuture<List<PendingPayout>> pendingPayouts(int limit);

    /**
     * Claims a payout for payment by deleting it. Only one caller ever claims a given payout. If paying it
     * then fails, save it again with {@link #restorePayout}.
     *
     * @param payoutId the payout
     * @return {@code true} if this caller claimed it
     */
    @NotNull CompletableFuture<Boolean> claimPayout(@NotNull UUID payoutId);

    /**
     * Saves a claimed payout again after its payment failed.
     *
     * @param payout the payout
     * @return a future completing when saved
     */
    @NotNull CompletableFuture<Void> restorePayout(@NotNull PendingPayout payout);

    // ------------------------------------------------------------------ notices and history

    /**
     * Returns and deletes every notice for a player, oldest first.
     *
     * @param playerId the player
     * @return the notices
     */
    @NotNull CompletableFuture<List<MarketNotice>> takeNotices(@NotNull UUID playerId);

    /**
     * Returns a player's most recent ledger lines, as payer or payee, newest first.
     *
     * @param playerId the player
     * @param limit    most to return
     * @return the records
     */
    @NotNull CompletableFuture<List<TransactionRecord>> history(@NotNull UUID playerId, int limit);

    /**
     * Stops accepting work, waits for queued operations to finish, and closes the connection pool.
     */
    @Override
    void close();
}
