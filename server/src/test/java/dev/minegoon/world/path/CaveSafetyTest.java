package dev.minegoon.world.path;

import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LAVA;

import org.junit.jupiter.api.Test;

class CaveSafetyTest {

    @Test
    void firmFeetRejectsAirUnderLanding() {
        Grid grid = new Grid().fill(0, 4, 0, 0, 6, 0, AIR).fill(0, 3, 0, 0, 3, 0, STONE);
        assertFalse(CaveSafety.firmFeet(grid, 0, 5, 0));
        assertTrue(CaveSafety.firmFeet(grid, 0, 4, 0));
    }

    @Test
    void descendDoesNotTargetOverAir() {
        Grid grid = new Grid().fill(-1, 4, -1, 2, 10, 1, AIR).fill(1, 5, 0, 1, 5, 0, STONE);
        SetRecorder moves = new SetRecorder();
        new Moves(grid, Kit.BARE).expand(0, 6, 0, false, false, java.util.Set.of(), java.util.Set.of(), moves);
        assertTrue(moves.offered.stream().noneMatch(
            offer -> offer.move == Move.DESCEND && offer.z == 0 && offer.x == 1 && offer.y == 5));
    }

    @Test
    void descendDoesNotPlanLandingsOverAir() {
        assertFalse(CaveSafety.firmFeet(new Grid().fill(0, 4, 0, 0, 6, 0, AIR).fill(0, 2, 0, 0, 2, 0, STONE), 0, 5, 0));
    }

    @Test
    void openDropCountsAirUntilStone() {
        Grid grid = new Grid().fill(0, 0, 0, 0, 3, 0, AIR).fill(0, -1, 0, 0, -1, 0, STONE);
        assertEquals(3, CaveSafety.openDrop(grid, 0, 3, 0));
    }

    @Test
    void mayStandAtRejectsLavaAdjacent() {
        Grid grid = new Grid().fill(0, 3, 0, 2, 6, 2, AIR).fill(0, 4, 0, 0, 4, 0, STONE)
            .fill(1, 4, 0, 1, 4, 0, STONE | LAVA | HARMFUL);
        assertFalse(CaveSafety.mayStandAt(grid, 0, 5, 0));
    }

    @Test
    void lavaAdjacentMakesStepImpossible() {
        Grid grid = new Grid().fill(0, 3, 0, 2, 6, 2, AIR).fill(0, 4, 0, 0, 4, 0, STONE)
            .fill(1, 4, 0, 1, 4, 0, STONE | LAVA | HARMFUL);
        assertTrue(Double.isInfinite(CaveSafety.stepPenalty(grid, 0, 5, 0)));
    }

    private static final class SetRecorder implements Moves.Sink {
        private final java.util.List<Offer> offered = new java.util.ArrayList<>();

        @Override
        public void offer(Move move, int x, int y, int z, double cost, boolean placed) {
            offered.add(new Offer(move, x, y, z));
        }

        private record Offer(Move move, int x, int y, int z) {
        }
    }
}