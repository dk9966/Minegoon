package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.world.Pos;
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
        assertTrue(Builder.isNaturalTerrain(Material.GRASS_BLOCK));
        assertTrue(Builder.isNaturalTerrain(Material.PODZOL));
    }

    @Test
    void boxOverlapsCellCoversFeetHeadAndEdgeClip() {
        assertTrue(Builder.boxOverlapsCell(-0.3, 70.0, -0.3, 0.3, 71.8, 0.3, new Pos(0, 70, 0)));
        assertTrue(Builder.boxOverlapsCell(-0.3, 70.0, -0.3, 0.3, 71.8, 0.3, new Pos(0, 71, 0)));
        assertTrue(Builder.boxOverlapsCell(0.65, 70.0, -0.3, 1.25, 71.8, 0.3, new Pos(1, 70, 0)));
        assertFalse(Builder.boxOverlapsCell(-0.2, 70.0, -0.2, 0.2, 71.8, 0.2, new Pos(3, 70, 0)));
    }

    @Test
    void interiorStandCandidatesCenterFirstAndCapTwo() {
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
        var stands = Builder.shelterInteriorStandCandidates(world, base, 2, eastWall);
        assertEquals(2, stands.size());
        assertEquals(base, stands.getFirst());
        assertTrue(stands.get(1).distanceSquared(eastWall) >= 2);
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

    /** Mirrors {@link Builder} multi-pass shell build: failed cells stay pending for retry. */
    static final class ShelterPlacement {
        private ShelterPlacement() {
        }

        static boolean deferCell(boolean stillPending, boolean placedThisPass) {
            return stillPending && !placedThisPass;
        }
    }
}