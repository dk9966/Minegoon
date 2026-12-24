package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class GatherProgressWatchTest {

  @Test
  void stallDoesNotArmProspectWhileNearbyTargetsRemain() {
    GatherProgressWatch watch = new GatherProgressWatch("test", 0);
    watch.beginTarget(new Pos(1, 64, 1));
    advanceClockPastStall(watch);
    watch.checkpoint(0, false, false);
    assertFalse(watch.consumeProspectAfterStall());
  }

  @Test
  void resetAfterProspectClearsStallSoFindRunsFirst() {
    GatherProgressWatch watch = new GatherProgressWatch("test", 0);
    watch.beginTarget(new Pos(1, 64, 1));
    advanceClockPastStall(watch);
    watch.checkpoint(0, false, true);
    assertTrue(watch.consumeProspectAfterStall());
    watch.resetAfterProspect(0);
    assertFalse(watch.consumeProspectAfterStall());
    advanceClockPastStall(watch);
    watch.checkpoint(0, false, false);
    assertFalse(watch.consumeProspectAfterStall());
  }

  private static void advanceClockPastStall(GatherProgressWatch watch) {
    try {
      var field = GatherProgressWatch.class.getDeclaredField("lastProgressMs");
      field.setAccessible(true);
      field.setLong(watch, System.currentTimeMillis() - GatherTargetPolicy.STALL_WITHOUT_PROGRESS_MS - 1000);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }
}