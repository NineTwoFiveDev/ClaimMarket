package dev.ninetwofive.claimmarket.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class EscrowServiceTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private final MemoryEconomy economy = new MemoryEconomy();
    private final Logger logger = Logger.getAnonymousLogger();
    private final EscrowService escrow = new EscrowService(economy, logger);

    {
        logger.setUseParentHandlers(false);
    }

    @AfterEach
    void close() {
        escrow.close();
    }

    private static Throwable failure(CompletableFuture<?> future) {
        CompletionException e = assertThrows(CompletionException.class, future::join);
        return e.getCause();
    }

    @Test
    void holdTakesMoneyAndCaptureKeepsIt() {
        economy.set(PLAYER, "100");
        EscrowHold hold = escrow.hold(PLAYER, new BigDecimal("30"), "test").join();
        assertEquals(0, new BigDecimal("70").compareTo(economy.get(PLAYER)));
        hold.capture();
        hold.capture();
        assertEquals(EscrowHold.State.CAPTURED, hold.state());
        assertThrows(IllegalStateException.class, hold::release);
        assertEquals(0, new BigDecimal("70").compareTo(economy.get(PLAYER)));
    }

    @Test
    void insufficientFundsTakesNothing() {
        economy.set(PLAYER, "10");
        Throwable cause = failure(escrow.hold(PLAYER, new BigDecimal("30"), "test"));
        EconomyException e = assertInstanceOf(EconomyException.class, cause);
        assertEquals(EconomyResult.Status.INSUFFICIENT_FUNDS, e.status());
        assertEquals(0, new BigDecimal("10").compareTo(economy.get(PLAYER)));
    }

    @Test
    void releaseRefundsExactlyOnceUnderRaces() throws Exception {
        economy.set(PLAYER, "100");
        EscrowHold hold = escrow.hold(PLAYER, new BigDecimal("40"), "test").join();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<CompletableFuture<Void>>> attempts = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            attempts.add(CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return hold.release();
            }, pool));
        }
        start.countDown();
        CompletableFuture<Void> first = attempts.getFirst().join();
        for (CompletableFuture<CompletableFuture<Void>> attempt : attempts) {
            assertSame(first, attempt.join(), "every release returns the same refund");
        }
        first.join();
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(0, new BigDecimal("100").compareTo(economy.get(PLAYER)));
        assertThrows(IllegalStateException.class, hold::capture);
    }

    @Test
    void zeroAmountsNeverCallTheEconomy() {
        EscrowHold hold = escrow.hold(PLAYER, BigDecimal.ZERO, "free").join();
        hold.release().join();
        escrow.pay(PLAYER, BigDecimal.ZERO, "nothing").join();
        assertEquals(0, economy.calls.get());
        assertThrows(IllegalArgumentException.class, () -> escrow.pay(PLAYER, new BigDecimal("-1"), "bad"));
    }

    @Test
    void refusedDepositFailsTheFuture() {
        economy.refuseDeposits = true;
        Throwable cause = failure(escrow.pay(PLAYER, BigDecimal.TEN, "sale"));
        assertEquals(EconomyResult.Status.FAILED, assertInstanceOf(EconomyException.class, cause).status());
        assertTrue(cause.getMessage().contains("account locked"), cause.getMessage());
    }

    @Test
    void queuedWorkFinishesOnCloseAndLaterWorkIsRefused() {
        economy.set(PLAYER, "0");
        List<CompletableFuture<Void>> payments = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            payments.add(escrow.pay(PLAYER, BigDecimal.ONE, "payout " + i));
        }
        escrow.close();
        payments.forEach(CompletableFuture::join);
        assertEquals(0, new BigDecimal("100").compareTo(economy.get(PLAYER)));
        Throwable cause = failure(escrow.pay(PLAYER, BigDecimal.ONE, "late"));
        assertEquals(EconomyResult.Status.UNAVAILABLE, assertInstanceOf(EconomyException.class, cause).status());
    }

    @Test
    void unavailableEconomyRefusesEverything() {
        try (EscrowService none = new EscrowService(new UnavailableEconomy(java.util.Locale.US, 2), logger)) {
            Throwable cause = failure(none.hold(PLAYER, BigDecimal.ONE, "x"));
            assertEquals(EconomyResult.Status.UNAVAILABLE, assertInstanceOf(EconomyException.class, cause).status());
            assertEquals("1,234.50", none.economy().format(new BigDecimal("1234.5")));
        }
    }
}
