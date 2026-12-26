package dev.minegoon.trips;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

/** Stone pick durability budgets for bulk cobble descent and iron ore gathers. */
public final class StonePickaxeGatherPolicy {

    public static final int STONE_PICK_MAX_DURABILITY = 131;
    /** ~two fresh stone picks, or one pick plus headroom for a mined stair leg. */
    public static final int MIN_DESCENT_DURABILITY = 140;
    public static final int REPLACE_AT_REMAINING = 20;
    public static final int IRON_GATHER_MIN_COUNT = 4;

    private StonePickaxeGatherPolicy() {
    }

    public record StonePickState(int stonePickCount, int totalRemainingDurability, int bestRemaining) {
    }

    public static int remainingDurability(ItemStack stack) {
        if (stack == null || stack.getType() != Material.STONE_PICKAXE) {
            return 0;
        }
        int max = stack.getType().getMaxDurability();
        if (max <= 0) {
            return 0;
        }
        int damage = stack.getItemMeta() instanceof Damageable meta ? meta.getDamage() : 0;
        return Math.max(0, max - damage);
    }

    public static StonePickState fromInventory(ItemStack[] storage) {
        int count = 0;
        int total = 0;
        int best = 0;
        for (ItemStack stack : storage) {
            if (stack == null || stack.getType() != Material.STONE_PICKAXE) {
                continue;
            }
            count += stack.getAmount();
            int remain = remainingDurability(stack);
            total += remain * stack.getAmount();
            best = Math.max(best, remain);
        }
        return new StonePickState(count, total, best);
    }

    public static boolean hasIronOrDiamondPick(ItemStack[] storage) {
        for (ItemStack stack : storage) {
            if (stack == null || !Tag.ITEMS_PICKAXES.isTagged(stack.getType())) {
                continue;
            }
            Material type = stack.getType();
            if (type == Material.IRON_PICKAXE || type == Material.DIAMOND_PICKAXE
                || type == Material.NETHERITE_PICKAXE) {
                return true;
            }
        }
        return false;
    }

    public static boolean needsSpareBeforeIronDescent(int gatherCount, StonePickState stone, boolean ironOrDiamondPick) {
        if (ironOrDiamondPick || gatherCount < IRON_GATHER_MIN_COUNT) {
            return false;
        }
        if (stone.stonePickCount() >= 2 && stone.totalRemainingDurability() >= MIN_DESCENT_DURABILITY) {
            return false;
        }
        return stone.stonePickCount() < 1 || stone.totalRemainingDurability() < MIN_DESCENT_DURABILITY;
    }

    public static boolean shouldReplaceDuringGather(StonePickState stone, boolean ironOrDiamondPick) {
        if (ironOrDiamondPick || stone.stonePickCount() > 1) {
            return false;
        }
        return stone.bestRemaining() > 0 && stone.bestRemaining() <= REPLACE_AT_REMAINING;
    }

    public static boolean skipCopperWhenGatheringIron(Material block, boolean ironGather) {
        if (!ironGather) {
            return false;
        }
        return block == Material.COPPER_ORE || block == Material.DEEPSLATE_COPPER_ORE;
    }
}