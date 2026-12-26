package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.trips.GatherTargetPolicy;
import dev.minegoon.world.Pos;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class GatherWalkBudgetTest {

  @Test
  void gatherTargetStallEndsBeforeTargetAttemptCap() {
    assertTrue(WalkBudget.GATHER_TARGET_POCKET_STALL_MS + 5_000 < GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS);
    assertTrue(WalkBudget.GATHER_TARGET_HARD_CAP_MS + 5_000 < GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS);
  }

  @Test
  void gatherTargetWalkStallsAtTenSecondsNotTwentyEight() {
    AtomicLong clock = new AtomicLong(0);
    Pos target = new Pos(10, 64, 10);
    Pos feet = new Pos(0, 64, 0);
    WalkProgressGuard guard = WalkProgressGuard.gatherTarget(feet, target);
    guard.check(feet, target);
    clock.addAndGet(WalkBudget.GATHER_TARGET_POCKET_STALL_MS);
    AtomicLong tick = clock;
    WalkProgressGuard timed = new WalkProgressGuard(feet, target, WalkBudget.GATHER_TARGET_HARD_CAP_MS,
        WalkBudget.GATHER_TARGET_POCKET_STALL_MS, tick::get);
    timed.check(feet, target);
    tick.addAndGet(WalkBudget.GATHER_TARGET_POCKET_STALL_MS);
    assertThrows(WalkBudget.WalkStall.class, () -> timed.check(feet, target));
  }

  @Test
  void gatherStandWalkUsesTenSecondCap() {
    AtomicLong clock = new AtomicLong(0);
    Pos target = new Pos(5, 64, 5);
    Pos feet = new Pos(0, 64, 0);
    WalkProgressGuard guard = new WalkProgressGuard(feet, target, WalkBudget.GATHER_STAND_WALK_MS,
        WalkBudget.GATHER_STAND_POCKET_STALL_MS, clock::get);
    guard.check(feet, target);
    clock.addAndGet(WalkBudget.GATHER_STAND_WALK_MS);
    assertThrows(WalkBudget.WalkStall.class, () -> guard.check(feet, target));
  }
}