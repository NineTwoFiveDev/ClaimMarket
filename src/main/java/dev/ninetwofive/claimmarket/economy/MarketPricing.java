package dev.ninetwofive.claimmarket.economy;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.Money;
import java.math.BigDecimal;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Prices, fees and taxes for one configuration. Pure arithmetic with no economy calls, so the numbers a
 * player sees in a menu are the numbers they are charged.
 *
 * <p>Taxes are rounded half-up to the economy's decimal places and subtracted from the gross amount, so
 * {@code tax + net == gross} exactly and no fraction of a cent is ever created or lost.</p>
 */
public final class MarketPricing {

    private final MarketSettings settings;

    /**
     * Creates the calculator.
     *
     * @param settings the active settings
     */
    public MarketPricing(@NotNull MarketSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /** Result of checking a price against the configured limits. */
    public enum PriceCheck {
        /** Within limits. */
        OK,
        /** Below the minimum. */
        TOO_LOW,
        /** Above the maximum. */
        TOO_HIGH,
        /** More decimal places than the economy uses. */
        TOO_PRECISE
    }

    /**
     * Checks a listing price.
     *
     * @param price the price for the stack
     * @return the result
     */
    public @NotNull PriceCheck checkListingPrice(@NotNull BigDecimal price) {
        return check(price, settings.auction().minPrice(), settings.auction().maxPrice());
    }

    /**
     * Checks a buy order's price per item.
     *
     * @param unitPrice the price per item
     * @return the result
     */
    public @NotNull PriceCheck checkUnitPrice(@NotNull BigDecimal unitPrice) {
        return check(unitPrice, settings.orders().minUnitPrice(), settings.orders().maxUnitPrice());
    }

    /**
     * Returns the fee for listing an item at {@code price}.
     *
     * @param price the listing price
     * @return the fee, possibly zero
     */
    public @NotNull BigDecimal listingFee(@NotNull BigDecimal price) {
        return settings.auction().listingFee().on(price, settings.decimalPlaces());
    }

    /**
     * Returns the sales tax percent a new listing locks in, after a ClaimMe discount.
     *
     * @param discountPoints percentage points taken off the configured tax, at least 0
     * @return the tax percent, never below 0
     */
    public @NotNull BigDecimal salesTaxPercent(@NotNull BigDecimal discountPoints) {
        Objects.requireNonNull(discountPoints, "discountPoints");
        return settings.auction().salesTaxPercent().subtract(discountPoints.max(BigDecimal.ZERO)).max(BigDecimal.ZERO);
    }

    /**
     * Splits a listing sale into tax and seller earnings.
     *
     * @param price      the listing price
     * @param taxPercent the listing's locked tax percent
     * @return the breakdown
     */
    public @NotNull SaleBreakdown sale(@NotNull BigDecimal price, @NotNull BigDecimal taxPercent) {
        return split(Money.round(price, settings.decimalPlaces()), taxPercent);
    }

    /**
     * Returns the full cost of creating an order: its escrow plus the creation fee.
     *
     * @param unitPrice the price per item
     * @param quantity  the item count
     * @return the escrow and the fee
     */
    public @NotNull OrderCost orderCost(@NotNull BigDecimal unitPrice, int quantity) {
        BigDecimal escrow = BuyOrder.totalValue(unitPrice, quantity);
        BigDecimal fee = settings.orders().creationFee().on(escrow, settings.decimalPlaces());
        return new OrderCost(escrow, fee);
    }

    /**
     * Splits a delivery payout into tax and the deliverer's earnings.
     *
     * @param order the order, before the delivery
     * @param units items delivered
     * @return the breakdown; its gross is what leaves escrow
     */
    public @NotNull SaleBreakdown delivery(@NotNull BuyOrder order, int units) {
        return split(order.payoutFor(units), settings.orders().fulfillmentTaxPercent());
    }

    /**
     * The money needed to create an order.
     *
     * @param escrow held for the items, released to deliverers or refunded
     * @param fee    kept by the server
     */
    public record OrderCost(@NotNull BigDecimal escrow, @NotNull BigDecimal fee) {

        /** Validates the record components. */
        public OrderCost {
            Objects.requireNonNull(escrow, "escrow");
            Objects.requireNonNull(fee, "fee");
        }

        /**
         * Returns what the buyer pays now.
         *
         * @return escrow plus fee
         */
        public @NotNull BigDecimal total() {
            return escrow.add(fee);
        }
    }

    private @NotNull SaleBreakdown split(@NotNull BigDecimal gross, @NotNull BigDecimal taxPercent) {
        BigDecimal tax = Money.percentOf(gross, taxPercent, settings.decimalPlaces()).min(gross);
        return new SaleBreakdown(gross, tax, gross.subtract(tax));
    }

    private @NotNull PriceCheck check(@NotNull BigDecimal price, @NotNull BigDecimal min, @NotNull BigDecimal max) {
        Objects.requireNonNull(price, "price");
        if (price.stripTrailingZeros().scale() > settings.decimalPlaces()) {
            return PriceCheck.TOO_PRECISE;
        }
        if (price.compareTo(min) < 0) {
            return PriceCheck.TOO_LOW;
        }
        if (price.compareTo(max) > 0) {
            return PriceCheck.TOO_HIGH;
        }
        return PriceCheck.OK;
    }
}
