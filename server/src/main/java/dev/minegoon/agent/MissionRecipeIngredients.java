package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.planner.Cookbook;
import dev.minegoon.planner.Cookbook.Craft;
import dev.minegoon.planner.Cookbook.Fill;
import dev.minegoon.planner.Cookbook.Grow;
import dev.minegoon.planner.Cookbook.Hunt;
import dev.minegoon.planner.Cookbook.Mine;
import dev.minegoon.planner.Cookbook.Smelt;
import dev.minegoon.planner.Cookbook.Way;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;

/** Mission get_items may fetch anything needed to craft or smelt a done_when target. */
public final class MissionRecipeIngredients {

    private MissionRecipeIngredients() {
    }

    public static boolean allowed(ItemSet requested, List<ItemSet> missionTargets, Cookbook cookbook) {
        if (missionTargets.isEmpty()) {
            return false;
        }
        if (missionTargets.stream().anyMatch(requested::intersects)) {
            return true;
        }
        Set<Material> closure = new HashSet<>();
        for (ItemSet target : missionTargets) {
            closure.addAll(transitiveIngredients(cookbook, target));
        }
        return requested.members().stream().allMatch(closure::contains);
    }

    static Set<Material> transitiveIngredients(Cookbook cookbook, ItemSet root) {
        Set<Material> seen = new HashSet<>();
        ArrayDeque<Material> work = new ArrayDeque<>();
        root.members().forEach(work::add);
        while (!work.isEmpty()) {
            Material material = work.removeFirst();
            if (!seen.add(material)) {
                continue;
            }
            for (Way way : cookbook.ingredientWays(material)) {
                enqueueIngredients(work, way);
            }
        }
        return seen;
    }

    private static void enqueueIngredients(ArrayDeque<Material> work, Way way) {
        switch (way) {
            case Craft craft -> craft.ingredients().forEach(ingredient -> ingredient.items().members().forEach(work::add));
            case Smelt smelt -> smelt.input().members().forEach(work::add);
            case Mine mine -> mine.output().members().forEach(work::add);
            case Hunt hunt -> hunt.output().members().forEach(work::add);
            case Grow grow -> {
                work.add(grow.seed());
                grow.feed().members().forEach(work::add);
            }
            case Fill fill -> work.add(fill.container());
        }
    }
}