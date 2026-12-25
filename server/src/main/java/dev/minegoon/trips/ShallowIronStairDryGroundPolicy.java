package dev.minegoon.trips;

import dev.minegoon.actions.StationSites;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Pos;
import java.util.Comparator;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Shallow-iron mined stairs must not start from a wet shore or adjacent water. */
public final class ShallowIronStairDryGroundPolicy {

    public static final int WATER_PROXIMITY_RADIUS = 3;
    public static final int MIN_WATER_CLEARANCE = 12;
    public static final int DRY_SCAN_RADIUS = 24;

    private ShallowIronStairDryGroundPolicy() {
    }

    public static boolean unsafeToMineStairs(Player player, BlockReader live, Pos feet) {
        return StationSites.feetInWater(player, live, feet) || waterWithin(live, feet, WATER_PROXIMITY_RADIUS);
    }

    public static boolean waterWithin(BlockReader live, Pos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Material type = live.type(center.x() + dx, center.y() + dy, center.z() + dz);
                    if (liquid(type)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static Optional<Pos> nearestDryMineStand(BlockReader live, Pos feet) {
        return StationSites.dryStandsNear(live, feet, DRY_SCAN_RADIUS).stream()
            .filter(stand -> !stand.equals(feet))
            .filter(stand -> !waterWithin(live, stand, WATER_PROXIMITY_RADIUS))
            .filter(stand -> horizontalWaterDistance(live, stand) >= MIN_WATER_CLEARANCE)
            .filter(stand -> mineableDryUnderfoot(live, stand))
            .min(Comparator.comparingDouble(stand -> stand.distanceSquared(feet)))
            .or(() -> StationSites.dryStandsNear(live, feet, DRY_SCAN_RADIUS).stream()
                .filter(stand -> !stand.equals(feet))
                .filter(stand -> !waterWithin(live, stand, WATER_PROXIMITY_RADIUS))
                .filter(stand -> mineableDryUnderfoot(live, stand))
                .min(Comparator.comparingDouble(stand -> stand.distanceSquared(feet))));
    }

    public static int horizontalWaterDistance(BlockReader live, Pos feet) {
        int best = Integer.MAX_VALUE;
        for (int dx = -DRY_SCAN_RADIUS; dx <= DRY_SCAN_RADIUS; dx++) {
            for (int dz = -DRY_SCAN_RADIUS; dz <= DRY_SCAN_RADIUS; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    if (!liquid(live.type(feet.x() + dx, feet.y() + dy, feet.z() + dz))) {
                        continue;
                    }
                    int horiz = Math.max(Math.abs(dx), Math.abs(dz));
                    best = Math.min(best, horiz);
                }
            }
        }
        return best;
    }

    public static boolean mineableDryUnderfoot(BlockReader live, Pos stand) {
        return dryMineableFloor(live.type(stand.x(), stand.y() - 1, stand.z()));
    }

    public static boolean dryMineableFloor(Material below) {
        if (liquid(below) || below == Material.LAVA) {
            return false;
        }
        return below == Material.DIRT || below == Material.GRASS_BLOCK || below == Material.COARSE_DIRT
            || below == Material.STONE || below == Material.COBBLESTONE || below == Material.DEEPSLATE
            || below == Material.TUFF || below == Material.ANDESITE || below == Material.GRANITE
            || below == Material.DIORITE;
    }

    private static boolean liquid(Material type) {
        return TunnelerStairLiquidPolicy.liquid(type);
    }
}