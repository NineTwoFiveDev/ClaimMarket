package dev.ninetwofive.claimmarket.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MoneyTest {

    private static Optional<BigDecimal> parse(String text) {
        return Money.parse(text, 2);
    }

    @Test
    void parsesPlainAndGroupedAmounts() {
        assertEquals(Optional.of(new BigDecimal("1500.00")), parse("1500"));
        assertEquals(Optional.of(new BigDecimal("1500.50")), parse("1,500.50"));
        assertEquals(Optional.of(new BigDecimal("0.50")), parse(".5"));
    }

    @Test
    void parsesSuffixes() {
        assertEquals(Optional.of(new BigDecimal("2500.00")), parse("2.5k"));
        assertEquals(Optional.of(new BigDecimal("3000000.00")), parse("3M"));
        assertEquals(Optional.of(new BigDecimal("1000000000.00")), parse("1b"));
    }

    @Test
    void refusesInvalidOrTooPrecise() {
        for (String bad : new String[] {"", "abc", "-5", "1.2.3", "1e5", "1.005", "k", "NaN", "Infinity"}) {
            assertTrue(parse(bad).isEmpty(), bad);
        }
        assertTrue(Money.parse("1.5", 0).isEmpty());
        assertEquals(Optional.of(new BigDecimal("1500")), Money.parse("1.5k", 0));
    }

    @Test
    void percentOfRoundsHalfUp() {
        assertEquals(new BigDecimal("0.13"), Money.percentOf(new BigDecimal("2.50"), new BigDecimal("5"), 2));
        assertEquals(new BigDecimal("0.12"), Money.percentOf(new BigDecimal("2.49"), new BigDecimal("5"), 2));
    }
}
