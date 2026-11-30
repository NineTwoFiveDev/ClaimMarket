package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.bukkit.Material;

/** Shared test data for the model tests. */
public final class ModelFixtures {

    public static final Instant T0 = Instant.parse("2026-11-30T00:00:00Z");
    public static final UUID SELLER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final UUID BUYER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private ModelFixtures() {
    }

    public static ItemSnapshot diamonds(int amount) {
        return new ItemSnapshot(Material.DIAMOND, amount, "DIAMOND", new byte[] {1, 2, 3});
    }

    public static Listing listing(String price, String taxPercent) {
        return Listing.create(SELLER, "Seller", diamonds(16), new BigDecimal(price), new BigDecimal(taxPercent),
                "misc", T0, Duration.ofDays(1));
    }

    public static BuyOrder order(int quantity, String unitPrice) {
        return BuyOrder.create(BUYER, "Buyer", Material.OAK_LOG, quantity, new BigDecimal(unitPrice), T0,
                Duration.ofDays(1));
    }
}
