package dev.ninetwofive.claimmarket.storage;

import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.PendingPayout;
import java.math.BigDecimal;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** Results of the repository's atomic market operations. */
public final class Results {

    private Results() {
    }

    /** Outcome of creating a listing or an order. */
    public enum Create {
        /** Saved. */
        CREATED,
        /** The player already has their maximum; nothing was saved. */
        LIMIT_REACHED,
        /** The player's collection bin is full; nothing was saved. */
        BIN_FULL
    }

    /**
     * A completed purchase.
     *
     * @param listing the listing, now {@code SOLD}
     * @param payout  the seller's earnings, saved for payment, or {@code null} if they earned nothing
     * @param binEntryId the bin entry holding the item for the buyer until it is handed over
     */
    public record Purchase(@NotNull Listing listing, @Nullable PendingPayout payout,
                           @NotNull java.util.UUID binEntryId) {

        /** Validates the record components. */
        public Purchase {
            Objects.requireNonNull(listing, "listing");
            Objects.requireNonNull(binEntryId, "binEntryId");
        }
    }

    /**
     * A completed delivery to a buy order.
     *
     * @param order  the order after the delivery
     * @param payout the deliverer's earnings, saved for payment, or {@code null} if they earned nothing
     */
    public record Delivery(@NotNull BuyOrder order, @Nullable PendingPayout payout) {

        /** Validates the record components. */
        public Delivery {
            Objects.requireNonNull(order, "order");
        }
    }

    /**
     * A buy order closed before it filled.
     *
     * @param order  the order after closing
     * @param refund the escrow returned to the buyer
     * @param payout the refund, saved for payment, or {@code null} if nothing was left in escrow
     */
    public record OrderClosure(@NotNull BuyOrder order, @NotNull BigDecimal refund, @Nullable PendingPayout payout) {

        /** Validates the record components. */
        public OrderClosure {
            Objects.requireNonNull(order, "order");
            Objects.requireNonNull(refund, "refund");
        }
    }
}
