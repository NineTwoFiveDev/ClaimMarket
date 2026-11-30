package dev.ninetwofive.claimmarket.hook.claimme;

import dev.ninetwofive.claimmarket.config.ClaimMeSettings;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Applies the {@code claimme} config section: where players may trade and what land-size perks they get.
 * With ClaimMe absent or the integration off, every rule allows trading and every perk is zero, so the
 * market works the same as without ClaimMe.
 *
 * <p>Bypass permissions are checked by callers, which have the player; this class only sees ids.</p>
 */
public final class ClaimPerks {

    private final ClaimHook hook;
    private final ClaimMeSettings settings;

    /**
     * Creates the rules.
     *
     * @param hook     the claim hook
     * @param settings the {@code claimme} config section
     */
    public ClaimPerks(@NotNull ClaimHook hook, @NotNull ClaimMeSettings settings) {
        this.hook = Objects.requireNonNull(hook, "hook");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns whether claim rules and perks apply at all right now.
     *
     * @return {@code true} if the integration is on and ClaimMe is running
     */
    public boolean isActive() {
        return settings.enabled() && hook.isAvailable();
    }

    /**
     * Works out a player's claim situation at a spot, for one market action.
     *
     * @param playerId the player
     * @param worldId  the world's UUID
     * @param chunkX   chunk X the player stands in
     * @param chunkZ   chunk Z the player stands in
     * @return the evaluated context
     */
    public @NotNull Context evaluate(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(worldId, "worldId");
        if (!isActive()) {
            return new Context(ClaimStanding.UNCLAIMED, 0, true, true, BigDecimal.ZERO, 0);
        }
        ClaimStanding standing = hook.standing(playerId, worldId, chunkX, chunkZ);
        boolean needsChunks = !settings.taxDiscounts().isEmpty() || !settings.bonusListings().isEmpty();
        int owned = needsChunks ? hook.ownedChunksNear(playerId, worldId, chunkX, chunkZ) : 0;
        return new Context(
                standing,
                owned,
                !settings.requireClaimToOpen() || standing.isMember(),
                !settings.requireClaimToSell() || standing == ClaimStanding.OWNER,
                settings.taxDiscountFor(owned),
                settings.bonusListingsFor(owned));
    }

    /**
     * A player's claim situation for one market action.
     *
     * @param standing      how they relate to the claim they stand in
     * @param ownedChunks   chunks they own nearby (see {@link ClaimHook#ownedChunksNear})
     * @param mayOpen       whether the claim rules let them open the market here
     * @param maySell       whether the claim rules let them list items or create orders here
     * @param taxDiscount   sales tax discount in percentage points
     * @param bonusListings extra listing slots
     */
    public record Context(@NotNull ClaimStanding standing, int ownedChunks, boolean mayOpen, boolean maySell,
                          @NotNull BigDecimal taxDiscount, int bonusListings) {

        /** Validates the record components. */
        public Context {
            Objects.requireNonNull(standing, "standing");
            Objects.requireNonNull(taxDiscount, "taxDiscount");
        }
    }
}
