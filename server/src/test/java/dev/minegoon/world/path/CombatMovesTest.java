package dev.minegoon.world.path;

import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LAVA;
import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.trips.CombatMoves;
import org.junit.jupiter.api.Test;

class CombatMovesTest {

    @Test
    void firmLandingRejectsSheerDropAhead() {
        Grid cliff = new Grid().fill(1, 10, 0, 1, 14, 0, AIR).fill(1, 9, 0, 1, 9, 0, STONE);
        assertFalse(CombatMoves.firmLanding(cliff, 1, 14, 0));
    }

    @Test
    void firmLandingAcceptsShortStepDown() {
        Grid step = new Grid().fill(0, 5, 0, 0, 8, 0, AIR).fill(0, 4, 0, 0, 4, 0, STONE);
        assertTrue(CombatMoves.firmLanding(step, 0, 5, 0));
    }

    @Test
    void combatRetreatMaxDropIsFourBlocks() {
        assertEquals(4, CombatMoves.COMBAT_MAX_DROP);
    }

    @Test
    void firmLandingRejectsLavaAdjacentCell() {
        Grid lava = new Grid().fill(0, 4, 0, 2, 8, 0, AIR).fill(0, 4, 0, 0, 4, 0, STONE)
            .fill(1, 5, 0, 1, 5, 0, STONE | LAVA | HARMFUL);
        assertFalse(CombatMoves.firmLanding(lava, 0, 5, 0));
    }
}