package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.minegoon.world.Pos;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PickupWalkBudgetTest {

  @Test
  void pickupWalkHardCapIsAboutTwelveSeconds() {
    AtomicLong clock = new AtomicLong(0);
    Pos target = new Pos(5, 64, 5);
    Pos feet = new Pos(0, 64, 0);
    WalkProgressGuard guard = new WalkProgressGuard(feet, target, WalkBudget.PICKUP_WALK_MS,
        WalkBudget.PICKUP_POCKET_STALL_MS, clock::get);
    guard.check(feet, target);
    clock.addAndGet(WalkBudget.PICKUP_WALK_MS);
    assertThrows(WalkBudget.WalkStall.class, () -> guard.check(feet, target));
  }
}