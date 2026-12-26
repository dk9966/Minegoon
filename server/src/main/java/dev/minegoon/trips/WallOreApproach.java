package dev.minegoon.trips;

import dev.minegoon.world.Pos;

/** How {@link Gatherer} tunnels toward cave-wall ore after a short reach walk stalls. */
public final class WallOreApproach {

    public static final int NEAR_ORE_STAND_RADIUS = 24;
    public static final int NEAR_ORE_STAND_RADIUS_SQ = NEAR_ORE_STAND_RADIUS * NEAR_ORE_STAND_RADIUS;
    public static final int VERTICAL_TUNNEL_THRESHOLD = 2;

    public enum Tunnel {
        UP, DOWN, HORIZONTAL
    }

    private WallOreApproach() {
    }

    public static boolean withinApproachRadius(Pos feet, Pos ore) {
        return feet.distanceSquared(ore) <= NEAR_ORE_STAND_RADIUS_SQ;
    }

    public static Tunnel tunnelKind(Pos feet, Pos ore) {
        int dy = ore.y() - feet.y();
        if (dy > VERTICAL_TUNNEL_THRESHOLD) {
            return Tunnel.UP;
        }
        if (dy < -VERTICAL_TUNNEL_THRESHOLD) {
            return Tunnel.DOWN;
        }
        return Tunnel.HORIZONTAL;
    }

    public static int tunnelSteps(Pos feet, Pos ore) {
        return Math.min(8, Math.max(2, (int) Math.ceil(Math.sqrt(feet.distanceSquared(ore)))));
    }
}