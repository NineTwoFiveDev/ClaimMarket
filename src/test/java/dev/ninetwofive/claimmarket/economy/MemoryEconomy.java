package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;

/** An in-memory economy for tests. Counts calls and can be told to refuse deposits. */
public final class MemoryEconomy implements EconomyGateway {

    public final Map<UUID, BigDecimal> balances = new ConcurrentHashMap<>();
    public final AtomicInteger calls = new AtomicInteger();
    public volatile boolean refuseDeposits;

    public void set(UUID player, String amount) {
        balances.put(player, new BigDecimal(amount));
    }

    public BigDecimal get(UUID player) {
        return balances.getOrDefault(player, BigDecimal.ZERO);
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public @NotNull String providerName() {
        return "Memory";
    }

    @Override
    public @NotNull BigDecimal balance(@NotNull UUID playerId) {
        calls.incrementAndGet();
        return get(playerId);
    }

    @Override
    public @NotNull EconomyResult withdraw(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        calls.incrementAndGet();
        BigDecimal balance = get(playerId);
        if (balance.compareTo(amount) < 0) {
            return EconomyResult.failure(EconomyResult.Status.INSUFFICIENT_FUNDS, null);
        }
        balances.put(playerId, balance.subtract(amount));
        return EconomyResult.SUCCESS;
    }

    @Override
    public @NotNull EconomyResult deposit(@NotNull UUID playerId, @NotNull BigDecimal amount) {
        calls.incrementAndGet();
        if (refuseDeposits) {
            return EconomyResult.failure(EconomyResult.Status.FAILED, "account locked");
        }
        balances.merge(playerId, amount, BigDecimal::add);
        return EconomyResult.SUCCESS;
    }

    @Override
    public @NotNull String format(@NotNull BigDecimal amount) {
        return "$" + amount.toPlainString();
    }
}
