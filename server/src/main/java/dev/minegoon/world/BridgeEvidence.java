package dev.minegoon.world;

import org.bukkit.Material;

/** Read-only detection of player-placed bridge decks spanning open air near a trip anchor. */
public final class BridgeEvidence {

    private static final int HORIZ_SEARCH = 8;
    private static final int RAY_STEPS = 12;
    private static final int MIN_SPAN = 2;

    private BridgeEvidence() {
    }

    public static boolean spansOpenAirNear(BlockReader world, int feetX, int feetY, int feetZ) {
        return maxDeckSpansOverAir(world, feetX, feetY, feetZ) >= MIN_SPAN;
    }

    public static int maxDeckSpansOverAir(BlockReader world, int feetX, int feetY, int feetZ) {
        int best = 0;
        for (int floorDy = -2; floorDy <= 0; floorDy++) {
            int floorY = feetY + floorDy - 1;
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

    /** Longest consecutive deck-over-air cells along a ray (allows solid approach before the span). */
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
        if (openBlock(deck)) {
            return false;
        }
        Material below = world.type(x, floorY - 1, z);
        return openBlock(below) || fluidBlock(below);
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