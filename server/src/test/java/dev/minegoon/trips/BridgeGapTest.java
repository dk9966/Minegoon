package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.world.Pos;
import java.util.List;
import org.junit.jupiter.api.Test;

class BridgeGapTest {

    @Test
    void axisLabelNamesCardinals() {
        assertEquals("east", Builder.axisLabel(1, 0));
        assertEquals("west", Builder.axisLabel(-1, 0));
        assertEquals("south", Builder.axisLabel(0, 1));
        assertEquals("north", Builder.axisLabel(0, -1));
    }

    @Test
    void bridgeFloorCellsExtendFromEdgeStandEast() {
        Pos lip = new Pos(10, 66, 20);
        assertEquals(List.of(new Pos(11, 65, 20), new Pos(12, 65, 20)),
            Builder.bridgeFloorCells(lip, 1, 0, 2));
    }

    @Test
    void bridgeFloorCellsExtendFromEdgeStandNorth() {
        Pos lip = new Pos(0, 64, 0);
        assertEquals(List.of(new Pos(0, 63, -1), new Pos(0, 63, -2)),
            Builder.bridgeFloorCells(lip, 0, -1, 2));
    }

    @Test
    void bridgeFloorCellsExtendFromEdgeStandWest() {
        Pos lip = new Pos(5, 70, -3);
        assertEquals(List.of(new Pos(4, 69, -3), new Pos(3, 69, -3), new Pos(2, 69, -3)),
            Builder.bridgeFloorCells(lip, -1, 0, 3));
    }
}