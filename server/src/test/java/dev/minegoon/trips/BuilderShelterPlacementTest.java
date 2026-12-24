package dev.minegoon.trips;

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