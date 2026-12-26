package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class SuffocationMiningProgressTest {

    @Test
    void accumulatesVanillaProgressBeforeBreak() {
        Player player = mock(Player.class);
        Block block = mock(Block.class);
        when(block.getBreakSpeed(player)).thenReturn(0.25f);
        when(block.getX()).thenReturn(1);
        when(block.getY()).thenReturn(64);
        when(block.getZ()).thenReturn(2);
        org.bukkit.World world = mock(org.bukkit.World.class);
        when(block.getWorld()).thenReturn(world);

        SuffocationMiningProgress dig = new SuffocationMiningProgress();
        assertFalse(dig.readyToBreak(player, block));
        assertFalse(dig.readyToBreak(player, block));
        assertFalse(dig.readyToBreak(player, block));
        assertTrue(dig.readyToBreak(player, block));
    }

    @Test
    void resetsProgressWhenTargetChanges() {
        Player player = mock(Player.class);
        Block a = mock(Block.class);
        Block b = mock(Block.class);
        when(a.getBreakSpeed(any())).thenReturn(0.5f);
        when(b.getBreakSpeed(any())).thenReturn(0.5f);
        when(a.getX()).thenReturn(0);
        when(a.getY()).thenReturn(64);
        when(a.getZ()).thenReturn(0);
        when(b.getX()).thenReturn(1);
        when(b.getY()).thenReturn(64);
        when(b.getZ()).thenReturn(0);
        org.bukkit.World world = mock(org.bukkit.World.class);
        when(a.getWorld()).thenReturn(world);
        when(b.getWorld()).thenReturn(world);

        SuffocationMiningProgress dig = new SuffocationMiningProgress();
        assertFalse(dig.readyToBreak(player, a));
        assertTrue(dig.readyToBreak(player, a));
        assertFalse(dig.readyToBreak(player, b));
        assertTrue(dig.readyToBreak(player, b));
    }
}