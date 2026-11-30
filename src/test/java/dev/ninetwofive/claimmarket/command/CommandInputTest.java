package dev.ninetwofive.claimmarket.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommandInputTest {

    @Test
    void matchesPrefixesIgnoringCase() {
        assertEquals(List.of("sell", "search"), CommandInput.matching(List.of("sell", "search", "bin"), "SE"));
        assertEquals(List.of("sell", "search", "bin"), CommandInput.matching(List.of("sell", "search", "bin"), ""));
    }

    @Test
    void formatsDurationsAsTyped() {
        assertEquals("12h, 1d, 7d", CommandInput.formatAll(List.of(Duration.ofHours(12), Duration.ofDays(1),
                Duration.ofDays(7))));
    }
}
