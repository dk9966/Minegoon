package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Boatwright;
import dev.minegoon.actions.Crafter;
import dev.minegoon.actions.Hands;
import dev.minegoon.planner.Planner;
import dev.minegoon.world.path.Kit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Player;

/**
 * Makes a boat from the wood the helper carries: planks from logs if need be,
 * a crafting table if it has none, then the boat. Only from what it carries,
 * since no crossing is worth a trip for wood.
 */
public final class Shipwright implements Boatwright {

    private static final ItemSet BOATS = boats();
    /** Setting a table down, crafting, and digging the table back up: about five seconds. */
    private static final double TICKS = 100;

    private final Body body;
    private final Planner planner;
    private final Crafter crafter;

    public Shipwright(Body body, Planner planner, Crafter crafter) {
        this.body = body;
        this.planner = planner;
        this.crafter = crafter;
    }

    @Override
    public double ticks(Player player) {
        return crafts(player) == null ? Kit.NO_BOAT : TICKS;
    }

    @Override
    public boolean make() {
        List<Step.Craft> crafts = body.main().call(() -> crafts(body.player()));
        if (crafts == null) {
            return false;
        }
        for (Step.Craft craft : crafts) {
            if (!crafter.craft(body.main().call(craft::serverRecipes), craft.output(), craft.times()).confirmed()) {
                return false;
            }
        }
        return true;
    }

    /** The crafting that ends in a boat, from what the helper carries, or null when it needs more. Main thread. */
    private List<Step.Craft> crafts(Player player) {
        List<Step> steps;
        try {
            steps = planner.plan(BOATS, 1, Hands.counts(player), Set.of());
        } catch (Planner.Unplannable e) {
            return null;
        }
        List<Step.Craft> crafts = new ArrayList<>();
        for (Step step : steps) {
            switch (step) {
                case Step.Craft craft -> crafts.add(craft);
                case Step.Deliver deliver -> {
                }
                default -> {
                    return null;
                }
            }
        }
        return crafts;
    }

    /** Boats to ride; a chest boat costs a chest more and carries no more of the helper. */
    private static ItemSet boats() {
        Set<Material> boats = new HashSet<>(Tag.ITEMS_BOATS.getValues());
        boats.removeAll(Tag.ITEMS_CHEST_BOATS.getValues());
        return ItemSet.of(boats);
    }
}
