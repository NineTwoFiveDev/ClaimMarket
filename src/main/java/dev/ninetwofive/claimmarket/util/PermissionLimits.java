package dev.ninetwofive.claimmarket.util;

import java.util.Locale;
import java.util.Objects;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.Permissible;
import org.jetbrains.annotations.NotNull;

/**
 * Reads numbered permission limits such as {@code claimmarket.listings.25}.
 */
public final class PermissionLimits {

    private PermissionLimits() {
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
