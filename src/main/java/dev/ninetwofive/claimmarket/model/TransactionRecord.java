package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One line of the market's money ledger. Records are written in the same database transaction as the
 * change they describe and never modified, so the ledger can always explain every balance change.
 *
 * <p>For sales and deliveries, {@code payerId} is who paid (the listing buyer, or the order's buyer
 * through escrow) and {@code payeeId} is who received the {@code net} amount. For fees, escrow and refunds
 * only one side is set.</p>
 *
 * @param id          unique id
 * @param type        what happened
 * @param referenceId the listing or order it belongs to
 * @param payerId     who paid, or {@code null}
 * @param payeeId     who was paid, or {@code null}
 * @param material    the item involved
 * @param amount      item count, 0 for pure money records
 * @param gross       the full amount before tax
 * @param tax         tax or fee kept by the server
 * @param net         what the payee received: {@code gross - tax}
 * @param createdAt   when it happened
 */
public record TransactionRecord(@NotNull UUID id, @NotNull TransactionType type, @NotNull UUID referenceId,
                                @Nullable UUID payerId, @Nullable UUID payeeId, @NotNull Material material,
                                int amount, @NotNull BigDecimal gross, @NotNull BigDecimal tax,
                                @NotNull BigDecimal net, @NotNull Instant createdAt) {

    /** Validates the record components. */
    public TransactionRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(referenceId, "referenceId");
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(gross, "gross");
        Objects.requireNonNull(tax, "tax");
        Objects.requireNonNull(net, "net");
        Objects.requireNonNull(createdAt, "createdAt");
        if (payerId == null && payeeId == null) {
            throw new IllegalArgumentException("a transaction has a payer, a payee or both");
        }
        if (amount < 0 || gross.signum() < 0 || tax.signum() < 0 || net.signum() < 0) {
            throw new IllegalArgumentException("amounts must not be negative");
        }
        if (gross.subtract(tax).compareTo(net) != 0) {
            throw new IllegalArgumentException("net must equal gross - tax: " + gross + " - " + tax + " != " + net);
        }
    }

    /**
     * Records a listing purchase.
     *
     * @param listing  the listing, as it was before the sale
     * @param buyerId  the buyer
     * @param tax      sales tax kept by the server
     * @param now      sale time
     * @return the record
     */
    public static @NotNull TransactionRecord sale(@NotNull Listing listing, @NotNull UUID buyerId,
                                                  @NotNull BigDecimal tax, @NotNull Instant now) {
        return new TransactionRecord(UUID.randomUUID(), TransactionType.LISTING_SALE, listing.id(), buyerId,
                listing.sellerId(), listing.item().material(), listing.item().amount(), listing.price(), tax,
                listing.price().subtract(tax), now);
    }

    /**
     * Records a buy order delivery.
     *
     * @param order    the order, as it was before the delivery
     * @param sellerId the player who delivered
     * @param units    items delivered
     * @param tax      fulfilment tax kept by the server
     * @param now      delivery time
     * @return the record
     */
    public static @NotNull TransactionRecord delivery(@NotNull BuyOrder order, @NotNull UUID sellerId, int units,
                                                      @NotNull BigDecimal tax, @NotNull Instant now) {
        BigDecimal gross = order.payoutFor(units);
        return new TransactionRecord(UUID.randomUUID(), TransactionType.ORDER_DELIVERY, order.id(),
                order.buyerId(), sellerId, order.material(), units, gross, tax, gross.subtract(tax), now);
    }

    /**
     * Records money a player paid to the server or into escrow: a fee or an order's escrow.
     *
     * @param type        {@link TransactionType#LISTING_FEE}, {@link TransactionType#ORDER_FEE} or
     *                    {@link TransactionType#ORDER_ESCROW}
     * @param referenceId the listing or order
     * @param payerId     who paid
     * @param material    the item involved
     * @param amount      the amount paid
     * @param now         payment time
     * @return the record; fees are entirely tax, escrow is entirely held
     */
    public static @NotNull TransactionRecord payment(@NotNull TransactionType type, @NotNull UUID referenceId,
                                                     @NotNull UUID payerId, @NotNull Material material,
                                                     @NotNull BigDecimal amount, @NotNull Instant now) {
        boolean fee = switch (type) {
            case LISTING_FEE, ORDER_FEE -> true;
            case ORDER_ESCROW -> false;
            default -> throw new IllegalArgumentException("Not a payment type: " + type);
        };
        return new TransactionRecord(UUID.randomUUID(), type, referenceId, payerId, null, material, 0, amount,
                fee ? amount : BigDecimal.ZERO, fee ? BigDecimal.ZERO : amount, now);
    }

    /**
     * Records unspent escrow returned to an order's buyer.
     *
     * @param order  the order, as it was before closing
     * @param now    refund time
     * @return the record
     */
    public static @NotNull TransactionRecord refund(@NotNull BuyOrder order, @NotNull Instant now) {
        return new TransactionRecord(UUID.randomUUID(), TransactionType.ORDER_REFUND, order.id(), null,
                order.buyerId(), order.material(), order.remaining(), order.escrow(), BigDecimal.ZERO,
                order.escrow(), now);
    }
}
