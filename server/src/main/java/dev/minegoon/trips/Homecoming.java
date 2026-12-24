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
    private static final long STUCK_MS = 2_500;
    private static final long STALL_SAMPLE_MS = 3_000;
    private static final double STALL_MIN_MOVE = 2.0;
    private static final long TARGET_REFRESH_MS = 1_000;
    private static final long CHASE_SAFETY_MS = 18_000;
    private static final double MAX_LEDGE_DROP = 2.5;
    private static final double CLOSING_EPS = 0.35;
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
        double lastSeparation = Double.MAX_VALUE;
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
                lastSeparation = separation;
                continue;
            }
            double stallMoved = Math.sqrt(distanceSquared(feet, stallSampleFeet));
            if (followStallDetected(stallMoved, now - stallSampleAt, separation, within)) {
                recoverFromFollowStall(entityId, aim, within, checkpoint);
                stallSampleFeet = mover.feet();
                stallSampleAt = now;
                lastProgress = now;
                lastFeet = stallSampleFeet;
                lastSeparation = separation;
                continue;
            }
            if (now - stallSampleAt >= STALL_SAMPLE_MS) {
                stallSampleFeet = feet;
                stallSampleAt = now;
            }
            boolean closing = separation < lastSeparation - CLOSING_EPS;
            lastSeparation = separation;
            boolean stuck = now - lastProgress >= STUCK_MS && !closing;
            if (stuck) {
                recoverFromFollowStall(entityId, aim, within, checkpoint);
                lastProgress = System.currentTimeMillis();
                lastFeet = mover.feet();
                continue;
            }
            body.main().run(() -> body.helper().drive(new FakePlayer.Controls(1, 0, false, true)));
            if (!chaseContinuous(entityId, aim, goalRadius, within, checkpoint)) {
                recoverFromFollowStall(entityId, aim, within, checkpoint);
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

    private boolean chaseContinuous(UUID entityId, Pos aim, double goalRadius, double within, Checkpoint checkpoint) {
        long[] safetyUntil = new long[] {System.currentTimeMillis() + CHASE_SAFETY_MS};
        Pos[] lastChaseFeet = new Pos[] {mover.feet()};
        long[] chaseProgressAt = new long[] {System.currentTimeMillis()};
        Pos[] target = new Pos[] {aim};
        Checkpoint retargeting = () -> {
            checkpoint.check();
            if (System.currentTimeMillis() > safetyUntil[0]) {
                throw new ActionFailed("follow chase safety timeout");
            }
            if (entityId != null) {
                Location live = body.main().call(() -> {
                    Entity entity = Bukkit.getEntity(entityId);
                    return entity != null && entity.isValid() ? entity.getLocation() : null;
                });
                if (live != null) {
                    target[0] = Pos.of(live);
                }
            }
            Pos moved = mover.feet();
            if (!moved.equals(lastChaseFeet[0])) {
                lastChaseFeet[0] = moved;
                chaseProgressAt[0] = System.currentTimeMillis();
                safetyUntil[0] = System.currentTimeMillis() + CHASE_SAFETY_MS;
            } else if (System.currentTimeMillis() - chaseProgressAt[0] > STUCK_MS) {
                throw new ActionFailed("follow chase stalled");
            }
        };
        try {
            Pos feet = mover.feet();
            if (distanceSquared(feet, target[0]) <= (goalRadius + 0.5) * (goalRadius + 0.5)) {
                return true;
            }
            if (mover.walk(Goal.nearWithoutPillar(target[0], goalRadius), retargeting)) {
                return within(mover.feet(), target[0], within + 1);
            }
            return mover.walk(Goal.horizontalNear(target[0], goalRadius + 1.5), retargeting);
        } catch (ActionFailed failed) {
            return false;
        }
    }

    static boolean followStallDetected(double movedBlocks, long elapsedMs, double separation, double within) {
        return elapsedMs >= STALL_SAMPLE_MS && movedBlocks < STALL_MIN_MOVE && separation > within;
    }

    private void recoverFromFollowStall(UUID entityId, Pos aim, double within, Checkpoint checkpoint) {
        mover.clearRouteMemory();
        clearFollowObstructions();
        body.main().run(() -> body.helper().drive(new FakePlayer.Controls(1, 0, true, true)));
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        Pos feet = mover.feet();
        for (int[] d : dirs) {
            Pos flat = feet.offset(d[0], 0, d[1]);
            if (safeStep(flat) && mover.stepTo(flat)) {
                break;
            }
            Pos up = feet.offset(d[0], 1, d[1]);
            if (safeStep(up) && mover.stepTo(up)) {
                break;
            }
        }
        chaseContinuous(entityId, aim, Math.max(1.2, within - 2.5), within, checkpoint);
    }

    private boolean safeStep(Pos tryCell) {
        Pos feet = mover.feet();
        double drop = feet.y() - tryCell.y();
        if (drop > MAX_LEDGE_DROP) {
            return false;
        }
        if (drop >= 1.5) {
            return body.main().call(() -> Builder.openDropBelow(body.live(), tryCell.x(), tryCell.y() - 1,
                tryCell.z()) < 2);
        }
        return true;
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
