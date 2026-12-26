package dev.minegoon.actions;

import dev.minegoon.ItemSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Recipe;

/** Crafts a stone pickaxe from cobble and sticks when mining routes run out of tools. */
public final class PickaxeReplenish {

    private static final ItemSet STONE_HEAD = ItemSet.of(java.util.Set.of(Material.COBBLESTONE, Material.COBBLED_DEEPSLATE));

    private PickaxeReplenish() {
    }

    public static boolean needsPickaxeFailure(String observed) {
        return observed != null && observed.contains("needs a pickaxe");
    }

    /** Whether mining can continue: a held pickaxe or enough mats to craft stone. */
    public static boolean canReplenish(Body body, Crafter crafter) {
        if (body.main().call(() -> holdBestPickaxe(body.player()))) {
            return true;
        }
        if (crafter == null) {
            return false;
        }
        return body.main().call(() -> canCraftStonePickaxe(body.player()));
    }

    /**
     * Ensures a pickaxe is in hand: holds an existing one or crafts stone from
     * cobble/cobbled deepslate and sticks. Worker thread; crafts on the main thread.
     */
    public static boolean ensurePickaxe(Body body, Crafter crafter) {
        if (body.main().call(() -> holdBestPickaxe(body.player()))) {
            return true;
        }
        if (!craftOneStonePickaxe(body, crafter)) {
            return false;
        }
        return body.main().call(() -> holdBestPickaxe(body.player()));
    }

    /** Crafts another stone pickaxe even when one is still in inventory (mid-gather spare). */
    public static boolean ensureSpareStonePickaxe(Body body, Crafter crafter) {
        int target = body.main().call(
            () -> spareStonePickTargetCount(Hands.count(body.player(), ItemSet.of(Material.STONE_PICKAXE))));
        return ensureStonePickaxeCount(body, crafter, target);
    }

    /** Target inventory count after replenishing a spare while a worn pick is still held. */
    public static int spareStonePickTargetCount(int stonePicksHeld) {
        return stonePicksHeld + 1;
    }

    public static boolean shouldCraftMoreStonePickaxes(int stonePicksHeld, int targetCount) {
        return stonePicksHeld < targetCount;
    }

    public static boolean ensureStonePickaxeCount(Body body, Crafter crafter, int targetCount) {
        while (body.main().call(() -> shouldCraftMoreStonePickaxes(
            Hands.count(body.player(), ItemSet.of(Material.STONE_PICKAXE)), targetCount))) {
            if (!craftOneStonePickaxe(body, crafter)) {
                return false;
            }
        }
        return body.main().call(() -> holdBestPickaxe(body.player()));
    }

    private static boolean craftOneStonePickaxe(Body body, Crafter crafter) {
        if (crafter == null) {
            return false;
        }
        if (!body.main().call(() -> canCraftStonePickaxe(body.player()))) {
            return false;
        }
        if (!ensureSticks(body, crafter)) {
            return false;
        }
        List<Recipe> recipes = body.main().call(PickaxeReplenish::stonePickaxeRecipes);
        Receipt crafted = crafter.craft(recipes, ItemSet.of(Material.STONE_PICKAXE), 1);
        return crafted.confirmed();
    }

    static boolean canCraftStonePickaxe(Player player) {
        if (Hands.count(player, STONE_HEAD) < 3) {
            return false;
        }
        if (Hands.count(player, ItemSet.of(Material.STICK)) >= 2) {
            return true;
        }
        return plankStickPotential(player) >= 2;
    }

    private static int plankStickPotential(Player player) {
        int planks = Hands.count(player, ItemSet.of(Tag.PLANKS.getValues()));
        return planks * 2 + Hands.count(player, ItemSet.of(Material.STICK));
    }

    private static boolean ensureSticks(Body body, Crafter crafter) {
        while (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.STICK))) < 2) {
            List<Recipe> sticks = body.main().call(PickaxeReplenish::stickRecipes);
            Receipt crafted = crafter.craft(sticks, ItemSet.of(Material.STICK), 1);
            if (!crafted.confirmed()) {
                return false;
            }
        }
        return true;
    }

    private static List<Recipe> stickRecipes() {
        List<Recipe> matches = new ArrayList<>();
        Iterator<Recipe> recipes = Bukkit.recipeIterator();
        while (recipes.hasNext()) {
            Recipe recipe = recipes.next();
            if (Material.STICK.equals(recipe.getResult().getType())) {
                matches.add(recipe);
            }
        }
        return matches;
    }

    private static boolean holdBestPickaxe(Player player) {
        Material best = null;
        for (var stack : player.getInventory().getStorageContents()) {
            if (stack == null || !Tag.ITEMS_PICKAXES.isTagged(stack.getType())) {
                continue;
            }
            if (best == null || pickaxeRank(stack.getType()) > pickaxeRank(best)) {
                best = stack.getType();
            }
        }
        if (best == null) {
            return false;
        }
        Hands.hold(player, best);
        return true;
    }

    private static int pickaxeRank(Material type) {
        if (type == Material.IRON_PICKAXE) {
            return 4;
        }
        if (type == Material.STONE_PICKAXE) {
            return 3;
        }
        if (type == Material.COPPER_PICKAXE) {
            return 2;
        }
        if (type == Material.WOODEN_PICKAXE) {
            return 1;
        }
        return 5;
    }

    private static List<Recipe> stonePickaxeRecipes() {
        List<Recipe> matches = new ArrayList<>();
        Iterator<Recipe> recipes = Bukkit.recipeIterator();
        while (recipes.hasNext()) {
            Recipe recipe = recipes.next();
            if (Material.STONE_PICKAXE.equals(recipe.getResult().getType())) {
                matches.add(recipe);
            }
        }
        return matches;
    }
}