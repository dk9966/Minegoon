package dev.minegoon.actions;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.Comparator;
import java.util.Optional;
import org.bukkit.entity.Player;

/** Dry ground near the helper where crafting stations can be placed. */
public final class StationSites {

    private static final int DRY_SCAN_RADIUS = 24;

    private StationSites() {
    }

    public static boolean feetInWater(Player player, BlockReader live, Pos feet) {
        return player.isInWater() || Blocks.water(live.type(feet.x(), feet.y(), feet.z()))
            || Blocks.water(live.type(feet.x(), feet.y() - 1, feet.z()));
    }

    public static Optional<Pos> nearestDryStand(BlockReader live, Pos feet, int radius) {
        return scanDryStands(live, feet, radius).stream().findFirst();
    }

    /** Nearest dry stand other than the cell the helper already occupies. */
    public static Optional<Pos> nearestRelocateStand(BlockReader live, Pos feet, int radius) {
        return scanDryStands(live, feet, radius).stream().filter(stand -> !stand.equals(feet)).findFirst();
    }

    static java.util.List<Pos> scanDryStands(BlockReader live, Pos feet, int radius) {
        java.util.List<Pos> stands = new java.util.ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    int x = feet.x() + dx;
                    int y = feet.y() + dy;
                    int z = feet.z() + dz;
                    if (dryStandCell(live, x, y, z)) {
                        stands.add(new Pos(x, y, z));
                    }
                }
            }
        }
        stands.sort(Comparator.comparingDouble(p -> p.distanceSquared(feet)));
        return stands;
    }

    static boolean dryStandCell(BlockReader live, int x, int y, int z) {
        if (Blocks.water(live.type(x, y, z)) || Blocks.water(live.type(x, y - 1, z))) {
            return false;
        }
        if (!Blocks.ground(live.type(x, y - 1, z))) {
            return false;
        }
        if (!Blocks.passable(live.type(x, y, z))) {
            return false;
        }
        return Blocks.passable(live.type(x, y + 1, z));
    }

    public static Goal dryStandGoal(Pos stand) {
        return Goal.near(stand, 1.5);
    }

    public static int defaultDryScanRadius() {
        return DRY_SCAN_RADIUS;
    }

    public static java.util.List<Pos> dryStandsNear(BlockReader live, Pos feet, int radius) {
        return scanDryStands(live, feet, radius);
    }
}