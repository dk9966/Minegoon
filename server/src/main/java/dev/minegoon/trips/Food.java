package dev.minegoon.trips;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.FoodProperties;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Food the helper is willing to eat. */
public final class Food {

    private static final Set<Material> REFUSED = EnumSet.of(
        Material.ROTTEN_FLESH, Material.SPIDER_EYE, Material.POISONOUS_POTATO, Material.PUFFERFISH,
        Material.CHORUS_FRUIT, Material.SUSPICIOUS_STEW, Material.GOLDEN_APPLE, Material.ENCHANTED_GOLDEN_APPLE);

    private static final Set<Material> COOKED_FIRST = EnumSet.of(
        Material.COOKED_BEEF, Material.COOKED_PORKCHOP, Material.COOKED_MUTTON, Material.COOKED_CHICKEN,
        Material.COOKED_SALMON, Material.COOKED_COD, Material.COOKED_RABBIT, Material.BREAD, Material.BAKED_POTATO);

    private Food() {
    }

    public static boolean edible(Material material) {
        return material.isEdible() && !REFUSED.contains(material);
    }

    /** Slot of the best food carried, cooked first, or -1. */
    static int bestSlot(Player player) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        int fallback = -1;
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || !edible(stack.getType())) {
                continue;
            }
            if (COOKED_FIRST.contains(stack.getType())) {
                return slot;
            }
            if (fallback < 0) {
                fallback = slot;
            }
        }
        return fallback;
    }

    static boolean any(Player player) {
        return bestSlot(player) >= 0 || edible(player.getInventory().getItemInOffHand().getType());
    }

    /** The food bar points in everything the helper is willing to eat. */
    static int carried(Player player) {
        int points = nutrition(player.getInventory().getItemInOffHand());
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            points += nutrition(stack);
        }
        return points;
    }

    /** The food bar points the next bite gives: what is in the off hand, or else the best food carried. 0 for none. */
    static int bite(Player player) {
        ItemStack offHand = player.getInventory().getItemInOffHand();
        if (edible(offHand.getType())) {
            return nutrition(offHand) / offHand.getAmount();
        }
        int slot = bestSlot(player);
        ItemStack best = slot < 0 ? null : player.getInventory().getItem(slot);
        return best == null ? 0 : nutrition(best) / best.getAmount();
    }

    private static int nutrition(ItemStack stack) {
        if (stack == null || !edible(stack.getType())) {
            return 0;
        }
        FoodProperties food = stack.getData(DataComponentTypes.FOOD);
        return food == null ? 0 : food.nutrition() * stack.getAmount();
    }
}
