package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class DiggingTest {

    @Test
    void shallowSurfaceTillableWithWaterIsNotMiningHazard() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 66, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(1, 66, 0), Material.WATER);
        BlockReader world = reader(cells);
        assertTrue(Digging.shallowSurfaceTillableWithWater(world, 0, 66, 0));
        assertFalse(Digging.miningHazard(world, 0, 66, 0, false));
    }

    @Test
    void liquidBehindFailureRecognizesMinerRefusal() {
        assertTrue(Digging.liquidBehindFailure("water behind stone at -10 61 -311"));
        assertTrue(Digging.liquidBehindFailure("failed mine 0 0 0: lava behind gravel at 0 0 0"));
        assertFalse(Digging.liquidBehindFailure("not allowed to break bedrock"));
    }

    @Test
    void waterAdjacentStoneHasHugeGatherPenalty() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 64, 0), Material.STONE);
        cells.put(new Pos(1, 64, 0), Material.WATER);
        BlockReader world = reader(cells);
        assertTrue(Digging.floodsIfOpened(world, 0, 64, 0));
        assertEquals(1_000_000, Digging.gatherSortPenalty(world, 0, 64, 0));
    }

    @Test
    void wantsShallowCobbleForStoneGather() {
        assertTrue(Digging.wantsShallowCobbleGather(Set.of(Material.STONE)));
        assertFalse(Digging.wantsShallowCobbleGather(Set.of(Material.IRON_ORE)));
    }

    @Test
    void cobbleProductHarvestDropsGraniteFamily() {
        Set<Material> mixed = EnumSet.of(Material.STONE, Material.GRANITE, Material.ANDESITE);
        Set<Material> product = Digging.cobbleProductHarvest(mixed);
        assertTrue(product.contains(Material.STONE));
        assertFalse(product.contains(Material.GRANITE));
    }

    @Test
    void cobbleExposedAtIgnoresGranite() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 64, 0), Material.GRANITE);
        cells.put(new Pos(0, 65, 0), Material.AIR);
        BlockReader world = reader(cells);
        assertFalse(Digging.cobbleExposedAt(world, 0, 64, 0));
        cells.put(new Pos(0, 64, 0), Material.STONE);
        assertTrue(Digging.cobbleExposedAt(world, 0, 64, 0));
    }

    @Test
    void shallowStoneUnderGrassSoil() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 68, 0), Material.AIR);
        cells.put(new Pos(0, 67, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(0, 66, 0), Material.DIRT);
        cells.put(new Pos(0, 65, 0), Material.STONE);
        BlockReader world = reader(cells);
        assertTrue(Digging.shallowStoneUnderSoil(world, 0, 0, 68, Digging.SHALLOW_STONE_MAX_BELOW_FEET)
            .filter(p -> p.y() == 65).isPresent());
    }

    @Test
    void soilCoversTopDownOrdersHighestFirst() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 67, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(0, 66, 0), Material.DIRT);
        cells.put(new Pos(0, 65, 0), Material.STONE);
        BlockReader world = reader(cells);
        var covers = Digging.soilCoversTopDown(world, new Pos(0, 65, 0), 70);
        assertEquals(2, covers.size());
        assertEquals(67, covers.get(0).y());
        assertEquals(66, covers.get(1).y());
    }

    @Test
    void shallowStoneNeverUsesUnderFeetColumn() {
        assertTrue(Digging.isUnderFeetColumn(5, 5, 5, 5));
        assertFalse(Digging.isUnderFeetColumn(5, 5, 6, 5));
    }

    @Test
    void underFeetColumnSkipsSupportBlocksAtOrBelowFeetY() {
        assertTrue(Digging.isUnderFeetColumn(0, 64, 0, 0, 63, 0));
        assertTrue(Digging.isUnderFeetColumn(0, 64, 0, 0, 64, 0));
        assertFalse(Digging.isUnderFeetColumn(0, 64, 0, 0, 65, 0));
    }

    @Test
    void shallowStoneCapsDepthBelowFeet() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 60, 0), Material.STONE);
        cells.put(new Pos(0, 67, 0), Material.GRASS_BLOCK);
        BlockReader world = reader(cells);
        assertTrue(Digging.shallowStoneUnderSoil(world, 0, 0, 67, Digging.SHALLOW_STONE_MAX_BELOW_FEET).isEmpty());
    }

    @Test
    void shallowStoneRejectsWaterAdjacentColumn() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 65, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(0, 64, 0), Material.STONE);
        cells.put(new Pos(1, 64, 0), Material.WATER);
        BlockReader world = reader(cells);
        assertTrue(Digging.shallowStoneUnderSoil(world, 0, 0, 65, 4).isEmpty());
    }

    @Test
    void submergedRouteDigRejectsWaterAbove() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 64, 0), Material.DIRT);
        cells.put(new Pos(0, 65, 0), Material.WATER);
        BlockReader world = reader(cells);
        assertTrue(Digging.submergedRouteDig(world, 0, 64, 0));
    }

    @Test
    void fragilePickSkipsRockButNotGrass() {
        assertTrue(Digging.fragilePickSkipsRouteDigName("STONE"));
        assertTrue(Digging.fragilePickSkipsRouteDigName("DEEPSLATE"));
        assertFalse(Digging.fragilePickSkipsRouteDigName("GRASS_BLOCK"));
        assertFalse(Digging.fragilePickSkipsRouteDigName("VINE"));
        assertFalse(Digging.fragilePickSkipsRouteDigName("DIRT"));
    }

    @Test
    void preferSurfaceStoneDropsDeepslateWhenStoneMineable() {
        Set<Material> minable = EnumSet.of(Material.STONE, Material.DEEPSLATE, Material.COBBLED_DEEPSLATE);
        Set<Material> trimmed = Digging.preferSurfaceStoneHarvest(minable);
        assertTrue(trimmed.contains(Material.STONE));
        assertFalse(trimmed.contains(Material.DEEPSLATE));
    }

    @Test
    void shallowCobbleColumnsSortByDistance() {
        var columns = Digging.shallowCobbleColumns(0, 0, 2);
        assertFalse(columns.isEmpty());
        assertEquals(1, columns.get(0)[0] * columns.get(0)[0] + columns.get(0)[1] * columns.get(0)[1]);
    }

    @Test
    void shallowCobbleAtColumnPrefersExposedStoneOverSoil() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 67, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(0, 66, 0), Material.DIRT);
        cells.put(new Pos(0, 65, 0), Material.STONE);
        cells.put(new Pos(2, 65, 0), Material.STONE);
        cells.put(new Pos(2, 66, 0), Material.AIR);
        BlockReader world = reader(cells);
        assertEquals(new Pos(2, 65, 0),
            Digging.shallowCobbleAtColumn(world, 2, 0, 68, 5).orElseThrow());
    }

    @Test
    void exposedShallowStonesBeforeBuriedInGatherOrder() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(6, 64, 0), Material.STONE);
        cells.put(new Pos(6, 65, 0), Material.AIR);
        cells.put(new Pos(2, 66, 0), Material.GRASS_BLOCK);
        cells.put(new Pos(2, 65, 0), Material.DIRT);
        cells.put(new Pos(2, 64, 0), Material.STONE);
        cells.put(new Pos(1, 64, 0), Material.STONE);
        cells.put(new Pos(3, 64, 0), Material.STONE);
        BlockReader world = reader(cells);
        assertTrue(Digging.exposedShallowStones(world, 0, 66, 0, 12, 5).stream().anyMatch(p -> p.x() == 6));
        assertEquals(6, Digging.shallowCobbleAtColumn(world, 6, 0, 66, 5).orElseThrow().x());
        assertFalse(Digging.shallowCobbleAtColumn(world, 2, 0, 66, 5).isEmpty());
    }

    @Test
    void exposedStoneInWiderRadius() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(8, 64, 0), Material.STONE);
        cells.put(new Pos(8, 65, 0), Material.AIR);
        BlockReader world = reader(cells);
        assertTrue(Digging.stoneExposedAt(world, 8, 64, 0));
        assertTrue(Digging.shallowCobbleAtColumn(world, 8, 0, 66, 5).filter(p -> p.y() == 64).isPresent());
    }

    @Test
    void buriedStoneHasNoExposedFace() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 64, 0), Material.STONE);
        cells.put(new Pos(0, 65, 0), Material.STONE);
        cells.put(new Pos(0, 63, 0), Material.STONE);
        cells.put(new Pos(1, 64, 0), Material.STONE);
        cells.put(new Pos(-1, 64, 0), Material.STONE);
        cells.put(new Pos(0, 64, 1), Material.STONE);
        cells.put(new Pos(0, 64, -1), Material.STONE);
        BlockReader world = reader(cells);
        assertFalse(Digging.stoneExposedAt(world, 0, 64, 0));
        assertFalse(Digging.exposedShallowStones(world, 0, 66, 0, 8, 5).contains(new Pos(0, 64, 0)));
    }

    @Test
    void adjacentExposedShallowStonesAfterMiningVeinFace() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(1, 65, 0), Material.STONE);
        cells.put(new Pos(2, 65, 0), Material.STONE);
        cells.put(new Pos(2, 66, 0), Material.AIR);
        cells.put(new Pos(1, 66, 0), Material.AIR);
        BlockReader world = reader(cells);
        Set<Material> minable = EnumSet.of(Material.STONE);
        var neighbors = Digging.adjacentExposedShallowStones(world, new Pos(2, 65, 0), 3, minable,
            new Pos(0, 66, 0));
        assertFalse(neighbors.isEmpty());
        assertTrue(neighbors.stream().anyMatch(p -> p.x() == 1));
    }

    @Test
    void foliageBlockersClearWhenGatheringLogs() {
        assertTrue(Digging.gatherLineOfSightDiggable(Material.OAK_LEAVES, true));
        assertTrue(Digging.gatherLineOfSightDiggable(Material.VINE, true));
        assertFalse(Digging.gatherLineOfSightDiggable(Material.OAK_LEAVES, false));
    }

    @Test
    void nearbyColumnLogsFromPitFindsTrunksAbove() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(5, 72, 0), Material.OAK_LOG);
        cells.put(new Pos(0, 63, 0), Material.STONE);
        BlockReader world = reader(cells);
        var logs = Digging.nearbyColumnLogs(world, 0, 62, 0, 24, 20);
        assertFalse(logs.isEmpty());
        assertEquals(5, logs.getFirst().x());
    }

    @Test
    void lavaBesideTillableIsStillHazard() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 66, 0), Material.DIRT);
        cells.put(new Pos(0, 67, 0), Material.LAVA);
        BlockReader world = reader(cells);
        assertTrue(Digging.miningHazard(world, 0, 66, 0, false));
    }

    @Test
    void lavaBelowBlockIsMiningHazard() {
        Map<Pos, Material> cells = new HashMap<>();
        cells.put(new Pos(0, 66, 0), Material.COBBLED_DEEPSLATE);
        cells.put(new Pos(0, 65, 0), Material.LAVA);
        BlockReader world = reader(cells);
        assertTrue(Digging.lavaBeside(world, 0, 66, 0));
        assertTrue(Digging.miningHazard(world, 0, 66, 0, false));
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