package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import dev.minegoon.world.path.Move;
import dev.minegoon.world.path.Step;
import org.junit.jupiter.api.Test;

class PathExecutorMovementSafetyTest {

    @Test
    void sneaksOnDownwardAndHorizontalNearLedgeButNotDescendOrFall() {
        Step descend = new Step(Move.DESCEND, new Pos(0, 5, 0), new Pos(0, 4, 0), 1, false);
        Step downward = new Step(Move.DOWNWARD, new Pos(-71, 27, 35), new Pos(-71, 26, 35), 1, false);
        Step fall = new Step(Move.FALL, new Pos(0, 8, 0), new Pos(0, 5, 0), 1, false);
        Step traverse = new Step(Move.TRAVERSE, new Pos(0, 5, 0), new Pos(1, 5, 0), 1, false);
        assertFalse(PathExecutor.sneakHold(descend, true, true, null, false));
        assertTrue(PathExecutor.sneakHold(downward, true, true, null, false));
        assertFalse(PathExecutor.sneakHold(fall, true, true, null, false));
        assertTrue(PathExecutor.sneakHold(traverse, true, true, null, false));
    }

    @Test
    void lethalDriftAbortTriggersBeforeWideOffRoute() {
        Step downward = new Step(Move.DOWNWARD, new Pos(-71, 27, 35), new Pos(-71, 26, 35), 1, false);
        assertTrue(PathExecutor.lateralDrift(downward, -67.79, 34.39) > PathExecutor.LETHAL_DRIFT_ABORT);
        assertTrue(PathExecutor.lateralDrift(downward, -71.5, 34.5) < PathExecutor.LETHAL_DRIFT_ABORT);
    }

    @Test
    void sneaksOnHorizontalLedgeMoves() {
        Step traverse = new Step(Move.TRAVERSE, new Pos(0, 5, 0), new Pos(1, 5, 0), 1, false);
        assertTrue(PathExecutor.sneakHold(traverse, true, true, null, false));
    }

    @Test
    void doesNotJumpWhenWetAndStepGoesDown() {
        Step swimDown = new Step(Move.SWIM, new Pos(0, 62, 0), new Pos(0, 54, 0), 1, false);
        assertFalse(PathExecutor.shouldJumpInWater(swimDown, 62.8, true));
        Step descend = new Step(Move.DESCEND, new Pos(0, 40, 0), new Pos(0, 39, 0), 1, false);
        assertFalse(PathExecutor.shouldJumpInWater(descend, 40.2, true));
    }

    @Test
    void jumpsWhenWetAndStepGoesUpOrLevel() {
        Step up = new Step(Move.SWIM, new Pos(0, 54, 0), new Pos(0, 62, 0), 1, false);
        assertTrue(PathExecutor.shouldJumpInWater(up, 54.2, true));
    }

    @Test
    void bridgeTraverseSneaksUntilFloorIsSolid() {
        Step bridge = new Step(Move.TRAVERSE, new Pos(0, 11, 43), new Pos(0, 11, 42), 1, true);
        assertTrue(PathExecutor.bridgeStep(bridge));
        assertTrue(PathExecutor.sneakHold(bridge, false, true, null, false));
        Step walk = new Step(Move.TRAVERSE, new Pos(0, 11, 43), new Pos(0, 11, 42), 1, false);
        assertFalse(PathExecutor.bridgeStep(walk));
    }

}