package dev.minegoon.actions;

import dev.minegoon.spawn.FakePlayer;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Vanilla destroy progress per game tick for {@link Miner}. */
public final class MiningProgress {

    private static final float TICKS_TO_BREAK = 30f;
    private static final float WRONG_TOOL_TICKS = 100f;

    private MiningProgress() {
    }

    /**
     * Progress added in one server tick while mining. Returns zero when the body is
     * airborne or climbing so {@link Miner} waits for stable footing instead of paying
     * the 5× vanilla penalty.
     */
    public static float perTick(Player player, Block block) {
        if (!FakePlayer.grounded(player) || FakePlayer.climbing(player)) {
            return 0f;
        }
        float hardness = block.getType().getHardness();
        if (hardness < 0) {
            return 0f;
        }
        if (hardness == 0) {
            return 1f;
        }
        ItemStack tool = player.getInventory().getItemInMainHand();
        var data = block.getBlockData();
        boolean harvests = !data.requiresCorrectToolForDrops() || data.isPreferredTool(tool);
        float destroy = data.getDestroySpeed(tool, true);
        return destroy / hardness / (harvests ? TICKS_TO_BREAK : WRONG_TOOL_TICKS);
    }

    /** Matches {@link Digging#ticks} for a grounded player at full speed. */
    public static double expectedTicksGrounded(Block block, ItemStack tool) {
        float perTick = perTickGrounded(block, tool);
        if (perTick <= 0) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.ceil(1 / perTick);
    }

    static float perTickGrounded(Block block, ItemStack tool) {
        return perTickGrounded(block.getBlockData(), tool);
    }

    static float perTickGrounded(org.bukkit.block.data.BlockData data, ItemStack tool) {
        float hardness = data.getMaterial().getHardness();
        if (hardness <= 0) {
            return 1f;
        }
        boolean harvests = !data.requiresCorrectToolForDrops() || data.isPreferredTool(tool);
        float destroy = data.getDestroySpeed(tool, true);
        return destroy / hardness / (harvests ? TICKS_TO_BREAK : WRONG_TOOL_TICKS);
    }
}