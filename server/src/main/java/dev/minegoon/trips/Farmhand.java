package dev.minegoon.trips;

import dev.minegoon.actions.Body;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.safety.BreakPolicy;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Chores on a farm someone already keeps, around a spot they chose: ripe crops
 * picked and planted again, and grown animals fed in pairs so they breed. The
 * work runs under the gentle rules, so nothing is broken but a ripe crop and
 * nothing is placed. The farm is left as it was found, only tended.
 */
public final class Farmhand {

    /** How far above and below the spot the farm may reach: its terraces, not the cave under it. */
    private static final int RISE = 4;
    /** How far an empty plot looks for a crop to match. */
    private static final int FIELD = 4;
    /** A crop's drops land on or beside its block. */
    private static final double DROPS = 2;
    private static final double FEEDING_DISTANCE = 2;
    /** Animals wander: walks after one before it is left. */
    private static final int MAX_FOLLOWS = 3;

    public record Harvest(int picked, int planted) {
    }

    /** {@code unfed}: kinds there were pairs of but no food for. */
    public record Feeding(int fed, Set<EntityType> unfed) {
    }

    /** A crop's block: ripe to pick and plant again, or empty to plant. */
    private record Plot(Pos at, Material crop, boolean ripe) {
    }

    private record Meal(UUID animal, Material food) {
    }

    private record Herd(List<Meal> meals, Set<EntityType> unfed) {
    }

    private final Body body;
    private final Mover mover;
    private final Pickup pickup;
    private final Retreat retreat;

    public Farmhand(Body body, Mover mover, Pickup pickup, Retreat retreat) {
        this.body = body;
        this.mover = mover;
        this.pickup = pickup;
        this.retreat = retreat;
    }

    /** Walks the crops within {@code radius} of {@code center}, nearest first and ripe before empty. */
    public Harvest harvest(Pos center, int radius) {
        try (BreakPolicy.Scope gentle = body.policy().gentle()) {
            List<Plot> plots = body.main().call(() -> survey(center, radius));
            int picked = 0;
            int planted = 0;
            while (!plots.isEmpty()) {
                retreat.check();
                Plot plot = next(plots);
                if (!mover.walk(Goal.reach(plot.at()), retreat)) {
                    continue;
                }
                if (plot.ripe()) {
                    if (!body.main().call(() -> pick(plot))) {
                        continue;
                    }
                    picked++;
                    pickup.collect(plot.at(), DROPS, retreat);
                    if (!mover.walk(Goal.reach(plot.at()), retreat)) {
                        continue;
                    }
                }
                if (body.main().call(() -> plant(plot))) {
                    planted++;
                }
            }
            return new Harvest(picked, planted);
        }
    }

    /** Feeds the grown animals within {@code radius} of {@code center}, two of a kind at a time. */
    public Feeding feed(Pos center, int radius) {
        try (BreakPolicy.Scope gentle = body.policy().gentle()) {
            Herd herd = body.main().call(() -> herd(center, radius));
            int fed = 0;
            for (Meal meal : herd.meals()) {
                if (serve(meal)) {
                    fed++;
                }
            }
            return new Feeding(fed, herd.unfed());
        }
    }

    /** Ripe crops, and empty soil in a field of crops. Main thread. */
    private List<Plot> survey(Pos center, int radius) {
        BlockReader live = body.live();
        List<Plot> plots = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) {
                    continue;
                }
                for (int y = center.y() - RISE; y <= center.y() + RISE; y++) {
                    int x = center.x() + dx;
                    int z = center.z() + dz;
                    Material type = live.type(x, y, z);
                    if (Blocks.crop(type) && Blocks.ripe(live.data(x, y, z)) && body.policy().mayBreak(live, x, y, z)) {
                        plots.add(new Plot(new Pos(x, y, z), type, true));
                    } else if (type.isAir()) {
                        Material crop = fieldCrop(live, x, y, z);
                        if (crop != null && live.type(x, y - 1, z) == Blocks.soil(crop)) {
                            plots.add(new Plot(new Pos(x, y, z), crop, false));
                        }
                    }
                }
            }
        }
        return plots;
    }

    /** The nearest crop growing beside this block in its row or field, or null when none grows near. */
    private static Material fieldCrop(BlockReader live, int x, int y, int z) {
        Material nearest = null;
        int best = Integer.MAX_VALUE;
        for (int dx = -FIELD; dx <= FIELD; dx++) {
            for (int dz = -FIELD; dz <= FIELD; dz++) {
                Material type = live.type(x + dx, y, z + dz);
                int distance = dx * dx + dz * dz;
                if (distance < best && Blocks.crop(type)) {
                    nearest = type;
                    best = distance;
                }
            }
        }
        return nearest;
    }

    /** Ripe ones first: their drops are the seeds that empty soil is planted with. */
    private Plot next(List<Plot> plots) {
        Pos feet = mover.feet();
        Plot next = Collections.min(plots, Comparator.comparing((Plot plot) -> !plot.ripe())
            .thenComparingDouble(plot -> plot.at().distanceSquared(feet)));
        plots.remove(next);
        return next;
    }

    /** Main thread. */
    private boolean pick(Plot plot) {
        Player player = body.player();
        Block block = plot.at().block(player.getWorld());
        if (block.getType() != plot.crop() || !Blocks.ripe(block.getBlockData())) {
            return false;
        }
        Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
        player.swingMainHand();
        return player.breakBlock(block);
    }

    /** Main thread. */
    private boolean plant(Plot plot) {
        Player player = body.player();
        Block spot = plot.at().block(player.getWorld());
        Block soil = spot.getRelative(BlockFace.DOWN);
        if (!spot.getType().isAir() || soil.getType() != Blocks.soil(plot.crop())
            || !Hands.hold(player, Blocks.seed(plot.crop()))) {
            return false;
        }
        Look.at(player, soil.getLocation().add(0.5, 1, 0.5));
        return FakePlayer.useOn(player, soil) && spot.getType() == plot.crop();
    }

    /**
     * Who gets fed with what, nearest the spot first. A kind is only fed in
     * pairs, since one animal in love on its own only wastes the food. Main thread.
     */
    private Herd herd(Pos center, int radius) {
        Player player = body.player();
        Location spot = center.feet(player.getWorld());
        Map<Material, Integer> held = new EnumMap<>(Material.class);
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null) {
                held.merge(stack.getType(), stack.getAmount(), Integer::sum);
            }
        }
        Map<EntityType, List<Animals>> kinds = spot.getNearbyEntitiesByType(Animals.class, radius, RISE, radius).stream()
            .filter(animal -> horizontal(animal.getLocation(), spot) <= radius * radius && ready(animal))
            .sorted(Comparator.comparingDouble(animal -> animal.getLocation().distanceSquared(spot)))
            .collect(Collectors.groupingBy(Entity::getType, LinkedHashMap::new, Collectors.toList()));
        List<Meal> meals = new ArrayList<>();
        Set<EntityType> unfed = EnumSet.noneOf(EntityType.class);
        kinds.forEach((kind, animals) -> {
            if (animals.size() < 2) {
                return;
            }
            Material food = held.keySet().stream()
                .filter(animals.getFirst()::isBreedItem)
                .max(Comparator.comparingInt(held::get))
                .orElse(null);
            int pairs = food == null ? 0 : Math.min(animals.size(), held.get(food)) / 2;
            if (pairs == 0) {
                unfed.add(kind);
                return;
            }
            held.merge(food, -2 * pairs, Integer::sum);
            animals.stream().limit(2L * pairs).forEach(animal -> meals.add(new Meal(animal.getUniqueId(), food)));
        });
        return new Herd(meals, unfed);
    }

    /** Offers the food, following the animal a few times when it is out of reach. */
    private boolean serve(Meal meal) {
        for (int follow = 0; ; follow++) {
            retreat.check();
            if (body.main().call(() -> offer(meal))) {
                return true;
            }
            Location at = body.main().call(() -> Bukkit.getEntity(meal.animal()) instanceof Animals animal
                && ready(animal) ? animal.getLocation() : null);
            if (at == null || follow == MAX_FOLLOWS) {
                return false;
            }
            mover.walk(Goal.near(Pos.of(at), FEEDING_DISTANCE), retreat);
        }
    }

    /** Main thread. */
    private boolean offer(Meal meal) {
        Player player = body.player();
        if (!(Bukkit.getEntity(meal.animal()) instanceof Animals animal) || !ready(animal)
            || !Hands.hold(player, meal.food())) {
            return false;
        }
        Look.at(player, animal.getEyeLocation());
        return FakePlayer.useOn(player, animal);
    }

    /** Grown, rested since it last bred, and not already in love. */
    private static boolean ready(Animals animal) {
        return animal.isAdult() && animal.canBreed() && !animal.isLoveMode();
    }

    private static double horizontal(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }
}
