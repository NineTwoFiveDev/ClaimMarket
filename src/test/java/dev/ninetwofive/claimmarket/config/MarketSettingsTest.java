package dev.ninetwofive.claimmarket.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MarketSettingsTest {

    private final List<String> warnings = new ArrayList<>();
    private Logger logger;

    @BeforeEach
    void captureWarnings() {
        logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    static YamlDocument bundled(String name) throws Exception {
        try (InputStream in = MarketSettingsTest.class.getResourceAsStream("/" + name)) {
            return YamlDocument.create(in);
        }
    }

    private MarketSettings parse(String yaml) throws Exception {
        YamlDocument doc = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
        return MarketSettings.from(doc, logger, TestMaterials.INSTANCE);
    }

    @Test
    void bundledConfigParsesWithoutWarnings() throws Exception {
        MarketSettings settings = MarketSettings.from(bundled("config.yml"), logger, TestMaterials.INSTANCE);
        assertEquals(List.of(), warnings);

        assertEquals(Locale.US, settings.locale());
        assertEquals(StorageSettings.StorageType.SQLITE, settings.storage().type());
        assertEquals("claimmarket_", settings.storage().tablePrefix());
        assertEquals("market.db", settings.storage().sqliteFile());
        assertEquals(Duration.ofSeconds(10), settings.storage().pool().connectionTimeout());
        assertEquals(2, settings.decimalPlaces());

        AuctionSettings ah = settings.auction();
        assertTrue(ah.enabled());
        assertEquals(Duration.ofHours(12), ah.defaultDuration());
        assertEquals(5, ah.durations().size());
        assertEquals(0, new BigDecimal("5").compareTo(ah.salesTaxPercent()));
        assertTrue(ah.blacklist().materials().contains(Material.BEDROCK));
        assertEquals(8, ah.categories().list().size());
        assertEquals("blocks", ah.categories().categoryOf(Material.STONE).orElseThrow().key());
        assertEquals("tools", ah.categories().categoryOf(Material.DIAMOND_PICKAXE).orElseThrow().key());
        assertEquals("combat", ah.categories().categoryOf(Material.NETHERITE_SWORD).orElseThrow().key());
        assertEquals("food", ah.categories().categoryOf(Material.GOLDEN_CARROT).orElseThrow().key());
        assertEquals("enchanting", ah.categories().categoryOf(Material.ENCHANTED_BOOK).orElseThrow().key());
        assertEquals("misc", ah.categories().categoryOf(Material.NAME_TAG).orElseThrow().key());
        assertEquals("redstone", ah.categories().categoryOf(Material.STICKY_PISTON).orElseThrow().key());
        assertEquals("potions", ah.categories().byKey("potions").orElseThrow().key());

        OrderSettings orders = settings.orders();
        assertEquals(4096, orders.maxQuantity());
        assertEquals(Duration.ofDays(1), orders.defaultDuration());
        assertTrue(orders.plainItemsOnly());
        assertEquals(0, new BigDecimal("0.01").compareTo(orders.minUnitPrice()));

        assertEquals(Duration.ofDays(30), settings.collectionBin().retention());
        assertTrue(settings.claimMe().enabled());
        assertTrue(settings.claimMe().taxDiscounts().isEmpty(), "tiers are off by default");
        assertEquals(6, settings.gui().rows());
        assertEquals(45, settings.gui().contentSlots());
        assertEquals("entity.player.levelup", settings.notifications().orderFilledSound().value());
    }

    @Test
    void invalidValuesFallBackWithWarnings() throws Exception {
        MarketSettings settings = parse("""
                locale: ""
                storage:
                  type: postgres
                  table-prefix: "drop table;"
                  sqlite:
                    file: ../../evil.db
                auction-house:
                  min-price: 50
                  max-price: 10
                  durations: [nope, 10s, 2d]
                  sales-tax-percent: 150
                  listing-fee:
                    percent: abc
                buy-orders:
                  max-quantity: 0
                gui:
                  rows: 9
                  filler: NOT_A_BLOCK
                  click-cooldown-ticks: 4
                notifications:
                  sounds:
                    sale: "Not A Key!"
                """);
        assertEquals(StorageSettings.StorageType.SQLITE, settings.storage().type());
        assertEquals("claimmarket_", settings.storage().tablePrefix());
        assertEquals("market.db", settings.storage().sqliteFile());
        assertEquals(0, new BigDecimal("50").compareTo(settings.auction().maxPrice()));
        assertEquals(List.of(Duration.ofDays(2)), settings.auction().durations());
        assertEquals(0, new BigDecimal("100").compareTo(settings.auction().salesTaxPercent()));
        assertTrue(settings.auction().listingFee().isFree());
        assertEquals(1, settings.orders().maxQuantity());
        assertEquals(6, settings.gui().rows());
        assertEquals(Material.GRAY_STAINED_GLASS_PANE, settings.gui().filler());
        assertNull(settings.notifications().saleSound());
        assertTrue(warnings.size() >= 10, "expected a warning per bad value, got " + warnings);
        assertTrue(warnings.stream().anyMatch(w -> w.contains("auction-house.sales-tax-percent")),
                "warnings name the full route: " + warnings);
    }

    @Test
    void emptyFileUsesDefaults() throws Exception {
        MarketSettings settings = parse("config-version: 1\n");
        assertEquals(StorageSettings.StorageType.SQLITE, settings.storage().type());
        assertEquals(Duration.ofHours(12), settings.auction().defaultDuration());
        assertTrue(settings.auction().categories().list().isEmpty());
        assertTrue(settings.auction().categories().categoryOf(Material.STONE).isEmpty());
    }

    @Test
    void claimMeTiersPickHighestReached() throws Exception {
        ClaimMeSettings claimMe = parse("""
                claimme:
                  tax-discounts:
                    enabled: true
                    tiers:
                      1: 1
                      16: 2.5
                      64: 3
                      zero: 9
                  bonus-listings:
                    enabled: true
                    tiers:
                      16: 2
                      64: 5
                """).claimMe();
        assertEquals(0, BigDecimal.ZERO.compareTo(claimMe.taxDiscountFor(0)));
        assertEquals(0, BigDecimal.ONE.compareTo(claimMe.taxDiscountFor(15)));
        assertEquals(0, new BigDecimal("2.5").compareTo(claimMe.taxDiscountFor(16)));
        assertEquals(0, new BigDecimal("3").compareTo(claimMe.taxDiscountFor(1000)));
        assertEquals(0, claimMe.bonusListingsFor(15));
        assertEquals(5, claimMe.bonusListingsFor(64));
        assertFalse(warnings.isEmpty(), "the non-numeric tier is reported");
    }

    @Test
    void mysqlPasswordIsNotLogged() throws Exception {
        StorageSettings storage = parse("""
                storage:
                  type: mariadb
                  mysql:
                    password: hunter2
                """).storage();
        assertEquals(StorageSettings.StorageType.MARIADB, storage.type());
        assertTrue(storage.type().isRemote());
        assertFalse(storage.toString().contains("hunter2"));
    }
}
