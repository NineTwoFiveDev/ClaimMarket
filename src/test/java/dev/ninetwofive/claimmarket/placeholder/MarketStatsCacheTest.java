package dev.ninetwofive.claimmarket.placeholder;

import static dev.ninetwofive.claimmarket.model.ModelFixtures.SELLER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.listing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmarket.storage.MarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.SqliteMarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.TableNames;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MarketStatsCacheTest {

    @TempDir
    Path folder;

    private MarketRepository repository;

    @BeforeEach
    void setUp() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        repository = new SqliteMarketRepository(folder.resolve("m.db"), new TableNames(""), logger);
        repository.initialize().join();
    }

    @AfterEach
    void tearDown() {
        repository.close();
    }

    @Test
    void servesCachedCountsAndRefreshesWhenStale() {
        AtomicLong now = new AtomicLong(0);
        MarketStatsCache cache = new MarketStatsCache(repository, now::get);
        assertSame(MarketStatsCache.Stats.EMPTY, cache.get(SELLER), "first read never waits");

        repository.createListing(listing("10", "0"), 10, 100, null).join();
        cache.refresh(SELLER).orTimeout(10, TimeUnit.SECONDS).join();
        assertEquals(1, cache.get(SELLER).listings());

        repository.createListing(listing("10", "0"), 10, 100, null).join();
        assertEquals(1, cache.get(SELLER).listings(), "fresh counts are served from the cache");
        now.addAndGet(MarketStatsCache.REFRESH_NANOS + 1);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (cache.get(SELLER).listings() != 2) {
            // Each stale read starts at most one background refresh.
            assertTrue(System.nanoTime() < deadline, "a stale read refreshes the counts");
            Thread.onSpinWait();
        }

        cache.forget(SELLER);
        assertSame(MarketStatsCache.Stats.EMPTY, cache.get(SELLER));
    }
}
