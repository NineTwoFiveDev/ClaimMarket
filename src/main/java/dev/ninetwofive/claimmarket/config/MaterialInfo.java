package dev.ninetwofive.claimmarket.config;

import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * The material facts that settings parsing needs. On a server these come from the item and block
 * registries ({@link #SERVER}); tests supply their own, because the registries only exist inside a running
 * server.
 */
public interface MaterialInfo {

    /** Reads the facts from the running server's registries. */
    MaterialInfo SERVER = new MaterialInfo() {
        @Override
        public boolean isItem(@NotNull Material material) {
            return !material.isLegacy() && material.isItem() && !material.isAir();
        }

        @Override
        public boolean isBlock(@NotNull Material material) {
            return !material.isLegacy() && material.isBlock();
        }

        @Override
        @SuppressWarnings("deprecation") // Material#isEdible is the only 1.21.4 API that covers every food.
        public boolean isEdible(@NotNull Material material) {
            return !material.isLegacy() && material.isEdible();
        }
    };

    /**
     * Returns whether a material exists as an item a player can hold (not air, not legacy).
     *
     * @param material the material
     * @return {@code true} for holdable items
     */
    boolean isItem(@NotNull Material material);

    /**
     * Returns whether a material is a placeable block.
     *
     * @param material the material
     * @return {@code true} for blocks
     */
    boolean isBlock(@NotNull Material material);

    /**
     * Returns whether a material is food.
     *
     * @param material the material
     * @return {@code true} for edible items
     */
    boolean isEdible(@NotNull Material material);
}
