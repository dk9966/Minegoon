package dev.minegoon.actions;

import dev.minegoon.ItemSet;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** Inventory handling. Main thread only. */
public final class Hands {

    private static final int HOTBAR = 9;
    private Hands() {
    }

    /** How many of each item the helper carries. */
    public static Map<Material, Integer> counts(Player player) {
        Map<Material, Integer> counts = new EnumMap<>(Material.class);
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                counts.merge(stack.getType(), stack.getAmount(), Integer::sum);
            }
        }
        return counts;
    }

    public static int count(Player player, ItemSet items) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && items.contains(stack.getType())) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /** Removes up to {@code amount} matching items and returns how many were taken. */
    public static int remove(Player player, ItemSet items, int amount) {
        return take(player, items, amount).stream().mapToInt(ItemStack::getAmount).sum();
    }

    /** Removes up to {@code amount} matching items and returns them as stacks. */
    public static List<ItemStack> take(Player player, ItemSet items, int amount) {
        PlayerInventory inventory = player.getInventory();
        List<ItemStack> taken = new ArrayList<>();
        int left = amount;
        for (int slot = 0; slot < inventory.getSize() && left > 0; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack == null || !items.contains(stack.getType())) {
                continue;
            }
            int portion = Math.min(left, stack.getAmount());
            taken.add(stack.asQuantity(portion));
            stack.setAmount(stack.getAmount() - portion);
            inventory.setItem(slot, stack.getAmount() == 0 ? null : stack);
            left -= portion;
        }
        return taken;
    }

    /** The material in the set the helper holds most of, or null. */
    public static Material mostOf(Player player, ItemSet items) {
        Material best = null;
        int bestCount = 0;
        for (Material material : items.members()) {
            int count = count(player, ItemSet.of(material));
            if (count > bestCount) {
                best = material;
                bestCount = count;
            }
        }
        return best;
    }

    /**
     * Puts whatever breaks this block fastest into the main hand. Tools that would
     * only lose durability without beating a bare hand (pickaxe on vines, leaves,
     * dirt) are never equipped; a non-damageable stack or empty hand is used instead.
     */
    public static void holdFastestFor(Player player, BlockData block) {
        int bestSlot = fastestBreakSlot(block, player.getInventory().getStorageContents());
        if (bestSlot < 0) {
            holdNonToolHand(player);
            return;
        }
        hold(player, bestSlot);
    }

    /**
     * Inventory slot with the lowest {@link #breakCost} for {@code block}, or -1 when
     * only bare-hand-equivalent choices exist.
     */
    static int fastestBreakSlot(BlockData block, ItemStack[] storage) {
        int bestSlot = -1;
        double best = Double.MAX_VALUE;
        for (int slot = 0; slot < storage.length; slot++) {
            double cost = breakCost(block, storage[slot]);
            if (cost < best || (bestSlot >= 0 && tiesPreferNonTool(block, storage[slot], storage[bestSlot], cost, best))) {
                bestSlot = slot;
                best = cost;
            }
        }
        if (bestSlot < 0 || best >= Double.MAX_VALUE / 2) {
            return -1;
        }
        return bestSlot;
    }

    private static boolean tiesPreferNonTool(BlockData block, ItemStack candidate, ItemStack current, double cost,
                                             double best) {
        if (Math.abs(cost - best) > 1e-9 || current == null) {
            return false;
        }
        return nonDamageable(candidate) && damagesOnBreak(block, current);
    }

  /**
     * A sword is a weapon: it loses two points a block and is what the helper
     * fights with, so it only cuts cobwebs. Any other durability tool is rejected
     * when it is not the preferred tool or does not break faster than a bare hand.
     */
    private static double breakCost(BlockData block, ItemStack stack) {
        ItemStack tool = stack == null ? ItemStack.empty() : stack;
        if (Tag.ITEMS_SWORDS.isTagged(tool.getType()) && block.getMaterial() != Material.COBWEB) {
            return Double.MAX_VALUE;
        }
        if (damagesOnBreak(block, tool)) {
            return Double.MAX_VALUE;
        }
        return Digging.ticks(block, tool);
    }

    /** True when swinging this stack would spend durability without helping on this block. */
    static boolean damagesOnBreak(BlockData block, ItemStack tool) {
        if (tool == null || tool.getType().isAir() || tool.getType().getMaxDurability() <= 0) {
            return false;
        }
        boolean sword = Tag.ITEMS_SWORDS.isTagged(tool.getType()) && block.getMaterial() != Material.COBWEB;
        if (sword) {
            return true;
        }
        if (!block.isPreferredTool(tool)) {
            return true;
        }
        return !toolBreakWorthwhile(block, tool);
    }

    /** Preferred tool that breaks the block faster than a bare hand. */
    static boolean toolBreakWorthwhile(BlockData block, ItemStack tool) {
        if (!block.isPreferredTool(tool)) {
            return false;
        }
        return toolBreakWorthwhileByTicks(Digging.ticks(block, tool), Digging.ticks(block, ItemStack.empty()));
    }

    static boolean toolBreakWorthwhileByTicks(double toolTicks, double bareHandTicks) {
        return toolTicks < bareHandTicks;
    }

    /** @see ToolWear#wastesDurability */
    static boolean wastesDurability(boolean hasDurability, boolean preferred, float destroySpeed) {
        return ToolWear.wastesDurability(hasDurability, false, preferred, destroySpeed);
    }

    /** Preferred-tool and destroy-speed check shared with unit tests. */
    static boolean wearsDurabilityOnBreak(BlockData block, ItemStack tool) {
        return ToolWear.wastesDurability(true, false, block.isPreferredTool(tool),
            block.getDestroySpeed(tool, false));
    }

    private static boolean nonDamageable(ItemStack stack) {
        return stack == null || stack.getType().isAir() || stack.getType().getMaxDurability() <= 0;
    }

    private static void holdNonToolHand(Player player) {
        int slot = firstNonToolSlot(player.getInventory().getStorageContents());
        if (slot >= 0) {
            hold(player, slot);
        }
    }

    /**
     * Prefer a hotbar slot that is not a durability tool; only use main storage when
     * every hotbar slot holds a tool.
     */
    static int firstNonToolSlot(ItemStack[] storage) {
        return firstNonToolSlot(storage.length, slot -> nonDamageable(storage[slot]));
    }

    static int firstNonToolSlot(int length, java.util.function.IntPredicate nonDamageableSlot) {
        for (int slot = 0; slot < HOTBAR && slot < length; slot++) {
            if (nonDamageableSlot.test(slot)) {
                return slot;
            }
        }
        if (hotbarAllDurabilityTools(length, nonDamageableSlot)) {
            for (int slot = HOTBAR; slot < length; slot++) {
                if (nonDamageableSlot.test(slot)) {
                    return slot;
                }
            }
        }
        return -1;
    }

    private static boolean hotbarAllDurabilityTools(int length, java.util.function.IntPredicate nonDamageableSlot) {
        for (int slot = 0; slot < HOTBAR && slot < length; slot++) {
            if (nonDamageableSlot.test(slot)) {
                return false;
            }
        }
        return true;
    }

    /** Puts {@code material} in the main hand. Returns false when the helper has none. */
    public static boolean hold(Player player, Material material) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getStorageContents().length; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack != null && stack.getType() == material) {
                hold(player, slot);
                return true;
            }
        }
        return false;
    }

    public static void hold(Player player, int slot) {
        PlayerInventory inventory = player.getInventory();
        if (slot < HOTBAR) {
            inventory.setHeldItemSlot(slot);
            return;
        }
        int held = inventory.getHeldItemSlot();
        ItemStack fromStorage = inventory.getItem(slot);
        inventory.setItem(slot, inventory.getItem(held));
        inventory.setItem(held, fromStorage);
    }

    /** Copies of everything that could matter for digging speed. */
    public static List<ItemStack> tools(Player player) {
        List<ItemStack> tools = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType().getMaxDurability() > 0) {
                tools.add(stack.clone());
            }
        }
        return tools;
    }

    public static boolean full(Player player) {
        return player.getInventory().firstEmpty() == -1;
    }
}
