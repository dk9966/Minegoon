package dev.minegoon.actions;

import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.path.PillarPolicy;
import org.bukkit.entity.Player;

/** Single-step emergency pillar from {@link Mover#pillar()}, same gates as route planning. */
public final class EmergencyPillar {

    private EmergencyPillar() {
    }

    public static boolean canAttempt(Player player, boolean avoidingPillars, boolean standableUnderfoot) {
        return canAttempt(BuildingBlocks.countInInventory(player), avoidingPillars, standableUnderfoot);
    }

    static boolean canAttempt(int placeBlocks, boolean avoidingPillars, boolean standableUnderfoot) {
        return standableUnderfoot && PillarPolicy.allowPillars(placeBlocks, true, avoidingPillars);
    }
}