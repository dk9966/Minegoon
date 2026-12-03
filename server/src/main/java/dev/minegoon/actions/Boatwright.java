package dev.minegoon.actions;

import dev.minegoon.world.path.Kit;
import org.bukkit.entity.Player;

/** Makes a boat for a crossing that is worth one. */
public interface Boatwright {

    Boatwright NONE = new Boatwright() {
        @Override
        public double ticks(Player player) {
            return Kit.NO_BOAT;
        }

        @Override
        public boolean make() {
            return false;
        }
    };

    /** Ticks it takes to make one from what the helper carries, or {@link Kit#NO_BOAT} when it cannot. Main thread. */
    double ticks(Player player);

    /** Makes one. False when it could not. Worker thread. */
    boolean make();
}
