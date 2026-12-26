package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.trips.GatherReach;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class MiningReachTest {

  @Test
  void gatherReachRequiresEyeToBlockCenterDistance() {
    Pos feet = new Pos(0, 64, 0);
    Pos block = new Pos(5, 69, 0);
    assertFalse(MiningReach.eyeToCenterWithinReach(feet, block));
    assertFalse(MiningReach.canMine(new MapReader(), feet, block));
  }

  @Test
  void miningReachAllowsFiveBlockCenterDistance() {
    Pos feet = new Pos(0, 64, 0);
    Pos within = new Pos(4, 64, 0);
    assertTrue(MiningReach.eyeToCenterWithinReach(feet, within));
  }

  @Test
  void gatherBurstReachTighterThanMiningReach() {
    Pos feet = new Pos(0, 64, 0);
    Pos edge = new Pos(3, 64, 0);
    Pos barely = new Pos(4, 64, 0);
    Pos beyond = new Pos(5, 64, 0);
    assertTrue(MiningReach.gatherBurstReach(feet, edge));
    assertFalse(MiningReach.gatherBurstReach(feet, barely));
    assertFalse(MiningReach.gatherBurstReach(feet, beyond));
  }

  @Test
  void adjacentExposedStoneWithinEyeReachIsMinable() {
    MapReader world = new MapReader();
    for (int dx = -2; dx <= 0; dx++) {
      for (int dy = 60; dy <= 63; dy++) {
        for (int dz = -2; dz <= 0; dz++) {
          world.put(-88 + dx, dy, -73 + dz, Material.AIR);
        }
      }
    }
    world.put(-87, 61, -73, Material.STONE);
    Pos feet = new Pos(-88, 60, -73);
    Pos stone = new Pos(-87, 61, -73);
    assertTrue(MiningReach.canMine(world, feet, stone));
    assertTrue(GatherReach.canMineFromFeet(world, feet, stone));
  }

  private static final class MapReader implements BlockReader {
    private final Map<String, Material> blocks = new HashMap<>();

    void put(int x, int y, int z, Material type) {
      blocks.put(x + "," + y + "," + z, type);
    }

    @Override
    public String world() {
      return "test";
    }

    @Override
    public Material type(int x, int y, int z) {
      return blocks.getOrDefault(x + "," + y + "," + z, Material.AIR);
    }

    @Override
    public BlockData data(int x, int y, int z) {
      return null;
    }
  }
}