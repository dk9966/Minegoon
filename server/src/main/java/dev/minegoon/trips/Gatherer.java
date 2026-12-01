package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Digging;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.planner.Step;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import dev.minegoon.world.WorldView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Getting things from what is in sight: walking to blocks or animals that drop
 * what is wanted, and collecting the drops. It does not go looking: when
 * nothing more is in sight it stops and says so, and the model chooses where
 * to look next.
 */
public final class Gatherer {

    private static final int MAX_CANDIDATES = 64;
    private static final int RESCAN_EVERY = 8;
    private static final double HIT_RANGE = 2.8;
    private static final int MAX_CHASES = 24;
    /** Targets in a row it could not get to before it gives up on the rest in sight. */
    private static final int MISSES = 3;
    /** A target it could not get to rules out its neighbours too, such as the rest of a lake. */
    private static final int UNREACHED_NEAR = 3;

    private final Body body;
    private final Mover mover;
    private final Miner miner;
    private final Pickup pickup;
    private final Retreat retreat;
    private final Vision vision;

    public Gatherer(Body body, Mover mover, Miner miner, Pickup pickup, Retreat retreat, Vision vision) {
        this.body = body;
        this.mover = mover;
        this.miner = miner;
        this.pickup = pickup;
        this.retreat = retreat;
        this.vision = vision;
    }

    /**
     * Mines blocks in sight until the inventory holds {@code target} of the item.
     * With {@code wearOut}, a nearly broken tool is used until it breaks.
     */
    public void gather(Step.Gather step, int target, boolean wearOut) {
        Set<Material> minable = body.main().call(() -> harvestable(step.blocks()));
        String what = ItemSet.of(step.blocks()).name().replace('_', ' ');
        if (minable.isEmpty()) {
            throw new ActionFailed("I don't have a tool that can harvest " + what);
        }
        Deque<Pos> candidates = new ArrayDeque<>();
        Checkpoint checkpoint = wearOut ? retreat
            : retreat.guarding(neededFor(minable), () -> !candidates.isEmpty());
        Set<Pos> skipped = new HashSet<>();
        List<Pos> unreached = new ArrayList<>();
        int minedSinceLook = 0;
        int misses = 0;
        while (count(step.item()) < target) {
            checkpoint.check();
            if (candidates.isEmpty() || minedSinceLook == RESCAN_EVERY) {
                candidates.clear();
                candidates.addAll(vision.blocks(minable, MAX_CANDIDATES,
                    takeable(skipped, step.ripe()).and(candidate -> away(unreached, candidate.pos()))));
                minedSinceLook = 0;
                if (candidates.isEmpty()) {
                    throw new ActionFailed("no more " + what + " in sight");
                }
            }
            Pos block = candidates.poll();
            skipped.add(block);
            if (!body.main().call(() -> minable.contains(body.live().type(block.x(), block.y(), block.z())))) {
                continue;
            }
            if (!mover.walk(Goal.reach(block), checkpoint)) {
                unreached.add(block);
                candidates.clear();
                if (++misses >= MISSES) {
                    throw new ActionFailed("I couldn't get to the " + what + " in sight");
                }
                continue;
            }
            misses = 0;
            if (miner.mine(block).confirmed()) {
                minedSinceLook++;
                vision.touched(block);
                body.main().sleep(10);
                pickup.collect(block, 4, checkpoint);
            }
        }
    }

    /** Hunts animals in sight until the inventory holds {@code target} of the item. */
    public void hunt(Step.Hunt step, int target) {
        String what = step.mobs().stream().sorted().map(Prospector::key).collect(Collectors.joining(" or "));
        int escapes = 0;
        while (count(step.item()) < target) {
            retreat.check();
            List<UUID> prey = vision.creatures(step.mobs(), dropping(step.item()), 1);
            if (prey.isEmpty()) {
                throw new ActionFailed("no more " + what + " in sight");
            }
            Pos fell = chase(prey.getFirst(), retreat);
            if (fell == null) {
                if (++escapes >= MISSES) {
                    throw new ActionFailed("the " + what + " kept getting away");
                }
                continue;
            }
            escapes = 0;
            body.main().sleep(10);
            pickup.collect(fell, 5, retreat);
        }
    }

    /** A sheep drops wool of its own colour only, and none once sheared. */
    private static Predicate<Entity> dropping(ItemSet items) {
        boolean wool = items.members().stream().anyMatch(Tag.WOOL::isTagged);
        return entity -> !wool || !(entity instanceof Sheep sheep)
            || !sheep.isSheared() && items.contains(Material.matchMaterial(sheep.getColor().name() + "_WOOL"));
    }

    private Predicate<Vision.Candidate> takeable(Set<Pos> skipped, boolean ripe) {
        return candidate -> {
            Pos pos = candidate.pos();
            WorldView view = candidate.view();
            return !skipped.contains(pos)
                && (!ripe || mature(view, pos))
                && body.policy().mayBreak(view, pos.x(), pos.y(), pos.z())
                && !Digging.floodsIfOpened(view, pos.x(), pos.y(), pos.z());
        };
    }

    private static boolean away(List<Pos> unreached, Pos target) {
        return unreached.stream().noneMatch(pos -> pos.distanceSquared(target) <= UNREACHED_NEAR * UNREACHED_NEAR);
    }

    private int count(ItemSet item) {
        return body.main().call(() -> Hands.count(body.player(), item));
    }

    /** The target blocks the helper's current tools will actually get drops from. */
    private Set<Material> harvestable(Set<Material> blocks) {
        List<ItemStack> tools = Hands.tools(body.player());
        Set<Material> minable = EnumSet.noneOf(Material.class);
        for (Material material : blocks) {
            BlockData data = material.createBlockData();
            if (!data.requiresCorrectToolForDrops() || tools.stream().anyMatch(data::isPreferredTool)) {
                minable.add(material);
            }
        }
        return minable;
    }

    private static Predicate<ItemStack> neededFor(Set<Material> blocks) {
        List<BlockData> picky = blocks.stream()
            .map(Material::createBlockData)
            .filter(BlockData::requiresCorrectToolForDrops)
            .toList();
        return stack -> !picky.isEmpty() && picky.stream().anyMatch(data -> data.isPreferredTool(stack));
    }

    private static boolean mature(WorldView view, Pos pos) {
        return view.data(pos.x(), pos.y(), pos.z()) instanceof org.bukkit.block.data.Ageable age
            && age.getAge() >= age.getMaximumAge();
    }

    /**
     * Follows and hits the animal. Returns where it fell, including when the
     * killing blow is only visible a tick later, or null if it got away alive.
     */
    private Pos chase(UUID id, Checkpoint checkpoint) {
        Pos last = null;
        for (int attempt = 0; attempt < MAX_CHASES; attempt++) {
            checkpoint.check();
            Glance seen = body.main().call(() -> glance(id));
            if (seen == null || !seen.alive()) {
                return seen == null ? last : Pos.of(seen.at());
            }
            last = Pos.of(seen.at());
            boolean close = body.main().call(() -> body.player().getLocation().distance(seen.at()) <= HIT_RANGE);
            if (!close) {
                mover.walk(Goal.near(last, HIT_RANGE - 0.5), checkpoint);
                continue;
            }
            Pos fell = body.main().call(() -> strike(id));
            if (fell != null) {
                return fell;
            }
            body.main().sleep(4);
        }
        return null;
    }

    /** Where the animal is. Null when it is already gone. Main thread. */
    private static Glance glance(UUID id) {
        return Bukkit.getEntity(id) instanceof LivingEntity prey ? new Glance(prey.getLocation(), !prey.isDead()) : null;
    }

    /** One swing. Where the animal fell, or null when that swing left it standing. Main thread. */
    private Pos strike(UUID id) {
        Player player = body.player();
        Material held = player.getInventory().getItemInMainHand().getType();
        Fighter.wield(player);
        boolean swapped = player.getInventory().getItemInMainHand().getType() != held;
        if (!(Bukkit.getEntity(id) instanceof LivingEntity prey) || swapped || player.getAttackCooldown() < 0.9f) {
            return null;
        }
        Look.at(player, prey.getEyeLocation());
        player.attack(prey);
        player.swingMainHand();
        return prey.isDead() ? Pos.of(prey.getLocation()) : null;
    }

    /** An animal at one moment. {@code alive} is false once it has fallen and the drops are at {@code at}. */
    private record Glance(Location at, boolean alive) {
    }
}
