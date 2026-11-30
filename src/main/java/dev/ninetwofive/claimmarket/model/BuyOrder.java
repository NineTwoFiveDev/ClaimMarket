package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A standing offer to buy a quantity of one material at a fixed price per item. Immutable: every change
 * returns a new order with {@link #version()} one higher, which the repository uses to apply concurrent
 * deliveries one at a time.
 *
 * <p>The buyer pays the full value up front. That money is the order's {@link #escrow()}: it always equals
 * {@code unitPrice * remaining()} while the order is active, so every delivery is paid from money that is
 * already held and an order can never pay out more than it collected. When the order closes early, the
 * escrow left is refunded and the closed order holds none.</p>
 *
 * @param id        unique id
 * @param buyerId   buyer's UUID
 * @param buyerName buyer's name when created, for display
 * @param material  the material wanted
 * @param quantity  how many items were ordered, at least 1
 * @param delivered how many have been delivered so far
 * @param unitPrice price paid per item
 * @param escrow    money still held for undelivered items
 * @param createdAt when it was created
 * @param expiresAt when it stops accepting deliveries
 * @param status    current state
 * @param closedAt  when it left {@link BuyOrderStatus#ACTIVE}
 * @param version   optimistic lock version, starting at 0
 */
public record BuyOrder(@NotNull UUID id, @NotNull UUID buyerId, @NotNull String buyerName,
                       @NotNull Material material, int quantity, int delivered, @NotNull BigDecimal unitPrice,
                       @NotNull BigDecimal escrow, @NotNull Instant createdAt, @NotNull Instant expiresAt,
                       @NotNull BuyOrderStatus status, @Nullable Instant closedAt, long version) {

    /** Validates the record components and the escrow invariant. */
    public BuyOrder {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(buyerId, "buyerId");
        Objects.requireNonNull(buyerName, "buyerName");
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(unitPrice, "unitPrice");
        Objects.requireNonNull(escrow, "escrow");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(status, "status");
        if (quantity < 1 || delivered < 0 || delivered > quantity) {
            throw new IllegalArgumentException("Invalid quantities: " + delivered + "/" + quantity);
        }
        if (unitPrice.signum() < 0) {
            throw new IllegalArgumentException("unitPrice must be at least 0: " + unitPrice);
        }
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be at least 0");
        }
        if (status == BuyOrderStatus.ACTIVE) {
            if (closedAt != null || delivered == quantity) {
                throw new IllegalArgumentException("an active order is open and not yet full");
            }
            BigDecimal expected = unitPrice.multiply(BigDecimal.valueOf((long) quantity - delivered));
            if (escrow.compareTo(expected) != 0) {
                throw new IllegalArgumentException("escrow " + escrow + " must equal " + expected);
            }
        } else {
            if (closedAt == null) {
                throw new IllegalArgumentException("a closed order needs a close time");
            }
            if (escrow.signum() != 0) {
                throw new IllegalArgumentException("a closed order holds no escrow");
            }
            if (status == BuyOrderStatus.COMPLETED && delivered != quantity) {
                throw new IllegalArgumentException("a completed order is full");
            }
        }
    }

    /**
     * Creates a new active order. The caller must already have taken {@link #totalValue(BigDecimal, int)}
     * from the buyer.
     *
     * @param buyerId   buyer's UUID
     * @param buyerName buyer's name
     * @param material  the material wanted
     * @param quantity  how many, at least 1
     * @param unitPrice price per item
     * @param now       creation time
     * @param duration  how long it accepts deliveries, positive
     * @return the order, version 0, with the full value in escrow
     */
    public static @NotNull BuyOrder create(@NotNull UUID buyerId, @NotNull String buyerName,
                                           @NotNull Material material, int quantity, @NotNull BigDecimal unitPrice,
                                           @NotNull Instant now, @NotNull Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException("duration must be positive");
        }
        return new BuyOrder(UUID.randomUUID(), buyerId, buyerName, material, quantity, 0, unitPrice,
                totalValue(unitPrice, quantity), now, now.plus(duration), BuyOrderStatus.ACTIVE, null, 0L);
    }

    /**
     * Returns what an order of {@code quantity} items at {@code unitPrice} costs in total.
     *
     * @param unitPrice price per item
     * @param quantity  item count
     * @return the exact total
     */
    public static @NotNull BigDecimal totalValue(@NotNull BigDecimal unitPrice, int quantity) {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }

    /**
     * Returns how many items are still wanted.
     *
     * @return the remaining quantity
     */
    public int remaining() {
        return quantity - delivered;
    }

    /**
     * Returns whether deliveries are accepted at {@code now}.
     *
     * @param now the current time
     * @return {@code true} if active and not past expiry
     */
    public boolean acceptsDeliveries(@NotNull Instant now) {
        return status == BuyOrderStatus.ACTIVE && now.isBefore(expiresAt);
    }

    /**
     * Returns whether the order is still active but its time is up.
     *
     * @param now the current time
     * @return {@code true} if it is due to expire
     */
    public boolean isDueToExpire(@NotNull Instant now) {
        return status == BuyOrderStatus.ACTIVE && !now.isBefore(expiresAt);
    }

    /**
     * Returns the gross payout for delivering {@code units} items, before the fulfilment tax.
     *
     * @param units item count, 1 to {@link #remaining()}
     * @return the gross payout, taken from escrow
     */
    public @NotNull BigDecimal payoutFor(int units) {
        requireUnits(units);
        return unitPrice.multiply(BigDecimal.valueOf(units));
    }

    /**
     * Records a delivery. The order completes when the last item arrives.
     *
     * @param units item count, 1 to {@link #remaining()}
     * @param now   delivery time, before expiry
     * @return the updated order
     * @throws IllegalStateException if the order does not accept deliveries at {@code now}
     */
    public @NotNull BuyOrder deliver(int units, @NotNull Instant now) {
        Objects.requireNonNull(now, "now");
        if (!acceptsDeliveries(now)) {
            throw new IllegalStateException("Order " + id + " does not accept deliveries (" + status + ")");
        }
        BigDecimal payout = payoutFor(units);
        int newDelivered = delivered + units;
        boolean full = newDelivered == quantity;
        return new BuyOrder(id, buyerId, buyerName, material, quantity, newDelivered, unitPrice,
                full ? BigDecimal.ZERO : escrow.subtract(payout), createdAt, expiresAt,
                full ? BuyOrderStatus.COMPLETED : BuyOrderStatus.ACTIVE, full ? now : null, version + 1);
    }

    /**
     * Closes the order early. The buyer is owed this order's current {@link #escrow()}.
     *
     * @param reason {@link BuyOrderStatus#EXPIRED}, {@link BuyOrderStatus#CANCELLED} or
     *               {@link BuyOrderStatus#REMOVED}
     * @param now    the current time; for {@code EXPIRED} at or after expiry
     * @return the closed order, holding no escrow
     * @throws IllegalStateException if the order is not active, or not yet due for {@code EXPIRED}
     */
    public @NotNull BuyOrder close(@NotNull BuyOrderStatus reason, @NotNull Instant now) {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(now, "now");
        if (reason == BuyOrderStatus.ACTIVE || reason == BuyOrderStatus.COMPLETED) {
            throw new IllegalArgumentException("close() is for expiring, cancelling or removing, not " + reason);
        }
        if (status != BuyOrderStatus.ACTIVE) {
            throw new IllegalStateException("Order " + id + " is already closed (" + status + ")");
        }
        if (reason == BuyOrderStatus.EXPIRED && !isDueToExpire(now)) {
            throw new IllegalStateException("Order " + id + " is not due to expire");
        }
        return new BuyOrder(id, buyerId, buyerName, material, quantity, delivered, unitPrice, BigDecimal.ZERO,
                createdAt, expiresAt, reason, now, version + 1);
    }

    private void requireUnits(int units) {
        if (units < 1 || units > remaining()) {
            throw new IllegalArgumentException("units must be 1-" + remaining() + ": " + units);
        }
    }
}
