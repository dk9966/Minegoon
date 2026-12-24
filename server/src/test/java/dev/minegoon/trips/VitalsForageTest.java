package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VitalsForageTest {

  @Test
  void fullFoodBarWithoutCarriedFoodCompletesForageWhenHealthIsSafe() {
    Vitals vitals = new Vitals(9.6, 20, 20, 0);
    assertFalse(vitals.fed());
    assertTrue(vitals.forageComplete());
  }

  @Test
  void lowHealthStillNeedsCarriedFoodOrHunt() {
    Vitals vitals = new Vitals(6, 20, 20, 0);
    assertFalse(vitals.forageComplete());
    assertTrue(new Vitals(6, 20, 20, 8).forageComplete());
  }
}