package dev.ninetwofive.claimmarket.service;

import static dev.ninetwofive.claimmarket.model.ModelFixtures.BUYER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.SELLER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.diamonds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmarket.config.MarketSettings;
import dev.ninetwofive.claimmarket.config.SettingsFixtures;
import dev.ninetwofive.claimmarket.economy.EscrowService;
import dev.ninetwofive.claimmarket.economy.MemoryEconomy;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.BuyOrderStatus;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.ListingStatus;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.SqliteMarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.TableNames;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs whole trades through escrow, a real SQLite database and the payout queue, and checks that money and
 * items always add up.
 */
class TradeServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final Duration DAY = Duration.ofDays(1);

    @TempDir
    Path folder;

    private final Logger logger = quietLogger();
    private final MemoryEconomy economy = new MemoryEconomy();
    private MarketRepository repository;
    private EscrowService escrow;
    private TradeService trades;
    private MarketSettings settings;

    @BeforeEach
    void setUp() throws Exception {
        settings = SettingsFixtures.parse("""
                auction-house:
                  listing-fee: {percent: 10, flat: 0}
                  sales-tax-percent: 5
                  max-listings: 2
                  blacklist: {materials: [BEDROCK]}
                buy-orders:
                  creation-fee-percent: 0
                  fulfillment-tax-percent: 10
                  blacklist: [BEDROCK]
                """);
        repository = new SqliteMarketRepository(folder.resolve("market.db"), new TableNames("cm_"), logger);
        repository.initialize().join();
        escrow = new EscrowService(economy, logger);
        PayoutProcessor payouts = new PayoutProcessor(repository, escrow, logger);
        trades = new TradeService(repository, escrow, payouts, () -> settings, Clock.fixed(NOW, ZoneOffset.UTC),
                logger);
    }

    @AfterEach
    void tearDown() {
        escrow.close();
        repository.close();
    }

    private static <T> T get(CompletableFuture<T> future) {
        return future.orTimeout(30, TimeUnit.SECONDS).join();
    }

    private static void eventually(BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timed out waiting until " + what);
            }
            Thread.sleep(10);
        }
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private Listing list(String price) {
        TradeService.ListingOutcome outcome = get(trades.createListing(SELLER, "Seller", diamonds(16),
                new BigDecimal(price), DAY, 10, BigDecimal.ZERO, true));
        assertEquals(TradeService.Status.OK, outcome.status());
        assertNotNull(outcome.listing());
        return outcome.listing();
    }

    // ------------------------------------------------------------------ auction house

    @Test
    void purchaseMovesExactlyThePriceAndPaysTheSellerAfterTax() throws Exception {
        economy.set(SELLER, "10");
        economy.set(BUYER, "1000");
        Listing listing = list("100");
        assertMoney("0", economy.get(SELLER)); // 10% listing fee

        TradeService.PurchaseOutcome outcome = get(trades.buy(BUYER, "Buyer", listing));
        assertEquals(TradeService.Status.OK, outcome.status());
        assertNotNull(outcome.binEntry());
        assertMoney("900", economy.get(BUYER));
        eventually(() -> economy.get(SELLER).compareTo(new BigDecimal("95")) == 0, "the seller is paid 95");
        assertTrue(get(repository.pendingPayouts(10)).isEmpty());
        assertEquals(ListingStatus.SOLD, get(repository.findListing(listing.id())).orElseThrow().status());
    }

    @Test
    void aBuyerWhoCannotPayChangesNothing() {
        economy.set(SELLER, "100");
        economy.set(BUYER, "5");
        Listing listing = list("100");
        assertEquals(TradeService.Status.INSUFFICIENT_FUNDS, get(trades.buy(BUYER, "Buyer", listing)).status());
        assertMoney("5", economy.get(BUYER));
        assertEquals(ListingStatus.ACTIVE, get(repository.findListing(listing.id())).orElseThrow().status());
    }

    @Test
    void aStaleListingRefundsTheBuyer() {
        economy.set(SELLER, "100");
        economy.set(BUYER, "500");
        UUID other = UUID.randomUUID();
        economy.set(other, "500");
        Listing listing = list("100");
        assertEquals(TradeService.Status.OK, get(trades.buy(other, "Other", listing)).status());

        TradeService.PurchaseOutcome late = get(trades.buy(BUYER, "Buyer", listing));
        assertEquals(TradeService.Status.UNAVAILABLE, late.status());
        assertMoney("500", economy.get(BUYER));
    }

    @Test
    void racingBuyersPayExactlyOnceInTotal() throws Exception {
        economy.set(SELLER, "100");
        Listing listing = list("100");
        List<UUID> buyers = new ArrayList<>();
        List<CompletableFuture<TradeService.PurchaseOutcome>> attempts = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            UUID buyer = new UUID(42L, i);
            economy.set(buyer, "100");
            buyers.add(buyer);
        }
        for (UUID buyer : buyers) {
            attempts.add(trades.buy(buyer, "B", listing));
        }
        long sales = attempts.stream().map(TradeServiceTest::get)
                .filter(outcome -> outcome.status() == TradeService.Status.OK).count();
        assertEquals(1, sales);
        BigDecimal spent = buyers.stream().map(buyer -> new BigDecimal("100").subtract(economy.get(buyer)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertMoney("100", spent);
    }

    @Test
    void sellersCannotBuyTheirOwnListings() {
        economy.set(SELLER, "1000");
        Listing listing = list("100");
        assertEquals(TradeService.Status.OWN_ITEM, get(trades.buy(SELLER, "Seller", listing)).status());
    }

    @Test
    void theListingFeeIsRefundedWhenTheLimitIsReached() {
        economy.set(SELLER, "1000");
        list("100");
        list("100");
        assertMoney("980", economy.get(SELLER));
        TradeService.ListingOutcome third = get(trades.createListing(SELLER, "Seller", diamonds(1),
                new BigDecimal("100"), DAY, 2, BigDecimal.ZERO, true));
        assertEquals(TradeService.Status.LIMIT_REACHED, third.status());
        assertMoney("980", economy.get(SELLER));
    }

    @Test
    void feeBypassAndClaimDiscountApply() {
        economy.set(SELLER, "0");
        TradeService.ListingOutcome outcome = get(trades.createListing(SELLER, "Seller", diamonds(1),
                new BigDecimal("100"), DAY, 10, new BigDecimal("3"), false));
        assertEquals(TradeService.Status.OK, outcome.status());
        assertMoney("0", outcome.fee());
        assertMoney("2", outcome.listing().salesTaxPercent());
    }

    @Test
    void listingRulesAreChecked() {
        economy.set(SELLER, "1000");
        ItemSnapshot bedrock = new ItemSnapshot(Material.BEDROCK, 1, "BEDROCK", new byte[] {1});
        assertEquals(TradeService.Status.BLACKLISTED, get(trades.createListing(SELLER, "Seller", bedrock,
                BigDecimal.TEN, DAY, 10, BigDecimal.ZERO, true)).status());
        assertEquals(TradeService.Status.PRICE_TOO_LOW, get(trades.createListing(SELLER, "Seller", diamonds(1),
                new BigDecimal("0.5"), DAY, 10, BigDecimal.ZERO, true)).status());
        assertEquals(TradeService.Status.PRICE_TOO_HIGH, get(trades.createListing(SELLER, "Seller", diamonds(1),
                new BigDecimal("1000000001"), DAY, 10, BigDecimal.ZERO, true)).status());
        assertEquals(TradeService.Status.INVALID_PRICE, get(trades.createListing(SELLER, "Seller", diamonds(1),
                new BigDecimal("10.001"), DAY, 10, BigDecimal.ZERO, true)).status());
        assertMoney("1000", economy.get(SELLER));
    }

    @Test
    void disabledAuctionHouseRefusesTrades() throws Exception {
        settings = SettingsFixtures.parse("auction-house: {enabled: false}");
        assertEquals(TradeService.Status.DISABLED, get(trades.createListing(SELLER, "Seller", diamonds(1),
                BigDecimal.TEN, DAY, 10, BigDecimal.ZERO, true)).status());
    }

    // ------------------------------------------------------------------ buy orders

    @Test
    void ordersHoldEscrowPayDeliverersAndRefundTheRest() throws Exception {
        economy.set(BUYER, "100");
        TradeService.OrderOutcome created = get(trades.createOrder(BUYER, "Buyer", Material.OAK_LOG, 10,
                new BigDecimal("5"), DAY, 5, true));
        assertEquals(TradeService.Status.OK, created.status());
        BuyOrder order = created.order();
        assertNotNull(order);
        assertMoney("50", economy.get(BUYER));

        ItemSnapshot logs = new ItemSnapshot(Material.OAK_LOG, 4, "Oak Log", new byte[] {7});
        TradeService.DeliveryOutcome delivered = get(trades.deliver(SELLER, "Seller", order, List.of(logs)));
        assertEquals(TradeService.Status.OK, delivered.status());
        assertNotNull(delivered.earnings());
        assertMoney("20", delivered.earnings().gross());
        assertMoney("18", delivered.earnings().net());
        eventually(() -> economy.get(SELLER).compareTo(new BigDecimal("18")) == 0, "the deliverer is paid");

        assertTrue(get(trades.cancelOrder(BUYER, order.id())).isPresent());
        eventually(() -> economy.get(BUYER).compareTo(new BigDecimal("80")) == 0, "the rest is refunded");
        assertEquals(BuyOrderStatus.CANCELLED, get(repository.findOrder(order.id())).orElseThrow().status());
    }

    @Test
    void orderRulesAreChecked() {
        economy.set(BUYER, "10");
        assertEquals(TradeService.Status.INSUFFICIENT_FUNDS, get(trades.createOrder(BUYER, "Buyer",
                Material.OAK_LOG, 10, new BigDecimal("5"), DAY, 5, true)).status());
        assertEquals(TradeService.Status.BAD_QUANTITY, get(trades.createOrder(BUYER, "Buyer",
                Material.OAK_LOG, 0, new BigDecimal("5"), DAY, 5, true)).status());
        assertEquals(TradeService.Status.BLACKLISTED, get(trades.createOrder(BUYER, "Buyer",
                Material.BEDROCK, 1, new BigDecimal("5"), DAY, 5, true)).status());
        assertMoney("10", economy.get(BUYER));
    }

    @Test
    void deliveriesToYourOwnOrderOrTooManyItemsAreRefused() {
        economy.set(BUYER, "100");
        BuyOrder order = get(trades.createOrder(BUYER, "Buyer", Material.OAK_LOG, 2, BigDecimal.ONE, DAY, 5, true))
                .order();
        assertNotNull(order);
        ItemSnapshot three = new ItemSnapshot(Material.OAK_LOG, 3, "Oak Log", new byte[] {7});
        ItemSnapshot one = new ItemSnapshot(Material.OAK_LOG, 1, "Oak Log", new byte[] {7});
        assertEquals(TradeService.Status.BAD_QUANTITY, get(trades.deliver(SELLER, "Seller", order, List.of(three)))
                .status());
        assertEquals(TradeService.Status.OWN_ITEM, get(trades.deliver(BUYER, "Buyer", order, List.of(one)))
                .status());
    }

    private static Logger quietLogger() {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        return quiet;
    }
}
