package dev.ninetwofive.claimmarket.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class DurationsTest {

    @Test
    void parsesSingleUnits() {
        assertEquals(Duration.ofSeconds(30), Durations.parse("30s"));
        assertEquals(Duration.ofMinutes(15), Durations.parse("15m"));
        assertEquals(Duration.ofHours(12), Durations.parse("12h"));
        assertEquals(Duration.ofDays(2), Durations.parse("2d"));
        assertEquals(Duration.ofDays(14), Durations.parse("2w"));
    }

    @Test
    void parsesCombinedCaseAndSpaces() {
        assertEquals(Duration.ofHours(36), Durations.parse("1d12h"));
        assertEquals(Duration.ofHours(36), Durations.parse(" 1D 12H "));
        assertEquals(Duration.ofMinutes(90), Durations.parse("1h 30m"));
    }

    @Test
    void zeroNeedsNoUnit() {
        assertEquals(Duration.ZERO, Durations.parse("0"));
        assertEquals(Duration.ZERO, Durations.parse("0s"));
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IllegalArgumentException.class, () -> Durations.parse(""));
        assertThrows(IllegalArgumentException.class, () -> Durations.parse("12"));
        assertThrows(IllegalArgumentException.class, () -> Durations.parse("12x"));
        assertThrows(IllegalArgumentException.class, () -> Durations.parse("h12"));
        assertThrows(IllegalArgumentException.class, () -> Durations.parse("-1d"));
        assertThrows(IllegalArgumentException.class, () -> Durations.parse("1.5h"));
    }

    @Test
    void formatsLargestUnitsFirst() {
        assertEquals("1d 12h", Durations.format(Duration.ofHours(36)));
        assertEquals("1h 1m 1s", Durations.format(Duration.ofSeconds(3661)));
        assertEquals("7d", Durations.format(Duration.ofDays(7)));
        assertEquals("0s", Durations.format(Duration.ZERO));
        assertEquals("0s", Durations.format(Duration.ofSeconds(-5)));
    }

    @Test
    void formatRoundTrips() {
        for (String text : new String[] {"30s", "15m", "12h", "1d 12h", "3d 4h 5m 6s"}) {
            assertEquals(text, Durations.format(Durations.parse(text)));
        }
    }
}
