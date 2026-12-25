package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import dev.minegoon.jobs.Mission.Plan;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import org.bukkit.Material;

/** When the foreman should skip stone-axe kit prep and redundant starter crafts. */
public final class ForemanKitPolicy {

    private ForemanKitPolicy() {
    }

    public static boolean missionPlansCombatOrMiningGear(Plan plan) {
        if (plan == null) {
            return false;
        }
        return plan.steps().stream().anyMatch(ForemanKitPolicy::stepPlansCombatOrMiningGear);
    }

    static boolean stepPlansCombatOrMiningGear(String step) {
        String lower = step.toLowerCase(Locale.ROOT);
        return lower.contains("iron_sword") || lower.contains("iron_pickaxe") || lower.contains("shield")
            || lower.contains("stone_pickaxe");
    }

    public static boolean surfaceStarterGather(Step step) {
        if (!(step instanceof Step.Gather gather)) {
            return false;
        }
        return gather.item().contains(Material.COBBLESTONE) || gather.item().contains(Material.OAK_LOG)
            || gather.item().contains(Material.BIRCH_LOG) || gather.item().contains(Material.SPRUCE_LOG)
            || gather.item().contains(Material.OAK_PLANKS);
    }

    /**
     * Daytime surface cobble/wood with no immediate night threat: do not queue a
     * stone axe (or borrow kit hijack) when the mission already plans real gear.
     */
    public static boolean skipStoneAxeKit(boolean night, Plan plan, Step jobStep, boolean stoneOrIronPickHeld) {
        if (night) {
            return false;
        }
        if (missionPlansCombatOrMiningGear(plan)) {
            return true;
        }
        return surfaceStarterGather(jobStep) && stoneOrIronPickHeld;
    }

    public static boolean redundantProvisionStep(Step step, Map<Material, Integer> inventory) {
        if (!(step instanceof Step.Craft craft)) {
            return false;
        }
        if (craft.output().contains(Material.CRAFTING_TABLE) && held(inventory, Material.CRAFTING_TABLE) >= 1) {
            return true;
        }
        if (craft.output().contains(Material.WOODEN_PICKAXE)
            && (held(inventory, Material.STONE_PICKAXE) >= 1 || held(inventory, Material.IRON_PICKAXE) >= 1)) {
            return true;
        }
        return false;
    }

    private static int held(Map<Material, Integer> inventory, Material material) {
        return inventory.getOrDefault(material, 0);
    }
}