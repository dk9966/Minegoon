package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class LogGatherReachPolicyTest {

    @Test
    void uphillTrunkAcceptedRegardlessOfBotHeight() {
        Map<Pos, Material> cells = hillTrunk(12, 71, 3);
        BlockReader world = reader(cells);
        Pos seen = new Pos(12, 73, 0);
        assertTrue(LogGatherReachPolicy.acceptableLogGatherCandidate(world, seen));
    }

    @Test
    void downhillTrunkAcceptedRegardlessOfBotHeight() {
        Map<Pos, Material> cells = hillTrunk(12, 64, 3);
        BlockReader world = reader(cells);
        Pos seen = new Pos(12, 66, 0);
        assertTrue(LogGatherReachPolicy.acceptableLogGatherCandidate(world, seen));
    }

    @Test
    void floatingCanopyLogWithoutGroundRejected() {
        BlockReader world = reader(Map.of(new Pos(8, 90, 0), Material.OAK_LOG));
        assertFalse(LogGatherReachPolicy.acceptableLogGatherCandidate(world, new Pos(8, 90, 0)));
    }

    @Test
    void trunkBuriedInLeavesColumnRejected() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(4, 70, 0), Material.STONE);
        cells.put(new Pos(4, 71, 0), Material.OAK_LOG);
        cells.put(new Pos(4, 72, 0), Material.OAK_LEAVES);
        cells.put(new Pos(4, 73, 0), Material.OAK_LOG);
        assertFalse(LogGatherReachPolicy.acceptableLogGatherCandidate(reader(cells), new Pos(4, 73, 0)));
    }

    @Test
    void logTargetsTimeOutFasterThanGenericGather() {
        assertTrue(LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS < 20_000);
        assertEquals(12_000, LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS);
    }

    private static Map<Pos, Material> hillTrunk(int x, int trunkFootY, int logHeight) {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(x, trunkFootY - 1, 0), Material.STONE);
        for (int dy = 0; dy < logHeight; dy++) {
            cells.put(new Pos(x, trunkFootY + dy, 0), Material.OAK_LOG);
        }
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