package dev.minegoon.trips;

import dev.minegoon.world.Blocks;
import org.bukkit.Material;

/** When the survival reflex should break blocks to stop suffocation. */
public final class SuffocationReflexPolicy {

    private SuffocationReflexPolicy() {
    }

    public static boolean embedded(Material headType, Material bodyType) {
        return !Blocks.passable(headType) || !Blocks.passable(bodyType);
    }
}