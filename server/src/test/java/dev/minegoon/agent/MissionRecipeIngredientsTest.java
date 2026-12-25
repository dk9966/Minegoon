package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.ItemSet;
import dev.minegoon.planner.Cookbook;
import java.util.List;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class MissionRecipeIngredientsTest {

  private static final Cookbook COOKBOOK = Cookbook.forUnitTests();

  @Test
  void ironIngotBatchAllowedForKitMissionTargets() {
    List<ItemSet> kit = List.of(
        ItemSet.of(Material.IRON_PICKAXE),
        ItemSet.of(Material.SHIELD),
        ItemSet.of(Material.WATER_BUCKET),
        ItemSet.of(Material.IRON_SWORD));
    ItemSet ironIngots = ItemSet.of(Material.IRON_INGOT);
    assertTrue(MissionRecipeIngredients.allowed(ironIngots, kit, COOKBOOK));
  }

  @Test
  void unrelatedOreStillBlocked() {
    List<ItemSet> kit = List.of(ItemSet.of(Material.IRON_PICKAXE));
    assertFalse(MissionRecipeIngredients.allowed(ItemSet.of(Material.DIAMOND), kit, COOKBOOK));
  }
}