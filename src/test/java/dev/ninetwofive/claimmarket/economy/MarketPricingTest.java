package dev.ninetwofive.claimmarket.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.config.SettingsFixtures;
import dev.ninetwofive.claimmarket.economy.MarketPricing.PriceCheck;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.ModelFixtures;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MarketPricingTest {

    private static MarketPricing pricing(String extraYaml) throws Exception {
        MarketSettings settings = SettingsFixtures.parse(extraYaml);
        return new MarketPricing(settings);
    }

    @Test
    void saleTaxAndNetAlwaysAddUp() throws Exception {
        MarketPricing pricing = pricing("");
        SaleBreakdown sale = pricing.sale(new BigDecimal("99.99"), new BigDecimal("5"));
        assertEquals(new BigDecimal("5.00"), sale.tax());
        assertEquals(new BigDecimal("94.99"), sale.net());
        assertEquals(sale.gross(), sale.tax().add(sale.net()));

        SaleBreakdown free = pricing.sale(new BigDecimal("0.01"), new BigDecimal("100"));
        assertEquals(new BigDecimal("0.01"), free.tax());
        assertEquals(new BigDecimal("0.00"), free.net());
    }

    @Test
    void claimDiscountLowersButNeverInvertsTax() throws Exception {
        MarketPricing pricing = pricing("");
        assertEquals(0, new BigDecimal("5").compareTo(pricing.salesTaxPercent(BigDecimal.ZERO)));
        assertEquals(0, new BigDecimal("2.5").compareTo(pricing.salesTaxPercent(new BigDecimal("2.5"))));
        assertEquals(0, BigDecimal.ZERO.compareTo(pricing.salesTaxPercent(new BigDecimal("50"))));
    }

    @Test
    void listingFeeCombinesPercentAndFlat() throws Exception {
        MarketPricing pricing = pricing("""
                auction-house:
                  listing-fee:
                    percent: 1
                    flat: 0.5
                """);
        assertEquals(new BigDecimal("1.50"), pricing.listingFee(new BigDecimal("100")));
    }

    @Test
    void orderCostIsEscrowPlusFee() throws Exception {
        MarketPricing pricing = pricing("""
                buy-orders:
                  creation-fee-percent: 1
                """);
        MarketPricing.OrderCost cost = pricing.orderCost(new BigDecimal("0.25"), 64);
        assertEquals(0, new BigDecimal("16").compareTo(cost.escrow()));
        assertEquals(new BigDecimal("0.16"), cost.fee());
        assertEquals(0, new BigDecimal("16.16").compareTo(cost.total()));
    }

    @Test
    void deliveryTaxComesOutOfThePayout() throws Exception {
        MarketPricing pricing = pricing("");
        BuyOrder order = ModelFixtures.order(64, "1.25");
        SaleBreakdown delivery = pricing.delivery(order, 10);
        assertEquals(0, new BigDecimal("12.50").compareTo(delivery.gross()));
        assertEquals(new BigDecimal("0.25"), delivery.tax());
        assertEquals(0, new BigDecimal("12.25").compareTo(delivery.net()));
    }

    @Test
    void priceChecks() throws Exception {
        MarketPricing pricing = pricing("");
        assertEquals(PriceCheck.OK, pricing.checkListingPrice(new BigDecimal("1")));
        assertEquals(PriceCheck.TOO_LOW, pricing.checkListingPrice(new BigDecimal("0.99")));
        assertEquals(PriceCheck.TOO_HIGH, pricing.checkListingPrice(new BigDecimal("1000000000.01")));
        assertEquals(PriceCheck.TOO_PRECISE, pricing.checkListingPrice(new BigDecimal("5.001")));
        assertEquals(PriceCheck.OK, pricing.checkListingPrice(new BigDecimal("5.000")));
        assertEquals(PriceCheck.TOO_LOW, pricing.checkUnitPrice(new BigDecimal("0.00")));
    }
}
