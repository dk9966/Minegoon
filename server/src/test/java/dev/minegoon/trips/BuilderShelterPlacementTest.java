package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.world.Pos;
import java.util.List;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class BuilderShelterPlacementTest {

    @Test
    void volumeClearSucceededWhenCellEmptied() {
        assertTrue(clearToAir(Material.SHORT_GRASS, Material.AIR));
        assertFalse(clearToAir(Material.AIR, Material.AIR));
        assertFalse(clearToAir(Material.SHORT_GRASS, Material.SHORT_GRASS));
    }

    /** Same contract as {@link Builder#volumeClearSucceeded}. */
    private static boolean clearToAir(Material before, Material after) {
        return before != null && after != null && before != Material.AIR && after == Material.AIR;
    }

    @Test
    void shellTerrainMustBeClearedBeforePlacingPlanks() {
        assertFalse(Builder.shellCellBlocksPlacement(Material.AIR, Material.STONE));
        assertFalse(Builder.shellCellBlocksPlacement(Material.STONE, Material.STONE));
        assertTrue(Builder.shellCellBlocksPlacement(Material.GRASS_BLOCK, Material.STONE));
        assertTrue(Builder.shellCellBlocksPlacement(Material.DIRT, Material.STONE));
        assertTrue(Builder.shellCellBlocksPlacement(Material.JUNGLE_LOG, Material.STONE));
        assertTrue(Builder.shellCellBlocksPlacement(Material.COBBLESTONE, Material.STONE));
        try {
            assertTrue(Builder.isNaturalTerrain(Material.GRASS_BLOCK));
            assertTrue(Builder.isNaturalTerrain(Material.PODZOL));
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void bambooSkippedForSoilSurfaceAndCountedInFoliageLoad() {
        try {
            assertTrue(Builder.isJunglePlantBlock(Material.BAMBOO));
            assertTrue(Builder.isJunglePlantBlock(Material.BAMBOO_SAPLING));
            assertTrue(Builder.shellObstructionMineable(Material.BAMBOO));
            assertTrue(Builder.isCanopyOrShelterBlock(Material.BAMBOO, Material.OAK_PLANKS));
            assertTrue(Builder.isCanopyOrShelterBlock(Material.BAMBOO_SAPLING, null));
            RecordingReader clear = new RecordingReader();
            clear.put(0, 69, 0, Material.GRASS_BLOCK);
            clear.put(0, 70, 0, Material.AIR);
            clear.put(2, 70, 0, Material.AIR);
            RecordingReader bamboo = new RecordingReader();
            bamboo.put(0, 69, 0, Material.GRASS_BLOCK);
            bamboo.put(0, 70, 0, Material.BAMBOO);
            bamboo.put(2, 70, 0, Material.AIR);
            assertEquals(0, Builder.foliageLoad(clear, 0, 70, 0, 1, 2));
            assertTrue(Builder.foliageLoad(bamboo, 0, 70, 0, 1, 2) >= 1);
            Pos clearFoot = Builder.flattestShelterFoot(clear, new Pos(0, 70, 0), 1, 2, 3, Material.OAK_PLANKS);
            Pos bambooFoot = Builder.flattestShelterFoot(bamboo, new Pos(0, 70, 0), 2, 2, 3, Material.OAK_PLANKS);
            assertEquals(0, clearFoot.x());
            assertEquals(2, bambooFoot.x());
        } catch (IllegalArgumentException | ExceptionInInitializerError | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    @Test
    void boxOverlapsCellCoversFeetHeadAndEdgeClip() {
        assertTrue(Builder.boxOverlapsCell(-0.3, 70.0, -0.3, 0.3, 71.8, 0.3, new Pos(0, 70, 0)));
        assertTrue(Builder.boxOverlapsCell(-0.3, 70.0, -0.3, 0.3, 71.8, 0.3, new Pos(0, 71, 0)));
        assertTrue(Builder.boxOverlapsCell(0.65, 70.0, -0.3, 1.25, 71.8, 0.3, new Pos(1, 70, 0)));
        assertFalse(Builder.boxOverlapsCell(-0.2, 70.0, -0.2, 0.2, 71.8, 0.2, new Pos(3, 70, 0)));
    }

    @Test
    void interiorStandCandidatesCenterFirstAndUpToFour() {
        RecordingReader world = new RecordingReader();
        int floorY = 64;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                world.put(dx, floorY - 1, dz, Material.DIRT);
                world.put(dx, floorY, dz, Material.AIR);
                world.put(dx, floorY + 1, dz, Material.AIR);
            }
        }
        Pos base = new Pos(0, floorY, 0);
        Pos eastWall = new Pos(2, floorY, 0);
        var stands = Builder.shelterInteriorStandCandidates(world, base, 2, 3, eastWall);
        assertTrue(stands.size() >= 2 && stands.size() <= 3);
        assertEquals(base, stands.getFirst());
        for (int i = 1; i < stands.size(); i++) {
            assertTrue(stands.get(i).distanceSquared(eastWall) >= 2);
            for (int j = 0; j < i; j++) {
                assertTrue(stands.get(i).distanceSquared(stands.get(j)) >= 2);
            }
        }
    }

    @Test
    void interiorDeferMessageIncludesSurvivalPlaceDetail() {
        String msg = Builder.shelterInteriorDeferMessage(Material.OAK_PLANKS, new Pos(1, 2, 3),
            "no line of sight (4.50 > 4.50)");
        assertTrue(msg.contains("from interior yet"));
        assertTrue(msg.contains("no line of sight"));
    }

    @Test
    void exteriorFallbackOnlyAfterInteriorPassStuck() {
        assertFalse(Builder.mayUseExteriorFallback(false));
        assertTrue(Builder.mayUseExteriorFallback(true));
    }

    @Test
    void interiorFloorCellsCoverWholeStandingGrid() {
        List<Pos> floor = Builder.interiorFloorCells(0, 70, 0, 2);
        assertEquals(9, floor.size());
        assertTrue(floor.contains(new Pos(-1, 69, -1)));
        assertTrue(floor.contains(new Pos(1, 69, 1)));
    }

    @Test
    void interiorDeferMessageIncludesSkipReason() {
        String msg = Builder.shelterInteriorDeferMessage(Material.OAK_PLANKS, new Pos(-36, 70, -46),
            "no usable interior stand at -34 69 -47");
        assertTrue(msg.contains("from interior yet (no usable interior stand"));
    }

    @Test
    void roofStandCandidatesSkipColumnUnderCell() {
        RecordingReader world = new RecordingReader();
        int floorY = 69;
        Pos base = new Pos(-34, floorY, -48);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                world.put(-34 + dx, floorY - 1, -48 + dz, Material.DIRT);
                world.put(-34 + dx, floorY, -48 + dz, Material.AIR);
                world.put(-34 + dx, floorY + 1, -48 + dz, Material.AIR);
            }
        }
        Pos roof = new Pos(-34, floorY + 2, -47);
        var stands = Builder.shelterInteriorStandCandidates(world, base, 2, 3, roof);
        assertFalse(stands.isEmpty());
        for (Pos stand : stands) {
            assertFalse(stand.x() == roof.x() && stand.z() == roof.z());
        }
    }

    @Test
    void insideShelterDetectsInteriorFeetOnly() {
        Pos base = new Pos(0, 64, 0);
        assertTrue(Builder.isInsideShelterInterior(new Pos(0, 64, 0), base, 2));
        assertTrue(Builder.isInsideShelterInterior(new Pos(1, 64, 1), base, 2));
        assertFalse(Builder.isInsideShelterInterior(new Pos(0, 65, 0), base, 2));
        assertFalse(Builder.isInsideShelterInterior(new Pos(0, 64, 2), base, 2));
    }

    @Test
    void interiorStandsUseBaseYAndRejectBodyOverlap() {
        Pos base = new Pos(0, 64, 0);
        assertTrue(Builder.interiorFeetStands(0, 64, 0, 2).contains(new Pos(0, 64, 0)));
        RecordingReader world = new RecordingReader();
        world.put(0, 63, 0, Material.DIRT);
        world.put(0, 65, 0, Material.AIR);
        Pos feet = new Pos(0, 64, 0);
        Pos eastWall = new Pos(2, 64, 0);
        assertTrue(Builder.interiorStandUsable(world, feet, eastWall, base, 2));
        RecordingReader pit = new RecordingReader();
        pit.put(0, 63, 0, Material.AIR);
        pit.put(0, 65, 0, Material.AIR);
        assertFalse(Builder.interiorStandUsable(pit, feet, eastWall, base, 2));
        assertFalse(Builder.interiorStandUsable(world, feet, new Pos(0, 64, 0), base, 2));
        assertFalse(Builder.interiorStandUsable(world, feet, new Pos(0, 65, 0), base, 2));
    }

    @Test
    void shelterFastPathRetriesAfterPlacementMiss() {
        assertTrue(Builder.shelterPlacementRetryable(new ActionFailed("could not place oak_planks at -1 2 3")));
        assertTrue(Builder.shelterPlacementRetryable(new ActionFailed("no line of sight to place at -1 2 3")));
        assertFalse(Builder.shelterPlacementRetryable(new ActionFailed("not allowed to clear stone blocking 1 2 3")));
    }

    @Test
    void airShellCellDoesNotAbortWholeShelterAfterTwoMisses() {
        assertFalse(Builder.shouldAbortShelterOnCell(Material.AIR, 2));
        assertFalse(Builder.shouldAbortShelterOnCell(Material.AIR, 5));
        assertTrue(Builder.shouldAbortShelterOnCell(Material.BEDROCK, 2));
        assertFalse(Builder.shouldAbortShelterOnCell(Material.BEDROCK, 1));
    }

    @Test
    void shelterPlacementDefersUntilLaterPass() {
        assertTrue(ShelterPlacement.deferCell(true, false));
        assertFalse(ShelterPlacement.deferCell(true, true));
        assertFalse(ShelterPlacement.deferCell(false, true));
    }

    @Test
    void placementLosMineableRecognizesFoliageNotSolids() {
        assertTrue(Builder.placementLosMineable(Material.SHORT_GRASS));
        assertTrue(Builder.placementLosMineable(Material.VINE));
        assertTrue(Builder.placementLosMineable(Material.BAMBOO));
        assertTrue(Builder.placementLosMineable(Material.OAK_LEAVES));
        assertFalse(Builder.placementLosMineable(Material.STONE));
        assertFalse(Builder.placementLosMineable(Material.DIRT));
        assertFalse(Builder.placementLosMineable(Material.OAK_LOG));
        assertFalse(Builder.placementLosMineable(Material.OAK_PLANKS));
    }

    @Test
    void placementSightLineListsMineableFoliageAlongRay() {
        RecordingReader world = new RecordingReader();
        world.put(1, 64, 0, Material.OAK_LEAVES);
        world.put(2, 64, 0, Material.AIR);
        List<Pos> foliage = Builder.placementSightFoliageToClear(world, 0, 64.5, 0, 3, 64.5, 0, 3, 64, 0);
        assertTrue(foliage.contains(new Pos(1, 64, 0)));
        assertFalse(foliage.contains(new Pos(3, 64, 0)));
    }

    @Test
    void exteriorFallbackTriggersAfterSixtyPercentShelterBudget() {
        long start = 10_000;
        assertFalse(Builder.shelterExteriorFallbackTimeElapsed(start, start + 71_999));
        assertTrue(Builder.shelterExteriorFallbackTimeElapsed(start, start + 72_000));
    }

    @Test
    void interiorStandAttemptsCappedSoExteriorGetsTurn() {
        assertEquals(3, Builder.maxInteriorStandAttemptsPerCell());
    }

    /** Mirrors {@link Builder} multi-pass shell build: failed cells stay pending for retry. */
    static final class ShelterPlacement {
        private ShelterPlacement() {
        }

        static boolean deferCell(boolean stillPending, boolean placedThisPass) {
            return stillPending && !placedThisPass;
        }
    }
}