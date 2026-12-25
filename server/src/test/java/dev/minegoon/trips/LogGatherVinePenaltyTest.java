package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class LogGatherVinePenaltyTest {

    @Test
    void vineWrappedTrunkScoresWorseThanCleanTrunk() {
        Map<Pos, Material> clean = trunk(4, 70, 0);
        Map<Pos, Material> vines = new HashMap<>(clean);
        vines.put(new Pos(4, 70, 1), Material.VINE);
        vines.put(new Pos(4, 71, 1), Material.VINE);
        BlockReader cleanWorld = reader(clean);
        BlockReader vineWorld = reader(vines);
        Pos seen = new Pos(4, 72, 0);
        assertTrue(LogGatherReachPolicy.vineWalkPenalty(vineWorld, seen)
            > LogGatherReachPolicy.vineWalkPenalty(cleanWorld, seen));
    }

    private static Map<Pos, Material> trunk(int x, int footY, int z) {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(x, footY - 1, z), Material.STONE);
        cells.put(new Pos(x, footY, z), Material.OAK_LOG);
        cells.put(new Pos(x, footY + 1, z), Material.OAK_LOG);
        cells.put(new Pos(x, footY + 2, z), Material.OAK_LOG);
        return cells;
    }

    private static BlockReader reader(Map<Pos, Material> cells) {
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
                return null;
            }
        };
    }
}