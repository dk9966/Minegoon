package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.jobs.Step;
import dev.minegoon.agent.SkillProgress;
import dev.minegoon.harness.HarnessLab;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/** Coming back: to a player, or to where a task was given, and handing items over. */
public final class Homecoming {

    private static final double ARRIVED = 3;
    private static final double CLOSE_ENOUGH = 8;
    private static final double CHASE_HORIZON = 3.5;
    private static final double SPRINT_IF_FARTHER = 3;
    private static final double RETARGET_DRIFT = 3;
    private static final long STUCK_MS = 2000;
    private static final long STALL_SAMPLE_MS = 3_000;
    private static final double STALL_MIN_MOVE = 2.0;
    private static final long FOLLOW_LEG_MS = 3_500;
    private static final long TARGET_REFRESH_MS = 1_500;
    private static final int MAX_LEGS = 6;
    private static final int MAX_CLIMB_LEGS = 48;
    private static final int CLIMB = 32;
    private static final int PICKUP_DELAY = 20;

    private final Body body;
    private final Mover mover;
    private final Tunneler tunneler;
    private final Pickup pickup;
    private final Fighter fighter;
    private final Checkpoint homeward;
    private SkillProgress skillProgress;

    public Homecoming(Body body, Mover mover, Tunneler tunneler, Pickup pickup, Fighter fighter,
                      Checkpoint homeward) {
        this.body = body;
        this.mover = mover;
        this.tunneler = tunneler;
        this.pickup = pickup;
        this.fighter = fighter;
        this.homeward = homeward;
    }

    public void attachSkillProgress(SkillProgress progress) {
        this.skillProgress = progress;
    }

    /**
     * Brings items to the owner if they are around, otherwise to {@code home}.
     * Returns how many were handed over.
     */
    public int deliver(UUID owner, Location home, ItemSet items, int count) {
        Location at = goBack(owner, home);
        return body.main().call(() -> {
            Player player = body.player();
            Look.at(player, at.clone().add(0, 1, 0));
            int given = 0;
            for (ItemStack stack : Hands.take(player, items, count)) {
                throwTo(player, at, stack, owner);
                given += stack.getAmount();
            }
            return given;
        });
    }

    public void comeTo(UUID player) {
        goBack(player, null);
    }

    /**
     * Keeps within {@code within} blocks of a moving entity while {@code continueWhile}
     * is true, re-walking whenever it drifts farther. Stops when the entity vanishes,
     * when {@code continueWhile} is false, or after {@code maxSeconds} if positive.
     */
    public void followEntity(UUID entityId, double within, int maxSeconds, BooleanSupplier continueWhile,
                             Checkpoint checkpoint) {
        long deadline = maxSeconds > 0 ? System.currentTimeMillis() + maxSeconds * 1000L : Long.MAX_VALUE;
        double hold = Math.max(2, within - 2);
        long lastProgress = System.currentTimeMillis();
        Pos lastFeet = body.main().call(() -> Pos.of(body.player().getLocation()));
        Pos stallSampleFeet = lastFeet;
        long stallSampleAt = System.currentTimeMillis();
        long lastTargetQuery = 0;
        Pos liveAim = lastFeet;
        while (continueWhile.getAsBoolean() && System.currentTimeMillis() < deadline) {
            checkpoint.check();
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                throw new MainThread.Cancelled();
            }
            long now = System.currentTimeMillis();
            if (now - lastTargetQuery >= TARGET_REFRESH_MS) {
                Location target = body.main().call(() -> {
                    Entity entity = Bukkit.getEntity(entityId);
                    return entity != null && entity.isValid() ? entity.getLocation() : null;
                });
                if (target == null) {
                    throw new ActionFailed("lost sight of the entity to follow");
                }
                liveAim = Pos.of(target);
                lastTargetQuery = now;
            }
            Pos feet = body.main().call(() -> Pos.of(body.player().getLocation()));
            if (!feet.equals(lastFeet)) {
                if (skillProgress != null) {
                    skillProgress.addFollowPathBlocks(Math.sqrt(distanceSquared(feet, lastFeet)));
                }
                lastFeet = feet;
                lastProgress = System.currentTimeMillis();
            }
            Pos aim = liveAim;
            double distSq = distanceSquared(feet, aim);
            double separation = Math.sqrt(distSq);
            double goalRadius = Math.max(1.2, within - 2.5);
            boolean withinLeash = separation <= within;
            if (withinLeash && distSq <= hold * hold) {
                if (skillProgress != null) {
                    skillProgress.recordFollowNearSample();
                }
                body.main().sleep(1);
                continue;
            }
            double stallMoved = Math.sqrt(distanceSquared(feet, stallSampleFeet));
            if (followStallDetected(stallMoved, now - stallSampleAt, separation, within)) {
                recoverFromFollowStall(aim, within, checkpoint);
                stallSampleFeet = mover.feet();
                stallSampleAt = now;
                lastProgress = now;
                lastFeet = stallSampleFeet;
                continue;
            }
            if (now - stallSampleAt >= STALL_SAMPLE_MS) {
                stallSampleFeet = feet;
                stallSampleAt = now;
            }
            boolean farBehind = separation > within;
            boolean stuck = now - lastProgress >= STUCK_MS;
            if (farBehind || stuck || separation > SPRINT_IF_FARTHER) {
                body.main().run(() -> body.helper().drive(new FakePlayer.Controls(1, 0, false, true)));
                if (!chaseDirect(aim, goalRadius, checkpoint)) {
                    recoverFromFollowStall(aim, within, checkpoint);
                }
                lastProgress = System.currentTimeMillis();
                lastFeet = mover.feet();
                continue;
            }
            Pos legAim = horizon(feet, aim, CHASE_HORIZON);
            if (!chaseLeg(legAim, aim, goalRadius, entityId, checkpoint)) {
                if (!chaseDirect(aim, goalRadius, checkpoint)) {
                    recoverFromFollowStall(aim, within, checkpoint);
                }
            }
            Pos moved = mover.feet();
            if (!moved.equals(lastFeet)) {
                lastFeet = moved;
                lastProgress = System.currentTimeMillis();
            }
        }
        if (!continueWhile.getAsBoolean()) {
            return;
        }
        Location target = body.main().call(() -> {
            Entity entity = Bukkit.getEntity(entityId);
            return entity != null && entity.isValid() ? entity.getLocation() : null;
        });
        if (target != null) {
            Pos feet = body.main().call(() -> Pos.of(body.player().getLocation()));
            if (!within(feet, Pos.of(target), within + 0.5)) {
                double gap = Math.sqrt(distanceSquared(feet, Pos.of(target)));
                throw new ActionFailed("follow ended " + String.format("%.1f", gap)
                    + " blocks from the entity (limit " + within + ")");
            }
        }
    }

    private static boolean within(Pos feet, Pos target, double range) {
        return distanceSquared(feet, target) <= range * range;
    }

    private static double distanceSquared(Pos feet, Pos target) {
        double dx = feet.x() - target.x();
        double dy = feet.y() - target.y();
        double dz = feet.z() - target.z();
        return dx * dx + dy * dy + dz * dz;
    }

    private boolean chaseLeg(Pos legAim, Pos liveAim, double goalRadius, UUID entityId, Checkpoint checkpoint) {
        Goal step = Goal.horizontalNear(legAim, goalRadius);
        Pos locked = legAim;
        Checkpoint retarget = () -> {
            checkpoint.check();
            Location live = body.main().call(() -> {
                Entity entity = Bukkit.getEntity(entityId);
                return entity != null && entity.isValid() ? entity.getLocation() : null;
            });
            if (live != null && distanceSquared(locked, Pos.of(live)) > RETARGET_DRIFT * RETARGET_DRIFT) {
                throw new ActionFailed("retarget");
            }
        };
        try {
            return walkToward(locked, goalRadius, retarget, FOLLOW_LEG_MS);
        } catch (ActionFailed offCourse) {
            if ("retarget".equals(offCourse.getMessage())) {
                return false;
            }
            return false;
        }
    }

    static boolean followStallDetected(double movedBlocks, long elapsedMs, double separation, double within) {
        return elapsedMs >= STALL_SAMPLE_MS && movedBlocks < STALL_MIN_MOVE && separation > within;
    }

    private void recoverFromFollowStall(Pos aim, double within, Checkpoint checkpoint) {
        mover.clearRouteMemory();
        clearFollowObstructions();
        body.main().run(() -> body.helper().drive(new FakePlayer.Controls(1, 0, true, true)));
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        Pos feet = mover.feet();
        for (int[] d : dirs) {
            if (mover.stepTo(feet.offset(d[0], 0, d[1]))) {
                break;
            }
            if (mover.stepTo(feet.offset(d[0], 1, d[1]))) {
                break;
            }
        }
        chaseDirect(aim, Math.max(1.2, within - 2.5), checkpoint);
    }

    private void clearFollowObstructions() {
        body.main().run(() -> {
            var player = body.player();
            if (player == null) {
                return;
            }
            var eye = player.getEyeLocation();
            var feet = player.getLocation();
            for (var offset : new int[][] {{0, 0, 1}, {0, 1, 0}, {0, -1, 0}}) {
                var block = feet.getBlock().getRelative(offset[0], offset[1], offset[2]);
                if (block.getType().isAir()) {
                    block = eye.getBlock();
                }
                if (CropPlot.isFoliage(block.getType()) || block.getType() == Material.VINE) {
                    block.breakNaturally();
                }
            }
        });
    }

    private boolean walkToward(Pos aim, double radius, Checkpoint outer, long maxMs) {
        long deadline = System.currentTimeMillis() + maxMs;
        Checkpoint leg = () -> {
            outer.check();
            if (System.currentTimeMillis() > deadline) {
                throw new ActionFailed("follow leg timed out");
            }
        };
        try {
            if (mover.walk(Goal.nearWithoutPillar(aim, radius), leg)) {
                return true;
            }
            return mover.walk(Goal.horizontalNear(aim, radius + 1), leg);
        } catch (ActionFailed failed) {
            return false;
        }
    }

    private boolean chaseDirect(Pos aim, double goalRadius, Checkpoint checkpoint) {
        if (walkToward(aim, goalRadius, checkpoint, FOLLOW_LEG_MS)) {
            return true;
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        Pos feet = mover.feet();
        for (int[] d : dirs) {
            Pos tryCell = feet.offset(d[0], 0, d[1]);
            if (mover.stepTo(tryCell)) {
                return true;
            }
            if (mover.stepTo(feet.offset(d[0], 1, d[1]))) {
                return true;
            }
        }
        body.main().sleep(1);
        return false;
    }

    /** A short-horizon point toward {@code target}, at most {@code maxBlocks} away. */
    static Pos horizon(Pos from, Pos target, double maxBlocks) {
        double dx = target.x() - from.x();
        double dy = target.y() - from.y();
        double dz = target.z() - from.z();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist <= maxBlocks || dist < 0.01) {
            return target;
        }
        double scale = maxBlocks / dist;
        return new Pos(
            from.x() + (int) Math.round(dx * scale),
            from.y() + (int) Math.round(dy * scale),
            from.z() + (int) Math.round(dz * scale));
    }

    /**
     * Walks back to where it died and picks up whatever is still lying there.
     * Whatever killed it is often still there: once a group there is too much
     * to fight, the things are left rather than dying for them again.
     */
    public void recover(Step.Recover spot, Checkpoint checkpoint) {
        Pos where = new Pos(spot.x(), spot.y(), spot.z());
        boolean sameWorld = body.main().call(() -> body.world().getName().equals(spot.world()));
        if (!sameWorld) {
            throw new ActionFailed("I can't get back to where I died");
        }
        int escapes = fighter.escapes();
        Checkpoint wary = () -> {
            checkpoint.check();
            if (fighter.escapes() > escapes + 2) {
                throw new ActionFailed("there are too many monsters where I died");
            }
        };
        int legs = 0;
        while (legs < MAX_LEGS * 2) {
            if (mover.walk(Goal.near(where, 2.5), wary)) {
                pickup.collect(where, 8, wary);
                return;
            }
            Pos feet = mover.feet();
            if (feet.y() > where.y() + 6) {
                Pos over = new Pos(where.x(), feet.y(), where.z());
                mover.walk(Goal.near(over, 4), wary);
                if (mover.digDown() || mover.pillar()) {
                    continue;
                }
            } else if (feet.y() < where.y() - 4 && climbToward(where)) {
                continue;
            } else if (digTowardSurface(Math.max(where.y() + 4, feet.y() + 16))) {
                continue;
            }
            legs++;
        }
        throw new ActionFailed("I can't get back to where I died");
    }

    /**
     * Walks to the player, following if they move, or to the fallback spot when
     * they are away. From deep below, where no walk finds a way, it climbs stairs
     * toward them a stretch at a time. A spot it cannot stand next to, such as a
     * treetop, is close enough from below. Returns where it ended up handing things over.
     */
    public Location goBack(UUID player, Location fallback) {
        Location target = null;
        int legs = 0;
        int maxLegs = MAX_LEGS;
        while (legs < maxLegs) {
            target = body.main().call(() -> whereIs(player, fallback));
            if (target == null) {
                throw new ActionFailed("I can't find you in this world");
            }
            Pos feet = mover.feet();
            int aimY = target.getBlockY();
            if (feet.y() < aimY - 12) {
                maxLegs = Math.max(maxLegs, MAX_CLIMB_LEGS);
            }
            boolean walked = mover.walk(Goal.near(Pos.of(target), ARRIVED - 0.5), homeward);
            if (within(player, fallback, ARRIVED)) {
                return target;
            }
            if (walked) {
                legs = Math.max(0, legs - 1);
                continue;
            }
            if (feet.y() < aimY - 8 && (digTowardSurface(aimY + 2) || climbToward(Pos.of(target)))) {
                continue;
            }
            if (climbToward(Pos.of(target)) || digTowardSurface(aimY + 2)) {
                continue;
            }
            legs++;
        }
        Location end = target;
        if (body.main().call(() -> below(player, fallback, end))) {
            return target;
        }
        throw new ActionFailed("I couldn't find a way back");
    }

    /** Staircase dig upward when pathing failed and the helper is deep underground. */
    private boolean digTowardSurface(int targetY) {
        if (!tunneler.armed()) {
            return false;
        }
        Pos feet = mover.feet();
        if (feet.y() >= targetY - 2) {
            return false;
        }
        int aim = Math.min(targetY, feet.y() + 32);
        return tunneler.up(aim, 48, homeward);
    }

    /** Stairs up toward a spot higher than the helper, along whichever way it lies most. False when no higher. */
    private boolean climbToward(Pos target) {
        Pos feet = mover.feet();
        if (feet.y() >= target.y()) {
            return false;
        }
        int dx = target.x() - feet.x();
        int dz = target.z() - feet.z();
        if (Math.abs(dx) >= Math.abs(dz)) {
            tunneler.face(dx, 0);
        } else {
            tunneler.face(0, dz);
        }
        return tunneler.up(target.y(), CLIMB, homeward);
    }

    /**
     * Within {@link #CLOSE_ENOUGH} blocks sideways, at any height: under a
     * treetop or a ledge it cannot climb to is close enough to hand things over.
     */
    private boolean below(UUID player, Location fallback, Location target) {
        Location home = whereIs(player, fallback);
        if (home == null) {
            return false;
        }
        Location at = body.player().getLocation();
        double dx = at.getX() - home.getX();
        double dz = at.getZ() - home.getZ();
        if (dx * dx + dz * dz > CLOSE_ENOUGH * CLOSE_ENOUGH) {
            return false;
        }
        int aimY = target == null ? (int) home.getY() : target.getBlockY();
        if (aimY - at.getY() > 20) {
            return false;
        }
        return true;
    }

    private boolean within(UUID player, Location fallback, double distance) {
        return body.main().call(() -> {
            Location now = whereIs(player, fallback);
            Location at = body.player().getLocation();
            return now != null && now.getWorld().equals(at.getWorld()) && at.distance(now) <= distance;
        });
    }

    private Location whereIs(UUID id, Location fallback) {
        Player player = id == null ? null : Bukkit.getPlayer(id);
        String world = body.world().getName();
        if (player != null && player.getWorld().getName().equals(world)) {
            return player.getLocation();
        }
        return fallback != null && fallback.getWorld().getName().equals(world) ? fallback : null;
    }

    private static void throwTo(Player player, Location target, ItemStack stack, UUID owner) {
        Location from = player.getEyeLocation().subtract(0, 0.3, 0);
        Vector toward = target.toVector().subtract(from.toVector()).normalize().multiply(0.3);
        Item item = player.getWorld().dropItem(from, stack);
        HarnessLab.tagDeliveryDrop(item, stack);
        item.setVelocity(toward);
        item.setPickupDelay(PICKUP_DELAY);
        item.setThrower(player.getUniqueId());
        if (owner != null) {
            item.setOwner(owner);
        }
    }
}
