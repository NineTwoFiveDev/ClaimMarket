package dev.ninetwofive.claimmarket.storage;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A database operation failed. The transaction it ran in was rolled back, so nothing it would have changed
 * was saved.
 */
public final class StorageException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what failed
     */
    public StorageException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a cause.
     *
     * @param message what failed
     * @param cause   the underlying error
     */
    public StorageException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
