package dev.minegoon.trips;

import dev.minegoon.jobs.Step;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.world.Pos;
import java.util.Comparator;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.Tag;

/** Short surface hops for logs; do not roam oceans or replay 120-block frontier walks. */
public final class SurfaceLogProspectPolicy {

    public static final int NEARBY_RADIUS = 48;
    public static final int NEARBY_RADIUS_SQ = NEARBY_RADIUS * NEARBY_RADIUS;
    public static final int FRONTIER = 40;
    public static final int ROAM_RADIUS = 48;
    public static final int ROAM_RADIUS_SQ = ROAM_RADIUS * ROAM_RADIUS;
    /** Roam must move the helper toward a new tree patch, not the ground under its feet. */
    public static final int MIN_ROAM_DISTANCE = 12;
    public static final int MIN_ROAM_DISTANCE_SQ = MIN_ROAM_DISTANCE * MIN_ROAM_DISTANCE;
    /** Same radius {@link dev.minegoon.trips.Prospector} uses when remembering lookouts. */
    public static final int BEEN_THERE = 8;
    public static final int BEEN_THERE_SQ = BEEN_THERE * BEEN_THERE;

    private SurfaceLogProspectPolicy() {
    }

    public static boolean surfaceLogGather(Step.Gather gather) {
        return gather.blocks().stream().anyMatch(SurfaceLogProspectPolicy::isLogBlock);
    }

    static boolean isLogBlock(Material block) {
        if (block == null) {
            return false;
        }
        try {
            return Tag.LOGS.isTagged(block);
        } catch (Throwable registryUnavailable) {
            return block.name().endsWith("_LOG");
        }
    }

    public static Find adjustFind(Find find) {
        List<Way> ways = find.ways().stream()
            .filter(way -> way != Way.CAVE && way != Way.CAVERN && way != Way.DIG)
            .toList();
        if (ways.isEmpty()) {
            ways = List.of(Way.CLIFF, Way.PEAK, Way.ROAM);
        }
        return new Find(ways, find.low(), find.high(), find.best(), find.biomes(), find.visit(), find.trip());
    }

    public static boolean roamDistanceOk(Pos feet, Pos patch) {
        double distSq = feet.distanceSquared(patch);
        return distSq >= MIN_ROAM_DISTANCE_SQ && distSq <= ROAM_RADIUS_SQ;
    }

    public static boolean alreadyTriedLookout(List<Pos> been, Pos target) {
        return been.stream().anyMatch(pos -> pos.distanceSquared(target) <= BEEN_THERE_SQ);
    }

    /**
     * Biome patches worth a short log roam: 12–48 blocks away, not already tried in
     * this search, nearest first.
     */
    public static List<Pos> selectRoamPatches(Pos feet, List<Pos> patches, List<Pos> been, int limit) {
        return patches.stream()
            .filter(at -> roamDistanceOk(feet, at))
            .filter(at -> !alreadyTriedLookout(been, at))
            .sorted(Comparator.comparingDouble(at -> at.distanceSquared(feet)))
            .limit(limit)
            .toList();
    }
}