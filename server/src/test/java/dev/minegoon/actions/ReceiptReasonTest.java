package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ReceiptReasonTest {

  @Test
  void reasonMatchesObservedOnRefusedReceipt() {
    Receipt refused = Receipt.refused("mine 1 2 3", "stone at 1 2 3 is out of reach");
    assertEquals(refused.observed(), refused.reason());
    assertEquals("mine failed: " + refused.reason(),
        "mine failed: " + refused.observed());
  }
}