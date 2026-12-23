package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShelterBuildTest {

    @Test
    void hollowShelterHasDoorGapAndRoofLayer() {
        List<Pos> cells = ShelterBuild.cells(0, 64, 0, 3, 3);
        Set<Pos> set = new HashSet<>(cells);
        assertFalse(set.contains(new Pos(0, 64, 3)));
        assertFalse(set.contains(new Pos(0, 65, 3)));
        assertTrue(set.contains(new Pos(0, 66, 0)));
        assertEquals(49, set.stream().filter(p -> p.y() == 66).count());
    }
}