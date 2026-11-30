package dev.ninetwofive.claimmarket.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ClickGuardTest {

    private static final long TICK = 50_000_000L;

    @Test
    void dropsClicksInsideTheCooldown() {
        AtomicLong now = new AtomicLong(1_000 * TICK);
        ClickGuard guard = new ClickGuard(now::get);
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertTrue(guard.tryClick(player, 4));
        now.addAndGet(3 * TICK);
        assertFalse(guard.tryClick(player, 4));
        assertTrue(guard.tryClick(other, 4), "players are independent");
        now.addAndGet(TICK);
        assertTrue(guard.tryClick(player, 4));
    }

    @Test
    void zeroCooldownAcceptsEveryClick() {
        ClickGuard guard = new ClickGuard(() -> 0L);
        UUID player = UUID.randomUUID();
        assertTrue(guard.tryClick(player, 0));
        assertTrue(guard.tryClick(player, 0));
    }
}
