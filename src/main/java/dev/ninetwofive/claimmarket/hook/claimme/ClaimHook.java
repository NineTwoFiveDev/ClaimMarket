package dev.ninetwofive.claimmarket.hook.claimme;

import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * ClaimMarket's view of a land-claim plugin. {@link ClaimMeHook} reads ClaimMe; {@link #NONE} is used when
 * ClaimMe is not installed or the integration is turned off.
 *
 * <p>Methods take plain ids and chunk coordinates, not Bukkit objects, and may be called from any thread.</p>
 */
public interface ClaimHook {

    /** No claim plugin: every chunk is unclaimed and nobody owns land. */
    ClaimHook NONE = new ClaimHook() {
        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public @NotNull String describe() {
            return "none";
        }

        @Override
        public @NotNull ClaimStanding standing(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ) {
            return ClaimStanding.UNCLAIMED;
        }

        @Override
        public int ownedChunksNear(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ) {
            return 0;
        }
    };

    /**
     * Returns whether the claim plugin is running right now.
     *
     * @return {@code true} if claims can be read
     */
    boolean isAvailable();

    /**
     * Returns a short description for {@code /claimmarketadmin version}.
     *
     * @return for example {@code ClaimMe (API 1)}
     */
    @NotNull String describe();

    /**
     * Returns how a player relates to the claim at a chunk.
     *
     * @param playerId the player
     * @param worldId  the world's UUID
     * @param chunkX   chunk X
     * @param chunkZ   chunk Z
     * @return the standing; {@link ClaimStanding#UNCLAIMED} if the plugin is unavailable
     */
    @NotNull ClaimStanding standing(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ);

    /**
     * Returns how many chunks the player owns in claims around a chunk, for land-size perks.
     *
     * <p>ClaimMe's API (version 1) can only look up claims by area, so this counts the player's claims
     * within ClaimMe's largest query radius of the given chunk, not every claim they own on the server.</p>
     *
     * @param playerId the player
     * @param worldId  the world's UUID
     * @param chunkX   centre chunk X
     * @param chunkZ   centre chunk Z
     * @return the owned chunk count, 0 if the plugin is unavailable
     */
    int ownedChunksNear(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ);
}
