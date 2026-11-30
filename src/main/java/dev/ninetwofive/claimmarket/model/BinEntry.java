package dev.ninetwofive.claimmarket.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An item waiting in a player's collection bin. Collecting deletes the entry in the same database step
 * that hands the item over, so an entry can be collected once only.
 *
 * @param id          unique id
 * @param ownerId     the player it belongs to
 * @param source      why it is here
 * @param item        the item
 * @param referenceId the listing or order it came from, or {@code null}
 * @param createdAt   when it arrived
 */
public record BinEntry(@NotNull UUID id, @NotNull UUID ownerId, @NotNull BinSource source,
                       @NotNull ItemSnapshot item, @Nullable UUID referenceId, @NotNull Instant createdAt) {

    /** Validates the record components. */
    public BinEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * Creates a new entry.
     *
     * @param ownerId     the owner
     * @param source      why it is here
     * @param item        the item
     * @param referenceId the listing or order, or {@code null}
     * @param now         arrival time
     * @return the entry
     */
    public static @NotNull BinEntry create(@NotNull UUID ownerId, @NotNull BinSource source,
                                           @NotNull ItemSnapshot item, @Nullable UUID referenceId,
                                           @NotNull Instant now) {
        return new BinEntry(UUID.randomUUID(), ownerId, source, item, referenceId, now);
    }

    /**
     * Returns when the entry is deleted if uncollected.
     *
     * @param retention the configured retention; {@link Duration#ZERO} keeps entries forever
     * @return the deletion time, or empty if kept forever
     */
    public @NotNull Optional<Instant> deleteAfter(@NotNull Duration retention) {
        Objects.requireNonNull(retention, "retention");
        return retention.isZero() ? Optional.empty() : Optional.of(createdAt.plus(retention));
    }
}
