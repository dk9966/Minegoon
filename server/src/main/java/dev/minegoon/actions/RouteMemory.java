package dev.minegoon.actions;

import dev.minegoon.world.Pos;
import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Refused cells and pillar avoidance remembered across walk legs within one skill/tool call. */
public final class RouteMemory {

    private final Set<Pos> refused = ConcurrentHashMap.newKeySet();
    private volatile boolean avoidPillar;
    private volatile boolean pickaxeMiningBlocked;

    public void clear() {
        refused.clear();
        avoidPillar = false;
        pickaxeMiningBlocked = false;
    }

    public boolean refused(int x, int y, int z) {
        return refused.contains(new Pos(x, y, z));
    }

    public boolean refused(Pos cell) {
        return refused.contains(cell);
    }

    public void refuse(Pos cell) {
        refused.add(cell);
    }

    public void refuseAll(Collection<Pos> cells) {
        refused.addAll(cells);
    }

    public boolean avoidPillar() {
        return avoidPillar;
    }

    public void setAvoidPillar(boolean avoidPillar) {
        this.avoidPillar = avoidPillar;
    }

    public boolean pickaxeMiningBlocked() {
        return pickaxeMiningBlocked;
    }

    public void setPickaxeMiningBlocked(boolean pickaxeMiningBlocked) {
        this.pickaxeMiningBlocked = pickaxeMiningBlocked;
    }
}