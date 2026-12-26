package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import org.bukkit.Material;

/** Dry, water-adjacent checks for 1×1 pillar columns. Main-thread only. */
final class PillarColumnSafety {

    private static final int[][] CARDINALS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private PillarColumnSafety() {
    }

    static boolean dryStand(BlockReader live, Pos stand) {
        if (waterAt(live, stand) || waterAt(live, stand.offset(0, 1, 0))) {
            return false;
        }
        Material under = live.type(stand.x(), stand.y() - 1, stand.z());
        if (!Blocks.ground(under) || Blocks.water(under)) {
            return false;
        }
        for (int dy = 1; dy <= 2; dy++) {
            if (waterAt(live, stand.offset(0, dy, 0))) {
                return false;
            }
        }
        for (int[] d : CARDINALS) {
            if (waterAt(live, stand.offset(d[0], 0, d[1]))
                || waterAt(live, stand.offset(d[0], -1, d[1]))) {
                return false;
            }
        }
        return true;
    }

    static Pos nearestDryStand(BlockReader live, Pos feet, int radius) {
        if (dryStand(live, feet)) {
            return feet;
        }
        Pos best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    Pos candidate = feet.offset(dx, dy, dz);
                    if (!dryStand(live, candidate)) {
                        continue;
                    }
                    int dist = dx * dx + dz * dz + dy * dy;
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    private static boolean waterAt(BlockReader live, Pos cell) {
        return Blocks.water(live.type(cell.x(), cell.y(), cell.z()));
    }
}