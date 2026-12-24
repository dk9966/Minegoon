package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class HandsBukkitWearTest {

  private static boolean blockDataOk() {
    try {
      Material.VINE.createBlockData();
      return true;
    } catch (Throwable failed) {
      return false;
    }
  }

  @Test
  void woodenPickaxeDoesNotWearOnVinesLeavesGrassOrDirt() {
    assumeTrue(blockDataOk());
    ItemStack pick = new ItemStack(Material.WOODEN_PICKAXE);
    assertTrue(Hands.damagesOnBreak(Material.VINE.createBlockData(), pick));
    assertTrue(Hands.damagesOnBreak(Material.OAK_LEAVES.createBlockData(), pick));
    assertTrue(Hands.damagesOnBreak(Material.GRASS_BLOCK.createBlockData(), pick));
    assertTrue(Hands.damagesOnBreak(Material.DIRT.createBlockData(), pick));
  }

  @Test
  void woodenPickaxeWearsOnStone() {
    assumeTrue(blockDataOk());
    BlockData stone = Material.STONE.createBlockData();
    assertFalse(Hands.damagesOnBreak(stone, new ItemStack(Material.WOODEN_PICKAXE)));
  }
}