package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.Digging;
import dev.minegoon.jobs.Step;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.world.Pos;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;

/** Surface cobble is common; deep dark caves are for ores, not cobblestone runs. */
public final class ShallowCobbleProspectPolicy {

    public static final int MIN_PROSPECT_Y = 40;

    private ShallowCobbleProspectPolicy() {
    }

    public static boolean shallowCobbleGather(Step.Gather gather) {
        return gather.item().contains(Material.COBBLESTONE) && Digging.wantsShallowCobbleGather(gather.blocks());
    }

    public static Find adjustFind(Find find) {
        List<Way> ways = find.ways().stream()
            .filter(way -> way != Way.CAVERN && way != Way.DIG)
            .toList();
        if (ways.isEmpty()) {
            ways = List.of(Way.CLIFF, Way.PEAK);
        }
        int low = Math.max(find.low(), MIN_PROSPECT_Y);
        Integer best = find.best() == null ? null : Math.max(find.best(), MIN_PROSPECT_Y);
        return new Find(ways, low, find.high(), best, find.biomes(), find.visit(), find.trip());
    }

    public static boolean allowCaveTarget(Pos feet, Pos target) {
        return target.y() >= MIN_PROSPECT_Y || feet.y() < MIN_PROSPECT_Y;
    }

    public static boolean allowDescendFrom(int feetY) {
        return feetY > MIN_PROSPECT_Y + 8;
    }
}