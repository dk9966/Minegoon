package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.REPLACEABLE;
import static dev.minegoon.world.Traits.STANDABLE;
import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MovesVineTraverseTest {

    private static final int VINE = PASSABLE | REPLACEABLE;
    private static final int VINE_CLIMB = PASSABLE | REPLACEABLE | dev.minegoon.world.Traits.CLIMBABLE;

    @Test
    void doesNotTraverseIntoVineColumnWithoutSolidFloor() {
        Grid grid = new Grid().fill(-2, 65, -2, 2, 72, 2, AIR);
        grid.fill(-1, 68, 0, 1, 70, 0, VINE_CLIMB);
        grid.fill(0, 67, 0, 0, 67, 0, STONE | STANDABLE);
        List<Offer> offers = expand(0, 69, 0, grid);
        assertFalse(offers.stream().anyMatch(o -> o.move == Move.TRAVERSE && o.placed && o.x == 1 && o.z == 0));
        assertFalse(offers.stream().anyMatch(o -> o.move == Move.TRAVERSE && o.x == -1));
    }

    @Test
    void doesNotBridgePlaceOntoVineStack() {
        Grid grid = new Grid().fill(-1, 67, -1, 1, 71, 1, AIR);
        grid.fill(1, 68, 0, 1, 69, 0, VINE_CLIMB);
        grid.fill(1, 67, 0, 1, 67, 0, VINE);
        grid.fill(0, 67, 0, 0, 68, 0, STONE | STANDABLE);
        List<Offer> offers = expand(0, 68, 0, grid);
        assertTrue(offers.stream().noneMatch(o -> o.move == Move.TRAVERSE && o.x == 1 && o.placed));
    }

    private static List<Offer> expand(int x, int y, int z, Grid grid) {
        List<Offer> offers = new ArrayList<>();
        Kit kit = new Kit(8, false, true);
        new Moves(grid, kit).expand(x, y, z, false, false, java.util.Set.of(), java.util.Set.of(),
            (move, nx, ny, nz, cost, placed) -> offers.add(new Offer(move, nx, ny, nz, placed)));
        return offers;
    }

    private record Offer(Move move, int x, int y, int z, boolean placed) {
    }
}