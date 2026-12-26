package dev.minegoon.jobs;

import dev.minegoon.planner.Cookbook;
import dev.minegoon.planner.Cookbook.Craft;
import dev.minegoon.planner.Cookbook.Ingredient;
import dev.minegoon.planner.Cookbook.Way;
import dev.minegoon.world.BuildingBlocks;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;

/** Ingredients upcoming craft/smelt jobs need must not be spent on routes. */
public final class PlanRouteReserve {

    private PlanRouteReserve() {
    }

    /** Placeable subset of materials (used by craft-ingredient reserve logic). */
    public static Set<Material> placeableIngredientReserve(Set<Material> ingredients) {
        Set<Material> reserved = new HashSet<>();
        addPlaceable(reserved, ingredients);
        return Set.copyOf(reserved);
    }

    public static Set<Material> fromRemainingJobs(List<Job> jobs, Cookbook book) {
        Set<Material> reserved = new HashSet<>();
        for (Job job : jobs) {
            if (job.status() == Job.Status.DONE) {
                continue;
            }
            switch (job.step()) {
                case Step.Craft craft -> addCraftIngredients(reserved, craft, book);
                case Step.Smelt smelt -> addPlaceable(reserved, smelt.input().members());
                default -> {
                }
            }
        }
        return Set.copyOf(reserved);
    }

    private static void addCraftIngredients(Set<Material> reserved, Step.Craft craft, Cookbook book) {
        List<Way> ways = book.ways(craft.output(), Set.of());
        for (Way way : ways) {
            if (way instanceof Craft recipe) {
                for (Ingredient ingredient : recipe.ingredients()) {
                    addPlaceable(reserved, ingredient.items().members());
                }
                return;
            }
        }
    }

    private static void addPlaceable(Set<Material> reserved, Set<Material> materials) {
        for (Material material : materials) {
            if (BuildingBlocks.isPathPlaceable(material)) {
                reserved.add(material);
            }
        }
    }
}