package dev.minegoon.trips;

import dev.minegoon.actions.Body;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

/** Pickaxe durability and mined-stone counts for depth-descent stair legs. */
public final class DepthDescentPickLog {

    private static final Set<Material> MINED_STONE = EnumSet.of(Material.COBBLESTONE, Material.COBBLED_DEEPSLATE,
        Material.STONE, Material.DEEPSLATE, Material.ANDESITE, Material.DIORITE, Material.GRANITE, Material.TUFF);

    private DepthDescentPickLog() {
    }

    public static String summary(Body body) {
        return body.main().call(() -> format(body.player()));
    }

    private static String format(Player player) {
        int picks = 0;
        int durability = 0;
        int minedHeld = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            if (Tag.ITEMS_PICKAXES.isTagged(stack.getType())) {
                picks++;
                durability += remainingDurability(stack);
            } else if (MINED_STONE.contains(stack.getType())) {
                minedHeld += stack.getAmount();
            }
        }
        return "picks=" + picks + " dur=" + durability + " mined=" + minedHeld;
    }

    private static int remainingDurability(ItemStack stack) {
        int max = stack.getType().getMaxDurability();
        if (max <= 0) {
            return 0;
        }
        if (stack.getItemMeta() instanceof Damageable damageable) {
            return Math.max(0, max - damageable.getDamage());
        }
        return max;
    }
}