package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.type.Farmland;

/**
 * Creates a small moist farmland plot next to an anchor (trip start), instead of roaming
 * for natural water far away.
 */
public final class CropPlot {

    private static final int MAX_RADIUS = 3;
    private static final int WATER_NEAR = 3;
    private static final int WATER_FAR = 48;
    private static final int WATER_SCAN_BUDGET = 4096;
    private static final Set<Material> SOIL = EnumSet.of(Material.DIRT, Material.GRASS_BLOCK, Material.FARMLAND);

    private final Body body;
    private final Mover mover;
    private final Miner miner;
    private final Interactor interactor;

    public CropPlot(Body body, Mover mover, Miner miner, Interactor interactor) {
        this.body = body;
        this.mover = mover;
        this.miner = miner;
        this.interactor = interactor;
    }

    /**
     * Tills at least {@code plots} farmland cells within {@code radius} of {@code anchor},
     * ensures moisture with a nearby water source, and plants {@code seed} on each.
     */
    public int setup(Pos anchor, int plots, int radius, Material seed, Checkpoint checkpoint) {
        if (plots < 1 || plots > 9) {
            throw new ActionFailed("plot count must be 1..9");
        }
        int reach = Math.min(Math.max(radius, 1), MAX_RADIUS);
        returnToAnchor(anchor, checkpoint);
        List<Pos> soil = soilNear(anchor, reach);
        if (soil.size() < plots) {
            throw new ActionFailed("only " + soil.size() + " soil blocks within " + reach + " of " + anchor);
        }
        ensureWater(soil.getFirst(), anchor, checkpoint);
        int planted = 0;
        for (int i = 0; i < plots && i < soil.size(); i++) {
            checkpoint.check();
            Pos cell = soil.get(i);
            clearCover(cell, checkpoint);
            interactor.tillSoil(cell, checkpoint);
            interactor.plantCrop(cell, seed, checkpoint);
            verifyPlot(cell, seed);
            planted++;
        }
        verifyField(anchor, reach, plots, seed);
        return planted;
    }

    private List<Pos> soilNear(Pos anchor, int radius) {
        List<Pos> found = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = anchor.x() + dx;
                int z = anchor.z() + dz;
                Pos cell = surfaceSoil(x, z, anchor.y());
                if (cell == null) {
                    continue;
                }
                int y = cell.y();
                Material type = body.main().call(() -> body.live().type(x, y, z));
                if (!SOIL.contains(type)) {
                    continue;
                }
                Pos above = cell.offset(0, 1, 0);
                Material cover = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
                if (!Blocks.passable(cover) && !cover.isAir()) {
                    continue;
                }
                if (!cover.isAir() && !body.main().call(() -> body.policy().mayBreak(body.live(), above.x(), above.y(), above.z()))) {
                    continue;
                }
                found.add(cell);
            }
        }
        found.sort(Comparator.comparingDouble(p -> p.distanceSquared(anchor)));
        return found;
    }

    private void ensureWater(Pos soil, Pos tripAnchor, Checkpoint checkpoint) {
        if (body.main().call(() -> hasMoistureNear(soil, 4))) {
            return;
        }
        Pos stand = new Pos(tripAnchor.x(), tripAnchor.y(), tripAnchor.z());
        returnToAnchor(stand, checkpoint);
        fillBucketNearAnchor(stand, checkpoint);
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            pourSourceNear(soil, checkpoint);
            if (body.main().call(() -> hasMoistureNear(soil, 4))) {
                return;
            }
        }
        throw new ActionFailed("no moist farmland water within reach of " + soil);
    }

    private void returnToAnchor(Pos anchor, Checkpoint checkpoint) {
        Pos feet = mover.feet();
        if (feet.distanceSquared(anchor) > 9) {
            if (!mover.walk(Goal.near(anchor, 3), checkpoint)) {
                throw new ActionFailed("could not get back to the plot near " + anchor);
            }
        }
    }

    private Pos surfaceSoil(int x, int z, int aroundY) {
        return body.main().call(() -> {
            for (int y = aroundY + 2; y >= aroundY - 4; y--) {
                Material type = body.live().type(x, y, z);
                if (SOIL.contains(type)) {
                    return new Pos(x, y, z);
                }
            }
            return null;
        });
    }

    private void verifyField(Pos anchor, int radius, int plots, Material seed) {
        int farmland = 0;
        int crops = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = anchor.x() + dx;
                int z = anchor.z() + dz;
                Pos cell = surfaceSoil(x, z, anchor.y());
                if (cell == null) {
                    continue;
                }
                Material ground = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                if (ground == Material.FARMLAND) {
                    farmland++;
                    Material above = body.main().call(() -> body.live().type(cell.x(), cell.y() + 1, cell.z()));
                    if (!above.isAir() && above != seed && !above.name().endsWith("_SEEDS")) {
                        crops++;
                    } else if (above != Material.AIR) {
                        crops++;
                    }
                }
            }
        }
        if (farmland < plots) {
            throw new ActionFailed("only " + farmland + " farmland blocks near " + anchor + ", need " + plots);
        }
        if (crops < plots) {
            throw new ActionFailed("only " + crops + " crops planted near " + anchor + ", need " + plots);
        }
    }

    private void fillBucketNearAnchor(Pos anchor, Checkpoint checkpoint) {
        if (!body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)) > 0)) {
            return;
        }
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            return;
        }
        Pos water = nearestWater(anchor, WATER_NEAR);
        if (water == null) {
            water = nearestWater(anchor, WATER_FAR);
        }
        if (water == null) {
            return;
        }
        if (water.distanceSquared(anchor) > 9) {
            if (!mover.walk(Goal.near(water, 2), checkpoint)) {
                throw new ActionFailed("could not reach water at " + water);
            }
            interactor.useBucket(water, false, checkpoint);
            returnToAnchor(anchor, checkpoint);
            return;
        }
        interactor.useBucket(water, false, checkpoint);
    }

    private Pos nearestWater(Pos anchor, int radius) {
        return body.main().call(() -> {
            var live = body.live();
            Pos best = null;
            double bestDist = Double.MAX_VALUE;
            int checked = 0;
            for (int ring = 0; ring <= radius && checked < WATER_SCAN_BUDGET; ring++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dz = -ring; dz <= ring; dz++) {
                        if (ring > 0 && Math.abs(dx) != ring && Math.abs(dz) != ring) {
                            continue;
                        }
                        for (int dy = -1; dy <= 1; dy++) {
                            if (++checked > WATER_SCAN_BUDGET) {
                                return best;
                            }
                            int x = anchor.x() + dx;
                            int y = anchor.y() + dy;
                            int z = anchor.z() + dz;
                            if (!Blocks.water(live.type(x, y, z))) {
                                continue;
                            }
                            Pos cell = new Pos(x, y, z);
                            double dist = cell.distanceSquared(anchor);
                            if (dist < bestDist) {
                                bestDist = dist;
                                best = cell;
                            }
                        }
                    }
                }
            }
            return best;
        });
    }

    private void pourSourceNear(Pos soil, Checkpoint checkpoint) {
        if (!body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            throw new ActionFailed("need a water bucket to place a source near " + soil);
        }
        Pos hole = digWaterHole(soil, checkpoint);
        interactor.useBucket(hole, true, checkpoint);
        if (!body.main().call(() -> hasMoistureNear(soil, 4))) {
            throw new ActionFailed("pouring at " + hole + " did not moisten farmland near " + soil);
        }
    }

  /** One-block air cell at soil level beside the plot, dug out of dirt or grass if needed. */
    private Pos digWaterHole(Pos soil, Checkpoint checkpoint) {
        int y = soil.y();
        int[][] offsets = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (int[] d : offsets) {
            Pos cell = new Pos(soil.x() + d[0], y, soil.z() + d[1]);
            Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
            if (Blocks.passable(there) || Blocks.water(there)) {
                return cell;
            }
            if (SOIL.contains(there) && body.main().call(() -> body.policy().mayBreak(body.live(), cell.x(), y, cell.z()))) {
                checkpoint.check();
                if (!miner.mine(cell).confirmed()) {
                    continue;
                }
                Material after = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                if (Blocks.passable(after)) {
                    return cell;
                }
            }
        }
        throw new ActionFailed("no room to dig a water hole beside " + soil);
    }

    private boolean hasMoistureNear(Pos soil, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = soil.x() + dx;
                int z = soil.z() + dz;
                int y = soil.y();
                if (Blocks.water(body.live().type(x, y, z))) {
                    return true;
                }
                if (body.live().type(x, y, z) == Material.FARMLAND
                    && body.live().data(x, y, z) instanceof Farmland farm && farm.getMoisture() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private void clearCover(Pos soil, Checkpoint checkpoint) {
        Pos above = soil.offset(0, 1, 0);
        Material cover = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
        if (cover.isAir()) {
            return;
        }
        if (isFoliage(cover) && body.main().call(() -> body.policy().mayBreak(body.live(), above.x(), above.y(), above.z()))) {
            if (!miner.mine(above).confirmed()) {
                throw new ActionFailed("could not clear " + ItemSet.key(cover) + " above " + soil);
            }
        }
    }

    private void verifyPlot(Pos soil, Material seed) {
        Material ground = body.main().call(() -> body.live().type(soil.x(), soil.y(), soil.z()));
        if (ground != Material.FARMLAND) {
            throw new ActionFailed("expected farmland at " + soil + ", saw " + ItemSet.key(ground));
        }
        Pos above = soil.offset(0, 1, 0);
        Material crop = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
        if (crop.isAir()) {
            throw new ActionFailed("nothing planted above " + soil);
        }
    }

    public static boolean isFoliage(Material type) {
        if (type.isAir()) {
            return false;
        }
        return Tag.REPLACEABLE.isTagged(type) || Tag.LEAVES.isTagged(type) || Tag.CLIMBABLE.isTagged(type);
    }
}