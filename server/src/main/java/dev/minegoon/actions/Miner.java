package dev.minegoon.actions;

import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.trips.Fighter;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.FallProbe;
import dev.minegoon.world.MiningReach;
import dev.minegoon.world.Pos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Breaks one block the way a player does: in reach, with the best tool, taking the real time. */
public final class Miner {

    private static final int GIVE_UP_TICKS = 20 * 60;
    /** Bare-hand gravel is ~18 ticks; this caps floating/refilling stalls without blocking normal breaks. */
    private static final int GRAVEL_GIVE_UP_TICKS = 60;
    /** If destroy progress stays at zero this long, bail with a diagnostic instead of a full minute wait. */
    static final int ZERO_PROGRESS_TICKS = 30;
    /** Brief wait while falling or jumping before stone-like breaks; not used on vines or leaves. */
    static final int LANDING_WAIT_TICKS = 12;
    /** Same as path planning: falls longer than this are not dug into on purpose. */
    private static final int SAFE_FALL = 3;

    private final Body body;

    public Miner(Body body) {
        this.body = body;
    }

    public Receipt mine(Pos pos) {
        return mine(pos, false, false);
    }

    public Receipt mine(Pos pos, boolean throughWater) {
        return mine(pos, throughWater, false);
    }

    /**
     * {@code throughWater} is for digging the block over a head that is already
     * under water. The water beside that block is the water the body is in, so
     * it is not a new flood. Lava still stops the break.
     * {@code allowAdjacentWater} allows shallow surface water beside tillable blocks when opening a farm hole.
     */
    public Receipt mine(Pos pos, boolean throughWater, boolean allowAdjacentWater) {
        return mine(pos, throughWater, allowAdjacentWater, Checkpoint.NONE);
    }

    public Receipt mine(Pos pos, boolean throughWater, boolean allowAdjacentWater, Checkpoint checkpoint) {
        String action = "mine " + pos;
        Material target;
        try {
            target = body.main().call(() -> prepare(pos, throughWater, allowAdjacentWater));
        } catch (ActionFailed refused) {
            return Receipt.refused(action, refused.getMessage());
        }
        if (target == null) {
            return Receipt.confirmed(action, "already clear");
        }
        int giveUpTicks = target == Material.GRAVEL ? GRAVEL_GIVE_UP_TICKS : GIVE_UP_TICKS;
        waitForMiningStance(pos, target, checkpoint);
        double progress = 0;
        int ticks = 0;
        int stalledTicks = 0;
        while (progress < 1) {
            checkpoint.check();
            double shown = progress;
            int tick = ticks;
            float speed = body.main().tick(() -> hit(pos, target, shown, tick));
            if (speed < 0) {
                return Receipt.refused(action, "the block changed while mining");
            }
            if (speed <= 0) {
                stalledTicks++;
                if (stalledTicks > ZERO_PROGRESS_TICKS) {
                    String why = body.main().call(() -> zeroProgressReason(pos, target));
                    return Receipt.refused(action, why);
                }
                continue;
            }
            stalledTicks = 0;
            progress += speed;
            ticks++;
            if (ticks > giveUpTicks) {
                String detail = giveUpTicks < GIVE_UP_TICKS
                    ? "gave up on " + target.getKey().value() + " without the right tool"
                    : "gave up after a minute on " + target.getKey().value();
                return Receipt.refused(action, detail);
            }
        }
        boolean cleared = body.main().call(() -> finish(pos));
        return cleared
            ? Receipt.confirmed(action, "broke " + target.getKey().value() + " in " + ticks + " ticks")
            : Receipt.refused(action, "the break of " + target.getKey().value() + " was cancelled");
    }

    /** Returns the block type to mine, null if there is nothing to mine, or throws if not allowed. */
    private Material prepare(Pos pos, boolean throughWater, boolean allowAdjacentWater) {
        Player player = body.player();
        Block block = pos.block(player.getWorld());
        // Vines are passable, but walking into them climbs. They still have to be broken.
        if (Blocks.passable(block.getType()) && !clinging(block.getType())) {
            return null;
        }
        BlockReader live = body.live();
        String name = block.getType().getKey().value();
        if (!body.policy().mayBreak(live, pos.x(), pos.y(), pos.z())) {
            throw new ActionFailed("not allowed to break " + name + " at " + pos);
        }
        if (block.getType() == Material.LAVA || block.getType() == Material.LAVA_CAULDRON) {
            throw new ActionFailed("not mining lava at " + pos);
        }
        if (pos.y() < player.getLocation().getBlockY() && live.type(pos.x(), pos.y() - 1, pos.z()) == Material.LAVA) {
            throw new ActionFailed("lava under " + name + " at " + pos);
        }
        boolean permitWater = allowAdjacentWater
            || Digging.shallowSurfaceTillableWithWater(live, pos.x(), pos.y(), pos.z());
        if (throughWater ? Digging.lavaBeside(live, pos.x(), pos.y(), pos.z())
                : Digging.miningHazard(live, pos.x(), pos.y(), pos.z(), permitWater)) {
            String liquid = Digging.lavaBeside(live, pos.x(), pos.y(), pos.z()) ? "lava" : "water";
            throw new ActionFailed(liquid + " behind " + name + " at " + pos);
        }
        Pos feet = Pos.standing(player.getLocation());
        if (!MiningReach.canMine(player, live, pos)) {
            throw new ActionFailed(name + " at " + pos + " is out of reach");
        }
        if (digUnderfootIntoDeepDrop(live, feet, pos)) {
            throw new ActionFailed("mining " + name + " at " + pos + " would drop into a deep hole");
        }
        Fighter.lowerShield(player);
        stopUsingItem(player);
        if (Tag.MINEABLE_PICKAXE.isTagged(block.getType()) && !holdsPickaxe(player)) {
            throw new ActionFailed("needs a pickaxe to mine " + name);
        }
        Hands.holdFastestFor(player, block.getBlockData());
        if (block.getType() == Material.GRAVEL
            && refuseGravelAtPrepare(MiningProgress.vanillaPerTick(player, block))) {
            throw new ActionFailed("cannot break gravel at " + pos);
        }
        Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
        return block.getType();
    }

    static String zeroProgressDiagnosis(boolean usingItem, Material held, float breakSpeed) {
        return "mining made no progress: usingItem=" + usingItem + " held=" + held.getKey().value()
            + " breakSpeed=" + breakSpeed;
    }

    private String zeroProgressReason(Pos pos, Material target) {
        Player player = body.player();
        Block block = pos.block(player.getWorld());
        if (block.getType() != target) {
            return "the block changed while mining";
        }
        boolean using = player.isHandRaised() || player.hasActiveItem();
        Material held = player.getInventory().getItemInMainHand().getType();
        float speed = MiningProgress.perTick(player, block);
        return zeroProgressDiagnosis(using, held, speed);
    }

    private void waitForMiningStance(Pos pos, Material target, Checkpoint checkpoint) {
        if (skipsLandingWait(target)) {
            return;
        }
        for (int waited = 0; waited < LANDING_WAIT_TICKS; waited++) {
            boolean landed = body.main().call(() -> {
                Player player = body.player();
                return FakePlayer.grounded(player) || FakePlayer.climbing(player);
            });
            if (landed) {
                return;
            }
            checkpoint.check();
            body.main().tick(() -> null);
        }
    }

    /** Vines and leaves must break while climbing; no landing wait. */
    static boolean skipsLandingWait(Material target) {
        if (Tag.LEAVES.isTagged(target)) {
            return true;
        }
        return clinging(target);
    }

    /**
     * {@link Block#getBreakSpeed(Player)} is destroy progress per tick, not tool tier.
     * Bare hand on gravel is ~{@code 1/0.6/30}; only refuse when that rate is zero.
     */
    static boolean refuseGravelAtPrepare(float destroyProgressPerTick) {
        return destroyProgressPerTick <= 0f;
    }

    /** Breaking a floor block directly under the feet would mean falling further than a safe hop. */
    private static boolean digUnderfootIntoDeepDrop(BlockReader live, Pos feet, Pos target) {
        if (target.x() != feet.x() || target.z() != feet.z() || target.y() >= feet.y()) {
            return false;
        }
        int landY = target.y() - 1;
        if (!Blocks.ground(live.type(feet.x(), landY, feet.z()))) {
            return true;
        }
        return FallProbe.openFallBelow(live, feet.x(), landY, feet.z()) > SAFE_FALL;
    }

    /** A vine: the body can be inside it, and it is not a ladder, so it can be broken. */
    private static boolean clinging(Material type) {
        return Tag.CLIMBABLE.isTagged(type) && Tag.REPLACEABLE.isTagged(type);
    }

    private static void stopUsingItem(Player player) {
        if (player.isHandRaised() || player.hasActiveItem()) {
            player.clearActiveItem();
        }
    }

    private static boolean holdsPickaxe(Player player) {
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && Tag.ITEMS_PICKAXES.isTagged(stack.getType())) {
                return true;
            }
        }
        return Tag.ITEMS_PICKAXES.isTagged(player.getInventory().getItemInMainHand().getType());
    }

    private float hit(Pos pos, Material target, double progress, int tick) {
        Player player = body.player();
        Block block = pos.block(player.getWorld());
        if (block.getType() != target) {
            return -1;
        }
        stopUsingItem(player);
        if (player.isHandRaised() || player.hasActiveItem()) {
            return 0;
        }
        player.swingMainHand();
        showCracks(player, block, (float) progress);
        return MiningProgress.perTick(player, block);
    }

    private boolean finish(Pos pos) {
        Player player = body.player();
        Block block = pos.block(player.getWorld());
        showCracks(player, block, 0);
        player.breakBlock(block);
        if (!Blocks.passable(block.getType())) {
            return false;
        }
        body.policy().forgetPlaced(block);
        return true;
    }

    private static void showCracks(Player helper, Block block, float progress) {
        Location location = block.getLocation();
        for (Player viewer : block.getWorld().getPlayers()) {
            if (viewer != helper && viewer.getLocation().distanceSquared(location) < 32 * 32) {
                viewer.sendBlockDamage(location, Math.min(progress, 1f), helper.getEntityId());
            }
        }
    }
}
