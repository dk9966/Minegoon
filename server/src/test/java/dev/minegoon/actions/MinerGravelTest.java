package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MinerGravelTest {

  private static final float GRAVEL_HARDNESS = 0.6f;
  private static final float HAND_SPEED = 1f;
  private static final float WOODEN_SHOVEL_SPEED = 2f;
  private static final float TICKS_PER_BREAK = 30f;

  @Test
  void bareHandGravelDestroyProgressIsNotRefusedAtPrepare() {
    float bareHand = HAND_SPEED / GRAVEL_HARDNESS / TICKS_PER_BREAK;
    assertEquals(0.055555556f, bareHand, 0.0001f);
    assertFalse(Miner.refuseGravelAtPrepare(bareHand));
  }

  @Test
  void woodenShovelGravelIsNotRefusedAtPrepare() {
    float woodenShovel = WOODEN_SHOVEL_SPEED / GRAVEL_HARDNESS / TICKS_PER_BREAK;
    assertFalse(Miner.refuseGravelAtPrepare(woodenShovel));
  }

  @Test
  void zeroDestroyProgressIsRefusedAtPrepare() {
    assertTrue(Miner.refuseGravelAtPrepare(0f));
    assertTrue(Miner.refuseGravelAtPrepare(-0.01f));
  }
}