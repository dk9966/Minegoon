package dev.minegoon.actions;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;

/** Places item stacks without losing non-stackable overflow. Main thread only. */
public final class InventoryStacks {

    private InventoryStacks() {
    }

    /**
     * Puts {@code stack} starting at {@code slot}, spreading into later slots when
     * {@code stack.getAmount()} exceeds the item max stack size.
     */
    public static void placeSpreading(PlayerInventory inventory, int slot, ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            inventory.setItem(slot, null);
            return;
        }
        placeSpreading(wrap(inventory), slot, stack);
    }

    /** Units placed into empty slots; overflow beyond inventory size is dropped from the count. */
    public static int placeUnitsSpreading(PlayerInventory inventory, int preferredSlot, Material material, int count,
                                          int damage) {
        return placeUnitsSpreading(wrap(inventory), preferredSlot, material, count, damage);
    }

    static void placeSpreading(Slots inventory, int slot, ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            inventory.set(slot, null);
            return;
        }
        int damage = stack.getItemMeta() instanceof Damageable damageable ? damageable.getDamage() : 0;
        placeUnitsSpreading(inventory, slot, stack.getType(), stack.getAmount(), damage);
    }

    static int placeUnitsSpreading(Slots inventory, int preferredSlot, Material material, int count, int damage) {
        if (material.isAir() || count <= 0) {
            return 0;
        }
        ItemStack one = new ItemStack(material, 1);
        if (damage > 0 && one.getItemMeta() instanceof Damageable damageable) {
            damageable.setDamage(damage);
            one.setItemMeta(damageable);
        }
        int max = material.getMaxStackSize();
        int left = count;
        int placed = 0;
        for (int slot = preferredSlot; slot < inventory.size() && left > 0; slot++) {
            ItemStack existing = inventory.get(slot);
            if (existing != null && !existing.getType().isAir()) {
                continue;
            }
            int portion = Math.min(left, max);
            ItemStack stack = one.clone();
            stack.setAmount(portion);
            inventory.set(slot, stack);
            left -= portion;
            placed += portion;
        }
        return placed;
    }

    private static Slots wrap(PlayerInventory inventory) {
        return new Slots() {
            @Override
            public int size() {
                return inventory.getSize();
            }

            @Override
            public ItemStack get(int slot) {
                return inventory.getItem(slot);
            }

            @Override
            public void set(int slot, ItemStack stack) {
                inventory.setItem(slot, stack);
            }
        };
    }

  /** How many inventory slots {@code count} units need when max stack size is {@code maxStackSize}. */
    static int spreadSlotCount(int count, int maxStackSize) {
        if (count <= 0 || maxStackSize <= 0) {
            return 0;
        }
        int slots = 0;
        int left = count;
        while (left > 0) {
            left -= Math.min(left, maxStackSize);
            slots++;
        }
        return slots;
    }

    interface Slots {
        int size();

        ItemStack get(int slot);

        void set(int slot, ItemStack stack);
    }

    public static List<ItemStack> pickaxesInInventory(PlayerInventory inventory) {
        List<ItemStack> picks = new ArrayList<>();
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && !stack.getType().isAir()
                && org.bukkit.Tag.ITEMS_PICKAXES.isTagged(stack.getType())) {
                picks.add(stack);
            }
        }
        return picks;
    }
}