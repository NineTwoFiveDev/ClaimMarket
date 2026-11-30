package dev.ninetwofive.claimmarket.config;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code buy-orders} section of {@code config.yml}.
 *
 * @param enabled               whether buy orders are available
 * @param minUnitPrice          lowest price per item
 * @param maxUnitPrice          highest price per item
 * @param maxQuantity           most items one order may ask for
 * @param durations             durations players may choose; the first is the default
 * @param maxOrders             orders per player without a {@code claimmarket.orders.<n>} permission
 * @param creationFee           fee on the order's total value, paid when it is created
 * @param fulfillmentTaxPercent percent of each payout taken from the player filling the order
 * @param orderCooldown         minimum time between two orders by one player
 * @param plainItemsOnly        whether only items without custom name, lore or enchantments can fill orders
 * @param blacklist             materials that may not be ordered
 */
public record OrderSettings(boolean enabled, @NotNull BigDecimal minUnitPrice, @NotNull BigDecimal maxUnitPrice,
                            int maxQuantity, @NotNull List<Duration> durations, int maxOrders,
                            @NotNull Fee creationFee, @NotNull BigDecimal fulfillmentTaxPercent,
                            @NotNull Duration orderCooldown, boolean plainItemsOnly,
                            @NotNull Set<Material> blacklist) {

    /** Shortest duration an order may run. */
    public static final Duration MIN_DURATION = Duration.ofMinutes(1);

    private static final List<Duration> DEFAULT_DURATIONS = List.of(
            Duration.ofDays(1), Duration.ofDays(3), Duration.ofDays(7), Duration.ofDays(14));

    /** Validates and copies the record components. */
    public OrderSettings {
        Objects.requireNonNull(minUnitPrice, "minUnitPrice");
        Objects.requireNonNull(maxUnitPrice, "maxUnitPrice");
        Objects.requireNonNull(creationFee, "creationFee");
        Objects.requireNonNull(fulfillmentTaxPercent, "fulfillmentTaxPercent");
        Objects.requireNonNull(orderCooldown, "orderCooldown");
        durations = List.copyOf(durations);
        blacklist = Set.copyOf(blacklist);
        if (durations.isEmpty()) {
            throw new IllegalArgumentException("durations must not be empty");
        }
        if (minUnitPrice.compareTo(maxUnitPrice) > 0) {
            throw new IllegalArgumentException("minUnitPrice is above maxUnitPrice");
        }
        if (maxQuantity < 1) {
            throw new IllegalArgumentException("maxQuantity must be at least 1");
        }
    }

    /**
     * Returns the duration preselected when a player creates an order.
     *
     * @return the first configured duration
     */
    public @NotNull Duration defaultDuration() {
        return durations.getFirst();
    }

    static @NotNull OrderSettings read(@NotNull SettingsReader reader) {
        BigDecimal ceiling = new BigDecimal("1000000000000");
        BigDecimal min = reader.decimalBetween("min-unit-price", new BigDecimal("0.01"), BigDecimal.ZERO, ceiling);
        BigDecimal max = reader.decimalBetween("max-unit-price", new BigDecimal("1000000"), BigDecimal.ZERO, ceiling);
        if (max.compareTo(min) < 0) {
            reader.warn("max-unit-price", "is below min-unit-price, using " + min.toPlainString());
            max = min;
        }
        return new OrderSettings(
                reader.bool("enabled", true),
                min,
                max,
                reader.intBetween("max-quantity", 4096, 1, 1_000_000),
                reader.durationList("durations", DEFAULT_DURATIONS, MIN_DURATION),
                reader.intBetween("max-orders", 5, 0, 10_000),
                Fee.ofPercent(reader.percent("creation-fee-percent", BigDecimal.ZERO)),
                reader.percent("fulfillment-tax-percent", BigDecimal.valueOf(2)),
                reader.duration("order-cooldown", Duration.ofSeconds(3), Duration.ZERO),
                reader.bool("plain-items-only", true),
                reader.materialSet("blacklist"));
    }
}
