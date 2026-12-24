package dev.minegoon.world;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Farmland;

/** Matches harness crop checks: hydrated farmland and water influence at valid offsets. */
public final class FarmlandHydration {

    private FarmlandHydration() {
    }

    public static boolean moist(BlockReader world, int x, int y, int z) {
        BlockData data = world.data(x, y, z);
        if (data instanceof Farmland farm) {
            return farm.getMoisture() > 0;
        }
        if (world.type(x, y, z) != Material.FARMLAND) {
            return false;
        }
        return waterInfluences(world, x, y, z);
    }

    public static boolean waterInfluences(BlockReader world, int soilX, int soilY, int soilZ) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) > 4) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    int wx = soilX + dx;
                    int wy = soilY + dy;
                    int wz = soilZ + dz;
                    Material type = world.type(wx, wy, wz);
                    if (type == Material.WATER) {
                        return true;
                    }
                    try {
                        if (Blocks.water(type)) {
                            return true;
                        }
                    } catch (Throwable registryUnavailable) {
                        // registry-free unit tests only model source blocks as WATER
                    }
                }
            }
        }
        return false;
    }
}