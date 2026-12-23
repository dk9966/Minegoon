package dev.minegoon.world;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.Hands;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Full solid blocks the pathfinder may spend on pillars and sneak-bridges. Never
 * saplings, seeds, food, torches, slabs, carpets, or other non-building items.
 */
public final class BuildingBlocks {

    private static final Comparator<Material> CHEAP_FIRST = Comparator.comparingInt(BuildingBlocks::priority);

    private BuildingBlocks() {
    }

    public static boolean isPathPlaceable(Material material) {
        if (material == null) {
            return false;
        }
        String name = material.name();
        if (name.equals("AIR") || name.equals("CAVE_AIR") || name.equals("VOID_AIR")) {
            return false;
        }
        if (name.endsWith("_SWORD") || name.endsWith("_PICKAXE") || name.endsWith("_AXE")
            || name.endsWith("_HOE") || name.endsWith("_SHOVEL") || name.endsWith("_HELMET")
            || name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS")
            || name.contains("BUCKET") || name.equals("SHEARS") || name.equals("FLINT_AND_STEEL")
            || name.equals("FISHING_ROD") || name.equals("BOW") || name.equals("ARROW")
            || name.equals("SHIELD") || name.equals("TRIDENT") || name.equals("CROSSBOW")) {
            return false;
        }
        return isPathPlaceableName(name);
    }

    /** Name-based filter for tests and for cheap rejection before touch the world. */
    static boolean isPathPlaceableName(String materialName) {
        return !isExcludedName(materialName);
    }

    private static boolean isExcludedName(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.contains("SAPLING") || upper.endsWith("_SEEDS") || upper.contains("TORCH")
            || upper.contains("LANTERN") || upper.endsWith("_SLAB") || upper.endsWith("_CARPET")
            || upper.endsWith("_BANNER") || upper.endsWith("_BUTTON") || upper.endsWith("_PRESSURE_PLATE")
            || upper.endsWith("_DOOR") || upper.endsWith("_TRAPDOOR") || upper.contains("LEAVES")
            || upper.equals("VINE") || upper.equals("BREAD") || upper.contains("STEW")
            || upper.endsWith("_BERRY") || upper.equals("SAND") || upper.equals("GRAVEL")
            || upper.equals("RED_SAND") || upper.equals("SUSPICIOUS_SAND") || upper.equals("SUSPICIOUS_GRAVEL");
    }

    public static int countInInventory(Player player) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack == null || !isPathPlaceable(stack.getType())) {
                continue;
            }
            total += stack.getAmount();
        }
        return total;
    }

    public static List<Material> held(Player player) {
        List<Material> materials = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack == null || !isPathPlaceable(stack.getType())) {
                continue;
            }
            if (!materials.contains(stack.getType())) {
                materials.add(stack.getType());
            }
        }
        materials.sort(CHEAP_FIRST);
        return materials;
    }

    public static int count(Player player, Material material) {
        return Hands.count(player, ItemSet.of(material));
    }

    private static int priority(Material material) {
        return switch (material.name()) {
            case "COBBLESTONE", "COBBLED_DEEPSLATE" -> 0;
            case "DIRT", "GRASS_BLOCK" -> 1;
            case "NETHERRACK", "BLACKSTONE" -> 2;
            default -> material.name().endsWith("_PLANKS") ? 3 : 4;
        };
    }
}