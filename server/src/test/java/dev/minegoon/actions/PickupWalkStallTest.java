package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class PickupWalkStallTest {

  @Test
  void walkToDropSwallowsWalkStall() {
    assertDoesNotThrow(() -> assertFalse(Pickup.walkToDrop(
        (goal, checkpoint) -> {
          throw new WalkBudget.WalkStall("pickup budget");
        },
        Goal.near(new Pos(0, 64, 0), 1.2),
        Checkpoint.NONE)));
  }
}