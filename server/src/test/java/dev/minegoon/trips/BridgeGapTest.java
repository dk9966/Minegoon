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
    void bridgeFloorCellsStepAlongTripAnchorRow() {
        Pos anchor = new Pos(10, 66, 20);
        List<Pos> east = Builder.bridgeFloorCells(anchor, 1, 0, 2);
        assertEquals(List.of(new Pos(11, 65, 20), new Pos(12, 65, 20)), east);

        List<Pos> five = Builder.bridgeFloorCells(anchor, 1, 0, 5);
        assertEquals(5, five.size());
        assertEquals(new Pos(14, 65, 20), five.get(3));
        assertEquals(new Pos(15, 65, 20), five.get(4));
    }

}