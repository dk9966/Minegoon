package dev.minegoon.trips;

import dev.minegoon.actions.Digging;
import java.util.Set;
import org.bukkit.Material;

/** Chain burst/pocket shallow stone mining for medium cobble gathers, not only bulk missions. */
public final class ChainedSurfaceCobblePolicy {

    public static final int MIN_GATHER_TARGET = 6;

    private ChainedSurfaceCobblePolicy() {
    }

    public static boolean applies(int gatherTarget, Set<Material> blocks) {
        return gatherTarget >= MIN_GATHER_TARGET && Digging.wantsShallowCobbleGather(blocks);
    }
}