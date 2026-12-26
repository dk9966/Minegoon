package dev.minegoon.trips;

import dev.minegoon.actions.Digging;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.MiningReach;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Sight;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Material;

/** Opens line of sight or a stand point so gather can mine cave-wall blocks. */
public final class GatherMiningAccess {

    public static final int MAX_BLOCKERS_TO_CLEAR = 2;
    public static final int MAX_LOG_FOLIAGE_BLOCKERS_TO_CLEAR = 6;
    public static final int NEAR_ORE_STAND_RADIUS_SQ = WallOreApproach.NEAR_ORE_STAND_RADIUS_SQ;

    private GatherMiningAccess() {
    }

    /** Solid blocks between eye and {@code ore} center within mining distance. */
    public static List<Pos> blockersOnMineRay(BlockReader world, Pos feet, Pos ore) {
        return blockersOnMineRay(world, feet, ore, false);
    }

    public static List<Pos> blockersOnMineRay(BlockReader world, Pos feet, Pos ore, boolean clearFoliage) {
        if (!MiningReach.eyeToCenterWithinReach(feet, ore)) {
            return List.of();
        }
        if (MiningReach.canMine(world, feet, ore)) {
            return List.of();
        }
        double ex = feet.x() + 0.5;
        double ey = feet.y() + Goal.EYE_HEIGHT;
        double ez = feet.z() + 0.5;
        double cx = ore.x() + 0.5;
        double cy = ore.y() + 0.5;
        double cz = ore.z() + 0.5;
        List<Pos> along = Sight.segmentCells(world, ex, ey, ez, cx, cy, cz, ore.x(), ore.y(), ore.z());
        List<Pos> blockers = new ArrayList<>();
        for (Pos cell : along) {
            if (Digging.gatherLineOfSightDiggable(world.type(cell.x(), cell.y(), cell.z()), clearFoliage)) {
                blockers.add(cell);
            }
        }
        return blockers;
    }

    /** Stand cell beside {@code ore} from which {@link MiningReach#canMine} succeeds. */
    public static Optional<Pos> standWithLineToOre(BlockReader world, Pos ore) {
        Pos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int[] d : new int[][] {
            {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0},
            {1, 0, 1}, {1, 0, -1}, {-1, 0, 1}, {-1, 0, -1}}) {
            int sx = ore.x() + d[0];
            int sy = ore.y() + d[1];
            int sz = ore.z() + d[2];
            if (!canStand(world, sx, sy, sz)) {
                continue;
            }
            Pos feet = new Pos(sx, sy, sz);
            if (!MiningReach.canMine(world, feet, ore)) {
                continue;
            }
            double dist = feet.distanceSquared(ore);
            if (dist < bestDist) {
                bestDist = dist;
                best = feet;
            }
        }
        return Optional.ofNullable(best);
    }

    private static boolean canStand(BlockReader world, int x, int y, int z) {
        Material feet = world.type(x, y, z);
        if (feet != Material.AIR && feet != Material.CAVE_AIR && feet != Material.VOID_AIR) {
            return false;
        }
        return standableBelow(world.type(x, y - 1, z));
    }

    private static boolean standableBelow(Material below) {
        if (below == null || below.isAir() || below == Material.WATER || below == Material.LAVA) {
            return false;
        }
        try {
            return Blocks.ground(below);
        } catch (Throwable registryUnavailable) {
            return true;
        }
    }
}