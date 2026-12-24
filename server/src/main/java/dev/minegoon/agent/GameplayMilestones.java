package dev.minegoon.agent;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.type.Farmland;

/** Read-only world checks for mission milestones; never logs harness pass lines. */
public final class GameplayMilestones {

    private static final int BRIDGE_SCAN = 6;
    private static final int CROP_HORIZ = 8;
    private static final int CROP_VERT = 4;
    private static final int MIN_FOLLOW_NEAR = 3;
    private static final long MIN_FOLLOW_PATH = 12;

    private GameplayMilestones() {
    }

    public static boolean bridgeSpansOpenAir(BlockReader world, int feetX, int feetY, int feetZ) {
        int floorY = feetY - 1;
        int best = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int over = 0;
            for (int step = 1; step <= BRIDGE_SCAN; step++) {
                int x = feetX + d[0] * step;
                int z = feetZ + d[1] * step;
                Material floor = world.type(x, floorY, z);
                Material below = world.type(x, floorY - 1, z);
                if (Blocks.passable(floor) || Blocks.water(floor)) {
                    break;
                }
                if (Blocks.passable(below) || Blocks.water(below)) {
                    over++;
                } else {
                    break;
                }
            }
            best = Math.max(best, over);
        }
        return best >= 2;
    }

    public static boolean starterShelterAround(BlockReader world, int feetX, int feetY, int feetZ, Material ignored) {
        int baseY = shelterBaseY(world, feetX, feetY, feetZ);
        for (int radius : new int[] {2, 3}) {
            if (starterShelterAt(world, feetX, baseY, feetZ, radius, 3)) {
                return true;
            }
        }
        return false;
    }

    static boolean starterShelterAt(BlockReader world, int cx, int floorY, int cz, int radius, int height) {
        int walls = 0;
        int roof = 0;
        int interiorAir = 0;
        int perimeter = (radius * 2 + 1) * 4 - 4;
        int minWalls = (int) Math.floor((perimeter * (height - 1) - 2) * 0.75);
        int inner = (radius * 2 - 1) * (radius * 2 - 1) * (height - 1);
        int minRoof = (int) Math.floor((radius * 2 + 1) * (radius * 2 + 1) * 0.6);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
                for (int dy = 0; dy < height; dy++) {
                    Material type = world.type(cx + dx, floorY + dy, cz + dz);
                    if (edge && dy < height - 1 && isShellBlock(type)) {
                        walls++;
                    } else if (!edge && dy < height - 1
                        && (type == Material.AIR || Blocks.passable(type) || Blocks.water(type))) {
                        interiorAir++;
                    } else if (dy == height - 1 && isShellBlock(type)) {
                        roof++;
                    }
                }
            }
        }
        return walls >= minWalls && roof >= minRoof && interiorAir >= inner / 2;
    }

    static int shelterBaseY(BlockReader world, int feetX, int feetY, int feetZ) {
        int floor = feetY - 1;
        for (int y = floor + 1; y >= floor - 6; y--) {
            Material type = world.type(feetX, y, feetZ);
            if (!Blocks.passable(type) && !Blocks.water(type)) {
                return y;
            }
        }
        return feetY;
    }

    public static boolean cropPlotAround(BlockReader world, int feetX, int feetY, int feetZ) {
        int farmland = 0;
        int crops = 0;
        int moist = 0;
        for (int dx = -CROP_HORIZ; dx <= CROP_HORIZ; dx++) {
            for (int dz = -CROP_HORIZ; dz <= CROP_HORIZ; dz++) {
                for (int dy = -CROP_VERT; dy <= CROP_VERT; dy++) {
                    int x = feetX + dx;
                    int y = feetY + dy;
                    int z = feetZ + dz;
                    if (world.type(x, y, z) != Material.FARMLAND) {
                        continue;
                    }
                    farmland++;
                    if (world.data(x, y, z) instanceof Farmland farm && farm.getMoisture() > 0) {
                        moist++;
                    }
                    Material above = world.type(x, y + 1, z);
                    if (isCrop(above)) {
                        crops++;
                    }
                }
            }
        }
        return farmland >= 4 && moist >= 3 && crops >= 4;
    }

    public static boolean followEvidence(SkillProgress progress) {
        return progress.followNearSamples() >= MIN_FOLLOW_NEAR && progress.followPathBlocks() >= MIN_FOLLOW_PATH;
    }

    private static boolean isCrop(Material type) {
        return type == Material.WHEAT || type == Material.CARROTS || type == Material.POTATOES
            || type == Material.BEETROOTS || Tag.CROPS.isTagged(type);
    }

    private static boolean isShellBlock(Material type) {
        if (type.isAir() || Blocks.passable(type)) {
            return false;
        }
        return Tag.PLANKS.isTagged(type) || type == Material.COBBLESTONE || type == Material.STONE;
    }
}