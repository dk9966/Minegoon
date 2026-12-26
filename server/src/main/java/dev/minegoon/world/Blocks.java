package dev.minegoon.world;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;

/** How the helper's body relates to a block: can it stand in it, stand on it, or must it keep away. */
public final class Blocks {

    private static final Set<Material> HARMFUL = EnumSet.of(
        Material.LAVA, Material.FIRE, Material.SOUL_FIRE, Material.COBWEB, Material.SWEET_BERRY_BUSH,
        Material.POWDER_SNOW, Material.WITHER_ROSE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
        Material.NETHER_PORTAL, Material.END_PORTAL, Material.END_GATEWAY, Material.POINTED_DRIPSTONE,
        Material.MAGMA_BLOCK, Material.CACTUS);

    private static final Set<Material> WATER = EnumSet.of(
        Material.WATER, Material.BUBBLE_COLUMN, Material.KELP, Material.KELP_PLANT,
        Material.SEAGRASS, Material.TALL_SEAGRASS);

    /** Crops a farm replants from their own drops, and the item that plants each. */
    private static final Map<Material, Material> SEEDS = Map.of(
        Material.WHEAT, Material.WHEAT_SEEDS,
        Material.CARROTS, Material.CARROT,
        Material.POTATOES, Material.POTATO,
        Material.BEETROOTS, Material.BEETROOT_SEEDS,
        Material.NETHER_WART, Material.NETHER_WART);

    private Blocks() {
    }

    public static boolean crop(Material material) {
        return SEEDS.containsKey(material);
    }

    /** The item that plants this crop. */
    public static Material seed(Material crop) {
        return SEEDS.get(crop);
    }

    /** The block a crop grows from: soul sand for nether wart, farmland for the rest. */
    public static Material soil(Material crop) {
        return crop == Material.NETHER_WART ? Material.SOUL_SAND : Material.FARMLAND;
    }

    /** Fully grown, so picking it gives a full harvest. */
    public static boolean ripe(BlockData data) {
        return data instanceof Ageable age && age.getAge() >= age.getMaximumAge();
    }

    /**
     * The body can occupy this block: nothing to bump into, or something it climbs
     * inside or stands in, like a ladder, a snow layer, or a carpet. Small blocks
     * such as cocoa pods and lanterns are in the way even though they are not solid.
     */
    public static boolean passable(Material material) {
        if (material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR) {
            return true;
        }
        if (material.isAir()) {
            return true;
        }
        if (HARMFUL.contains(material) || material == Material.BARRIER) {
            return false;
        }
        return !material.isCollidable() || Tag.CLIMBABLE.isTagged(material) || material == Material.SNOW
            || Tag.WOOL_CARPETS.isTagged(material) || material == Material.MOSS_CARPET
            || material == Material.PALE_MOSS_CARPET;
    }

    public static boolean water(Material material) {
        return WATER.contains(material);
    }

    /** Fluids that would pour into a hole if a neighbouring block were removed. */
    public static boolean fluid(Material material) {
        return material == Material.LAVA || water(material);
    }

    /** The body can stand on top of this block. */
    public static boolean ground(Material material) {
        if (HARMFUL.contains(material)) {
            return false;
        }
        return material.isOccluding()
            || Tag.LEAVES.isTagged(material)
            || Tag.IMPERMEABLE.isTagged(material)
            || Tag.ICE.isTagged(material)
            || material == Material.FARMLAND
            || material == Material.DIRT_PATH;
    }

    public static boolean harmful(Material material) {
        return HARMFUL.contains(material);
    }
}
