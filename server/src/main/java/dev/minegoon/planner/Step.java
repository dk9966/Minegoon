package dev.minegoon.planner;

import dev.minegoon.ItemSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;

/** One step of a plan: something to get from the world, or to make from what is held. */
public sealed interface Step {

    String describe();

    /** Work out in the world rather than at a crafting table or furnace. */
    default boolean inTheWorld() {
        return !(this instanceof Craft || this instanceof Smelt);
    }

    /**
     * Mine blocks until {@code count} more of the item are in the inventory.
     * Ripe crops are broken only when fully grown.
     */
    record Gather(ItemSet item, Set<Material> blocks, int count, boolean ripe) implements Step {
        public String describe() {
            return (ripe ? "harvest " : "mine ") + count + " " + item.name();
        }
    }

    /** Hunt animals for their drops. */
    record Hunt(ItemSet item, Set<EntityType> mobs, int count) implements Step {
        public String describe() {
            return "hunt for " + count + " " + item.name();
        }
    }

    /** Hoe, plant, bone-meal, and harvest. */
    record Grow(ItemSet crop, Material seed, Material block, int count) implements Step {
        public String describe() {
            return "farm " + count + " " + crop.name();
        }
    }

    /** Fill containers from a fluid in the world. */
    record Fill(ItemSet item, Material container, Material fluid, int count) implements Step {
        public String describe() {
            return "fill " + count + " " + item.name();
        }
    }

    /** Craft {@code times} times with the first recipe the inventory can fill. */
    record Craft(ItemSet output, List<String> recipes, int times, int yield) implements Step {
        public String describe() {
            return "craft " + times * yield + " " + output.name();
        }
    }

    record Smelt(ItemSet input, ItemSet output, int count) implements Step {
        public String describe() {
            return "smelt " + count + " " + output.name();
        }
    }
}
