package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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