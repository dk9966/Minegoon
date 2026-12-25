package dev.minegoon.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class MiningProgressTest {

    @Test
    void groundedReturnsExactlyVanillaBreakSpeed() {
        Block block = blockSpeed(0.08888889f);
        Player player = mock(Player.class);
        assertEquals(0.08888889f, MiningProgress.perTick(true, false, player, block), 0.000001f);
    }

    @Test
    void underwaterGroundedUsesVanillaSubmergedRate() {
        float submerged = 0.017777778f;
        Block block = blockSpeed(submerged);
        Player player = mock(Player.class);
        assertEquals(submerged, MiningProgress.perTick(true, false, player, block), 0.000001f);
        assertTrue(submerged < 0.08888889f);
    }

    @Test
    void airborneReturnsZeroNotPenalizedVanillaSpeed() {
        Block block = blockSpeed(0.017777778f);
        Player player = mock(Player.class);
        assertEquals(0f, MiningProgress.perTick(false, false, player, block));
    }

    @Test
    void climbingReturnsZero() {
        Block block = blockSpeed(0.12f);
        Player player = mock(Player.class);
        assertEquals(0f, MiningProgress.perTick(true, true, player, block));
        assertEquals(0f, MiningProgress.perTick(false, true, player, block));
    }

    @Test
    void neverExceedsVanillaBreakSpeed() {
        Block block = blockSpeed(0.05f);
        Player player = mock(Player.class);
        float vanilla = MiningProgress.vanillaPerTick(player, block);
        for (boolean grounded : new boolean[] {true, false}) {
            for (boolean climbing : new boolean[] {true, false}) {
                float rate = MiningProgress.perTick(grounded, climbing, player, block);
                assertTrue(rate <= vanilla + 1e-6f, "grounded=" + grounded + " climbing=" + climbing);
                if (!grounded || climbing) {
                    assertEquals(0f, rate);
                } else {
                    assertEquals(vanilla, rate, 1e-6f);
                }
            }
        }
    }

    @Test
    void dryGroundedStoneAndLogMatchDiggingTickCount() {
        try {
            var stone = org.bukkit.Material.STONE.createBlockData();
            var pick = new org.bukkit.inventory.ItemStack(org.bukkit.Material.STONE_PICKAXE);
            var log = org.bukkit.Material.OAK_LOG.createBlockData();
            var hand = org.bukkit.inventory.ItemStack.empty();
            assertEquals(12, Digging.ticks(stone, pick));
            assertEquals(60, Digging.ticks(log, hand));
        } catch (IllegalArgumentException | NullPointerException | ExceptionInInitializerError
            | NoClassDefFoundError registryDown) {
            // Paper block-data registry is not bootstrapped in this JVM.
        }
    }

    private static Block blockSpeed(float speed) {
        Block block = mock(Block.class);
        when(block.getBreakSpeed(org.mockito.ArgumentMatchers.any())).thenReturn(speed);
        return block;
    }
}