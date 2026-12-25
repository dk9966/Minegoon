package dev.minegoon.actions;

import dev.minegoon.spawn.FakePlayer;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Vanilla destroy progress per game tick for {@link Miner}. */
public final class MiningProgress {

    private MiningProgress() {
    }

    /**
     * Progress added in one server tick while mining. Returns zero when the body is
     * airborne or climbing so {@link Miner} waits for stable footing instead of paying
     * the 5× vanilla penalty. When grounded, this is exactly {@link Block#getBreakSpeed(Player)}.
     */
    public static float perTick(Player player, Block block) {
        return perTick(FakePlayer.grounded(player), FakePlayer.climbing(player), player, block);
    }

    /**
     * Same as {@link #perTick(Player, Block)} with explicit stance (unit tests and stance wait).
     */
    static float perTick(boolean grounded, boolean climbing, Player player, Block block) {
        if (!grounded || climbing) {
            return 0f;
        }
        return vanillaPerTick(player, block);
    }

    /**
     * Paper's break speed for this block and player (underwater, fatigue, haste, tools, etc.).
     * Used at prepare time so gravel is not refused just because the body is briefly airborne.
     */
    static float vanillaPerTick(Player player, Block block) {
        float speed = block.getBreakSpeed(player);
        return speed < 0 ? 0f : speed;
    }
}