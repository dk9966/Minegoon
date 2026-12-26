package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HandsNonToolSlotTest {

  @Test
  void hotbarNonToolComesBeforeStorage() {
    boolean[] durable = new boolean[36];
    java.util.Arrays.fill(durable, true);
    durable[3] = false;
    durable[12] = false;
    assertEquals(3, Hands.firstNonToolSlot(36, i -> !durable[i]));
  }

  @Test
  void storageUsedOnlyWhenHotbarIsAllDurabilityTools() {
    boolean[] durable = new boolean[36];
    java.util.Arrays.fill(durable, true);
    durable[11] = false;
    assertEquals(11, Hands.firstNonToolSlot(36, i -> !durable[i]));
  }
}