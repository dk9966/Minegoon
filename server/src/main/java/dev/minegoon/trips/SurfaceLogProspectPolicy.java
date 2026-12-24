package dev.minegoon.trips;

import dev.minegoon.jobs.Step;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.world.Pos;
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

    /** Nearby trees stay worth revisiting even if an earlier log gather visited the area. */
    public static boolean mayRevisitLookout(Pos feet, Pos target) {
        return feet.distanceSquared(target) <= NEARBY_RADIUS_SQ;
    }
}