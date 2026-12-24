package dev.minegoon.world;

import java.util.Objects;
import org.bukkit.Location;
import org.bukkit.World;

/** Safe distance checks across Bukkit worlds (Nether/End/lab lanes). */
public final class WorldLocations {

    private WorldLocations() {
    }

    public static boolean sameWorld(Location a, Location b) {
        if (a == null || b == null) {
            return false;
        }
        World worldA = a.getWorld();
        World worldB = b.getWorld();
        return worldA != null && worldB != null && Objects.equals(worldA, worldB);
    }

    public static Double distanceOrNull(Location a, Location b) {
        if (!sameWorld(a, b)) {
            return null;
        }
        return a.distance(b);
    }

    public static double distanceOrInfinite(Location a, Location b) {
        Double distance = distanceOrNull(a, b);
        return distance == null ? Double.POSITIVE_INFINITY : distance;
    }

    public static Double distanceSquaredOrNull(Location a, Location b) {
        if (!sameWorld(a, b)) {
            return null;
        }
        return a.distanceSquared(b);
    }
}