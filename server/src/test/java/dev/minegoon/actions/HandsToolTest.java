package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HandsToolTest {

  @Test
  void pickaxeOnVinesLeavesGrassAndDirtWastesDurability() {
    assertTrue(Hands.wastesDurability(true, false, 1f));
    assertTrue(Hands.wastesDurability(true, false, 0.5f));
  }

  @Test
  void pickaxeOnStoneUsesDurability() {
    assertFalse(Hands.wastesDurability(true, true, 4f));
  }

  @Test
  void bareHandNeverWastes() {
    assertFalse(Hands.wastesDurability(false, false, 1f));
    assertFalse(Hands.wastesDurability(false, true, 8f));
  }
}