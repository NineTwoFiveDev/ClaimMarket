package dev.ninetwofive.claimmarket.hook.permissions;

import dev.ninetwofive.permissions.api.Permissions;
import dev.ninetwofive.permissions.api.PermissionsApi;
import dev.ninetwofive.permissions.api.PlayerData;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads limits from NineTwoFivePermissions. This is the only class that touches its API: every method checks that
 * the plugin is enabled before any API class is loaded, so ClaimMarket runs fine without it.
 *
 * <p>Reads for online players are in-memory lookups, safe on any thread. Offline players are loaded from storage
 * with {@code loadData}, which is asynchronous; the result is cached for a minute and the configured limit is used
 * until it arrives.</p>
 */
public final class PermissionsHook {

    /** NineTwoFivePermissions' plugin name. */
    public static final String PLUGIN = "NineTwoFivePermissions";

    private static final long OFFLINE_CACHE_NANOS = TimeUnit.MINUTES.toNanos(1);

    private static final Map<UUID, Loaded> OFFLINE = new ConcurrentHashMap<>();

    private PermissionsHook() {
    }

    /** @return whether NineTwoFivePermissions is installed and enabled */
    public static boolean enabled() {
        return Bukkit.getPluginManager().isPluginEnabled(PLUGIN);
    }

    /**
     * Returns the numeric meta {@code key} for an online player, for example meta {@code claimmarket.listings = 25}
     * set with {@code /perm group vip meta set claimmarket.listings 25}.
     *
     * @param player the player
     * @param key    the meta key
     * @return the value, or empty if it is not set, not a number, or NineTwoFivePermissions is missing
     */
    public static @NotNull OptionalInt meta(@NotNull Player player, @NotNull String key) {
        if (!enabled()) {
            return OptionalInt.empty();
        }
        return Api.meta(player, key);
    }

    /**
     * Returns a limit for a player who may be offline, using NineTwoFivePermissions' data: meta {@code key} if it
     * is a number, otherwise the higher of {@code fallback} and its limit rule ({@code <key>.unlimited}, then the
     * highest {@code <key>.<n>}).
     *
     * @param playerId the player
     * @param key      the limit key, such as {@code claimmarket.listings}
     * @param fallback the configured limit
     * @return the limit, {@link Integer#MAX_VALUE} for unlimited; empty if NineTwoFivePermissions is missing or the
     *         player's data is still loading
     */
    public static @NotNull OptionalInt offlineLimit(@NotNull UUID playerId, @NotNull String key, int fallback) {
        if (!enabled()) {
            return OptionalInt.empty();
        }
        return Api.offlineLimit(playerId, key, fallback);
    }

    /** Clears cached offline data, for example on reload or disable. */
    public static void clearCache() {
        OFFLINE.clear();
    }

    /** A pending or finished {@code loadData}; typed loosely so this class never names an API type. */
    private record Loaded(@NotNull CompletableFuture<?> future, long startedAt) {
    }

    /** Separate class so the API types are only loaded once the plugin is known to be enabled. */
    private static final class Api {

        static @NotNull OptionalInt meta(@NotNull Player player, @NotNull String key) {
            PermissionsApi api = Permissions.apiOrNull();
            return api == null ? OptionalInt.empty() : metaInt(api.data(player), key);
        }

        static @NotNull OptionalInt offlineLimit(@NotNull UUID playerId, @NotNull String key, int fallback) {
            PlayerData data = loaded(playerId);
            if (data == null) {
                return OptionalInt.empty();
            }
            OptionalInt meta = metaInt(data, key);
            if (meta.isPresent()) {
                return meta;
            }
            int limit = data.limit(key, fallback);
            return OptionalInt.of(limit == PlayerData.UNLIMITED ? Integer.MAX_VALUE : Math.max(fallback, limit));
        }

        private static @Nullable PlayerData loaded(@NotNull UUID playerId) {
            PermissionsApi api = Permissions.apiOrNull();
            if (api == null) {
                return null;
            }
            long now = System.nanoTime();
            Loaded entry = OFFLINE.compute(playerId, (id, old) -> old != null && now - old.startedAt() < OFFLINE_CACHE_NANOS
                    ? old : new Loaded(api.loadData(id), now));
            CompletableFuture<?> future = entry.future();
            if (!future.isDone() || future.isCompletedExceptionally()) {
                return null;
            }
            return future.getNow(null) instanceof PlayerData data ? data : null;
        }

        /** Negative meta values mean unlimited. */
        private static @NotNull OptionalInt metaInt(@NotNull PlayerData data, @NotNull String key) {
            int value = data.metaInt(key, Integer.MIN_VALUE);
            if (value == Integer.MIN_VALUE) {
                return OptionalInt.empty();
            }
            return OptionalInt.of(value < 0 ? Integer.MAX_VALUE : value);
        }
    }
}
