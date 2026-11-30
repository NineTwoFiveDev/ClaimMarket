package dev.ninetwofive.claimmarket.economy;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A money operation that did not happen. Futures from {@link EscrowService} complete with this when the
 * economy refuses, so callers can tell the player why and know that nothing was taken.
 */
public final class EconomyException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final EconomyResult.Status status;

    /**
     * Creates the exception.
     *
     * @param status  why it failed, not {@link EconomyResult.Status#SUCCESS}
     * @param message a description
     */
    public EconomyException(@NotNull EconomyResult.Status status, @NotNull String message) {
        super(message, null, false, false);
        this.status = Objects.requireNonNull(status, "status");
        if (status == EconomyResult.Status.SUCCESS) {
            throw new IllegalArgumentException("status must be a failure");
        }
    }

    /**
     * Returns why the operation failed.
     *
     * @return the failure kind
     */
    public @NotNull EconomyResult.Status status() {
        return status;
    }
}
