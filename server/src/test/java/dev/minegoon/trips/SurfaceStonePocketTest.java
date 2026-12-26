package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class SurfaceStonePocketTest {

    @Test
    void bulkGatherUsesLongerPocket() {
        assertEquals(32, SurfaceStonePocket.pocketLength(48));
        assertEquals(SurfaceStonePocket.DEFAULT_LENGTH, SurfaceStonePocket.pocketLength(3));
    }

    @Test
    void tunnelHeadingPointsIntoStoneWall() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(1, 64, 0), Material.STONE);
        cells.put(new Pos(1, 65, 0), Material.STONE);
        BlockReader world = reader(cells);
        Set<Material> minable = EnumSet.of(Material.STONE);
        int[] dir = SurfaceStonePocket.tunnelHeading(world, new Pos(0, 64, 0), minable);
        assertNotNull(dir);
        assertEquals(1, dir[0]);
        assertEquals(0, dir[1]);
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