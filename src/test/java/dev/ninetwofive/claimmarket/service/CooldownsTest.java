package dev.ninetwofive.claimmarket.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CooldownsTest {

    private static final UUID PLAYER = UUID.randomUUID();

    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-30T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void blocksUntilTheCooldownEnds() {
        MutableClock clock = new MutableClock();
        Cooldowns cooldowns = new Cooldowns(clock);
        assertTrue(cooldowns.tryStart(PLAYER, Duration.ofSeconds(3)).isEmpty());
        clock.now = clock.now.plusSeconds(1);
        assertEquals(Duration.ofSeconds(2), cooldowns.tryStart(PLAYER, Duration.ofSeconds(3)).orElseThrow());
        clock.now = clock.now.plusSeconds(2);
        assertTrue(cooldowns.tryStart(PLAYER, Duration.ofSeconds(3)).isEmpty());
    }

    @Test
    void zeroMeansNoCooldownAndClearEndsOne() {
        Cooldowns cooldowns = new Cooldowns(new MutableClock());
        assertTrue(cooldowns.tryStart(PLAYER, Duration.ZERO).isEmpty());
        assertTrue(cooldowns.tryStart(PLAYER, Duration.ZERO).isEmpty());
        assertTrue(cooldowns.tryStart(PLAYER, Duration.ofMinutes(1)).isEmpty());
        cooldowns.clear(PLAYER);
        assertTrue(cooldowns.tryStart(PLAYER, Duration.ofMinutes(1)).isEmpty());
    }
}
