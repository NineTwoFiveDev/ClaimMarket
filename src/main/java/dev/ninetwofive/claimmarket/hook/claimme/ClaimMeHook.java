package dev.ninetwofive.claimmarket.hook.claimme;

import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.api.ClaimMeApi;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@link ClaimHook} backed by ClaimMe's public {@link ClaimMeApi}. Only loaded when ClaimMe is enabled,
 * because it links against ClaimMe's API classes; see {@link ClaimHooks#create}.
 *
 * <p>The API is fetched from Bukkit's services manager on every call, so the hook keeps working after
 * ClaimMe is reloaded and reports {@link ClaimStanding#UNCLAIMED} while ClaimMe is disabled. Every API
 * method is thread-safe and reads an in-memory index, so these calls are cheap from any thread.</p>
 */
public final class ClaimMeHook implements ClaimHook {

    /** First ClaimMe API version with {@link ClaimMeApi#ownedChunkCount(UUID)}. */
    static final int OWNER_LOOKUP_API = 2;

    private final Supplier<@Nullable ClaimMeApi> api;

    /** Creates a hook that looks the API up through Bukkit's services manager. */
    public ClaimMeHook() {
        this(ClaimMeApi::get);
    }

    /**
     * Creates a hook with a custom API source, for tests.
     *
     * @param api supplies the API, or {@code null} while ClaimMe is not running
     */
    public ClaimMeHook(@NotNull Supplier<@Nullable ClaimMeApi> api) {
        this.api = Objects.requireNonNull(api, "api");
    }

    @Override
    public boolean isAvailable() {
        return api.get() != null;
    }

    @Override
    public @NotNull String describe() {
        ClaimMeApi current = api.get();
        return current == null ? "ClaimMe (not running)" : "ClaimMe (API " + current.apiVersion() + ")";
    }

    @Override
    public @NotNull ClaimStanding standing(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(worldId, "worldId");
        ClaimMeApi current = api.get();
        if (current == null) {
            return ClaimStanding.UNCLAIMED;
        }
        ClaimInfo claim = current.claimAt(worldId, chunkX, chunkZ);
        if (claim == null) {
            return ClaimStanding.UNCLAIMED;
        }
        if (claim.ownerId().equals(playerId)) {
            return ClaimStanding.OWNER;
        }
        return claim.isTrusted(playerId) ? ClaimStanding.TRUSTED : ClaimStanding.OUTSIDER;
    }

    @Override
    public int ownedChunks(@NotNull UUID playerId, @NotNull UUID worldId, int chunkX, int chunkZ) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(worldId, "worldId");
        ClaimMeApi current = api.get();
        if (current == null) {
            return 0;
        }
        if (current.apiVersion() >= OWNER_LOOKUP_API) {
            return current.ownedChunkCount(playerId);
        }
        // ClaimMe before API 2 has no owner lookup: count the player's claims around them instead.
        long total = 0;
        for (ClaimInfo claim : current.claimsNear(worldId, chunkX, chunkZ, current.maxQueryRadius())) {
            if (claim.ownerId().equals(playerId) && !claim.isAdminClaim()) {
                total += claim.chunkCount();
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }
}
