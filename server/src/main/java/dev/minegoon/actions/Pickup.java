package dev.minegoon.actions;

import dev.minegoon.ItemSet;
import dev.minegoon.harness.HarnessLab;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;

/**
 * Walks over loose items so the helper picks them up the normal way. After mining,
 * drops fall straight down — search uses a tall column under the broken block, not
 * only a small sphere.
 */
public final class Pickup {

    private static final int MAX_TRIPS = 10;
    /** Within vanilla pickup reach; feet need not land on the drop cell. */
    private static final double PICKUP_RANGE = 1.2;
    /** How long a fresh drop may take to finish its pickup delay and land. */
    private static final int SETTLE_TICKS = 30;
    /** A delay this high never counts down. Junk thrown away on purpose uses it. */
    private static final int NEVER = 32767;
    private static final int PAUSE_TICKS = 4;
    private static final double STILL = 1.0E-4;

    /** After breaking a block, search this far horizontally (at least mine {@code radius}). */
    public static final double MIN_HORIZONTAL_RADIUS = 6;
  /** Blocks above the mined cell to check (ceiling knock). */
    public static final int DROP_ABOVE = 4;
    /** Blocks below the mined cell — gravity falls for wall/ceiling ore. */
    public static final int DROP_BELOW = 24;
    /** Loose gather drops around the helper before mining anew. */
    public static final double LOOSE_HORIZONTAL = 12;
    public static final int LOOSE_ABOVE = 8;
    public static final int LOOSE_BELOW = 16;

    private final Body body;
    private final Mover mover;

    public Pickup(Body body, Mover mover) {
        this.body = body;
        this.mover = mover;
    }

    /** Returns how many item stacks it walked to. */
    public int collect(Pos center, double radius, Checkpoint checkpoint) {
        return collect(center, radius, checkpoint, null);
    }

    /**
     * Picks up drops near a block just mined without widening search to {@link #MIN_HORIZONTAL_RADIUS}.
     */
    public int collectNear(Pos center, double radius, Checkpoint checkpoint) {
        return collect(center, radius, checkpoint, null, new HashSet<>(), DROP_ABOVE, DROP_BELOW, radius);
    }

    public int collect(Pos center, double radius, Checkpoint checkpoint, ItemSet prefer) {
        return collect(center, radius, checkpoint, prefer, new HashSet<>(), DROP_ABOVE, DROP_BELOW,
            MIN_HORIZONTAL_RADIUS);
    }

    /**
     * Picks up dropped items matching {@code prefer} near {@code feet} once per UUID
     * (failed walks stay in {@code skipped}).
     */
    public int collectLoose(ItemSet prefer, Pos feet, Set<UUID> skipped, Checkpoint checkpoint) {
        return collect(feet, 0, checkpoint, prefer, skipped, LOOSE_ABOVE, LOOSE_BELOW, LOOSE_HORIZONTAL);
    }

    private int collect(Pos center, double radius, Checkpoint checkpoint, ItemSet prefer, Set<UUID> skipped, int up,
                        int down, double horizontalMinimum) {
        double horizontal = Math.max(radius, horizontalMinimum);
        int visited = 0;
        int settling = 0;
        for (int trips = 0; trips < MAX_TRIPS; ) {
            checkpoint.check();
            boolean impatient = settling >= SETTLE_TICKS;
            Found found = body.main().call(() -> look(center, horizontal, up, down, skipped, impatient, prefer));
            if (found.drop() == null) {
                if (!found.waiting() || settling >= SETTLE_TICKS) {
                    break;
                }
                body.main().sleep(1);
                settling++;
                continue;
            }
            settling = 0;
            Drop drop = found.drop();
            Checkpoint walk = WalkBudget.pickup(checkpoint, drop.stand(), mover::feet);
            if (!walkToDrop(mover::walk, Goal.near(drop.stand(), PICKUP_RANGE), walk)) {
                skipped.add(drop.id());
                continue;
            }
            trips++;
            body.main().sleep(PAUSE_TICKS);
            switch (body.main().call(() -> result(drop))) {
                case TOOK -> visited++;
                case STUCK -> skipped.add(drop.id());
                case MOVED -> {
                    // It slid off the block we stood on. The next look walks to where it is now.
                }
            }
        }
        return visited;
    }

    /** Whether an item on the ground is inside the post-mine pickup column. */
    public static boolean inDropColumn(Pos minedBlock, double itemX, double itemY, double itemZ, double horizontal) {
        double hr = Math.max(horizontal, MIN_HORIZONTAL_RADIUS);
        int dy = (int) Math.floor(itemY) - minedBlock.y();
        if (dy > DROP_ABOVE || dy < -DROP_BELOW) {
            return false;
        }
        double dx = itemX - (minedBlock.x() + 0.5);
        double dz = itemZ - (minedBlock.z() + 0.5);
        return dx * dx + dz * dz <= hr * hr;
    }

    public static boolean inLooseGatherColumn(Pos feet, double itemX, double itemY, double itemZ) {
        int dy = (int) Math.floor(itemY) - feet.y();
        if (dy > LOOSE_ABOVE || dy < -LOOSE_BELOW) {
            return false;
        }
        double dx = itemX - (feet.x() + 0.5);
        double dz = itemZ - (feet.z() + 0.5);
        return dx * dx + dz * dz <= LOOSE_HORIZONTAL * LOOSE_HORIZONTAL;
    }

    /** Returns false when the walk stalls or cannot reach the drop; never throws {@link WalkBudget.WalkStall}. */
    static boolean walkToDrop(WalkLeg walk, Goal goal, Checkpoint checkpoint) {
        try {
            return walk.go(goal, checkpoint);
        } catch (WalkBudget.WalkStall stall) {
            return false;
        }
    }

    @FunctionalInterface
    interface WalkLeg {
        boolean go(Goal goal, Checkpoint checkpoint);
    }

    /** The closest preferred drop, else closest other, that is ready. Main thread. */
    private Found look(Pos center, double horizontal, int up, int down, Set<UUID> skipped, boolean impatient,
                       ItemSet prefer) {
        Player player = body.player();
        Location around = center.feet(player.getWorld());
        double queryRadius = Math.hypot(horizontal, Math.max(up, down)) + 1.0;
        Item bestPreferred = null;
        Item bestOther = null;
        double bestPreferredDist = Double.MAX_VALUE;
        double bestOtherDist = Double.MAX_VALUE;
        boolean waiting = false;
        for (Item item : player.getWorld().getNearbyEntitiesByType(Item.class, around, queryRadius)) {
            if (skipped.contains(item.getUniqueId()) || !takeable(item, player)) {
                continue;
            }
            Location at = item.getLocation();
            if (!inVerticalColumn(center, at, horizontal, up, down)) {
                continue;
            }
            boolean ready = item.getPickupDelay() == 0 && (impatient || settled(item));
            if (!ready) {
                waiting = true;
                continue;
            }
            double distance = at.distanceSquared(player.getLocation());
            boolean wanted = prefer != null && prefer.contains(item.getItemStack().getType());
            if (wanted) {
                if (distance < bestPreferredDist) {
                    bestPreferred = item;
                    bestPreferredDist = distance;
                }
            } else if (distance < bestOtherDist) {
                bestOther = item;
                bestOtherDist = distance;
            }
        }
        Item best = bestPreferred != null ? bestPreferred : bestOther;
        if (best != null) {
            return new Found(new Drop(best.getUniqueId(), stand(best)), false);
        }
        return new Found(null, waiting);
    }

    static boolean inVerticalColumn(Pos center, Location item, double horizontal, int up, int down) {
        int dy = item.getBlockY() - center.y();
        if (dy > up || dy < -down) {
            return false;
        }
        double dx = item.getX() - (center.x() + 0.5);
        double dz = item.getZ() - (center.z() + 0.5);
        return dx * dx + dz * dz <= horizontal * horizontal;
    }

    private static boolean takeable(Item item, Player self) {
        if (HarnessLab.isHarnessDrop(item)) {
            return false;
        }
        UUID owner = item.getOwner();
        UUID thrower = item.getThrower();
        if (HarnessLab.isHarnessDrop(item) && thrower != null && thrower.equals(self.getUniqueId())) {
            return false;
        }
        return item.getPickupDelay() < NEVER && (owner == null || owner.equals(self.getUniqueId()));
    }

    private static boolean settled(Item item) {
        return item.isOnGround() || item.isInWater() || item.getVelocity().lengthSquared() < STILL;
    }

    /** The feet block of the drop: the block it is in, or the one above when that block is solid. */
    private static Pos stand(Item item) {
        Location at = item.getLocation();
        Pos in = Pos.of(at);
        return Blocks.passable(at.getBlock().getType()) ? in : in.offset(0, 1, 0);
    }

    /** What happened to the stack we just stood on. Main thread. */
    private Result result(Drop drop) {
        if (!(body.player().getWorld().getEntity(drop.id()) instanceof Item item) || !item.isValid()) {
            return Result.TOOK;
        }
        return drop.stand().equals(stand(item)) ? Result.STUCK : Result.MOVED;
    }

    private record Drop(UUID id, Pos stand) {
    }

    private record Found(Drop drop, boolean waiting) {
    }

    private enum Result { TOOK, MOVED, STUCK }
}