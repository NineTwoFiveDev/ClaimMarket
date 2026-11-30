package dev.ninetwofive.claimmarket.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class FeeTest {

    @Test
    void percentAndFlatAreAddedAndRounded() {
        Fee fee = new Fee(new BigDecimal("2.5"), new BigDecimal("1"));
        // 2.5% of 99.99 = 2.49975, + 1 = 3.49975 -> 3.50
        assertEquals(new BigDecimal("3.50"), fee.on(new BigDecimal("99.99"), 2));
        assertEquals(new BigDecimal("3"), fee.on(new BigDecimal("99.99"), 0));
    }

    @Test
    void noneIsFree() {
        assertTrue(Fee.NONE.isFree());
        assertEquals(new BigDecimal("0.00"), Fee.NONE.on(new BigDecimal("12345.67"), 2));
        assertFalse(Fee.ofPercent(BigDecimal.ONE).isFree());
    }

    @Test
    void rejectsOutOfRange() {
        assertThrows(IllegalArgumentException.class, () -> new Fee(new BigDecimal("101"), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new Fee(new BigDecimal("-1"), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new Fee(BigDecimal.ZERO, new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class, () -> Fee.NONE.on(new BigDecimal("-1"), 2));
    }
}
