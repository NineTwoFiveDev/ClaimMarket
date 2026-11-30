package dev.ninetwofive.claimmarket.scheduler;

import java.io.Serial;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Completes a future from {@link TaskScheduler#supplyAtEntity} when the entity was removed (for a player:
 * logged out) before the work could run on its thread. The work did not run.
 */
public final class EntityRetiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID entityId;

    /**
     * Creates the exception.
     *
     * @param entityId the UUID of the entity that was removed
     */
    public EntityRetiredException(@NotNull UUID entityId) {
        super("Entity " + entityId + " was removed before the task ran", null, false, false);
        this.entityId = Objects.requireNonNull(entityId, "entityId");
    }

    /**
     * Returns the UUID of the removed entity.
     *
     * @return the entity UUID
     */
    public @NotNull UUID entityId() {
        return entityId;
    }
}
