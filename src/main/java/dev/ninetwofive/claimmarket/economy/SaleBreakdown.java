package dev.ninetwofive.claimmarket.economy;

import java.math.BigDecimal;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * How a payment splits between the server and the player being paid.
 *
 * @param gross what the payer pays
 * @param tax   what the server keeps
 * @param net   what the payee receives, {@code gross - tax}
 */
public record SaleBreakdown(@NotNull BigDecimal gross, @NotNull BigDecimal tax, @NotNull BigDecimal net) {

    /** Validates the record components. */
    public SaleBreakdown {
        Objects.requireNonNull(gross, "gross");
        Objects.requireNonNull(tax, "tax");
        Objects.requireNonNull(net, "net");
        if (gross.signum() < 0 || tax.signum() < 0 || net.signum() < 0) {
            throw new IllegalArgumentException("amounts must not be negative");
        }
        if (gross.subtract(tax).compareTo(net) != 0) {
            throw new IllegalArgumentException("net must equal gross - tax");
        }
    }
}
