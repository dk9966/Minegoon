package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HandsNonToolSlotTest {

  @Test
  void scansMainStorageBeforeHotbarWhenToolsFillNineSlots() {
    boolean[] durable = new boolean[36];
    for (int slot = 0; slot < 12; slot++) {
      durable[slot] = true;
    }
    assertEquals(12, Hands.firstNonToolSlot(36, i -> !durable[i]));
  }
}