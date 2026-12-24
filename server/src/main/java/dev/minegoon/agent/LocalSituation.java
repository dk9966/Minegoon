package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.trips.Builder;
import dev.minegoon.trips.CropPlot;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** One or two short phrases about terrain and company near the helper's feet. */
final class LocalSituation {

    private static final int GROUND_RADIUS = 2;
    private static final int NEAR_RADIUS = 4;
    private static final double PLAYER_NEAR = 48;

    private LocalSituation() {
    }

    static String compact(Player self) {
        if (self == null) {
            return "";
        }
        Location at = self.getLocation();
        World world = at.getWorld();
        int fx = at.getBlockX();
        int fy = at.getBlockY();
        int fz = at.getBlockZ();
        List<String> bits = new ArrayList<>(3);
        BlockReader blocks = BlockReader.live(world);
        String ground = groundNote(blocks, fx, fy, fz);
        if (ground != null) {
            bits.add(ground);
        }
        String hazards = hazardNote(blocks, fx, fy, fz);
        if (hazards != null) {
            bits.add(hazards);
        }
        String players = nearbyPlayers(self, fx, fy, fz);
        if (players != null) {
            bits.add(players);
        }
        return String.join(", ", bits);
    }

    static String groundNote(BlockReader world, int fx, int fy, int fz) {
        int spread = groundSpread(world, fx, fy, fz, GROUND_RADIUS);
        if (spread > 1) {
            return "ground uneven (" + spread + " block height spread)";
        }
        return null;
    }

    static String hazardNote(BlockReader world, int fx, int fy, int fz) {
        int foliage = 0;
        int bamboo = 0;
        boolean water = false;
        boolean lava = false;
        for (int dx = -NEAR_RADIUS; dx <= NEAR_RADIUS; dx++) {
            for (int dy = -1; dy <= 3; dy++) {
                for (int dz = -NEAR_RADIUS; dz <= NEAR_RADIUS; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    Material type = world.type(fx + dx, fy + dy, fz + dz);
                    if (type.isAir()) {
                        continue;
                    }
                    if (type == Material.BAMBOO || type == Material.BAMBOO_SAPLING) {
                        bamboo++;
                    } else if (Builder.isJunglePlantBlock(type) || type == Material.VINE || isLeaves(type)
                        || isFoliage(type)) {
                        foliage++;
                    } else if (Blocks.water(type)) {
                        water = true;
                    } else if (type == Material.LAVA) {
                        lava = true;
                    }
                }
            }
        }
        if (lava) {
            return "lava within " + NEAR_RADIUS + " blocks";
        }
        if (water) {
            return "water within " + NEAR_RADIUS + " blocks";
        }
        if (bamboo > 0) {
            return bamboo + " bamboo block(s) within " + NEAR_RADIUS + " blocks";
        }
        if (foliage > 2) {
            return foliage + " foliage blocks within " + NEAR_RADIUS + " blocks";
        }
        return null;
    }

    static String nearbyPlayers(Player self, int fx, int fy, int fz) {
        World world = self.getWorld();
        Player nearest = null;
        double best = PLAYER_NEAR;
        for (Player other : world.getPlayers()) {
            if (other.equals(self) || !other.getWorld().equals(world)) {
                continue;
            }
            double dist = other.getLocation().distance(self.getLocation());
            if (dist < best) {
                best = dist;
                nearest = other;
            }
        }
        if (nearest == null) {
            return null;
        }
        Location there = nearest.getLocation();
        int dx = there.getBlockX() - fx;
        int dz = there.getBlockZ() - fz;
        String dir = direction(dx, dz);
        return "player " + nearest.getName() + " ~" + Math.round(best) + " blocks " + dir;
    }

    static int groundSpread(BlockReader world, int fx, int fy, int fz, int radius) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int samples = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int y = groundY(world, fx + dx, fz + dz, fy);
                if (y == Integer.MIN_VALUE) {
                    continue;
                }
                samples++;
                min = Math.min(min, y);
                max = Math.max(max, y);
            }
        }
        if (samples == 0 || min > max) {
            return 0;
        }
        return max - min;
    }

    static int groundY(BlockReader world, int x, int z, int aroundFeetY) {
        for (int y = aroundFeetY + 1; y >= aroundFeetY - 6; y--) {
            Material type = world.type(x, y, z);
            if (Builder.isCanopyOrShelterBlock(type, null) || Builder.isJunglePlantBlock(type)) {
                continue;
            }
            if (!Blocks.passable(type) && !Blocks.water(type)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean isFoliage(Material type) {
        try {
            return CropPlot.isFoliage(type);
        } catch (Throwable registryUnavailable) {
            return false;
        }
    }

    private static boolean isLeaves(Material type) {
        try {
            return Tag.LEAVES.isTagged(type);
        } catch (Throwable registryUnavailable) {
            return type.name().endsWith("_LEAVES");
        }
    }

    /** North is negative z in Minecraft. */
    private static String direction(int dx, int dz) {
        String ns = Math.abs(dz) * 2 < Math.abs(dx) ? "" : dz < 0 ? "north" : "south";
        String ew = Math.abs(dx) * 2 < Math.abs(dz) ? "" : dx < 0 ? "west" : "east";
        if (ns.isEmpty() && ew.isEmpty()) {
            return "here";
        }
        return (ns + ew).toLowerCase(Locale.ROOT);
    }
}