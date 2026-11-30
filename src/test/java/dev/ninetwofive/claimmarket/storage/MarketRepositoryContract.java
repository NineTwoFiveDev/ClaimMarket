package dev.ninetwofive.claimmarket.storage;

import static dev.ninetwofive.claimmarket.model.ModelFixtures.BUYER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.SELLER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.T0;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.diamonds;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.listing;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.order;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmarket.model.BinEntry;
import dev.ninetwofive.claimmarket.model.BinSource;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.BuyOrderStatus;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.ListingStatus;
import dev.ninetwofive.claimmarket.model.MarketNotice;
import dev.ninetwofive.claimmarket.model.NoticeType;
import dev.ninetwofive.claimmarket.model.PendingPayout;
import dev.ninetwofive.claimmarket.model.TransactionRecord;
import dev.ninetwofive.claimmarket.model.TransactionType;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link MarketRepository} must have, run against each database.
 */
abstract class MarketRepositoryContract {

    private static final BigDecimal NO_TAX = BigDecimal.ZERO;
    private static final Instant LATER = T0.plusSeconds(60);
    private static final UUID THIRD = UUID.fromString("00000000-0000-0000-0000-000000000003");

    protected MarketRepository repository;

    /** Opens a fresh repository on an empty database. */
    protected abstract MarketRepository open() throws Exception;

    @BeforeEach
    void setUp() throws Exception {
        repository = open();
        repository.initialize().join();
    }

    @AfterEach
    void tearDown() {
        if (repository != null) {
            repository.close();
        }
    }

    private static <T> T get(CompletableFuture<T> future) {
        return future.orTimeout(30, TimeUnit.SECONDS).join();
    }

    private Listing created(String price, String tax) {
        Listing listing = listing(price, tax);
        assertEquals(Results.Create.CREATED, get(repository.createListing(listing, 10, 100, null)));
        return listing;
    }

    private BuyOrder createdOrder(int quantity, String unitPrice) {
        BuyOrder order = order(quantity, unitPrice);
        TransactionRecord escrow = TransactionRecord.payment(TransactionType.ORDER_ESCROW, order.id(), BUYER,
                order.material(), order.escrow(), T0);
        assertEquals(Results.Create.CREATED, get(repository.createOrder(order, 10, escrow, null)));
        return order;
    }

    // ------------------------------------------------------------------ schema

    @Test
    void initializeIsIdempotent() {
        get(repository.initialize());
        get(repository.initialize());
        assertFalse(repository.describe().isBlank());
    }

    // ------------------------------------------------------------------ listings

    @Test
    void listingRoundTripsEveryField() {
        Listing listing = created("1234.5678", "2.5");
        Listing found = get(repository.findListing(listing.id())).orElseThrow();
        assertEquals(listing.id(), found.id());
        assertEquals(SELLER, found.sellerId());
        assertEquals(0, new BigDecimal("1234.5678").compareTo(found.price()));
        assertEquals(0, new BigDecimal("2.5").compareTo(found.salesTaxPercent()));
        assertEquals(Material.DIAMOND, found.item().material());
        assertEquals(16, found.item().amount());
        assertArrayEquals(new byte[] {1, 2, 3}, found.item().data());
        assertEquals(listing.expiresAt(), found.expiresAt());
        assertEquals(ListingStatus.ACTIVE, found.status());
        assertEquals(0L, found.version());
        assertTrue(get(repository.findListing(UUID.randomUUID())).isEmpty());
    }

    @Test
    void listingLimitIsEnforcedInsideTheTransaction() {
        assertEquals(Results.Create.CREATED, get(repository.createListing(listing("1", "0"), 2, 100, null)));
        assertEquals(Results.Create.CREATED, get(repository.createListing(listing("1", "0"), 2, 100, null)));
        assertEquals(Results.Create.LIMIT_REACHED, get(repository.createListing(listing("1", "0"), 2, 100, null)));
        assertEquals(2, get(repository.countActiveListings(SELLER)));
    }

    @Test
    void parallelCreationsCannotPassTheLimit() throws Exception {
        List<CompletableFuture<Results.Create>> attempts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            attempts.add(repository.createListing(listing("1", "0"), 3, 100, null));
        }
        long created = attempts.stream().map(MarketRepositoryContract::get)
                .filter(result -> result == Results.Create.CREATED).count();
        assertEquals(3, created);
        assertEquals(3, get(repository.countActiveListings(SELLER)));
    }

    @Test
    void fullBinBlocksNewListings() {
        get(repository.addBinEntries(List.of(BinEntry.create(SELLER, BinSource.PURCHASE, diamonds(1), null, T0))));
        assertEquals(Results.Create.BIN_FULL, get(repository.createListing(listing("1", "0"), 10, 1, null)));
    }

    @Test
    void purchaseWritesSaleBinEntryPayoutAndNotice() {
        Listing listing = created("100", "5");
        BigDecimal tax = listing.salesTax(2);
        Results.Purchase result = get(repository.purchase(listing.id(), BUYER, "Buyer", 0L, tax, LATER))
                .orElseThrow();

        assertEquals(ListingStatus.SOLD, result.listing().status());
        assertEquals(BUYER, result.listing().buyerId());
        PendingPayout payout = result.payout();
        assertNotNull(payout);
        assertEquals(SELLER, payout.playerId());
        assertEquals(0, new BigDecimal("95").compareTo(payout.amount()));

        Page<BinEntry> bin = get(repository.binEntries(BUYER, 0, 10));
        assertEquals(1, bin.total());
        assertEquals(result.binEntryId(), bin.items().getFirst().id());
        assertEquals(BinSource.PURCHASE, bin.items().getFirst().source());

        List<MarketNotice> notices = get(repository.takeNotices(SELLER));
        assertEquals(1, notices.size());
        assertEquals(NoticeType.LISTING_SOLD, notices.getFirst().type());
        assertEquals("Buyer", notices.getFirst().otherName());
        assertTrue(get(repository.takeNotices(SELLER)).isEmpty(), "notices are delivered once");

        List<TransactionRecord> history = get(repository.history(BUYER, 10));
        assertEquals(1, history.size());
        assertEquals(TransactionType.LISTING_SALE, history.getFirst().type());
        assertEquals(0, new BigDecimal("5").compareTo(history.getFirst().tax()));
        assertEquals(1, get(repository.pendingPayouts(10)).size());
    }

    @Test
    void listingCanOnlyBeBoughtOnce() {
        Listing listing = created("10", "0");
        assertTrue(get(repository.purchase(listing.id(), BUYER, "Buyer", 0L, NO_TAX, LATER)).isPresent());
        assertTrue(get(repository.purchase(listing.id(), THIRD, "Third", 0L, NO_TAX, LATER)).isEmpty());
        assertTrue(get(repository.purchase(listing.id(), THIRD, "Third", 1L, NO_TAX, LATER)).isEmpty());
        assertEquals(1, get(repository.binEntries(BUYER, 0, 10)).total());
        assertEquals(0, get(repository.binEntries(THIRD, 0, 10)).total());
    }

    @Test
    void racingBuyersProduceExactlyOneSale() throws Exception {
        Listing listing = created("10", "0");
        int buyers = 24;
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Optional<Results.Purchase>>> attempts = new ArrayList<>();
            for (int i = 0; i < buyers; i++) {
                UUID buyer = new UUID(7L, i);
                attempts.add(pool.submit(() -> {
                    start.await();
                    return get(repository.purchase(listing.id(), buyer, "B", 0L, NO_TAX, LATER));
                }));
            }
            start.countDown();
            int sales = 0;
            for (Future<Optional<Results.Purchase>> attempt : attempts) {
                if (attempt.get(30, TimeUnit.SECONDS).isPresent()) {
                    sales++;
                }
            }
            assertEquals(1, sales);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, get(repository.pendingPayouts(100)).size());
        assertEquals(ListingStatus.SOLD, get(repository.findListing(listing.id())).orElseThrow().status());
    }

    @Test
    void sellerCannotBuyOwnListingAndExpiredListingsAreNotForSale() {
        Listing listing = created("10", "0");
        assertTrue(get(repository.purchase(listing.id(), SELLER, "Seller", 0L, NO_TAX, LATER)).isEmpty());
        Instant afterExpiry = listing.expiresAt().plusSeconds(1);
        assertTrue(get(repository.purchase(listing.id(), BUYER, "Buyer", 0L, NO_TAX, afterExpiry)).isEmpty());
    }

    @Test
    void cancelReturnsTheItemToTheSellerOnce() {
        Listing listing = created("10", "0");
        assertTrue(get(repository.cancelListing(listing.id(), BUYER, LATER)).isEmpty(), "only the seller");
        Listing cancelled = get(repository.cancelListing(listing.id(), SELLER, LATER)).orElseThrow();
        assertEquals(ListingStatus.CANCELLED, cancelled.status());
        assertTrue(get(repository.cancelListing(listing.id(), SELLER, LATER)).isEmpty());
        assertTrue(get(repository.purchase(listing.id(), BUYER, "Buyer", 1L, NO_TAX, LATER)).isEmpty());
        Page<BinEntry> bin = get(repository.binEntries(SELLER, 0, 10));
        assertEquals(1, bin.total());
        assertEquals(BinSource.CANCELLED_LISTING, bin.items().getFirst().source());
    }

    @Test
    void expiryMovesDueListingsToTheBinWithANotice() {
        Listing due = created("10", "0");
        Instant afterExpiry = due.expiresAt().plusSeconds(1);
        assertTrue(get(repository.expireListings(LATER, 10)).isEmpty());
        List<Listing> expired = get(repository.expireListings(afterExpiry, 10));
        assertEquals(1, expired.size());
        assertEquals(ListingStatus.EXPIRED, expired.getFirst().status());
        assertTrue(get(repository.expireListings(afterExpiry, 10)).isEmpty());
        assertEquals(BinSource.EXPIRED_LISTING, get(repository.binEntries(SELLER, 0, 10)).items().getFirst().source());
        assertEquals(NoticeType.LISTING_EXPIRED, get(repository.takeNotices(SELLER)).getFirst().type());
    }

    @Test
    void adminRemovalReturnsTheItem() {
        Listing listing = created("10", "0");
        assertEquals(ListingStatus.REMOVED, get(repository.removeListing(listing.id(), LATER)).orElseThrow().status());
        assertTrue(get(repository.removeListing(listing.id(), LATER)).isEmpty());
        assertEquals(NoticeType.LISTING_REMOVED, get(repository.takeNotices(SELLER)).getFirst().type());
    }

    @Test
    void browsingFiltersSortsAndPages() {
        Listing cheap = created("5", "0");
        Listing dear = created("50", "0");
        Listing middle = created("20", "0");
        Listing sold = created("1", "0");
        get(repository.purchase(sold.id(), BUYER, "Buyer", 0L, NO_TAX, LATER));

        Page<Listing> low = get(repository.listings(
                new ListingQuery(null, null, null, ListingQuery.Sort.PRICE_LOW, 0, 2), LATER));
        assertEquals(3, low.total());
        assertEquals(List.of(cheap.id(), middle.id()), low.items().stream().map(Listing::id).toList());
        Page<Listing> next = get(repository.listings(
                new ListingQuery(null, null, null, ListingQuery.Sort.PRICE_LOW, 2, 2), LATER));
        assertEquals(List.of(dear.id()), next.items().stream().map(Listing::id).toList());

        assertEquals(3, get(repository.listings(
                new ListingQuery("misc", "diam", SELLER, ListingQuery.Sort.NEWEST, 0, 10), LATER)).total());
        assertEquals(0, get(repository.listings(
                new ListingQuery("tools", null, null, ListingQuery.Sort.NEWEST, 0, 10), LATER)).total());
        assertEquals(0, get(repository.listings(
                new ListingQuery(null, "%", null, ListingQuery.Sort.NEWEST, 0, 10), LATER)).total(),
                "LIKE wildcards in a search are literal");
        assertEquals(0, get(repository.listings(ListingQuery.all(10), cheap.expiresAt())).total(),
                "expired listings are hidden even before the sweep");
    }

    // ------------------------------------------------------------------ buy orders

    @Test
    void orderRoundTripsAndCounts() {
        BuyOrder order = createdOrder(64, "0.25");
        BuyOrder found = get(repository.findOrder(order.id())).orElseThrow();
        assertEquals(0, new BigDecimal("16").compareTo(found.escrow()));
        assertEquals(Material.OAK_LOG, found.material());
        assertEquals(1, get(repository.countActiveOrders(BUYER)));
        assertEquals(1, get(repository.history(BUYER, 10)).size(), "escrow is in the ledger");
    }

    @Test
    void orderLimitIsEnforced() {
        createdOrder(1, "1");
        BuyOrder second = order(1, "1");
        TransactionRecord escrow = TransactionRecord.payment(TransactionType.ORDER_ESCROW, second.id(), BUYER,
                second.material(), second.escrow(), T0);
        assertEquals(Results.Create.LIMIT_REACHED, get(repository.createOrder(second, 1, escrow, null)));
    }

    @Test
    void deliveriesDrawDownEscrowAndCompleteTheOrder() {
        BuyOrder order = createdOrder(10, "2");
        ItemSnapshot logs = new ItemSnapshot(Material.OAK_LOG, 4, "Oak Log", new byte[] {9});

        Results.Delivery first = get(repository.deliver(order.id(), SELLER, "Seller", List.of(logs), NO_TAX, LATER))
                .orElseThrow();
        assertEquals(4, first.order().delivered());
        assertEquals(0, new BigDecimal("12").compareTo(first.order().escrow()));
        assertNotNull(first.payout());
        assertEquals(0, new BigDecimal("8").compareTo(first.payout().amount()));

        ItemSnapshot rest = new ItemSnapshot(Material.OAK_LOG, 6, "Oak Log", new byte[] {9});
        Instant second = LATER.plusSeconds(1);
        Results.Delivery last = get(repository.deliver(order.id(), SELLER, "Seller", List.of(rest), NO_TAX, second))
                .orElseThrow();
        assertEquals(BuyOrderStatus.COMPLETED, last.order().status());
        assertEquals(0, last.order().escrow().signum());

        assertTrue(get(repository.deliver(order.id(), SELLER, "Seller", List.of(logs), NO_TAX, LATER)).isEmpty());
        assertEquals(2, get(repository.binEntries(BUYER, 0, 10)).total());
        List<MarketNotice> notices = get(repository.takeNotices(BUYER));
        assertEquals(List.of(NoticeType.ORDER_DELIVERED, NoticeType.ORDER_COMPLETED),
                notices.stream().map(MarketNotice::type).toList());
    }

    @Test
    void deliveryRejectsWrongItemsOverfillAndSelfDelivery() {
        BuyOrder order = createdOrder(5, "1");
        ItemSnapshot wrong = new ItemSnapshot(Material.STONE, 1, "Stone", new byte[] {1});
        ItemSnapshot tooMany = new ItemSnapshot(Material.OAK_LOG, 6, "Oak Log", new byte[] {1});
        ItemSnapshot fine = new ItemSnapshot(Material.OAK_LOG, 1, "Oak Log", new byte[] {1});
        assertTrue(get(repository.deliver(order.id(), SELLER, "S", List.of(wrong), NO_TAX, LATER)).isEmpty());
        assertTrue(get(repository.deliver(order.id(), SELLER, "S", List.of(tooMany), NO_TAX, LATER)).isEmpty());
        assertTrue(get(repository.deliver(order.id(), BUYER, "B", List.of(fine), NO_TAX, LATER)).isEmpty());
        assertEquals(0, get(repository.findOrder(order.id())).orElseThrow().delivered());
    }

    @Test
    void racingDeliveriesNeverOverfill() throws Exception {
        BuyOrder order = createdOrder(10, "1");
        ItemSnapshot three = new ItemSnapshot(Material.OAK_LOG, 3, "Oak Log", new byte[] {1});
        List<CompletableFuture<Optional<Results.Delivery>>> attempts = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            attempts.add(repository.deliver(order.id(), new UUID(9L, i), "S", List.of(three), NO_TAX, LATER));
        }
        long accepted = attempts.stream().map(MarketRepositoryContract::get).filter(Optional::isPresent).count();
        assertEquals(3, accepted, "3 x 3 fits in 10, a fourth would overfill");
        BuyOrder after = get(repository.findOrder(order.id())).orElseThrow();
        assertEquals(9, after.delivered());
        assertEquals(0, BigDecimal.ONE.compareTo(after.escrow()));
    }

    @Test
    void cancellingRefundsRemainingEscrowOnce() {
        BuyOrder order = createdOrder(10, "1");
        ItemSnapshot four = new ItemSnapshot(Material.OAK_LOG, 4, "Oak Log", new byte[] {1});
        get(repository.deliver(order.id(), SELLER, "S", List.of(four), NO_TAX, LATER));

        assertTrue(get(repository.closeOrder(order.id(), BuyOrderStatus.CANCELLED, SELLER, LATER)).isEmpty(),
                "only the buyer may cancel");
        Results.OrderClosure closure = get(repository.closeOrder(order.id(), BuyOrderStatus.CANCELLED, BUYER, LATER))
                .orElseThrow();
        assertEquals(0, new BigDecimal("6").compareTo(closure.refund()));
        assertNotNull(closure.payout());
        assertEquals(BUYER, closure.payout().playerId());
        assertTrue(get(repository.closeOrder(order.id(), BuyOrderStatus.CANCELLED, BUYER, LATER)).isEmpty());
        assertEquals(2, get(repository.pendingPayouts(10)).size(), "seller earnings plus buyer refund");
    }

    @Test
    void expiryRefundsAndNotifies() {
        BuyOrder order = createdOrder(3, "1");
        Instant afterExpiry = order.expiresAt().plusSeconds(1);
        assertTrue(get(repository.expireOrders(LATER, 10)).isEmpty());
        List<Results.OrderClosure> closed = get(repository.expireOrders(afterExpiry, 10));
        assertEquals(1, closed.size());
        assertEquals(BuyOrderStatus.EXPIRED, closed.getFirst().order().status());
        assertEquals(0, new BigDecimal("3").compareTo(closed.getFirst().refund()));
        assertEquals(NoticeType.ORDER_EXPIRED, get(repository.takeNotices(BUYER)).getFirst().type());
        assertTrue(get(repository.orders(new OrderQuery(null, null, OrderQuery.Sort.NEWEST, 0, 10), LATER))
                .items().isEmpty());
    }

    @Test
    void orderBrowsingSortsByUnitPrice() {
        BuyOrder low = createdOrder(1, "1");
        BuyOrder high = createdOrder(1, "3");
        Page<BuyOrder> page = get(repository.orders(
                new OrderQuery(Material.OAK_LOG, null, OrderQuery.Sort.UNIT_PRICE_HIGH, 0, 10), LATER));
        assertEquals(List.of(high.id(), low.id()), page.items().stream().map(BuyOrder::id).toList());
        assertEquals(0, get(repository.orders(
                new OrderQuery(Material.STONE, null, OrderQuery.Sort.NEWEST, 0, 10), LATER)).total());
    }

    // ------------------------------------------------------------------ bin and payouts

    @Test
    void binEntriesAreTakenExactlyOnceAndOnlyByTheirOwner() {
        BinEntry entry = BinEntry.create(BUYER, BinSource.PURCHASE, diamonds(3), null, T0);
        get(repository.addBinEntries(List.of(entry)));
        assertTrue(get(repository.takeBinEntry(entry.id(), SELLER)).isEmpty());
        List<CompletableFuture<Optional<BinEntry>>> takes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            takes.add(repository.takeBinEntry(entry.id(), BUYER));
        }
        assertEquals(1, takes.stream().map(MarketRepositoryContract::get).filter(Optional::isPresent).count());
        assertEquals(0, get(repository.binEntries(BUYER, 0, 10)).total());
    }

    @Test
    void oldBinEntriesArePurged() {
        get(repository.addBinEntries(List.of(
                BinEntry.create(BUYER, BinSource.PURCHASE, diamonds(1), null, T0),
                BinEntry.create(BUYER, BinSource.PURCHASE, diamonds(1), null, T0.plus(Duration.ofDays(10))))));
        assertEquals(1, get(repository.purgeBin(T0.plus(Duration.ofDays(5)))));
        assertEquals(1, get(repository.binEntries(BUYER, 0, 10)).total());
    }

    @Test
    void payoutsAreClaimedOnceAndCanBeRestored() {
        Listing listing = created("10", "0");
        PendingPayout payout = get(repository.purchase(listing.id(), BUYER, "Buyer", 0L, NO_TAX, LATER))
                .orElseThrow().payout();
        assertNotNull(payout);
        assertTrue(get(repository.claimPayout(payout.id())));
        assertFalse(get(repository.claimPayout(payout.id())));
        get(repository.restorePayout(payout));
        List<PendingPayout> pending = get(repository.pendingPayouts(10));
        assertEquals(1, pending.size());
        assertEquals(payout.id(), pending.getFirst().id());
        assertEquals(0, payout.amount().compareTo(pending.getFirst().amount()));
    }

    @Test
    void closedRepositoryFailsFast() {
        repository.close();
        CompletableFuture<Integer> late = repository.countActiveListings(SELLER);
        assertTrue(late.isCompletedExceptionally());
        repository = null;
    }
}
