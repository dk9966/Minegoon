package dev.minegoon.world.path;

/**
 * What the body brings to a route besides its legs, and how it starts out:
 * blocks it may place for bridges and pillars, a water bucket that makes a long
 * drop safe, whether the route is priced at a sprint, the ticks it would take
 * to have a boat in hand ({@link #NO_BOAT} when it cannot), whether it already
 * sits in one, the ticks of air it has, and the health it may lose to a fall
 * that hurts. The helper sprints even when hungry.
 */
public record Kit(int blocks, boolean bucket, boolean sprint, double boat, boolean aboard, double air,
                  int spareHealth) {

    public static final double NO_BOAT = Double.POSITIVE_INFINITY;
    public static final Kit BARE = new Kit(0, false, true);

    /** On foot, with no boat, a full breath and no health to spend on a fall. */
    public Kit(int blocks, boolean bucket, boolean sprint) {
        this(blocks, bucket, sprint, NO_BOAT, false, Air.FULL, 0);
    }
}
