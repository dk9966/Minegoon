package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.world.BuildingBlocks;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Material;

/** Blocks a gather step is collecting must not be spent on routes. */
public final class GatherRouteReserve {

    private GatherRouteReserve() {
    }

    public static Set<Material> forGather(Set<Material> blocks, ItemSet item) {
        Set<Material> reserved = new HashSet<>();
        for (Material material : blocks) {
            addIfPlaceable(reserved, material);
        }
        for (Material material : item.members()) {
            addIfPlaceable(reserved, material);
        }
        return Set.copyOf(reserved);
    }

    private static void addIfPlaceable(Set<Material> reserved, Material material) {
        if (reservesMaterialName(material.name())) {
            reserved.add(material);
        }
    }

    static boolean reservesMaterialName(String materialName) {
        return !BuildingBlocks.isExcludedRouteMaterialName(materialName);
    }
}