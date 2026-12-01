package dev.minegoon.trips;

import dev.minegoon.MainThread;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.spawn.Helper;
import dev.minegoon.world.Blocks;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

/**
 * The rules trips check between moves. What cannot wait for a model is done
 * on the spot: anything attacking is run from or fought (see
 * {@link Fighter#defend}), and low health is waited out while eating. What is
 * a choice ends the trip as {@link Stopped}, with the reason, for the model to
 * decide: hungry with nothing to eat, a full inventory, the last tool for the
 * job about to break, and night falling on a helper in the open without armor.
 */
public final class Retreat implements Checkpoint {

    private static final double LOW_HEALTH = 10;
    private static final double HEALED = 16;
    private static final int REGENERATES_AT = 18;
    private static final int HEAL_SECONDS = 90;
    private static final int HUNGRY = 6;
    private static final int BITE_TICKS = 40;
    private static final double WORN = 0.05;

    /** A trip ended for something the model should choose about. */
    public static final class Stopped extends RuntimeException {
        public Stopped(String message) {
            super(message);
        }
    }

    private final MainThread main;
    private final Helper helper;
    private final Fighter fighter;
    /** Night in the open was already reported tonight, so a trip the model sends out anyway carries on. */
    private volatile boolean nightReported;

    public Retreat(MainThread main, Helper helper, Fighter fighter) {
        this.main = main;
        this.helper = helper;
        this.fighter = fighter;
    }

    @Override
    public void check() {
        steady(false);
    }

    /** Hunger does not end this trip. Used while the helper waits out the night. */
    public Checkpoint ignoringHunger() {
        return () -> steady(true);
    }

    /** Fights and heals, but stops for nothing: on the way home, and while the model thinks. */
    public Checkpoint homeward() {
        return () -> {
            fighter.defend();
            heal(true);
        };
    }

    /** One tick of standing guard while the helper waits on the model: fights off what attacks, and heals. */
    public void standGuard() {
        if (main.call(() -> helper.online() && !helper.player().isDead())) {
            fighter.defend();
            heal(true);
        }
        main.sleep(1);
    }

    /**
     * Also stops when every tool that passes {@code needed} is about to break, or
     * the last one broke. A worn tool's last uses still go on targets already in
     * sight. Work that needs no tool, such as logs, never stops for one.
     */
    public Checkpoint guarding(Predicate<ItemStack> needed, BooleanSupplier targetInSight) {
        return new Checkpoint() {
            private boolean hadTool;

            @Override
            public void check() {
                steady(false);
                Tools tools = main.call(() -> tools(helper.player(), needed));
                hadTool |= tools != Tools.NONE;
                if (tools == Tools.NONE && hadTool) {
                    throw new Stopped("my last tool for this broke");
                }
                if (tools == Tools.WORN && !targetInSight.getAsBoolean()) {
                    throw new Stopped("my last tool for this is about to break");
                }
            }
        };
    }

    /** Eats what it holds until health can come back. Returns how many bites it took. */
    public int eat() {
        if (main.call(() -> !Food.any(helper.player()))) {
            throw new ActionFailed("I have nothing to eat");
        }
        int bites = 0;
        while (main.call(() -> {
            Player player = helper.player();
            return player.getFoodLevel() < REGENERATES_AT && Food.any(player) && Reflexes.eat(player, REGENERATES_AT);
        })) {
            bites++;
            main.sleep(BITE_TICKS);
        }
        return bites;
    }

    private void steady(boolean hungerIsFine) {
        fighter.defend();
        heal(hungerIsFine);
        if (!hungerIsFine && main.call(this::starving)) {
            throw new Stopped("I'm hungry and have nothing to eat");
        }
        if (!hungerIsFine && main.call(this::exposed)) {
            nightReported = true;
            throw new Stopped("it's getting dark, I'm under the open sky, and I have no armor");
        }
        if (main.call(this::full)) {
            throw new Stopped("my inventory is full");
        }
    }

    /** Waits for health to come back, fighting off anything that comes and eating to keep it coming. */
    private void heal(boolean hungerIsFine) {
        if (main.call(() -> health() >= LOW_HEALTH)) {
            return;
        }
        if (hungerIsFine && main.call(this::cannotMend)) {
            return;
        }
        helper.say("I'm hurt, so I'll stop and heal.");
        for (int second = 0; second < HEAL_SECONDS; second++) {
            main.run(this::digOut);
            fighter.defend();
            switch (main.call(this::mend)) {
                case HEALED -> {
                    return;
                }
                case STARVING -> {
                    if (!hungerIsFine) {
                        throw new Stopped("I'm hurt and have nothing to eat");
                    }
                    return;
                }
                case HEALING -> {
                }
            }
            main.sleep(20);
        }
    }

    private enum Mend { HEALED, HEALING, STARVING }

    /** A body left inside a block keeps taking damage until that block is gone. */
    private void digOut() {
        Player player = helper.player();
        if (player == null || player.isDead()) {
            return;
        }
        Block feet = player.getLocation().getBlock();
        for (Block block : new Block[] {feet.getRelative(0, 1, 0), feet}) {
            if (!Blocks.passable(block.getType())) {
                player.breakBlock(block);
            }
        }
    }

    /** Health only comes back on a nearly full food bar, so keep eating while waiting. */
    private Mend mend() {
        Player player = helper.player();
        if (player == null || player.isDead() || player.getHealth() >= HEALED) {
            return Mend.HEALED;
        }
        boolean fed = Reflexes.eat(player, 20) || player.getFoodLevel() >= REGENERATES_AT;
        return fed ? Mend.HEALING : Mend.STARVING;
    }

    /** Nothing to eat and too hungry to heal on its own, so waiting brings no health back. */
    private boolean cannotMend() {
        Player player = helper.player();
        return player != null && !player.isDead() && player.getFoodLevel() < REGENERATES_AT && !Food.any(player);
    }

    private double health() {
        Player player = helper.player();
        return player == null || player.isDead() ? Double.MAX_VALUE : player.getHealth();
    }

    /**
     * Night under the open sky with no armor, not yet reported tonight. Out
     * there mobs spawn on every dark patch of ground and come from all sides,
     * more than a bare body outlasts.
     */
    private boolean exposed() {
        Player player = helper.player();
        if (player == null || player.isDead() || !Sleeper.nightNow(player)) {
            nightReported = false;
            return false;
        }
        AttributeInstance armor = player.getAttribute(Attribute.ARMOR);
        return !nightReported && (armor == null || armor.getValue() < 1)
            && player.getEyeLocation().getBlock().getLightFromSky() > 0;
    }

    private boolean starving() {
        Player player = helper.player();
        return player != null && !player.isDead() && player.getFoodLevel() <= HUNGRY && !Food.any(player);
    }

    private boolean full() {
        Player player = helper.player();
        return player != null && !player.isDead() && player.getInventory().firstEmpty() == -1;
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
