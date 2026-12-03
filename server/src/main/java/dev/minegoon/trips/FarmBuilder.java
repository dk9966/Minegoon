package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Placer;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.WorldView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;

/**
 * Builds the {@link MobFarm} on the nearest open, level ground, stage by
 * stage from where a player could stand: up a pillar inside the shaft, along
 * the corridor, and back down taking the pillar with it.
 */
public final class FarmBuilder {

    /** How far from the helper a site is looked for, across and up or down. */
    private static final int SEARCH = 12;
    private static final int RISE = 3;

    private final Body body;
    private final Mover mover;
    private final Placer placer;

    public FarmBuilder(Body body, Mover mover, Placer placer) {
        this.body = body;
        this.mover = mover;
        this.placer = placer;
    }

    /** What the helper still has to get, such as "120 cobblestone". Empty when it holds everything. */
    public List<String> missing() {
        return body.main().call(() -> {
            List<String> missing = new ArrayList<>();
            MobFarm.bill().forEach((part, needed) -> {
                int lacking = needed - Hands.count(body.player(), accepted(part));
                if (lacking > 0) {
                    missing.add(lacking + " " + ItemSet.key(fetched(part)));
                }
            });
            return missing;
        });
    }

    /** Builds the farm and returns where to wait for it to run. */
    public Pos build() {
        Pos origin = site();
        if (!mover.walk(Goal.near(origin, 0), Checkpoint.NONE)) {
            throw new ActionFailed("couldn't get to the spot for the farm at " + origin);
        }
        for (MobFarm.Stage stage : MobFarm.STAGES) {
            boolean done = switch (stage) {
                case MobFarm.Place place -> {
                    placer.put(at(origin, place.cell()), data(place.part()));
                    yield true;
                }
                case MobFarm.Climb climb -> mover.pillar();
                case MobFarm.Walk walk -> mover.stepTo(at(origin, walk.feet()));
                case MobFarm.Drop drop -> mover.digDown();
            };
            if (!done) {
                throw new ActionFailed("got stuck building the farm at " + mover.feet());
            }
        }
        return at(origin, MobFarm.WAIT);
    }

    /** The nearest place with ground under the farm and nothing in its way. */
    private Pos site() {
        Pos feet = mover.feet();
        World world = body.main().call(body::world);
        int span = SEARCH + MobFarm.ARM + 1;
        BlockReader view = WorldView.capture(body.main(), world,
            feet.x() - span, feet.z() - span, feet.x() + span, feet.z() + span);
        List<Pos> near = new ArrayList<>();
        for (int dx = -SEARCH; dx <= SEARCH; dx++) {
            for (int dz = -SEARCH; dz <= SEARCH; dz++) {
                for (int dy = -RISE; dy <= RISE; dy++) {
                    near.add(feet.offset(dx, dy, dz));
                }
            }
        }
        near.sort(Comparator.comparingDouble(feet::distanceSquared));
        return near.stream().filter(origin -> clear(view, origin)).findFirst()
            .orElseThrow(() -> new ActionFailed("there is no open, level ground within " + SEARCH
                + " blocks for a farm, which is " + (2 * MobFarm.ARM + 3) + " blocks across and "
                + (MobFarm.HEIGHT + 4) + " tall"));
    }

    private static boolean clear(BlockReader view, Pos origin) {
        for (Pos cell : MobFarm.GROUND) {
            Pos at = at(origin, cell);
            if (!Blocks.ground(view.type(at.x(), at.y(), at.z()))) {
                return false;
            }
        }
        for (Pos cell : MobFarm.SPACE) {
            Pos at = at(origin, cell);
            Material there = view.type(at.x(), at.y(), at.z());
            if (!Blocks.passable(there) || Blocks.fluid(there)) {
                return false;
            }
        }
        return true;
    }

    private BlockData data(MobFarm.Part part) {
        return body.main().call(() -> {
            Material held = Hands.mostOf(body.player(), accepted(part));
            if (held == null) {
                throw new ActionFailed("has no " + ItemSet.key(fetched(part)) + " to place");
            }
            return Bukkit.createBlockData(held, part.state());
        });
    }

    /** The item to go and get for a part. */
    public static Material fetched(MobFarm.Part part) {
        return switch (part) {
            case COBBLESTONE -> Material.COBBLESTONE;
            case TRAPDOOR -> Material.OAK_TRAPDOOR;
            case HOPPER -> Material.HOPPER;
            case CHEST -> Material.CHEST;
        };
    }

    /** Any wooden trapdoor does as well as oak. */
    private static ItemSet accepted(MobFarm.Part part) {
        return part == MobFarm.Part.TRAPDOOR ? ItemSet.of(Tag.WOODEN_TRAPDOORS.getValues()) : ItemSet.of(fetched(part));
    }

    private static Pos at(Pos origin, Pos cell) {
        return origin.offset(cell.x(), cell.y(), cell.z());
    }
}
