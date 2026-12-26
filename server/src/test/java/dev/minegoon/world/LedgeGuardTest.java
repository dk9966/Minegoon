package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LedgeGuardTest {

  @Test
  void threeBlockHopIsNotSteepFourBlocksIs() {
    assertFalse(LedgeGuard.airDropIsSteep(3));
    assertTrue(LedgeGuard.airDropIsSteep(4));
    assertEquals(4, LedgeGuard.STEEP_DROP_BLOCKS);
  }
}