package dev.minegoon.world.path;

import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MovesDiagonalRimTest {

  @Test
  void diagonalStepsSkipsCellsBesideDeepShaft() {
    Grid grid = new Grid().fill(-2, 10, -2, 4, 10, 4, STONE).fill(1, 0, 0, 1, 9, 0, AIR);
    SetRecorder moves = new SetRecorder();
    new Moves(grid, Kit.BARE).expand(0, 10, 0, true, false, java.util.Set.of(), java.util.Set.of(), moves);
    assertTrue(CaveSafety.lethalRimBeside(grid, 0, 10, 0));
    assertFalse(moves.offered.stream().anyMatch(
        offer -> offer.move == Move.DIAGONAL && offer.x == 1 && offer.z == 1),
        "diagonal across a shaft rim should not be offered");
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