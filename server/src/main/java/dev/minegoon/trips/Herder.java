package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Creatures;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Scene;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.view.MerchantView;

/**
 * Working with creatures the way a player does: walking up to one and
 * right-clicking it with something in hand, and trading with villagers
 * through their trading menu. Each says what changed in the creature and in
 * the helper's inventory.
 */
public final class Herder {

    /** How far from the spot given, or from the helper, a creature is looked for. */
    public static final int SEARCH = 16;
    private static final double REACH = 2.5;
    private static final int CHASES = 5;
    private static final double DROPS = 4;
    /** Creatures a click did nothing to before the helper stops looking for more. */
    private static final int MOST_PASSED_OVER = 4;

    private final Body body;
    private final Mover mover;
    private final Pickup pickup;
    private final Retreat retreat;

    public Herder(Body body, Mover mover, Pickup pickup, Retreat retreat) {
        this.body = body;
        this.mover = mover;
        this.pickup = pickup;
        this.retreat = retreat;
    }

    /**
     * Right-clicks up to {@code count} of {@code kind}, nearest {@code near}
     * (or the helper) first, holding {@code holding} or with an empty hand,
     * and picks up what drops. One a click does nothing to, such as a sheep
     * already sheared, is passed over for the next.
     */
    public String use(String kind, Material holding, Pos near, int count) {
        Map<Material, Integer> before = body.main().call(() -> Hands.counts(body.player()));
        Set<UUID> tried = new HashSet<>();
        List<String> changed = new ArrayList<>();
        List<Pos> unmoved = new ArrayList<>();
        String ranOut = "";
        while (changed.size() < count && tried.size() < count + MOST_PASSED_OVER) {
            LivingEntity creature = nearest(found -> Creatures.kind(found).equals(kind)
                && !tried.contains(found.getUniqueId()), near);
            if (creature == null) {
                break;
            }
            tried.add(creature.getUniqueId());
            approach(creature, kind);
            Click click;
            try {
                click = click(creature, holding);
            } catch (ActionFailed out) {
                if (changed.isEmpty()) {
                    throw out;
                }
                ranOut = ", then " + out.getMessage();
                break;
            }
            if (!click.used()) {
                unmoved.add(click.at());
                continue;
            }
            pickup.collect(click.at(), DROPS, retreat);
            changed.add("the one at " + click.at() + (click.was().isEmpty() ? "" : " (" + click.was() + ")")
                + (click.now().equals(click.was()) ? "" : " is now " + (click.now().isEmpty() ? "plain" : click.now())));
        }
        String with = holding == null ? "an empty hand" : Scene.name(holding);
        if (changed.isEmpty()) {
            throw new ActionFailed(unmoved.isEmpty()
                ? "sees no " + kind + " within " + SEARCH + " blocks of " + (near == null ? "the helper" : near.toString())
                : "clicked " + kind + " at " + joined(unmoved) + " with " + with + " and nothing happened; a baby, "
                    + "one already fed, sheared or milked, or the wrong item does nothing");
        }
        String change = Hands.change(before, body.main().call(() -> Hands.counts(body.player())));
        return "Used " + with + " on " + changed.size() + " " + kind + ": " + String.join("; ", changed) + ranOut
            + (unmoved.isEmpty() ? "" : "; nothing happened with the one at " + joined(unmoved))
            + (change.isEmpty() ? "" : "; the helper " + change) + ".";
    }

    /** {@code used} when the game took the click and the creature or the helper's inventory changed. */
    private record Click(boolean used, String was, String now, Pos at) {
    }

    private Click click(LivingEntity creature, Material holding) {
        return body.main().call(() -> {
            Player player = body.player();
            if (holding == null) {
                Hands.holdNothing(player);
            } else if (!Hands.hold(player, holding)) {
                throw new ActionFailed("has no " + Scene.name(holding) + " left to use");
            }
            String was = Creatures.details(creature);
            Map<Material, Integer> held = Hands.counts(player);
            Look.at(player, creature.getEyeLocation());
            boolean taken = FakePlayer.useOn(player, creature);
            if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
                player.closeInventory();
            }
            String now = Creatures.details(creature);
            boolean changed = !now.equals(was) || !Hands.counts(player).equals(held);
            return new Click(taken && changed, was, now, Pos.of(creature.getLocation()));
        });
    }

    private static String joined(List<Pos> places) {
        return places.stream().map(Pos::toString).collect(Collectors.joining(", "));
    }

    /**
     * Opens the trades of the villager or wandering trader nearest
     * {@code near}. With no {@code offer} it lists them; otherwise it makes
     * offer {@code offer} (counting from 1) up to {@code times} times.
     */
    public String trade(Pos near, Integer offer, int times) {
        LivingEntity trader = nearest(found -> found instanceof AbstractVillager, near);
        if (trader == null) {
            throw new ActionFailed("sees no villager or wandering trader within " + SEARCH + " blocks of "
                + (near == null ? "the helper" : near.toString()));
        }
        approach(trader, "villager");
        return body.main().call(() -> {
            Player player = body.player();
            String who = Creatures.kind(trader) + " at " + Pos.of(trader.getLocation())
                + (Creatures.details(trader).isEmpty() ? "" : " (" + Creatures.details(trader) + ")");
            Hands.holdNothing(player);
            Look.at(player, trader.getEyeLocation());
            FakePlayer.useOn(player, trader);
            if (!(player.getOpenInventory() instanceof MerchantView view)) {
                player.closeInventory();
                throw new ActionFailed("the " + who + " would not trade; a baby, or a villager with no job, has no trades");
            }
            try {
                List<MerchantRecipe> recipes = view.getMerchant().getRecipes();
                if (offer == null) {
                    return "The " + who + " offers:\n" + IntStream.range(0, recipes.size())
                        .mapToObj(i -> (i + 1) + ". " + describe(recipes.get(i))).collect(Collectors.joining("\n"));
                }
                if (offer > recipes.size()) {
                    throw new ActionFailed("the " + who + " has only " + recipes.size() + " offers");
                }
                MerchantRecipe recipe = recipes.get(offer - 1);
                Map<Material, Integer> before = Hands.counts(player);
                int made = 0;
                while (made < times && FakePlayer.trade(player, offer - 1)) {
                    made++;
                }
                player.closeInventory();
                if (made == 0) {
                    throw new ActionFailed("could not make offer " + offer + " (" + describe(recipe) + ")"
                        + (recipe.getUses() >= recipe.getMaxUses() ? "; it is sold out until the villager works at "
                            + "its workstation again" : "; the helper lacks the price"));
                }
                return "Traded " + made + (made == 1 ? " time" : " times") + " with the " + who + " for offer " + offer
                    + (made < times ? ", then could not pay or it sold out" : "") + "; the helper "
                    + Hands.change(before, Hands.counts(player)) + ".";
            } finally {
                player.closeInventory();
            }
        });
    }

    /** Such as "24 paper -> 1 emerald (made 3 of 16 times before it restocks)". */
    private static String describe(MerchantRecipe recipe) {
        List<String> price = new ArrayList<>(List.of(stack(recipe.getAdjustedIngredient1())));
        recipe.getIngredients().stream().skip(1).filter(stack -> !stack.getType().isAir())
            .forEach(stack -> price.add(stack(stack)));
        return String.join(" + ", price) + " -> " + stack(recipe.getResult()) + " (made " + recipe.getUses() + " of "
            + recipe.getMaxUses() + " times before it restocks)";
    }

    private static String stack(ItemStack stack) {
        return stack.getAmount() + " " + Scene.name(stack.getType());
    }

    /** The creature nearest {@code near}, or the helper, that is {@code wanted}, or null. */
    private LivingEntity nearest(Predicate<Entity> wanted, Pos near) {
        return body.main().call(() -> {
            Location center = near == null ? body.player().getLocation() : near.feet(body.world());
            return center.getWorld().getNearbyEntitiesByType(LivingEntity.class, center, SEARCH).stream()
                .filter(found -> Creatures.creature(found) && wanted.test(found))
                .min(Comparator.comparingDouble(found -> found.getLocation().distanceSquared(center)))
                .orElse(null);
        });
    }

    /** Walks within reach of {@code creature}, following it while it wanders. */
    private void approach(LivingEntity creature, String what) {
        for (int chase = 0; chase < CHASES; chase++) {
            Pos at = body.main().call(() -> {
                if (!creature.isValid()) {
                    throw new ActionFailed("the " + what + " is gone");
                }
                return creature.getLocation().distance(body.player().getLocation()) <= REACH ? null
                    : Pos.of(creature.getLocation());
            });
            if (at == null) {
                return;
            }
            if (!mover.walk(Goal.near(at, 1.5), retreat)) {
                throw new ActionFailed("found no way to the " + what + " at " + at);
            }
        }
        throw new ActionFailed("could not catch up with the " + what + "; it keeps wandering off");
    }
}
