package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.spawn.Helper;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;

/**
 * The rules trips check between moves. Most trouble is handled on the spot:
 * anything attacking is run from (see {@link Fighter#defend}), and a full
 * inventory drops its junk. What needs other work first is thrown as
 * {@link Needed}: no food left with health unable to come back, no room even
 * after dropping junk, or the last tool for the job about to break.
 */
public final class Retreat implements Checkpoint {

    private static final int MEND_SECONDS = 90;
    private static final double WORN = 0.05;
    private static final int NEVER = 32767;
    private static final Set<Material> JUNK = EnumSet.of(
        Material.DIRT, Material.GRAVEL, Material.GRANITE, Material.DIORITE, Material.ANDESITE, Material.TUFF,
        Material.CALCITE, Material.DRIPSTONE_BLOCK, Material.POINTED_DRIPSTONE, Material.NETHERRACK,
        Material.COBBLESTONE, Material.COBBLED_DEEPSLATE,
        Material.ROTTEN_FLESH, Material.POISONOUS_POTATO, Material.SPIDER_EYE);

    public enum Reason { HUNGRY, FULL, TOOL }

    public static final class Needed extends RuntimeException {
        private final Reason reason;

        public Needed(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    /** A tool someone may hand over, and when to stop waiting for it and make one instead. */
    public record Due(ItemSet tool, Instant by) {
    }

    private final MainThread main;
    private final Helper helper;
    private final Fighter fighter;
    private volatile Set<Material> keep = Set.of();
    private volatile boolean spendingLastTool;
    private volatile Due due;

    public Retreat(MainThread main, Helper helper, Fighter fighter) {
        this.main = main;
        this.helper = helper;
        this.fighter = fighter;
    }

    /** Items the current work needs, so they are never dropped as junk. */
    public void keep(Set<Material> items) {
        keep = Set.copyOf(items);
    }

    @Override
    public void check() {
        steady(false);
    }

    /** Hunger does not end this trip. Used while the helper is out getting food. */
    public Checkpoint ignoringHunger() {
        return () -> steady(true);
    }

    /** Fights, but needs nothing: on the way home the trip is over. */
    public Checkpoint homeward() {
        return fighter::defend;
    }

    /** While a replacement is being made, the worn tool may be used to the end to make it. */
    public void spendLastTool(boolean spending) {
        spendingLastTool = spending;
    }

    /** Gathering stops once {@code due} runs out with the tool still not held. Null waits for nothing. */
    public void await(Due due) {
        this.due = due;
    }

    /**
     * Also stops when every tool that passes {@code needed} is about to break, or
     * the last one broke. A worn tool's last uses still go on targets already in
     * sight; it is replaced when there are none left to spend them on. Work that
     * needs no tool, such as logs, never stops for one, but does stop when a
     * tool it waited for has not come.
     */
    public Checkpoint guarding(Predicate<ItemStack> needed, BooleanSupplier targetInSight) {
        return new Checkpoint() {
            private boolean hadTool;

            @Override
            public void check() {
                steady(false);
                Due waiting = due;
                if (waiting != null && Instant.now().isAfter(waiting.by())
                    && main.call(() -> Hands.count(helper.player(), waiting.tool())) == 0) {
                    throw new Needed(Reason.TOOL, "no " + waiting.tool().name() + " came");
                }
                if (spendingLastTool) {
                    return;
                }
                Tools tools = main.call(() -> tools(helper.player(), needed));
                hadTool |= tools != Tools.NONE;
                if (tools == Tools.NONE && hadTool || tools == Tools.WORN && !targetInSight.getAsBoolean()) {
                    throw new Needed(Reason.TOOL, "my last tool for this is about to break");
                }
            }
        };
    }

    /** True when hunger is dangerous and the worker should stop for food. */
    public boolean needsMeal() {
        return main.call(() -> {
            Player player = helper.player();
            return player != null && !player.isDead() && Vitals.of(player).hungerDangerous();
        });
    }

    /**
     * Stays put until health is full, running from anything that comes while
     * the reflexes eat to keep it coming. False when it stopped coming back.
     */
    public boolean mend() {
        for (int second = 0; second < MEND_SECONDS; second++) {
            fighter.defend();
            Vitals vitals = main.call(() -> {
                Player player = helper.player();
                return player == null || player.isDead() ? null : Vitals.of(player);
            });
            if (vitals == null || vitals.starving()) {
                return false;
            }
            if (!vitals.hurt()) {
                return true;
            }
            main.sleep(20);
        }
        return false;
    }

    /**
     * When every tool that passes {@code needed} is nearly broken, the material
     * of the best one, so a replacement can be crafted. Null if any of them is fine,
     * or if the helper has none.
     */
    public Material wornTool(Predicate<ItemStack> needed) {
        return main.call(() -> {
            Player player = helper.player();
            if (player == null) {
                return null;
            }
            Material best = null;
            boolean healthy = false;
            for (ItemStack stack : player.getInventory().getStorageContents()) {
                if (stack == null || !needed.test(stack)) {
                    continue;
                }
                if (!worn(stack)) {
                    healthy = true;
                } else if (best == null || stack.getType().getMaxDurability() > best.getMaxDurability()) {
                    best = stack.getType();
                }
            }
            return healthy ? null : best;
        });
    }

    private void steady(boolean hungerIsFine) {
        fighter.defend();
        if (!hungerIsFine && main.call(this::hungerDangerous)) {
            throw new Needed(Reason.HUNGRY, "I ran out of food");
        }
        if (main.call(this::stillFull)) {
            throw new Needed(Reason.FULL, "my inventory is full of things I need");
        }
    }

    private boolean hungerDangerous() {
        Player player = helper.player();
        return player != null && !player.isDead() && Vitals.of(player).hungerDangerous();
    }

    /** Drops junk when the inventory is full. True when that did not free a slot. */
    private boolean stillFull() {
        Player player = helper.player();
        if (player == null || player.isDead() || player.getInventory().firstEmpty() != -1) {
            return false;
        }
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getStorageContents().length; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack != null && JUNK.contains(stack.getType()) && !keep.contains(stack.getType())) {
                inventory.setItem(slot, null);
                Item dropped = player.getWorld().dropItem(player.getEyeLocation(), stack);
                dropped.setPickupDelay(NEVER);
            }
        }
        return inventory.firstEmpty() == -1;
    }

    /** No tool that passes {@code needed} is in good shape: they are all worn, or there are none. */
    private enum Tools { HEALTHY, WORN, NONE }

    private static Tools tools(Player player, Predicate<ItemStack> needed) {
        Tools held = Tools.NONE;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && needed.test(stack)) {
                if (!worn(stack)) {
                    return Tools.HEALTHY;
                }
                held = Tools.WORN;
            }
        }
        return held;
    }

    private static boolean worn(ItemStack stack) {
        int max = stack.getType().getMaxDurability();
        int damage = stack.getItemMeta() instanceof Damageable meta ? meta.getDamage() : 0;
        return max > 0 && max - damage <= max * WORN;
    }
}
