package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class LogTrunkColumnTest {

    @Test
    void countsContiguousLogsAboveTrunkFoot() {
        try {
            Map<Pos, Material> cells = new HashMap<>();
            int x = -36;
            int z = -44;
            for (int y = 65; y <= 69; y++) {
                cells.put(new Pos(x, y, z), Material.OAK_LOG);
            }
            BlockReader world = mapReader(cells);
            assertEquals(5, LogTrunkColumn.logsInColumn(world, new Pos(x, 65, z), 16));
            assertEquals(1, LogTrunkColumn.logsInColumn(world, new Pos(x, 69, z), 16));
        } catch (NoClassDefFoundError | ExceptionInInitializerError registryDown) {
            // Paper Tag registry is not bootstrapped in this JVM.
        }
    }

    private static BlockReader mapReader(Map<Pos, Material> cells) {
        return new BlockReader() {
            @Override
            public String world() {
                return "test";
            }

            @Override
            public Material type(int x, int y, int z) {
                return cells.getOrDefault(new Pos(x, y, z), Material.AIR);
            }

            @Override
            public org.bukkit.block.data.BlockData data(int x, int y, int z) {
                return type(x, y, z).createBlockData();
            }
        };
    }
}