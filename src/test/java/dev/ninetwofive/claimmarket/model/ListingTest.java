package dev.ninetwofive.claimmarket.model;

import static dev.ninetwofive.claimmarket.model.ModelFixtures.BUYER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.SELLER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.T0;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.listing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ListingTest {

    private static final Instant LATER = T0.plus(Duration.ofHours(1));
    private static final Instant AFTER_EXPIRY = T0.plus(Duration.ofDays(2));

    @Test
    void newListingIsActiveAtVersionZero() {
        Listing listing = listing("100", "5");
        assertEquals(ListingStatus.ACTIVE, listing.status());
        assertEquals(0, listing.version());
        assertEquals(T0.plus(Duration.ofDays(1)), listing.expiresAt());
        assertTrue(listing.isPurchasable(LATER));
        assertEquals(Duration.ofHours(23), listing.timeLeft(LATER));
    }

    @Test
    void sellingRecordsBuyerAndBumpsVersion() {
        Listing sold = listing("100", "5").sold(BUYER, LATER);
        assertEquals(ListingStatus.SOLD, sold.status());
        assertEquals(BUYER, sold.buyerId());
        assertEquals(LATER, sold.closedAt());
        assertEquals(1, sold.version());
        assertFalse(sold.isPurchasable(LATER));
        assertEquals(Duration.ZERO, sold.timeLeft(LATER));
    }

    @Test
    void aListingSellsOnce() {
        Listing sold = listing("100", "5").sold(BUYER, LATER);
        assertThrows(IllegalStateException.class, () -> sold.sold(BUYER, LATER));
        assertThrows(IllegalStateException.class, () -> sold.cancelled(LATER));
        assertThrows(IllegalStateException.class, () -> sold.removed(LATER));
    }

    @Test
    void sellerCannotBuyOwnListing() {
        assertThrows(IllegalArgumentException.class, () -> listing("100", "5").sold(SELLER, LATER));
    }

    @Test
    void expiredListingsCannotBeBought() {
        Listing listing = listing("100", "5");
        assertThrows(IllegalStateException.class, () -> listing.sold(BUYER, AFTER_EXPIRY));
        assertThrows(IllegalStateException.class, () -> listing.expired(LATER), "not due yet");
        assertTrue(listing.isDueToExpire(AFTER_EXPIRY));
        Listing expired = listing.expired(AFTER_EXPIRY);
        assertEquals(ListingStatus.EXPIRED, expired.status());
        assertFalse(expired.isDueToExpire(AFTER_EXPIRY));
    }

    @Test
    void cancelAndRemoveCloseTheListing() {
        assertEquals(ListingStatus.CANCELLED, listing("1", "0").cancelled(LATER).status());
        assertEquals(ListingStatus.REMOVED, listing("1", "0").removed(LATER).status());
    }

    @Test
    void salesTaxUsesTheLockedRate() {
        assertEquals(new BigDecimal("5.00"), listing("99.99", "5").salesTax(2));
        assertEquals(new BigDecimal("0.00"), listing("99.99", "0").salesTax(2));
    }

    @Test
    void invariantsAreEnforced() {
        Listing ok = listing("10", "5");
        assertThrows(IllegalArgumentException.class, () -> new Listing(ok.id(), ok.sellerId(), ok.sellerName(),
                ok.item(), new BigDecimal("-1"), ok.salesTaxPercent(), ok.category(), ok.listedAt(), ok.expiresAt(),
                ok.status(), null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new Listing(ok.id(), ok.sellerId(), ok.sellerName(),
                ok.item(), ok.price(), new BigDecimal("101"), ok.category(), ok.listedAt(), ok.expiresAt(),
                ok.status(), null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new Listing(ok.id(), ok.sellerId(), ok.sellerName(),
                ok.item(), ok.price(), ok.salesTaxPercent(), ok.category(), ok.listedAt(), ok.expiresAt(),
                ListingStatus.SOLD, null, LATER, 1), "a sale needs a buyer");
        assertThrows(IllegalArgumentException.class, () -> Listing.create(SELLER, "s", ok.item(), BigDecimal.ONE,
                BigDecimal.ZERO, "misc", T0, Duration.ZERO));
    }

    @Test
    void itemSnapshotCopiesItsBytes() {
        byte[] data = {9, 8, 7};
        ItemSnapshot snapshot = new ItemSnapshot(org.bukkit.Material.STONE, 1, "STONE", data);
        data[0] = 0;
        assertEquals(9, snapshot.data()[0]);
        assertNotSame(snapshot.data(), snapshot.data());
        assertEquals(snapshot, new ItemSnapshot(org.bukkit.Material.STONE, 1, "STONE", new byte[] {9, 8, 7}));
        assertThrows(IllegalArgumentException.class,
                () -> new ItemSnapshot(org.bukkit.Material.STONE, 0, "STONE", new byte[] {1}));
    }
}
