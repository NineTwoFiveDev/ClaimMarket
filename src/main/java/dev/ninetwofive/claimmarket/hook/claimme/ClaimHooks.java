package dev.ninetwofive.claimmarket.hook.claimme;

import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Picks the claim hook for the running server without loading ClaimMe classes when ClaimMe is absent.
 */
public final class ClaimHooks {

    private ClaimHooks() {
    }

    /**
     * Returns a ClaimMe hook if ClaimMe is enabled, otherwise {@link ClaimHook#NONE}. Whether the hook is
     * used is decided per action by {@link ClaimPerks}, so {@code claimme.enabled} can change on reload.
     *
     * @param plugin ClaimMarket
     * @return the hook
     */
    public static @NotNull ClaimHook create(@NotNull Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        if (!plugin.getServer().getPluginManager().isPluginEnabled("ClaimMe")) {
            return ClaimHook.NONE;
        }
        // Referenced only on this branch, so ClaimMe's API classes load only when ClaimMe is installed.
        return new ClaimMeHook();
    }
}
