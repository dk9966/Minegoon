package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CaveProspectPivotTest {

  @Test
  void tunnelsAfterTwoFailedCaveWalksUnderground() {
    int buried = 9;
    assertFalse(Prospector.shouldTunnelAfterCaveWalkFailures(1, true, buried));
    assertTrue(Prospector.shouldTunnelAfterCaveWalkFailures(2, true, buried));
    assertTrue(Prospector.shouldTunnelAfterCaveWalkFailures(5, true, buried));
  }

  @Test
  void doesNotTunnelOnSurfaceOrWithoutDigging() {
    assertFalse(Prospector.shouldTunnelAfterCaveWalkFailures(3, true, 4));
    assertFalse(Prospector.shouldTunnelAfterCaveWalkFailures(3, false, 20));
  }
}