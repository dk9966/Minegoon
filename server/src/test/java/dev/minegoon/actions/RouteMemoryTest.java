package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class RouteMemoryTest {

    @Test
    void remembersRefusedCellsAcrossLegs() {
        RouteMemory memory = new RouteMemory();
        Pos cell = new Pos(1, 64, 2);
        memory.refuse(cell);
        assertTrue(memory.refused(cell));
        memory.clear();
        assertFalse(memory.refused(cell));
    }

    @Test
    void avoidPillarPersistsUntilCleared() {
        RouteMemory memory = new RouteMemory();
        assertFalse(memory.avoidPillar());
        memory.setAvoidPillar(true);
        assertTrue(memory.avoidPillar());
        memory.clear();
        assertFalse(memory.avoidPillar());
    }
}