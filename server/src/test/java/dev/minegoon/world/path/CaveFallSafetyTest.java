package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CaveFallSafetyTest {

    @Test
    void dryGroundRejectsFallGreaterThanThreeEvenWithBucket() {
        Grid grid = new Grid().fill(0, 10, 0, 0, 12, 0, AIR).fill(0, 9, 0, 0, 9, 0, STONE);
        assertTrue(CaveSafety.allowedFall(grid, 3, true, 0, 10, 0));
        assertFalse(CaveSafety.allowedFall(grid, 4, true, 0, 10, 0));
        assertFalse(CaveSafety.allowedFall(grid, 20, true, 0, 10, 0));
    }

    @Test
    void waterLandingAllowsLongerFall() {
        int pool = PASSABLE | WATER;
        Grid grid = new Grid().fill(0, 5, 0, 0, 15, 0, AIR).fill(0, 9, 0, 0, 9, 0, STONE)
            .fill(0, 10, 0, 0, 10, 0, pool);
        assertTrue(CaveSafety.allowedFall(grid, 10, false, 0, 10, 0));
    }

    private static final class DiagonalRecorder implements Moves.Sink {
        boolean offered;

        @Override
        public void offer(Move move, int x, int y, int z, double cost, boolean placed) {
            if (move == Move.DIAGONAL) {
                offered = true;
            }
        }
    }

    @Test
    void diagonalRefusesSheerDropCorner() {
        Grid grid = new Grid().fill(-1, 4, -1, 3, 5, 3, STONE).fill(0, 5, 0, 0, 5, 0, AIR)
            .fill(1, 4, 0, 1, -12, 0, AIR);
        DiagonalRecorder recorder = new DiagonalRecorder();
        new Moves(grid, Kit.BARE).expand(0, 5, 0, false, false, java.util.Set.of(), java.util.Set.of(), recorder);
        assertFalse(recorder.offered);
    }
}