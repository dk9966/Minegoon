package dev.minegoon.world;

import org.bukkit.Material;
import org.bukkit.Tag;

/** Read-only detection of player-placed bridge decks spanning open air near a trip anchor. */
public final class BridgeEvidence {

    /** Carved gap yard around the anchor — not the whole jungle neighborhood. */
    private static final int HORIZ_SEARCH = 5;
    private static final int RAY_STEPS = 10;
    private static final int MIN_SPAN = 2;

    private BridgeEvidence() {
    }

    public static boolean spansOpenAirNear(BlockReader world, int feetX, int feetY, int feetZ) {
        return maxDeckSpansOverAir(world, feetX, feetY, feetZ) >= MIN_SPAN;
    }

    public static int maxDeckSpansOverAir(BlockReader world, int feetX, int feetY, int feetZ) {
        int best = 0;
        for (int deckDrop = 1; deckDrop <= 3; deckDrop++) {
            int floorY = feetY - deckDrop;
            for (int ox = -HORIZ_SEARCH; ox <= HORIZ_SEARCH; ox++) {
                for (int oz = -HORIZ_SEARCH; oz <= HORIZ_SEARCH; oz++) {
                    int originX = feetX + ox;
                    int originZ = feetZ + oz;
                    for (int[] dir : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        best = Math.max(best, longestDeckRun(world, originX, floorY, originZ, dir[0], dir[1]));
                    }
                }
            }
        }
        return best;
    }

    /** Longest consecutive bridge-material deck over air along a ray (solid approach does not count). */
    public static int longestDeckRun(BlockReader world, int originX, int floorY, int originZ, int dirX, int dirZ) {
        int best = 0;
        int run = 0;
        for (int step = 1; step <= RAY_STEPS; step++) {
            int x = originX + dirX * step;
            int z = originZ + dirZ * step;
            if (deckOverOpen(world, x, floorY, z)) {
                run++;
            } else {
                best = Math.max(best, run);
                run = 0;
            }
        }
        return Math.max(best, run);
    }

    public static boolean deckOverOpen(BlockReader world, int x, int floorY, int z) {
        Material deck = world.type(x, floorY, z);
        if (!isBridgeDeckMaterial(deck)) {
            return false;
        }
        Material below = world.type(x, floorY - 1, z);
        return openBlock(below) || fluidBlock(below);
    }

    /**
     * Blocks players typically place when bridging — excludes natural course stone and jungle canopy.
     */
    public static boolean isBridgeDeckMaterial(Material type) {
        if (type == null || openBlock(type)) {
            return false;
        }
        if (type == Material.STONE || type == Material.GRASS_BLOCK || type == Material.PODZOL
            || type == Material.MYCELIUM || type == Material.MOSS_BLOCK || type == Material.DEEPSLATE
            || type == Material.TUFF || type == Material.GRAVEL || type == Material.SAND) {
            return false;
        }
        if (type == Material.COBBLESTONE || type == Material.COBBLED_DEEPSLATE || type == Material.DIRT
            || type == Material.NETHERRACK || type == Material.SANDSTONE || type == Material.BRICKS
            || type == Material.STONE_BRICKS) {
            return true;
        }
        try {
            if (Tag.PLANKS.isTagged(type)) {
                return true;
            }
            if (Tag.LEAVES.isTagged(type) || Tag.LOGS.isTagged(type)) {
                return false;
            }
        } catch (Throwable registryUnavailable) {
            String name = type.name();
            if (name.endsWith("_PLANKS")) {
                return true;
            }
            if (name.endsWith("_LEAVES") || name.endsWith("_LOG") || name.endsWith("_WOOD")) {
                return false;
            }
        }
        return false;
    }

    private static boolean openBlock(Material type) {
        if (type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR) {
            return true;
        }
        try {
            return Blocks.passable(type);
        } catch (Throwable registryUnavailable) {
            return false;
        }
    }

    private static boolean fluidBlock(Material type) {
        try {
            return Blocks.water(type);
        } catch (Throwable registryUnavailable) {
            return type == Material.WATER;
        }
    }
}