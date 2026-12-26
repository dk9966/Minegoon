package dev.minegoon.actions;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Vanilla destroy progress per game tick for {@link Miner}. */
public final class MiningProgress {

    private MiningProgress() {
    }

    /**
     * Exactly {@link Block#getBreakSpeed(Player)}: underwater, fatigue, airborne/climbing
     * penalties, tools, and attributes — never faster than vanilla.
     */
    public static float perTick(Player player, Block block) {
        return vanillaPerTick(player, block);
    }

    /**
     * Same as {@link #perTick(Player, Block)}; stance flags are ignored so climbing bodies
     * can break vines and foliage at vanilla speed (unit tests).
     */
    static float perTick(boolean grounded, boolean climbing, Player player, Block block) {
        return vanillaPerTick(player, block);
    }

    /**
     * Paper's break speed for this block and player (prepare checks and suffocation reflex).
     */
    public static float vanillaPerTick(Player player, Block block) {
        float speed = block.getBreakSpeed(player);
        return speed < 0 ? 0f : speed;
    }
}