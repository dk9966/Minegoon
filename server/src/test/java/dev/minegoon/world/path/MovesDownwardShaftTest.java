package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.PASSABLE;
import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MovesDownwardShaftTest {

    @Test
    void downwardRejectedBesideLethalShaft() {
        Grid grid = new Grid().fill(0, 12, 0, 0, 12, 0, STONE).fill(0, 11, 0, 0, 0, 0, AIR)
            .fill(2, 11, 0, 2, -40, 0, AIR);
        assertTrue(CaveSafety.lethalShaftNear(grid, 0, 12, 0));
        List<Offer> offers = expand(0, 12, 0, grid);
        assertFalse(offers.stream().anyMatch(o -> o.move == Move.DOWNWARD));
    }

    @Test
    void downwardRejectedInWater() {
        int pool = PASSABLE | WATER;
        Grid grid = new Grid().fill(0, 10, 0, 0, 10, 0, pool).fill(0, 9, 0, 0, 9, 0, STONE)
            .fill(0, 8, 0, 0, 8, 0, STONE);
        List<Offer> offers = expand(0, 10, 0, grid);
        assertFalse(offers.stream().anyMatch(o -> o.move == Move.DOWNWARD));
    }

    private static List<Offer> expand(int x, int y, int z, Grid grid) {
        List<Offer> offers = new ArrayList<>();
        new Moves(grid, Kit.BARE).expand(x, y, z, true, false, java.util.Set.of(), java.util.Set.of(),
            (move, nx, ny, nz, cost, placed) -> offers.add(new Offer(move, nx, ny, nz)));
        return offers;
    }

    private record Offer(Move move, int x, int y, int z) {
    }
}