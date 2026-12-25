package dev.minegoon.world.path;

import static dev.minegoon.world.Traits.CLIMBABLE;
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

class MovesVineClimbDownTest {

    private static final int LADDER = PASSABLE | CLIMBABLE;
    private static final int VINE = PASSABLE | CLIMBABLE | REPLACEABLE;

    @Test
    void climbDownOfferedOnLadderNotOnVine() {
        Grid ladder = new Grid().fill(0, 8, 0, 0, 8, 0, STONE).fill(0, 9, 0, 0, 10, 0, LADDER);
        List<Offer> ladderOffers = expand(0, 10, 0, ladder);
        assertTrue(ladderOffers.stream().anyMatch(o -> o.move == Move.CLIMB_DOWN));

        Grid vine = new Grid().fill(0, 8, 0, 0, 8, 0, STONE).fill(0, 9, 0, 0, 10, 0, VINE);
        List<Offer> vineOffers = expand(0, 10, 0, vine);
        assertFalse(vineOffers.stream().anyMatch(o -> o.move == Move.CLIMB_DOWN));
    }

    private static List<Offer> expand(int x, int y, int z, Grid grid) {
        List<Offer> offers = new ArrayList<>();
        new Moves(grid, Kit.BARE).expand(x, y, z, false, false, java.util.Set.of(), java.util.Set.of(),
            (move, nx, ny, nz, cost, placed) -> offers.add(new Offer(move, nx, ny, nz)));
        return offers;
    }

    private record Offer(Move move, int x, int y, int z) {
    }
}