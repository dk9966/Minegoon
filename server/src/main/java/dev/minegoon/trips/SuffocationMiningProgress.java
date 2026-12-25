package dev.minegoon.trips;

import dev.minegoon.actions.MiningProgress;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Accumulates vanilla break progress until {@link org.bukkit.entity.Player#breakBlock} is allowed. */
final class SuffocationMiningProgress {

    private Block target;
    private float progress;

    boolean readyToBreak(Player player, Block block) {
        if (block == null) {
            reset();
            return false;
        }
        if (target == null || !sameBlock(target, block)) {
            target = block;
            progress = 0f;
        }
        progress += MiningProgress.vanillaPerTick(player, block);
        return progress >= 1f;
    }

    void reset() {
        target = null;
        progress = 0f;
    }

    private static boolean sameBlock(Block a, Block b) {
        return a.getX() == b.getX() && a.getY() == b.getY() && a.getZ() == b.getZ()
            && a.getWorld().equals(b.getWorld());
    }
}