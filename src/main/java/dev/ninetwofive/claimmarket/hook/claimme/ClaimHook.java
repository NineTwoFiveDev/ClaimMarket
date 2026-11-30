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
        public int ownedChunks(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ) {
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
     * Returns how many claimed chunks a player owns, for land-size perks.
     *
     * <p>With ClaimMe API version 2 or newer this is every chunk they own in every world. An older ClaimMe
     * can only look up claims by area, so then only the player's claims within ClaimMe's largest query
     * radius of the given chunk are counted.</p>
     *
     * @param playerId the player
     * @param worldId  the world the player is in
     * @param chunkX   the player's chunk X, used only for the older-ClaimMe fallback
     * @param chunkZ   the player's chunk Z, used only for the older-ClaimMe fallback
     * @return the owned chunk count, 0 if the plugin is unavailable
     */
    int ownedChunks(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ);
}
