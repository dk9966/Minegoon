package dev.minegoon.harness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Farmland;
import org.junit.jupiter.api.Test;

class HarnessVerifierTest {

    @Test
    void shelterAcceptsValidFiveByFiveHollowBox() {
        GridProbe world = new GridProbe();
        int cx = 0;
        int floorY = 64;
        int cz = 0;
        int radius = 2;
        int height = 3;
        buildHollowShelter(world, cx, floorY, cz, radius, height, Material.OAK_PLANKS);
        assertTrue(HarnessVerifier.shelterErrors(world, cx, floorY + 1, cz).isEmpty(),
            () -> String.join("; ", HarnessVerifier.shelterErrors(world, cx, floorY + 1, cz)));
    }

    @Test
    void shelterFailurePrefersHigherStructureScoreOnErrorTie() {
        var underground = new HarnessVerifier.ShelterScan(List.of("interior air 0 of 18 (r=2)"), 0, 0, 0);
        var onSurface = new HarnessVerifier.ShelterScan(List.of("interior air 0 of 18 (r=2)"), 22, 25, 0);
        assertTrue(HarnessVerifier.preferShelterScan(onSurface, underground));
        assertFalse(HarnessVerifier.preferShelterScan(underground, onSurface));
    }

    @Test
    void shelterRejectsDirtFilledInterior() {
        GridProbe world = new GridProbe();
        int floorY = 64;
        int radius = 2;
        int height = 3;
        buildHollowShelter(world, 0, floorY, 0, radius, height, Material.OAK_PLANKS);
        for (int dx = -radius + 1; dx < radius; dx++) {
            for (int dz = -radius + 1; dz < radius; dz++) {
                for (int dy = 0; dy < height - 1; dy++) {
                    world.put(dx, floorY + dy, dz, Material.DIRT);
                }
            }
        }
        List<String> errors = HarnessVerifier.shelterAt(world, 0, floorY, 0, radius, height);
        assertFalse(errors.isEmpty());
        assertTrue(errors.stream().anyMatch(e -> e.contains("interior air")));
    }

    @Test
    void bridgeAcceptsDeckPastNearBank() {
        GridProbe world = new GridProbe();
        int ay = 67;
        int floorY = ay - 1;
        world.put(1, floorY, 0, Material.GRASS_BLOCK);
        world.put(1, floorY - 1, 0, Material.DIRT);
        world.put(2, floorY, 0, Material.STONE);
        world.put(2, floorY - 1, 0, Material.DIRT);
        world.put(3, floorY, 0, Material.COBBLESTONE);
        world.put(3, floorY - 1, 0, Material.AIR);
        world.put(4, floorY, 0, Material.COBBLESTONE);
        world.put(4, floorY - 1, 0, Material.AIR);
        assertTrue(HarnessVerifier.bridgeErrors(world, 0, ay, 0).isEmpty());
    }

    @Test
    void bridgeAcceptsEastSpanOverAir() {
        GridProbe world = new GridProbe();
        int ax = 0;
        int ay = 67;
        int floorY = ay - 1;
        for (int step = 1; step <= 4; step++) {
            world.put(ax + step, floorY, 0, Material.COBBLESTONE);
            world.put(ax + step, floorY - 1, 0, Material.AIR);
        }
        assertTrue(HarnessVerifier.bridgeErrors(world, ax, ay, 0).isEmpty());
    }

    @Test
    void bridgeRejectsStoneYardAndCanopyWithoutPlacedDeck() {
        GridProbe world = new GridProbe();
        int ay = 68;
        int floorY = ay - 1;
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                if ((x + z) % 2 == 0) {
                    world.put(x, floorY, z, Material.STONE);
                    world.put(x, floorY - 1, z, Material.AIR);
                }
                world.put(x, floorY + 2, z, Material.OAK_LEAVES);
                world.put(x, floorY + 1, z, Material.AIR);
            }
        }
        assertFalse(HarnessVerifier.bridgeErrors(world, 0, ay, 0).isEmpty());
    }

    @Test
    void bridgeAcceptsSouthSpanWhenEastIsFlat() {
        GridProbe world = new GridProbe();
        int ax = 0;
        int ay = 67;
        int floorY = ay - 1;
        for (int step = 1; step <= 4; step++) {
            world.put(ax, floorY, step, Material.COBBLESTONE);
            world.put(ax, floorY - 1, step, Material.AIR);
            world.put(ax + step, floorY, 0, Material.GRASS_BLOCK);
            world.put(ax + step, floorY - 1, 0, Material.DIRT);
        }
        assertTrue(HarnessVerifier.bridgeErrors(world, ax, ay, 0).isEmpty());
    }

    @Test
    void cropCountsSlopedFarmlandInVolume() {
        GridProbe world = new GridProbe();
        int ax = 10;
        int ay = 70;
        int az = 10;
        for (int i = 0; i < 4; i++) {
            int y = ay - 1 + i % 2;
            world.put(ax + i, y - 1, az, Material.WATER);
            world.putFarmland(ax + i, y, az, true);
            world.put(ax + i, y + 1, az, Material.WHEAT);
        }
        assertTrue(HarnessVerifier.cropErrors(world, ax, ay, az).isEmpty());
    }

  private static void buildHollowShelter(GridProbe world, int cx, int floorY, int cz, int radius, int height,
                                           Material shell) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
                for (int dy = 0; dy < height; dy++) {
                    int x = cx + dx;
                    int y = floorY + dy;
                    int z = cz + dz;
                    if (edge && dy < height - 1) {
                        world.put(x, y, z, shell);
                    } else if (!edge && dy < height - 1) {
                        world.put(x, y, z, Material.AIR);
                    } else if (dy == height - 1) {
                        world.put(x, y, z, shell);
                    }
                }
            }
        }
    }

    static final class GridProbe implements HarnessVerifier.BlockProbe {
        private final Map<String, Material> blocks = new HashMap<>();
        private final Map<String, Integer> moisture = new HashMap<>();

        void put(int x, int y, int z, Material type) {
            blocks.put(key(x, y, z), type);
        }

        void putFarmland(int x, int y, int z, boolean wet) {
            put(x, y, z, Material.FARMLAND);
            moisture.put(key(x, y, z), wet ? 7 : 0);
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
            Material there = type(x, y, z);
            if (there == Material.FARMLAND) {
                try {
                    Farmland farm = (Farmland) Material.FARMLAND.createBlockData();
                    farm.setMoisture(moisture.getOrDefault(key(x, y, z), 0));
                    return farm;
                } catch (Throwable registryUnavailable) {
                    return null;
                }
            }
            try {
                return there.createBlockData();
            } catch (Throwable registryUnavailable) {
                return null;
            }
        }
    }
}