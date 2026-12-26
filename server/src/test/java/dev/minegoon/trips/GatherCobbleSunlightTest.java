package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GatherCobbleSunlightTest {

  @Test
  void jungleShadeIsScoredLowerNotRejected() {
    double bright = Gatherer.shallowCobbleSunlightPenalty(true, 15);
    double shade = Gatherer.shallowCobbleSunlightPenalty(false, 8);
    assertTrue(shade > bright);
    assertTrue(shade > 0);
    assertTrue(bright == 0);
  }
}