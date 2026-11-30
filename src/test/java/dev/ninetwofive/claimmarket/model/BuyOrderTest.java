package dev.ninetwofive.claimmarket.model;

import static dev.ninetwofive.claimmarket.model.ModelFixtures.BUYER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.SELLER;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.T0;
import static dev.ninetwofive.claimmarket.model.ModelFixtures.order;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class BuyOrderTest {

    private static final Instant LATER = T0.plus(Duration.ofHours(1));
    private static final Instant AFTER_EXPIRY = T0.plus(Duration.ofDays(2));

    @Test
    void newOrderHoldsItsFullValue() {
        BuyOrder order = order(64, "1.25");
        assertEquals(0, new BigDecimal("80.00").compareTo(order.escrow()));
        assertEquals(64, order.remaining());
        assertTrue(order.acceptsDeliveries(LATER));
    }

    @Test
    void partialDeliveriesPayFromEscrowUntilComplete() {
        BuyOrder order = order(64, "1.25");
        assertEquals(0, new BigDecimal("40.00").compareTo(order.payoutFor(32)));

        BuyOrder half = order.deliver(32, LATER);
        assertEquals(BuyOrderStatus.ACTIVE, half.status());
        assertEquals(32, half.remaining());
        assertEquals(0, new BigDecimal("40.00").compareTo(half.escrow()));
        assertEquals(1, half.version());

        BuyOrder done = half.deliver(32, LATER);
        assertEquals(BuyOrderStatus.COMPLETED, done.status());
        assertEquals(0, done.remaining());
        assertEquals(0, done.escrow().signum());
        assertEquals(LATER, done.closedAt());
        assertThrows(IllegalStateException.class, () -> done.deliver(1, LATER));
    }

    @Test
    void cannotOverDeliver() {
        BuyOrder order = order(10, "1");
        assertThrows(IllegalArgumentException.class, () -> order.deliver(11, LATER));
        assertThrows(IllegalArgumentException.class, () -> order.deliver(0, LATER));
    }

    @Test
    void closingEarlyLeavesEscrowToRefund() {
        BuyOrder order = order(10, "2").deliver(4, LATER);
        BigDecimal refund = order.escrow();
        assertEquals(0, new BigDecimal("12").compareTo(refund));
        BuyOrder cancelled = order.close(BuyOrderStatus.CANCELLED, LATER);
        assertEquals(BuyOrderStatus.CANCELLED, cancelled.status());
        assertEquals(0, cancelled.escrow().signum());
        assertEquals(4, cancelled.delivered());
        assertThrows(IllegalStateException.class, () -> cancelled.close(BuyOrderStatus.REMOVED, LATER));
    }

    @Test
    void expiryOnlyWhenDue() {
        BuyOrder order = order(10, "2");
        assertThrows(IllegalStateException.class, () -> order.close(BuyOrderStatus.EXPIRED, LATER));
        assertFalse(order.acceptsDeliveries(AFTER_EXPIRY));
        assertThrows(IllegalStateException.class, () -> order.deliver(1, AFTER_EXPIRY));
        assertEquals(BuyOrderStatus.EXPIRED, order.close(BuyOrderStatus.EXPIRED, AFTER_EXPIRY).status());
        assertThrows(IllegalArgumentException.class, () -> order.close(BuyOrderStatus.COMPLETED, LATER));
    }

    @Test
    void escrowInvariantIsChecked() {
        BuyOrder ok = order(10, "2");
        assertThrows(IllegalArgumentException.class, () -> new BuyOrder(ok.id(), ok.buyerId(), ok.buyerName(),
                ok.material(), ok.quantity(), 0, ok.unitPrice(), new BigDecimal("19.99"), ok.createdAt(),
                ok.expiresAt(), BuyOrderStatus.ACTIVE, null, 0));
    }

    @Test
    void ledgerRecordsBalance() {
        BuyOrder order = order(10, "2");
        TransactionRecord delivery = TransactionRecord.delivery(order, SELLER, 5, new BigDecimal("0.20"), LATER);
        assertEquals(0, new BigDecimal("10").compareTo(delivery.gross()));
        assertEquals(0, new BigDecimal("9.80").compareTo(delivery.net()));
        assertEquals(BUYER, delivery.payerId());
        assertEquals(SELLER, delivery.payeeId());

        TransactionRecord refund = TransactionRecord.refund(order, LATER);
        assertNull(refund.payerId());
        assertEquals(0, order.escrow().compareTo(refund.net()));

        TransactionRecord fee = TransactionRecord.payment(TransactionType.LISTING_FEE, order.id(), SELLER,
                order.material(), new BigDecimal("3"), LATER);
        assertEquals(0, fee.net().signum());
        assertThrows(IllegalArgumentException.class, () -> TransactionRecord.payment(TransactionType.ORDER_REFUND,
                order.id(), SELLER, order.material(), BigDecimal.ONE, LATER));
    }
}
