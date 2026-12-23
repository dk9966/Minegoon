package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

/** Minimal block map for unit tests. */
final class RecordingReader implements BlockReader {

    private final Map<String, Material> blocks = new HashMap<>();

    @Override
    public String world() {
        return "test";
    }

    void put(int x, int y, int z, Material type) {
        blocks.put(key(x, y, z), type);
    }

    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    @Override
    public Material type(int x, int y, int z) {
        return blocks.getOrDefault(key(x, y, z), Material.AIR);
    }

    @Override
    public BlockData data(int x, int y, int z) {
        return Material.AIR.createBlockData();
    }
}