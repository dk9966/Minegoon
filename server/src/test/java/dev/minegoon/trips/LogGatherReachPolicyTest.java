package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class LogGatherReachPolicyTest {

    @Test
    void distantHorizontalTrunkIsGatherCandidate() {
        Pos feet = new Pos(0, 64, 0);
        Pos log = new Pos(15, 65, 0);
        assertTrue(LogGatherReachPolicy.acceptableLogGatherCandidate(reader(Map.of()), feet, log));
    }

    @Test
    void canopyEightBlocksAboveFeetIsNotCandidate() {
        Pos feet = new Pos(0, 64, 0);
        Pos canopy = new Pos(0, 72, 0);
        assertFalse(LogGatherReachPolicy.acceptableLogGatherCandidate(reader(Map.of()), feet, canopy));
    }

    @Test
    void logTargetsTimeOutFasterThanGenericGather() {
        assertTrue(LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS < 20_000);
        assertEquals(12_000, LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS);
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