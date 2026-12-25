package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.HARMFUL;
import static dev.minegoon.world.Traits.LAVA;
import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MovesLavaTraverseTest {

    @Test
    void levelWalkSkipsFeetBesideLava() {
        Grid grid = new Grid().fill(-2, 8, -2, 2, 12, 2, AIR).fill(0, 9, 0, 0, 9, 0, STONE)
            .fill(1, 10, 0, 1, 10, 0, STONE).fill(1, 9, 0, 1, 9, 0, STONE)
            .fill(2, 10, 0, 2, 10, 0, STONE | LAVA | HARMFUL);
        SetRecorder moves = new SetRecorder();
        new Moves(grid, Kit.BARE).expand(0, 10, 0, true, false, java.util.Set.of(), java.util.Set.of(), moves);
        assertTrue(moves.offered.stream().noneMatch(o -> o.move == Move.TRAVERSE && o.x == 1 && o.z == 0),
            "should not walk onto stone beside lava");
        assertTrue(moves.offered.stream().noneMatch(o -> o.move == Move.TRAVERSE && o.x == 2));
    }

    private static final class SetRecorder implements Moves.Sink {
        private final java.util.List<Offer> offered = new java.util.ArrayList<>();

        @Override
        public void offer(Move move, int x, int y, int z, double cost, boolean placed) {
            offered.add(new Offer(move, x, y, z));
        }
    }

    private record Offer(Move move, int x, int y, int z) {
    }
}