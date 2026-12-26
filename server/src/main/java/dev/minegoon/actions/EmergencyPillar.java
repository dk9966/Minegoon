package dev.minegoon.actions;

import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.path.PillarPolicy;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Single-step emergency pillar from {@link Mover#pillar()}, same gates as route planning. */
public final class EmergencyPillar {

    private EmergencyPillar() {
    }

    public static boolean canAttempt(Player player, boolean avoidingPillars, boolean standableUnderfoot) {
        return canAttempt(player, Set.of(), avoidingPillars, standableUnderfoot);
    }

    public static boolean canAttempt(Player player, Set<Material> reservedFromRoutes, boolean avoidingPillars,
                                     boolean standableUnderfoot) {
        return canAttempt(BuildingBlocks.countInInventory(player, reservedFromRoutes), avoidingPillars,
            standableUnderfoot);
    }

    static boolean canAttempt(int placeBlocks, boolean avoidingPillars, boolean standableUnderfoot) {
        return standableUnderfoot && PillarPolicy.allowPillars(placeBlocks, true, avoidingPillars);
    }
}