package dev.ninetwofive.claimmarket.service;

import dev.ninetwofive.claimmarket.config.MarketCategory;
import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.economy.EconomyException;
import dev.ninetwofive.claimmarket.economy.EconomyResult;
import dev.ninetwofive.claimmarket.economy.EscrowHold;
import dev.ninetwofive.claimmarket.economy.EscrowService;
import dev.ninetwofive.claimmarket.economy.MarketPricing;
import dev.ninetwofive.claimmarket.economy.SaleBreakdown;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.BuyOrderStatus;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.TransactionRecord;
import dev.ninetwofive.claimmarket.model.TransactionType;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import dev.ninetwofive.claimmarket.storage.Results;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Every market action that moves money: buying, listing, cancelling, creating and filling buy orders.
 *
 * <p>Money is always taken before the database change and settled after it: the buyer's money is held in
 * escrow, the database transaction runs, and the hold is captured if the change committed or refunded if
 * it did not. Earnings and refunds owed to other players are written as pending payouts inside the same
 * database transaction and paid by the {@link PayoutProcessor}. This class never touches Bukkit inventories
 * or players; callers take items out of inventories before calling it and give them back if it fails.</p>
 */
public final class TradeService {

    private static final Set<Material> AIR = EnumSet.of(Material.AIR, Material.CAVE_AIR, Material.VOID_AIR);

    private final MarketRepository repository;
    private final EscrowService escrow;
    private final PayoutProcessor payouts;
    private final Supplier<MarketSettings> settings;
    private final Clock clock;
    private final Logger logger;

    /**
     * Creates the service.
     *
     * @param repository the market database
     * @param escrow     the escrow service
     * @param payouts    the payout processor, poked after each trade so sellers are paid at once
     * @param settings   supplies the current settings
     * @param clock      the clock
     * @param logger     the plugin logger
     */
    public TradeService(@NotNull MarketRepository repository, @NotNull EscrowService escrow,
                        @NotNull PayoutProcessor payouts, @NotNull Supplier<MarketSettings> settings,
                        @NotNull Clock clock, @NotNull Logger logger) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.escrow = Objects.requireNonNull(escrow, "escrow");
        this.payouts = Objects.requireNonNull(payouts, "payouts");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** How an action ended. */
    public enum Status {
        /** It went through. */
        OK,
        /** The listing or order is gone, closed, or changed since the player saw it. Nothing was charged. */
        UNAVAILABLE,
        /** The player tried to trade with themselves. */
        OWN_ITEM,
        /** The player cannot afford it. */
        INSUFFICIENT_FUNDS,
        /** No economy plugin is available. */
        NO_ECONOMY,
        /** The player is at their listing or order limit. */
        LIMIT_REACHED,
        /** The player's collection bin is full. */
        BIN_FULL,
        /** The price is below the minimum. */
        PRICE_TOO_LOW,
        /** The price is above the maximum. */
        PRICE_TOO_HIGH,
        /** The price has more decimal places than the economy uses. */
        INVALID_PRICE,
        /** The quantity is out of range. */
        BAD_QUANTITY,
        /** The material may not be traded. */
        BLACKLISTED,
        /** The feature is turned off in config.yml. */
        DISABLED,
        /** The database or economy failed. Nothing was changed. */
        ERROR
    }

    /**
     * The result of a purchase.
     *
     * @param status  how it ended
     * @param listing the listing as sold, or as last seen on failure
     * @param sale    price, tax and seller earnings
     * @param binEntry the collection bin entry holding the bought item, when {@link Status#OK}
     */
    public record PurchaseOutcome(@NotNull Status status, @NotNull Listing listing, @Nullable SaleBreakdown sale,
                                  @Nullable UUID binEntry) {
    }

    /**
     * The result of creating a listing.
     *
     * @param status  how it ended
     * @param listing the new listing, when {@link Status#OK}
     * @param fee     the listing fee charged
     */
    public record ListingOutcome(@NotNull Status status, @Nullable Listing listing, @NotNull BigDecimal fee) {
    }

    /**
     * The result of creating a buy order.
     *
     * @param status how it ended
     * @param order  the new order, when {@link Status#OK}
     * @param cost   escrow and fee charged
     */
    public record OrderOutcome(@NotNull Status status, @Nullable BuyOrder order,
                               @Nullable MarketPricing.OrderCost cost) {
    }

    /**
     * The result of delivering items to a buy order.
     *
     * @param status   how it ended
     * @param order    the order after the delivery, or as last seen on failure
     * @param earnings payout, tax and the deliverer's earnings
     */
    public record DeliveryOutcome(@NotNull Status status, @NotNull BuyOrder order, @Nullable SaleBreakdown earnings) {
    }

    // ================================================================== auction house

    /**
     * Buys a listing at the price the buyer saw.
     *
     * @param buyerId   the buyer
     * @param buyerName the buyer's name
     * @param seen      the listing as shown to the buyer; the purchase fails if it changed since
     * @return the outcome, never failed
     */
    public @NotNull CompletableFuture<PurchaseOutcome> buy(@NotNull UUID buyerId, @NotNull String buyerName,
                                                           @NotNull Listing seen) {
        Objects.requireNonNull(buyerId, "buyerId");
        Objects.requireNonNull(buyerName, "buyerName");
        Objects.requireNonNull(seen, "seen");
        MarketSettings current = settings.get();
        if (!current.auction().enabled()) {
            return done(new PurchaseOutcome(Status.DISABLED, seen, null, null));
        }
        if (seen.sellerId().equals(buyerId)) {
            return done(new PurchaseOutcome(Status.OWN_ITEM, seen, null, null));
        }
        if (!seen.isPurchasable(clock.instant())) {
            return done(new PurchaseOutcome(Status.UNAVAILABLE, seen, null, null));
        }
        if (!escrow.economy().isAvailable()) {
            return done(new PurchaseOutcome(Status.NO_ECONOMY, seen, null, null));
        }
        SaleBreakdown sale = new MarketPricing(current).sale(seen.price(), seen.salesTaxPercent());
        return withHold(buyerId, seen.price(), "purchase of listing " + seen.id(),
                hold -> repository.purchase(seen.id(), buyerId, buyerName, seen.version(), sale.tax(), clock.instant())
                        .thenApply(result -> result.map(purchase -> new PurchaseOutcome(Status.OK, purchase.listing(),
                                sale, purchase.binEntryId()))),
                status -> new PurchaseOutcome(status, seen, null, null),
                new PurchaseOutcome(Status.UNAVAILABLE, seen, null, null));
    }

    /**
     * Lists an item. The caller has already taken the item from the seller and must give it back unless the
     * outcome is {@link Status#OK}.
     *
     * @param sellerId    the seller
     * @param sellerName  the seller's name
     * @param item        the item, already removed from the seller's inventory
     * @param price       the asking price
     * @param duration    how long it is for sale
     * @param maxListings the seller's listing limit, including permission and claim bonuses
     * @param taxDiscount the seller's sales tax discount in percentage points
     * @param chargeFee   whether the listing fee applies; {@code false} for players with the fee bypass
     * @return the outcome, never failed
     */
    public @NotNull CompletableFuture<ListingOutcome> createListing(@NotNull UUID sellerId, @NotNull String sellerName,
                                                                    @NotNull ItemSnapshot item,
                                                                    @NotNull BigDecimal price,
                                                                    @NotNull Duration duration, int maxListings,
                                                                    @NotNull BigDecimal taxDiscount,
                                                                    boolean chargeFee) {
        Objects.requireNonNull(sellerId, "sellerId");
        Objects.requireNonNull(sellerName, "sellerName");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(taxDiscount, "taxDiscount");
        MarketSettings current = settings.get();
        MarketPricing pricing = new MarketPricing(current);
        if (!current.auction().enabled()) {
            return done(new ListingOutcome(Status.DISABLED, null, BigDecimal.ZERO));
        }
        if (current.auction().blacklist().materials().contains(item.material())
                || current.auction().blacklist().isNameBlocked(item.plainName())) {
            return done(new ListingOutcome(Status.BLACKLISTED, null, BigDecimal.ZERO));
        }
        Status priceStatus = priceStatus(pricing.checkListingPrice(price));
        if (priceStatus != Status.OK) {
            return done(new ListingOutcome(priceStatus, null, BigDecimal.ZERO));
        }
        if (!escrow.economy().isAvailable()) {
            return done(new ListingOutcome(Status.NO_ECONOMY, null, BigDecimal.ZERO));
        }
        Instant now = clock.instant();
        String category = current.auction().categories().categoryOf(item.material())
                .map(MarketCategory::key).orElse(MarketCategory.ALL_KEY);
        Listing listing = Listing.create(sellerId, sellerName, item, price, pricing.salesTaxPercent(taxDiscount),
                category, now, duration);
        BigDecimal fee = chargeFee ? pricing.listingFee(price) : BigDecimal.ZERO;
        TransactionRecord feeRecord = fee.signum() > 0
                ? TransactionRecord.payment(TransactionType.LISTING_FEE, listing.id(), sellerId, item.material(), fee,
                now)
                : null;
        int maxBin = current.collectionBin().maxItems();
        return withHold(sellerId, fee, "listing fee " + listing.id(),
                hold -> repository.createListing(listing, maxListings, maxBin, feeRecord).thenApply(result ->
                        switch (result) {
                            case CREATED -> Optional.of(new ListingOutcome(Status.OK, listing, fee));
                            case LIMIT_REACHED -> Optional.of(new ListingOutcome(Status.LIMIT_REACHED, null, fee));
                            case BIN_FULL -> Optional.of(new ListingOutcome(Status.BIN_FULL, null, fee));
                        }),
                status -> new ListingOutcome(status, null, fee),
                new ListingOutcome(Status.ERROR, null, fee));
    }

    /**
     * Cancels a seller's own listing; the item goes to their collection bin.
     *
     * @param sellerId  the seller
     * @param listingId the listing
     * @return the cancelled listing, or empty if it was not theirs or no longer active
     */
    public @NotNull CompletableFuture<Optional<Listing>> cancelListing(@NotNull UUID sellerId,
                                                                       @NotNull UUID listingId) {
        return repository.cancelListing(listingId, sellerId, clock.instant());
    }

    // ================================================================== buy orders

    /**
     * Creates a buy order, taking its full value into escrow plus the creation fee.
     *
     * @param buyerId   the buyer
     * @param buyerName the buyer's name
     * @param material  the material wanted
     * @param quantity  how many
     * @param unitPrice the price per item
     * @param duration  how long it stays open
     * @param maxOrders the buyer's order limit
     * @param chargeFee whether the creation fee applies; {@code false} for players with the fee bypass
     * @return the outcome, never failed
     */
    public @NotNull CompletableFuture<OrderOutcome> createOrder(@NotNull UUID buyerId, @NotNull String buyerName,
                                                                @NotNull Material material, int quantity,
                                                                @NotNull BigDecimal unitPrice,
                                                                @NotNull Duration duration, int maxOrders,
                                                                boolean chargeFee) {
        Objects.requireNonNull(buyerId, "buyerId");
        Objects.requireNonNull(buyerName, "buyerName");
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(unitPrice, "unitPrice");
        Objects.requireNonNull(duration, "duration");
        MarketSettings current = settings.get();
        MarketPricing pricing = new MarketPricing(current);
        if (!current.orders().enabled()) {
            return done(new OrderOutcome(Status.DISABLED, null, null));
        }
        if (current.orders().blacklist().contains(material) || AIR.contains(material)) {
            return done(new OrderOutcome(Status.BLACKLISTED, null, null));
        }
        if (quantity < 1 || quantity > current.orders().maxQuantity()) {
            return done(new OrderOutcome(Status.BAD_QUANTITY, null, null));
        }
        Status priceStatus = priceStatus(pricing.checkUnitPrice(unitPrice));
        if (priceStatus != Status.OK) {
            return done(new OrderOutcome(priceStatus, null, null));
        }
        if (!escrow.economy().isAvailable()) {
            return done(new OrderOutcome(Status.NO_ECONOMY, null, null));
        }
        Instant now = clock.instant();
        BuyOrder order = BuyOrder.create(buyerId, buyerName, material, quantity, unitPrice, now, duration);
        MarketPricing.OrderCost fullCost = pricing.orderCost(unitPrice, quantity);
        MarketPricing.OrderCost cost = chargeFee ? fullCost : new MarketPricing.OrderCost(fullCost.escrow(),
                BigDecimal.ZERO);
        TransactionRecord escrowRecord = TransactionRecord.payment(TransactionType.ORDER_ESCROW, order.id(), buyerId,
                material, cost.escrow(), now);
        TransactionRecord feeRecord = cost.fee().signum() > 0
                ? TransactionRecord.payment(TransactionType.ORDER_FEE, order.id(), buyerId, material, cost.fee(), now)
                : null;
        return withHold(buyerId, cost.total(), "buy order " + order.id(),
                hold -> repository.createOrder(order, maxOrders, escrowRecord, feeRecord).thenApply(result ->
                        switch (result) {
                            case CREATED -> Optional.of(new OrderOutcome(Status.OK, order, cost));
                            case LIMIT_REACHED, BIN_FULL -> Optional.of(new OrderOutcome(Status.LIMIT_REACHED, null,
                                    cost));
                        }),
                status -> new OrderOutcome(status, null, cost),
                new OrderOutcome(Status.ERROR, null, cost));
    }

    /**
     * Delivers items to a buy order. The caller has already taken the items from the seller's inventory and
     * must give them back unless the outcome is {@link Status#OK}.
     *
     * @param sellerId   the player delivering
     * @param sellerName their name
     * @param seen       the order as shown to them
     * @param items      the items taken, all of the order's material, at most its remaining amount
     * @return the outcome, never failed
     */
    public @NotNull CompletableFuture<DeliveryOutcome> deliver(@NotNull UUID sellerId, @NotNull String sellerName,
                                                               @NotNull BuyOrder seen,
                                                               @NotNull List<ItemSnapshot> items) {
        Objects.requireNonNull(sellerId, "sellerId");
        Objects.requireNonNull(sellerName, "sellerName");
        Objects.requireNonNull(seen, "seen");
        List<ItemSnapshot> delivered = List.copyOf(items);
        MarketSettings current = settings.get();
        if (!current.orders().enabled()) {
            return done(new DeliveryOutcome(Status.DISABLED, seen, null));
        }
        if (seen.buyerId().equals(sellerId)) {
            return done(new DeliveryOutcome(Status.OWN_ITEM, seen, null));
        }
        int units = delivered.stream().mapToInt(ItemSnapshot::amount).sum();
        if (delivered.isEmpty() || units > seen.remaining()) {
            return done(new DeliveryOutcome(Status.BAD_QUANTITY, seen, null));
        }
        SaleBreakdown earnings = new MarketPricing(current).delivery(seen, units);
        return guard(repository.deliver(seen.id(), sellerId, sellerName, delivered, earnings.tax(), clock.instant())
                        .thenApply(result -> result
                                .map(delivery -> {
                                    payouts.drain();
                                    return new DeliveryOutcome(Status.OK, delivery.order(), earnings);
                                })
                                .orElseGet(() -> new DeliveryOutcome(Status.UNAVAILABLE, seen, null))),
                new DeliveryOutcome(Status.ERROR, seen, null), "deliver to order " + seen.id());
    }

    /**
     * Cancels a buyer's own order. Its remaining escrow is refunded through the payout queue.
     *
     * @param buyerId the buyer
     * @param orderId the order
     * @return the closure, or empty if it was not theirs or no longer active
     */
    public @NotNull CompletableFuture<Optional<Results.OrderClosure>> cancelOrder(@NotNull UUID buyerId,
                                                                                 @NotNull UUID orderId) {
        return repository.closeOrder(orderId, BuyOrderStatus.CANCELLED, buyerId, clock.instant())
                .thenApply(closure -> {
                    closure.ifPresent(ignored -> payouts.drain());
                    return closure;
                });
    }

    // ================================================================== helpers

    /**
     * Takes {@code amount} into escrow, runs the database step, then captures the hold if the step
     * succeeded or refunds it otherwise.
     *
     * @param playerId    who pays
     * @param amount      how much, possibly zero
     * @param reason      for logs
     * @param step        the database step; an empty result means "not applied"
     * @param failure     builds the outcome for a status other than OK
     * @param notApplied  the outcome when the step returned empty
     */
    private <T> @NotNull CompletableFuture<T> withHold(@NotNull UUID playerId, @NotNull BigDecimal amount,
                                                       @NotNull String reason,
                                                       @NotNull Function<EscrowHold,
                                                               CompletableFuture<Optional<T>>> step,
                                                       @NotNull Function<Status, T> failure,
                                                       @NotNull T notApplied) {
        CompletableFuture<T> result = new CompletableFuture<>();
        escrow.hold(playerId, amount, reason).whenComplete((hold, holdError) -> {
            if (holdError != null) {
                result.complete(failure.apply(holdFailure(holdError, reason)));
                return;
            }
            CompletableFuture<Optional<T>> applied;
            try {
                applied = step.apply(hold);
            } catch (RuntimeException e) {
                applied = CompletableFuture.failedFuture(e);
            }
            applied.whenComplete((outcome, stepError) -> {
                if (stepError != null) {
                    logger.log(Level.WARNING, "Market action failed (" + reason + "); the payment was refunded",
                            unwrap(stepError));
                    // Report only once the money is back, so "you were not charged" is already true.
                    hold.release().whenComplete((ignored, refundError) -> result.complete(failure.apply(Status.ERROR)));
                } else if (outcome.isEmpty() || !isOk(outcome.get())) {
                    T answer = outcome.orElse(notApplied);
                    hold.release().whenComplete((ignored, refundError) -> result.complete(answer));
                } else {
                    hold.capture();
                    payouts.drain();
                    result.complete(outcome.get());
                }
            });
        });
        return result;
    }

    private <T> @NotNull CompletableFuture<T> guard(@NotNull CompletableFuture<T> future, @NotNull T onError,
                                                    @NotNull String what) {
        return future.exceptionally(error -> {
            logger.log(Level.WARNING, "Market action failed (" + what + ")", unwrap(error));
            return onError;
        });
    }

    private @NotNull Status holdFailure(@NotNull Throwable error, @NotNull String reason) {
        Throwable cause = unwrap(error);
        if (cause instanceof EconomyException economy) {
            if (economy.status() == EconomyResult.Status.INSUFFICIENT_FUNDS) {
                return Status.INSUFFICIENT_FUNDS;
            }
            if (economy.status() == EconomyResult.Status.UNAVAILABLE) {
                return Status.NO_ECONOMY;
            }
        }
        logger.log(Level.WARNING, "Could not take payment (" + reason + ")", cause);
        return Status.ERROR;
    }

    private static boolean isOk(@NotNull Object outcome) {
        return switch (outcome) {
            case PurchaseOutcome p -> p.status() == Status.OK;
            case ListingOutcome l -> l.status() == Status.OK;
            case OrderOutcome o -> o.status() == Status.OK;
            default -> false;
        };
    }

    private static @NotNull Status priceStatus(@NotNull MarketPricing.PriceCheck check) {
        return switch (check) {
            case OK -> Status.OK;
            case TOO_LOW -> Status.PRICE_TOO_LOW;
            case TOO_PRECISE -> Status.INVALID_PRICE;
            case TOO_HIGH -> Status.PRICE_TOO_HIGH;
        };
    }

    private static @NotNull Throwable unwrap(@NotNull Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }

    private static <T> @NotNull CompletableFuture<T> done(@NotNull T value) {
        return CompletableFuture.completedFuture(value);
    }
}
