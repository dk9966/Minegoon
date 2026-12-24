package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

class GatherProgressWatchTest {

  @Test
  void timesOutSingleTargetWhenStepItemDoesNotIncrease() {
    GatherProgressWatch watch = new GatherProgressWatch("test", 3);
    watch.beginTarget(new Pos(1, 64, 1), 3);
  advanceTargetAttemptMs(watch, GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS + 1);
    GatherProgressWatch.GatherTargetTimedOut thrown = assertThrows(
        GatherProgressWatch.GatherTargetTimedOut.class, () -> watch.checkpoint(3));
    assertEquals(new Pos(1, 64, 1), thrown.target());
  }

  @Test
  void nextCheckpointAfterTimeoutDoesNotThrowAgain() {
    GatherProgressWatch watch = new GatherProgressWatch("test", 3);
    watch.beginTarget(new Pos(1, 64, 1), 3);
    advanceTargetAttemptMs(watch, GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS + 1);
    assertThrows(GatherProgressWatch.GatherTargetTimedOut.class, () -> watch.checkpoint(3));
    assertDoesNotThrow(() -> watch.checkpoint(3));
  }

  @Test
  void stepItemGainResetsTargetAttemptClock() {
    GatherProgressWatch watch = new GatherProgressWatch("test", 0);
    watch.beginTarget(new Pos(1, 64, 1), 0);
    advanceTargetAttemptMs(watch, GatherTargetPolicy.MAX_TARGET_ATTEMPT_MS + 1);
    watch.noteItemCount(1);
    watch.checkpoint(1);
  }

  private static void advanceTargetAttemptMs(GatherProgressWatch watch, long deltaMs) {
    try {
      var field = GatherProgressWatch.class.getDeclaredField("targetAttemptMs");
      field.setAccessible(true);
      field.setLong(watch, System.currentTimeMillis() - deltaMs);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }
}