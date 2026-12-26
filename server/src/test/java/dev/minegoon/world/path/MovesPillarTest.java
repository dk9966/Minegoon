package dev.minegoon.world.path;

import static dev.minegoon.world.path.Grid.AIR;
import static dev.minegoon.world.path.Grid.STONE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MovesPillarTest {

    @Test
    void pillarRequiresWorldSolidOrPillarChainNotBridgeFooting() {
        Grid grid = new Grid().fill(0, 7, 0, 0, 9, 0, AIR).fill(0, 6, 0, 0, 6, 0, STONE);
        Kit blocks = new Kit(8, false, true);
        assertFalse(Moves.plansPillar(grid, blocks, 0, 8, 0, Set.of(), Set.of()));
        assertFalse(Moves.plansPillar(grid, blocks, 0, 8, 0, Set.of(new Pos(0, 7, 0)), Set.of()));
    }

    @Test
    void pillarAllowedWhenUnderfootIsSolid() {
        Grid grid = new Grid().fill(0, 7, 0, 0, 9, 0, AIR).fill(0, 6, 0, 0, 6, 0, STONE);
        assertTrue(Moves.plansPillar(grid, new Kit(8, false, true), 0, 7, 0, Set.of(), Set.of()));
    }

    @Test
    void pillarAllowedWhenEarlierPillarStackedOnSolid() {
        Grid grid = new Grid().fill(0, 7, 0, 0, 10, 0, AIR).fill(0, 5, 0, 0, 6, 0, STONE);
        assertTrue(Moves.plansPillar(grid, new Kit(8, false, true), 0, 8, 0, Set.of(),
            Set.of(new Pos(0, 7, 0))));
    }

    @Test
    void noPillarWithoutPlaceableBlocks() {
        Grid grid = new Grid().fill(0, 7, 0, 0, 9, 0, AIR).fill(0, 6, 0, 0, 6, 0, STONE);
        assertFalse(Moves.plansPillar(grid, Kit.BARE, 0, 7, 0, Set.of(), Set.of()));
    }
}