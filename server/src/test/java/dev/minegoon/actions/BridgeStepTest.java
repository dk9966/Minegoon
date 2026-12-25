package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import dev.minegoon.world.path.Move;
import dev.minegoon.world.path.Step;
import org.junit.jupiter.api.Test;

class BridgeStepTest {

    @Test
    void placingTraverseIsBridgeStep() {
        Step bridge = new Step(Move.TRAVERSE, new Pos(0, 11, 43), new Pos(0, 11, 42), 1, true);
        assertTrue(PathExecutor.bridgeStep(bridge));
        assertTrue(PathExecutor.sneakHold(bridge, false, true, null, false));
    }

    @Test
    void plainTraverseIsNotBridgeStep() {
        Step walk = new Step(Move.TRAVERSE, new Pos(0, 11, 43), new Pos(0, 11, 42), 1, false);
        assertFalse(PathExecutor.bridgeStep(walk));
    }
}