package dev.minegoon.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Resolve logical dimension ids to lane Bukkit worlds and safe spawn columns. */
final class HarnessWorlds {

    private HarnessWorlds() {
    }

    static String normalizeKey(String raw) {
        String key = raw.toLowerCase(Locale.ROOT);
        if (key.startsWith("minecraft:")) {
            key = key.substring("minecraft:".length());
        }
        return switch (key) {
            case "overworld", "world" -> "overworld";
            case "nether", "the_nether", "world_nether" -> "nether";
            case "the_end", "end", "world_the_end" -> "end";
            default -> key;
        };
    }

    /** Bukkit world for a harness dimension spec (lane overworld, or nether/end sibling). */
    static World resolve(Player player, String target, List<String> errors) {
        String key = normalizeKey(target);
        if ("overworld".equals(key)) {
            return player.getWorld();
        }
        String base = baseName(player.getWorld().getName());
        String name = switch (key) {
            case "nether" -> netherName(base);
            case "end" -> endName(base);
            default -> target;
        };
        World loaded = Bukkit.getWorld(name);
        if (loaded == null && !name.equals(target)) {
            loaded = Bukkit.getWorld(target);
        }
        if (loaded != null) {
            return loaded;
        }
        Environment env = switch (key) {
            case "nether" -> Environment.NETHER;
            case "end" -> Environment.THE_END;
            default -> player.getWorld().getEnvironment();
        };
        WorldCreator creator = WorldCreator.name(name).environment(env);
        if (Bukkit.getWorld(base) != null) {
            creator.seed(Bukkit.getWorld(base).getSeed());
        }
        loaded = Bukkit.createWorld(creator);
        if (loaded == null) {
            errors.add("unknown dimension " + target + " (no world " + name + ")");
            return null;
        }
        return loaded;
    }

    static boolean sameDimension(Player player, String target) {
        World here = player.getWorld();
        String key = normalizeKey(target);
        if ("overworld".equals(key)) {
            return here.getEnvironment() == Environment.NORMAL && !isSuffixWorld(here.getName());
        }
        if ("nether".equals(key)) {
            return here.getEnvironment() == Environment.NETHER;
        }
        if ("end".equals(key)) {
            return here.getEnvironment() == Environment.THE_END;
        }
        return here.getName().equals(target);
    }

    private static boolean isSuffixWorld(String name) {
        return name.endsWith("_nether") || name.endsWith("_the_end");
    }

    private static String baseName(String worldName) {
        if (worldName.endsWith("_nether")) {
            return worldName.substring(0, worldName.length() - "_nether".length());
        }
        if (worldName.endsWith("_the_end")) {
            return worldName.substring(0, worldName.length() - "_the_end".length());
        }
        return worldName;
    }

    private static String netherName(String base) {
        World direct = Bukkit.getWorld(base + "_nether");
        if (direct != null) {
            return direct.getName();
        }
        World legacy = Bukkit.getWorld("world_nether");
        return legacy != null ? legacy.getName() : base + "_nether";
    }

    private static String endName(String base) {
        World direct = Bukkit.getWorld(base + "_the_end");
        if (direct != null) {
            return direct.getName();
        }
        World legacy = Bukkit.getWorld("world_the_end");
        return legacy != null ? legacy.getName() : base + "_the_end";
    }

    /**
     * After teleport: on the surface in the overworld, safe netherrack in the Nether
     * (below the roof), or on the End main island — not the void.
     */
    static List<String> ensureSafeStand(Player player, boolean deepTarget, int routeY) {
        World world = player.getWorld();
        int x = player.getLocation().getBlockX();
        int z = player.getLocation().getBlockZ();
        float yaw = player.getLocation().getYaw();
        float pitch = player.getLocation().getPitch();
        Location stand = deepTarget ? findDeepStand(world, x, z, routeY) : findSurfaceStand(world, x, z);
        if (stand == null) {
            return List.of("no safe stand at " + x + " " + z + " in " + world.getName());
        }
        player.teleport(new Location(world, stand.getX(), stand.getY(), stand.getZ(), yaw, pitch));
        return List.of();
    }

    private static Location findSurfaceStand(World world, int x, int z) {
        return switch (world.getEnvironment()) {
            case NETHER -> netherStand(world, x, z);
            case THE_END -> endStand(world, x, z);
            default -> overworldStand(world, x, z);
        };
    }

    private static Location overworldStand(World world, int x, int z) {
        Location stand = surfaceColumn(world, x, z);
        if (stand != null) {
            return stand;
        }
        for (int[] offset : spiralOffsets(48)) {
            stand = surfaceColumn(world, x + offset[0], z + offset[1]);
            if (stand != null) {
                return stand;
            }
        }
        return null;
    }

    private static Location surfaceColumn(World world, int x, int z) {
        int top = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (top <= world.getMinHeight()) {
            return null;
        }
        for (int y = top + 1; y <= top + 5; y++) {
            if (safeStand(world, x, y, z)) {
                return new Location(world, x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    /** Below bedrock roof; prefer y 48–80 with air for body. */
    private static Location netherStand(World world, int x, int z) {
        for (int[] offset : spiralOffsets(32)) {
            int cx = x + offset[0];
            int cz = z + offset[1];
            Location stand = netherColumn(world, cx, cz);
            if (stand != null) {
                return stand;
            }
        }
        return null;
    }

    /** Stand below the bedrock roof (y &lt; 120), not on the ceiling. */
    private static Location netherColumn(World world, int x, int z) {
        if (onNetherRoof(world, x, z)) {
            return null;
        }
        for (int y = 90; y >= 32; y--) {
            if (roofAbove(world, x, y, z)) {
                continue;
            }
            if (safeStand(world, x, y, z)) {
                return new Location(world, x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    private static boolean onNetherRoof(World world, int x, int z) {
        for (int y = 120; y <= world.getMaxHeight() - 1; y++) {
            if (world.getBlockAt(x, y, z).getType() == Material.BEDROCK) {
                return true;
            }
        }
        return world.getHighestBlockYAt(x, z) >= 120;
    }

    private static boolean roofAbove(World world, int x, int feetY, int z) {
        for (int y = feetY + 2; y <= Math.min(feetY + 8, 127); y++) {
            if (world.getBlockAt(x, y, z).getType() == Material.BEDROCK) {
                return true;
            }
        }
        return false;
    }

    private static Location endStand(World world, int x, int z) {
        int sx = world.getSpawnLocation().getBlockX();
        int sz = world.getSpawnLocation().getBlockZ();
        for (int dx = -16; dx <= 16; dx++) {
            for (int dz = -16; dz <= 16; dz++) {
                int cx = sx + dx;
                int cz = sz + dz;
                int top = world.getHighestBlockYAt(cx, cz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (top < 40) {
                    continue;
                }
                for (int y = top + 1; y <= top + 3; y++) {
                    if (safeStand(world, cx, y, cz)) {
                        return new Location(world, cx + 0.5, y, cz + 0.5);
                    }
                }
            }
        }
        return null;
    }

    private static Location findDeepStand(World world, int x, int z, int routeY) {
        List<int[]> ring = spiralOffsets(40);
        for (int[] offset : ring) {
            int cx = x + offset[0];
            int cz = z + offset[1];
            for (int dy = 6; dy >= -6; dy--) {
                int y = routeY + dy;
                if (naturalTunnelAt(world, cx, y, cz)) {
                    return new Location(world, cx + 0.5, y, cz + 0.5);
                }
            }
        }
        carvePocket(world, x, routeY, z);
        if (naturalTunnelAt(world, x, routeY, z)) {
            return new Location(world, x + 0.5, routeY, z + 0.5);
        }
        return null;
    }

    private static boolean naturalTunnelAt(World world, int x, int y, int z) {
        return safeStand(world, x, y, z) && airish(world.getBlockAt(x, y, z))
            && airish(world.getBlockAt(x, y + 1, z));
    }

    private static void carvePocket(World world, int x, int y, int z) {
        world.getBlockAt(x, y - 1, z).setType(Material.STONE, false);
        world.getBlockAt(x, y, z).setType(Material.AIR, false);
        world.getBlockAt(x, y + 1, z).setType(Material.AIR, false);
    }

    private static boolean safeStand(World world, int x, int y, int z) {
        return airish(world.getBlockAt(x, y, z)) && airish(world.getBlockAt(x, y + 1, z))
            && solidUnderfoot(world.getBlockAt(x, y - 1, z));
    }

    private static boolean airish(Block block) {
        return block.isPassable() && !block.isLiquid();
    }

    private static boolean solidUnderfoot(Block block) {
        return block.getType().isSolid() && block.getType() != Material.BEDROCK;
    }

    private static List<int[]> spiralOffsets(int radius) {
        List<int[]> out = new ArrayList<>();
        out.add(new int[] {0, 0});
        for (int r = 1; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                out.add(new int[] {dx, -r});
                out.add(new int[] {dx, r});
            }
            for (int dz = -r + 1; dz < r; dz++) {
                out.add(new int[] {-r, dz});
                out.add(new int[] {r, dz});
            }
        }
        return out;
    }
}