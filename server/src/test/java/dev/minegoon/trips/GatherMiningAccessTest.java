package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.Test;

class GatherMiningAccessTest {

  @Test
  void shallowStoneGatherGoalUsesReach() {
    MapReader world = new MapReader();
    world.put(0, 64, 0, Material.STONE);
    world.put(1, 64, 0, Material.AIR);
    world.put(0, 63, 0, Material.STONE);
    world.put(0, 65, 0, Material.AIR);
    Pos stone = new Pos(0, 64, 0);
    assertTrue(Gatherer.shallowStoneGatherGoal(stone).reached(world, new Pos(1, 64, 0)));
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