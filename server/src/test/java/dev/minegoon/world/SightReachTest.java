package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.trips.GatherMiningAccess;
import dev.minegoon.world.Pos;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class SightReachTest {

    @Test
    void clearThroughLeavesPassesAirAndLeavesBlocksStone() {
        MapReader world = new MapReader();
        double x0 = 0.5;
        double y0 = 0.5;
        double z0 = 0.5;
        double x1 = 2.5;
        double y1 = 0.5;
        double z1 = 0.5;
        assertTrue(Sight.clear(world, x0, y0, z0, x1, y1, z1));
        world.put(1, 0, 0, Material.OAK_LEAVES);
        assertTrue(Sight.clear(world, x0, y0, z0, x1, y1, z1));
        world.put(1, 0, 0, Material.STONE);
        assertFalse(Sight.clear(world, x0, y0, z0, x1, y1, z1));
    }

    @Test
    void canReachCeilingPastNeighboringRoofBlockPhase429() {
        MapReader world = new MapReader();
        world.put(-34, 71, -47, Material.DIRT);
        double eyeX = -34.5;
        double eyeY = 70.62;
        double eyeZ = -46.5;
        assertFalse(Sight.clearIgnoring(world, eyeX, eyeY, eyeZ, -32.5, 71.5, -46.5, -33, 71, -47),
            "center-only ray is blocked by the adjacent roof block");
        assertTrue(Sight.canReachCell(world, eyeX, eyeY, eyeZ, -33, 71, -47, 4.5));
    }

    @Test
    void canReachCellFalseWhenSolidWallBlocksEveryFace() {
        MapReader world = new MapReader();
        int tx = 2;
        int ty = 71;
        int tz = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    world.put(tx + dx, ty + dy, tz + dz, Material.DIRT);
                }
            }
        }
        world.put(1, ty, tz, Material.DIRT);
        assertFalse(Sight.canReachCell(world, 0.5, 70.62, 0.5, tx, ty, tz, 4.5));
    }

    @Test
    void gatherBlockerRayListsStoneAlongLineOfSight() {
        MapReader world = new MapReader();
        for (int x = 0; x <= 2; x++) {
            world.put(x, 63, 0, Material.STONE);
            world.put(x, 64, 0, Material.AIR);
        }
        world.put(1, 65, 0, Material.STONE);
        world.put(2, 65, 0, Material.STONE);
        Pos feet = new Pos(0, 64, 0);
        Pos ore = new Pos(2, 65, 0);
        var blockers = GatherMiningAccess.blockersOnMineRay(world, feet, ore);
        assertFalse(blockers.isEmpty());
        assertEquals(new Pos(1, 65, 0), blockers.getFirst());
    }

    private static final class MapReader implements BlockReader {
        private final Map<String, Material> blocks = new HashMap<>();

        void put(int x, int y, int z, Material type) {
            blocks.put(x + "," + y + "," + z, type);
        }

        @Override
        public String world() {
            return "test";
        }

        @Override
        public Material type(int x, int y, int z) {
            return blocks.getOrDefault(x + "," + y + "," + z, Material.AIR);
        }

        @Override
        public BlockData data(int x, int y, int z) {
            return null;
        }
    }
}