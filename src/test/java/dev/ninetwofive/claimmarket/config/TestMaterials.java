package dev.ninetwofive.claimmarket.config;

import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/** Material facts for tests, which run without a server and so without item or block registries. */
public final class TestMaterials implements MaterialInfo {

    public static final TestMaterials INSTANCE = new TestMaterials();

    private static final Set<Material> NOT_ITEMS = EnumSet.of(Material.AIR, Material.CAVE_AIR, Material.VOID_AIR,
            Material.WATER, Material.LAVA, Material.FIRE);
    private static final Set<Material> BLOCKS = EnumSet.of(Material.STONE, Material.GRASS_BLOCK, Material.DIRT,
            Material.OAK_LOG, Material.BEDROCK);
    private static final Set<Material> FOOD = EnumSet.of(Material.GOLDEN_CARROT, Material.BREAD, Material.APPLE);

    private TestMaterials() {
    }

    @Override
    public boolean isItem(@NotNull Material material) {
        return !material.isLegacy() && !NOT_ITEMS.contains(material);
    }

    @Override
    public boolean isBlock(@NotNull Material material) {
        return BLOCKS.contains(material);
    }

    @Override
    public boolean isEdible(@NotNull Material material) {
        return FOOD.contains(material);
    }
}
