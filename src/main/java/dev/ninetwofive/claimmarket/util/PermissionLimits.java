package dev.ninetwofive.claimmarket.util;

import dev.ninetwofive.claimmarket.hook.permissions.PermissionsHook;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.Permissible;
import org.jetbrains.annotations.NotNull;

/**
 * Reads limits such as the number of listings: NineTwoFivePermissions meta ({@code claimmarket.listings = 25}) or
 * numbered permissions ({@code claimmarket.listings.25}).
 */
public final class PermissionLimits {

    private PermissionLimits() {
    }

    /**
     * Returns an online player's limit for {@code key}, in this order:
     * <ol>
     *     <li>unlimited if they are granted {@code <key>.unlimited};</li>
     *     <li>with NineTwoFivePermissions, meta {@code <key>} if it is a number (negative means unlimited), which
     *         replaces the configured limit, so it can also lower it;</li>
     *     <li>otherwise {@link #highest}: the configured limit or the highest {@code <key>.<n>}, whichever is
     *         higher.</li>
     * </ol>
     *
     * <p>Reads the player's effective permissions, so call it on the player's own thread.</p>
     *
     * @param player       the player
     * @param key          the limit key without a trailing dot, for example {@code claimmarket.listings}
     * @param defaultLimit the configured limit
     * @return the limit, {@link Integer#MAX_VALUE} for unlimited
     */
    public static int limit(@NotNull Player player, @NotNull String key, int defaultLimit) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(key, "key");
        int fromNodes = highest(player, key + ".", defaultLimit);
        if (fromNodes == Integer.MAX_VALUE) {
            return fromNodes;
        }
        OptionalInt meta = PermissionsHook.meta(player, key);
        return meta.isPresent() ? meta.getAsInt() : fromNodes;
    }

    /**
     * Returns the limit for a player who is offline. Only NineTwoFivePermissions can answer that (see
     * {@link PermissionsHook#offlineLimit}); without it, or while their data loads, this is the configured limit.
     *
     * @param playerId     the player
     * @param key          the limit key without a trailing dot
     * @param defaultLimit the configured limit
     * @return the limit, {@link Integer#MAX_VALUE} for unlimited
     */
    public static int offlineLimit(@NotNull UUID playerId, @NotNull String key, int defaultLimit) {
        return PermissionsHook.offlineLimit(playerId, key, defaultLimit).orElse(defaultLimit);
    }

    /**
     * Returns the highest number among a player's granted {@code <prefix><number>} permissions, or the
     * default if they have none or every one is lower. {@code <prefix>unlimited} gives
     * {@link Integer#MAX_VALUE}.
     *
     * <p>Reads the player's effective permissions, so call it on the player's own thread.</p>
     *
     * @param who          the player
     * @param prefix       the permission prefix ending in a dot, for example {@code claimmarket.listings.}
     * @param defaultLimit the configured limit
     * @return the limit
     */
    public static int highest(@NotNull Permissible who, @NotNull String prefix, int defaultLimit) {
        Objects.requireNonNull(who, "who");
        Objects.requireNonNull(prefix, "prefix");
        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        int best = defaultLimit;
        for (PermissionAttachmentInfo info : who.getEffectivePermissions()) {
            if (!info.getValue()) {
                continue;
            }
            String permission = info.getPermission().toLowerCase(Locale.ROOT);
            if (!permission.startsWith(lowerPrefix)) {
                continue;
            }
            String suffix = permission.substring(lowerPrefix.length());
            if (suffix.equals("unlimited")) {
                return Integer.MAX_VALUE;
            }
            if (suffix.isEmpty() || suffix.length() > 9 || !suffix.chars().allMatch(Character::isDigit)) {
                continue;
            }
            best = Math.max(best, Integer.parseInt(suffix));
        }
        return best;
    }
}
