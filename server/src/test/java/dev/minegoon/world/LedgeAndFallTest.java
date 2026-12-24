package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.path.CaveSafety;
import org.junit.jupiter.api.Test;

class LedgeAndFallTest {

  @Test
  void goalNearAtFeetIsAlreadyReached() {
    Pos at = new Pos(-51, -1, 43);
    assertTrue(Goal.near(at, 2.5).reached(new EmptyReader(), at));
  }

  /** Mover/LedgeGuard and path execution share the same drop depth threshold. */
  @Test
  void steepDropThresholdMatchesCaveSafetyGuard() {
    assertEquals(3, CaveSafety.GUARD_DROP);
  }

  private static final class EmptyReader implements BlockReader {
    @Override
    public String world() {
      return "test";
    }

    @Override
    public org.bukkit.Material type(int x, int y, int z) {
      return org.bukkit.Material.AIR;
    }

    @Override
    public org.bukkit.block.data.BlockData data(int x, int y, int z) {
      return null;
    }
  }
}