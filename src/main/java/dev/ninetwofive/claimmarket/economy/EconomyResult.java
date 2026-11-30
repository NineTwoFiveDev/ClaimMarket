package dev.ninetwofive.claimmarket.economy;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The outcome of one withdrawal or deposit.
 *
 * @param status what happened
 * @param error  the economy plugin's error message when it failed, or {@code null}
 */
public record EconomyResult(@NotNull Status status, @Nullable String error) {

    /** A successful result. */
    public static final EconomyResult SUCCESS = new EconomyResult(Status.SUCCESS, null);

    /** Validates the record components. */
    public EconomyResult {
        Objects.requireNonNull(status, "status");
    }

    /** How a call ended. */
    public enum Status {
        /** The money moved. */
        SUCCESS,
        /** The player could not afford it. Nothing moved. */
        INSUFFICIENT_FUNDS,
        /** No economy plugin is available. Nothing moved. */
        UNAVAILABLE,
        /** The economy plugin refused or failed. Nothing moved, as far as it reports. */
        FAILED
    }

    /**
     * Returns a failure.
     *
     * @param status the failure kind, not {@link Status#SUCCESS}
     * @param error  a description
     * @return the result
     */
    public static @NotNull EconomyResult failure(@NotNull Status status, @Nullable String error) {
        if (status == Status.SUCCESS) {
            throw new IllegalArgumentException("Use SUCCESS for successful results");
        }
        return new EconomyResult(status, error);
    }

    /**
     * Returns whether the money moved.
     *
     * @return {@code true} on success
     */
    public boolean succeeded() {
        return status == Status.SUCCESS;
    }
}
