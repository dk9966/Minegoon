package dev.minegoon.trips;

import dev.minegoon.world.Pos;
import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Fair stand-in for F3 pie chart {@code blockentities → mob_spawner}: whether loaded
 * spawner block entities contribute in the direction the helper faces, not their coordinates.
 * Used for nether fortress pie-ray (speedrun strat).
 */
public final class SpawnerSense {

    private static final double CONE_DOT = 0.75;
    private static final double MIN_WEIGHT = 1e-6;

    private SpawnerSense() {
    }

    public record Reading(String strength, boolean anyLoaded, boolean inLookDirection) {
    }

    /**
     * @param spawnerBlocks visible spawner blocks (from {@link dev.minegoon.world.Vision}), positions not exposed to the model
     */
    public static Reading reading(Player player, List<Pos> spawnerBlocks, double maxDistance) {
        Location eye = player.getEyeLocation();
        return reading(eye, eye.getDirection(), spawnerBlocks, maxDistance);
    }

    static Reading reading(Location eye, Vector lookDirection, List<Pos> spawnerBlocks, double maxDistance) {
        if (spawnerBlocks == null || spawnerBlocks.isEmpty()) {
            return new Reading("none", false, false);
        }
        Vector look = lookDirection.clone().normalize();
        double totalWeight = 0;
        double forwardWeight = 0;
        for (Pos pos : spawnerBlocks) {
            Vector to = new Vector(pos.x() + 0.5 - eye.getX(), pos.y() + 0.5 - eye.getY(), pos.z() + 0.5 - eye.getZ());
            double dist = to.length();
            if (dist < 1.0 || dist > maxDistance) {
                continue;
            }
            double weight = 1.0 / (dist * dist);
            totalWeight += weight;
            to.normalize();
            double dot = look.dot(to);
            if (dot >= CONE_DOT) {
                forwardWeight += weight * dot;
            }
        }
        if (totalWeight < MIN_WEIGHT) {
            return new Reading("none", false, false);
        }
        double ratio = forwardWeight / totalWeight;
        String strength;
        if (forwardWeight < MIN_WEIGHT) {
            strength = "none facing";
        } else if (ratio < 0.08) {
            strength = "faint";
        } else if (ratio < 0.22) {
            strength = "moderate";
        } else {
            strength = "strong";
        }
        return new Reading(strength, true, forwardWeight >= MIN_WEIGHT);
    }

    /** Text for missions — no coordinates. */
    public static String describe(Player player, List<Pos> spawnerBlocks, double maxDistance) {
        Reading reading = reading(player, spawnerBlocks, maxDistance);
        if (!reading.anyLoaded()) {
            return """
                Spawner profiler: no mob spawner block entities in render range. On nether fortress \
                hunts, walk along +X or -X (fortresses line up on X) while sampling; rotate and \
                step across chunk corners to triangulate when a signal appears (watch for treasure \
                bastion false positives).""".replace('\n', ' ').trim();
        }
        String extra = reading.inLookDirection()
            ? " Signal is strongest when you face that way — move forward or re-sample after crossing a chunk border."
            : " Spawner load is mostly off your look vector — turn in 90° steps and re-sample.";
        return ("Spawner profiler: block-entity load " + reading.strength() + " in your look direction;"
            + extra).trim();
    }

    public static String strengthKey(Reading reading) {
        return reading.strength().toLowerCase(Locale.ROOT);
    }
}