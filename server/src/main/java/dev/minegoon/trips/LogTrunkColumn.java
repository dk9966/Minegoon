package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Pos;
import org.bukkit.Tag;

/** How many logs share one x/z column above the lowest chop in {@link Gatherer#chopSurfaceLogs}. */
public final class LogTrunkColumn {

    private LogTrunkColumn() {
    }

    static int logsInColumn(BlockReader live, Pos lowestChop, int maxScan) {
        int count = 1;
        Pos column = lowestChop;
        for (int extra = 0; extra < maxScan; extra++) {
            Pos up = column.offset(0, 1, 0);
            if (!Tag.LOGS.isTagged(live.type(up.x(), up.y(), up.z()))) {
                break;
            }
            count++;
            column = up;
        }
        return count;
    }
}