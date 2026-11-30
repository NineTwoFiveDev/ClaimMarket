package dev.ninetwofive.claimmarket.storage.sql;

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * The physical table names for one installation, with the configured prefix applied.
 *
 * @param prefix the validated table prefix, possibly empty
 */
public record TableNames(@NotNull String prefix) {

    private static final Pattern SAFE_PREFIX = Pattern.compile("[A-Za-z0-9_]{0,32}");

    /**
     * Validates the prefix. Table names cannot be bound as statement parameters, so the prefix is
     * restricted to letters, digits and underscores to rule out SQL injection through the config file.
     *
     * @throws IllegalArgumentException if the prefix contains anything else or is longer than 32 characters
     */
    public TableNames {
        Objects.requireNonNull(prefix, "prefix");
        if (!SAFE_PREFIX.matcher(prefix).matches()) {
            throw new IllegalArgumentException("table-prefix may only contain letters, digits and underscores "
                    + "(at most 32): '" + prefix + "'");
        }
    }

    /** @return the auction house listings table */
    public @NotNull String listings() {
        return prefix + "listings";
    }

    /** @return the buy orders table */
    public @NotNull String orders() {
        return prefix + "buy_orders";
    }

    /** @return the collection bin table */
    public @NotNull String bin() {
        return prefix + "bin_entries";
    }

    /** @return the money ledger table */
    public @NotNull String transactions() {
        return prefix + "transactions";
    }

    /** @return the unpaid payouts table */
    public @NotNull String payouts() {
        return prefix + "payouts";
    }

    /** @return the player notices table */
    public @NotNull String notices() {
        return prefix + "notices";
    }

    /** @return the schema version table */
    public @NotNull String schemaVersion() {
        return prefix + "schema_version";
    }

    /**
     * Returns an index name unique to this prefix.
     *
     * @param suffix what the index covers, for example {@code listings_status}
     * @return the index name
     */
    public @NotNull String index(@NotNull String suffix) {
        return "idx_" + prefix + suffix;
    }
}
