package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LAVA;
import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.STANDABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.world.Terrain;

/** Hard rules so cave routes do not step off ledges or land in lava. */
public final class CaveSafety {

    /** Drop beside a step that counts as a sheer cliff. */
    public static final int SHEER_DROP = 4;
    /** Horizontal neighbor with this much air below is a shaft rim; diagonals slip off it. */
    public static final int SHEER_RIM = 8;
    /** Drop depth beside a step that must not be planned or drifted toward. */
    public static final int LETHAL_DROP = 10;
    /** Horizontal reach when checking for a lethal shaft beside a foot cell. */
    public static final int SHAFT_NEAR_RADIUS = 2;
    /** Execution slows when a drop this deep is beside the step. */
    public static final int GUARD_DROP = 3;
    /** Sneak while walking so the body cannot drift off a chasm rim. */
    public static final int CHASM_SNEAK = 6;
    /** Extra path cost when a step grazes a steep drop or lava. */
    public static final double LEDGE_COST = 120;
    static final int SAFE_FALL = Moves.SAFE_DROP;
    private static final int PROBE = 16;

    private CaveSafety() {
    }

    /** Feet at {@code x,y,z} with solid, safe ground one block below. */
    public static boolean firmFeet(Terrain terrain, int x, int y, int z) {
        if (!has(terrain.traits(x, y - 1, z), STANDABLE)) {
            return false;
        }
        return !has(terrain.traits(x, y, z) | terrain.traits(x, y + 1, z), HARMFUL | LAVA);
    }

    /** Air without ground within {@link #SHEER_DROP} below {@code y}. */
    public static int openDrop(Terrain terrain, int x, int y, int z) {
        int depth = 0;
        for (int f = y - 1; f >= y - PROBE; f--) {
            int cell = terrain.traits(x, f, z);
            if (has(cell, STANDABLE)) {
                return depth;
            }
            if (has(cell, WATER)) {
                return depth;
            }
            if (!has(cell, PASSABLE)) {
                return depth;
            }
            depth++;
        }
        return depth;
    }

    public static boolean sheerBeside(Terrain terrain, int x, int y, int z) {
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (openDrop(terrain, x + d[0], y, z + d[1]) >= SHEER_DROP) {
                return true;
            }
        }
        return false;
    }

    /** True when a cardinal neighbor has a deep shaft beside the cell (knockback hazard). */
    /** Lethal air below the cell or within {@link #SHAFT_NEAR_RADIUS} blocks horizontally. */
    public static boolean lethalShaftNear(Terrain terrain, int x, int y, int z) {
        if (openDrop(terrain, x, y, z) >= LETHAL_DROP) {
            return true;
        }
        for (int dx = -SHAFT_NEAR_RADIUS; dx <= SHAFT_NEAR_RADIUS; dx++) {
            for (int dz = -SHAFT_NEAR_RADIUS; dz <= SHAFT_NEAR_RADIUS; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                if (openDrop(terrain, x + dx, y, z + dz) >= LETHAL_DROP) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean standingInWater(Terrain terrain, int x, int y, int z) {
        return has(terrain.traits(x, y, z), WATER);
    }

    public static boolean lethalRimBeside(Terrain terrain, int x, int y, int z) {
        if (openDrop(terrain, x, y, z) >= SHEER_RIM) {
            return true;
        }
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (openDrop(terrain, x + d[0], y, z + d[1]) >= SHEER_RIM) {
                return true;
            }
        }
        return false;
    }

    public static boolean lavaNear(Terrain terrain, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (has(terrain.traits(x + dx, y + dy, z + dz), LAVA | HARMFUL)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** True when the body may stand at these feet (firm ground, no adjacent lava or harmful rim). */
    public static boolean mayStandAt(Terrain terrain, int x, int y, int z) {
        return !Double.isInfinite(stepPenalty(terrain, x, y, z));
    }

    /** Swimming/wading cells: no lava pocket beside or inside the body space. */
    public static boolean mayWadeAt(Terrain terrain, int x, int y, int z) {
        if (lavaNear(terrain, x, y, z)) {
            return false;
        }
        int feet = terrain.traits(x, y, z);
        int head = terrain.traits(x, y + 1, z);
        return !has(feet | head, HARMFUL | LAVA);
    }

    public static double stepPenalty(Terrain terrain, int toX, int toY, int toZ) {
        double penalty = 0;
        if (!firmFeet(terrain, toX, toY, toZ)) {
            return Double.POSITIVE_INFINITY;
        }
        if (sheerBeside(terrain, toX, toY, toZ)) {
            penalty += LEDGE_COST;
        }
        if (lethalRimBeside(terrain, toX, toY, toZ) || lethalShaftNear(terrain, toX, toY, toZ)) {
            penalty += LEDGE_COST * 4;
        }
        if (lavaNear(terrain, toX, toY, toZ)) {
            return Double.POSITIVE_INFINITY;
        }
        return penalty;
    }

    /**
     * Planned falls onto dry stone may not exceed a safe hop; long drops are only
     * allowed when the landing cell is already water (not a bucket clutch gamble).
     */
    public static boolean allowedFall(Terrain terrain, int drop, boolean bucket, int landingX, int landingY,
                                        int landingZ) {
        if (!firmFeet(terrain, landingX, landingY, landingZ)) {
            return false;
        }
        if (drop <= SAFE_FALL) {
            return true;
        }
        return has(terrain.traits(landingX, landingY, landingZ), WATER);
    }
}