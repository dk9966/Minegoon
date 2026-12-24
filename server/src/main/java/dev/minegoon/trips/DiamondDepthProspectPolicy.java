package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Step;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.world.Pos;
import java.util.List;
import org.bukkit.Material;

/** Narrow tunnels near y=-55..-59; no climbing into open monster caverns. */
public final class DiamondDepthProspectPolicy {

    public static final int BAND_LOW = -59;
    public static final int BAND_HIGH = -54;
    public static final int DEEPSLATE_DEPTH = -40;
    public static final int TUNNEL_BLOCKS = 12;

    private DiamondDepthProspectPolicy() {
    }

    public static boolean diamondGather(Step.Gather gather) {
        return gather.item().contains(Material.DIAMOND);
    }

    public static boolean inBand(int feetY) {
        return feetY >= BAND_LOW && feetY <= BAND_HIGH;
    }

    public static Find adjustFind(Find find) {
        List<Way> ways = new java.util.ArrayList<>(find.ways());
        for (Way way : List.of(Way.DIG, Way.CAVERN, Way.CAVE)) {
            if (!ways.contains(way)) {
                ways.add(way);
            }
        }
        int low = Math.max(find.low(), BAND_LOW);
        int high = Math.min(find.high(), BAND_HIGH + 4);
        Integer best = find.best() == null ? -58 : Math.min(find.best(), -54);
        return new Find(ways, low, high, best, find.biomes(), find.visit(), find.trip());
    }

    public static boolean allowCavernClimb(int feetY) {
        return feetY > BAND_HIGH + 2;
    }

    public static boolean shouldTunnelInBand(int feetY) {
        return feetY <= BAND_HIGH && feetY >= BAND_LOW - 2;
    }

    public static boolean preferDescendOverCave(Pos feet, Pos caveTarget) {
        return feet.y() > BAND_HIGH && caveTarget.y() < feet.y() - 14;
    }
}