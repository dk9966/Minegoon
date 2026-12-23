package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class BridgeGapTest {

    @Test
    void axisLabelNamesCardinals() {
        assertEquals("east", Builder.axisLabel(1, 0));
        assertEquals("west", Builder.axisLabel(-1, 0));
        assertEquals("south", Builder.axisLabel(0, 1));
        assertEquals("north", Builder.axisLabel(0, -1));
    }

}