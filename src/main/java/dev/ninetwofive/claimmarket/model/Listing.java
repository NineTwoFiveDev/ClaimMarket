package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An item for sale on the auction house. Immutable: every change returns a new listing with
 * {@link #version()} one higher.
 *
 * <p>The version is what makes purchases race-free. The repository only applies a change if the row still
 * has the version the change was made from, so when two players click "buy" at the same moment exactly one
 * update succeeds and the other sees {@link ListingStatus#SOLD} and is never charged.</p>
 *
 * <p>The sales tax percent is fixed when the item is listed, so the seller knows what they will receive and
 * a later config change or lost claim perk cannot change the deal.</p>
 *
 * @param id              unique id
 * @param sellerId        seller's UUID
 * @param sellerName      seller's name when listed, for display
 * @param item            the item for sale
 * @param price           price for the whole stack
 * @param salesTaxPercent tax taken from the price when it sells, 0 to 100
 * @param category        the category key it is shown under
 * @param listedAt        when it was listed
 * @param expiresAt       when it stops being for sale
 * @param status          current state
 * @param buyerId         the buyer, once {@link ListingStatus#SOLD}
 * @param closedAt        when it left {@link ListingStatus#ACTIVE}
 * @param version         optimistic lock version, starting at 0
 */
public record Listing(@NotNull UUID id, @NotNull UUID sellerId, @NotNull String sellerName,
                      @NotNull ItemSnapshot item, @NotNull BigDecimal price, @NotNull BigDecimal salesTaxPercent,
                      @NotNull String category, @NotNull Instant listedAt, @NotNull Instant expiresAt,
                      @NotNull ListingStatus status, @Nullable UUID buyerId, @Nullable Instant closedAt,
                      long version) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Validates the record components. */
    public Listing {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sellerId, "sellerId");
        Objects.requireNonNull(sellerName, "sellerName");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(salesTaxPercent, "salesTaxPercent");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(listedAt, "listedAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(status, "status");
        if (price.signum() < 0) {
            throw new IllegalArgumentException("price must be at least 0: " + price);
        }
        if (salesTaxPercent.signum() < 0 || salesTaxPercent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("salesTaxPercent must be 0-100: " + salesTaxPercent);
        }
        if (!expiresAt.isAfter(listedAt)) {
            throw new IllegalArgumentException("expiresAt must be after listedAt");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be at least 0");
        }
        if (status == ListingStatus.ACTIVE && (buyerId != null || closedAt != null)) {
            throw new IllegalArgumentException("an active listing has no buyer or close time");
        }
        if (status.isFinal() && closedAt == null) {
            throw new IllegalArgumentException("a closed listing needs a close time");
        }
        if ((status == ListingStatus.SOLD) != (buyerId != null)) {
            throw new IllegalArgumentException("exactly the sold listings have a buyer");
        }
    }

    /**
     * Creates a new active listing.
     *
     * @param sellerId        seller's UUID
     * @param sellerName      seller's name
     * @param item            the item
     * @param price           price for the stack
     * @param salesTaxPercent tax percent locked in for this listing
     * @param category        category key
     * @param now             the listing time
     * @param duration        how long it is for sale, positive
     * @return the listing, version 0
     */
    public static @NotNull Listing create(@NotNull UUID sellerId, @NotNull String sellerName,
                                          @NotNull ItemSnapshot item, @NotNull BigDecimal price,
                                          @NotNull BigDecimal salesTaxPercent, @NotNull String category,
                                          @NotNull Instant now, @NotNull Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException("duration must be positive");
        }
        return new Listing(UUID.randomUUID(), sellerId, sellerName, item, price, salesTaxPercent, category,
                now, now.plus(duration), ListingStatus.ACTIVE, null, null, 0L);
    }

    /**
     * Returns whether the listing can be bought at {@code now}: active and not past its expiry.
     *
     * @param now the current time
     * @return {@code true} if it can be bought
     */
    public boolean isPurchasable(@NotNull Instant now) {
        return status == ListingStatus.ACTIVE && now.isBefore(expiresAt);
    }

    /**
     * Returns whether the listing is still active but its time is up, so the expiry task should close it.
     *
     * @param now the current time
     * @return {@code true} if it is due to expire
     */
    public boolean isDueToExpire(@NotNull Instant now) {
        return status == ListingStatus.ACTIVE && !now.isBefore(expiresAt);
    }

    /**
     * Returns how long the listing has left, never negative.
     *
     * @param now the current time
     * @return the time left, zero once expired or closed
     */
    public @NotNull Duration timeLeft(@NotNull Instant now) {
        if (status != ListingStatus.ACTIVE || !now.isBefore(expiresAt)) {
            return Duration.ZERO;
        }
        return Duration.between(now, expiresAt);
    }

    /**
     * Marks the listing sold.
     *
     * @param buyer the buyer, who must not be the seller
     * @param now   the sale time, before expiry
     * @return the sold listing
     * @throws IllegalStateException if it is not purchasable at {@code now}
     * @throws IllegalArgumentException if the buyer is the seller
     */
    public @NotNull Listing sold(@NotNull UUID buyer, @NotNull Instant now) {
        Objects.requireNonNull(buyer, "buyer");
        if (buyer.equals(sellerId)) {
            throw new IllegalArgumentException("A seller cannot buy their own listing");
        }
        if (!isPurchasable(now)) {
            throw new IllegalStateException("Listing " + id + " is not for sale (" + status + ")");
        }
        return close(ListingStatus.SOLD, buyer, now);
    }

    /**
     * Marks the listing expired.
     *
     * @param now the current time, at or after expiry
     * @return the expired listing
     * @throws IllegalStateException if it is not due to expire
     */
    public @NotNull Listing expired(@NotNull Instant now) {
        if (!isDueToExpire(now)) {
            throw new IllegalStateException("Listing " + id + " is not due to expire (" + status + ")");
        }
        return close(ListingStatus.EXPIRED, null, now);
    }

    /**
     * Marks the listing cancelled by its seller.
     *
     * @param now the current time
     * @return the cancelled listing
     * @throws IllegalStateException if it is not active
     */
    public @NotNull Listing cancelled(@NotNull Instant now) {
        requireActive();
        return close(ListingStatus.CANCELLED, null, now);
    }

    /**
     * Marks the listing removed by an admin.
     *
     * @param now the current time
     * @return the removed listing
     * @throws IllegalStateException if it is not active
     */
    public @NotNull Listing removed(@NotNull Instant now) {
        requireActive();
        return close(ListingStatus.REMOVED, null, now);
    }

    /**
     * Returns the sales tax this listing pays when it sells, rounded half-up.
     *
     * @param decimalPlaces the economy's decimal places
     * @return the tax amount
     */
    public @NotNull BigDecimal salesTax(int decimalPlaces) {
        return Money.percentOf(price, salesTaxPercent, decimalPlaces);
    }

    private void requireActive() {
        if (status != ListingStatus.ACTIVE) {
            throw new IllegalStateException("Listing " + id + " is already closed (" + status + ")");
        }
    }

    private @NotNull Listing close(@NotNull ListingStatus newStatus, @Nullable UUID buyer, @NotNull Instant now) {
        Objects.requireNonNull(now, "now");
        return new Listing(id, sellerId, sellerName, item, price, salesTaxPercent, category, listedAt, expiresAt,
                newStatus, buyer, now, version + 1);
    }
}
