package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import dev.minegoon.world.path.Move;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PathExecutorCircuitTest {

    @Test
    void tripsAfterThreeIdenticalStepFaults() {
        Map<PathExecutor.StepFault, Integer> faults = new HashMap<>();
        var key = new PathExecutor.StepFault(Move.DOWNWARD, new Pos(1, 64, 2), "stuck");
        assertFalse(PathExecutor.tripCircuit(faults, key, PathExecutor.STEP_FAULT_LIMIT));
        assertFalse(PathExecutor.tripCircuit(faults, key, PathExecutor.STEP_FAULT_LIMIT));
        assertTrue(PathExecutor.tripCircuit(faults, key, PathExecutor.STEP_FAULT_LIMIT));
    }

    @Test
    void differentCellsDoNotShareCircuitCount() {
        Map<PathExecutor.StepFault, Integer> faults = new HashMap<>();
        var a = new PathExecutor.StepFault(Move.PILLAR, new Pos(0, 64, 0), "pillar");
        var b = new PathExecutor.StepFault(Move.PILLAR, new Pos(1, 64, 0), "pillar");
        assertFalse(PathExecutor.tripCircuit(faults, a, PathExecutor.STEP_FAULT_LIMIT));
        assertFalse(PathExecutor.tripCircuit(faults, b, PathExecutor.STEP_FAULT_LIMIT));
        assertFalse(PathExecutor.tripCircuit(faults, a, PathExecutor.STEP_FAULT_LIMIT));
    }
}