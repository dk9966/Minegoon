package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Receipt;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.FarmlandHydration;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Sight;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.data.type.Farmland;

/**
 * Creates a small moist farmland plot next to an anchor (trip start), instead of roaming
 * for natural water far away.
 */
public final class CropPlot {

    private static final int MAX_RADIUS = 12;
    private static final int PATCH_RADIUS = 3;
    private static final int WATER_NEAR = 4;
    private static final int CROP_VERIFY_DY = 4;
    private static final int WATER_FAR = 48;
    private static final int SURFACE_FINE_RADIUS = 16;
    private static final long PLOT_BUDGET_MS = 90_000;
    /** ~30s at 20 tps for random-tick farmland moisture after planting. */
    private static final int MOISTURE_WAIT_TICKS = 600;
    private static final double STAND_RANGE = 2.2;

    private static final Set<Material> TILLABLE = EnumSet.of(Material.DIRT, Material.GRASS_BLOCK);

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
        int patchRadius = Math.min(reach, PATCH_RADIUS);
        PlotProgress progress = new PlotProgress(plots);
        long deadline = System.currentTimeMillis() + PLOT_BUDGET_MS;
        Checkpoint budget = () -> {
            checkpoint.check();
            if (System.currentTimeMillis() > deadline) {
                throw progress.budgetFail(PLOT_BUDGET_MS);
            }
        };
        try {
            mover.clearRouteMemory();
            returnToAnchor(anchor, budget);
            PlotPatch patch = findPatch(anchor, reach, patchRadius, plots);
            Pos waterCell = prepareWater(patch, anchor, progress, budget);
            progress.waterAt = waterCell;
            int planted = plantAroundWater(waterCell, patch, plots, seed, progress, budget);
            if (planted >= plots && cropWorkComplete(progress)) {
                return planted;
            }
            if (planted < plots) {
                for (Pos soil : patch.tillable()) {
                    if (planted >= plots) {
                        break;
                    }
                    budget.check();
                    if (soil.equals(waterCell) || isWaterColumn(soil, waterCell)) {
                        continue;
                    }
                    clearCover(soil, budget);
                    if (!tryTillAndPlant(soil, waterCell, seed, progress, budget)) {
                        continue;
                    }
                    verifyPlot(soil, seed, waterCell);
                    progress.plantedSoils.add(soil);
                    progress.crops++;
                    planted++;
                }
            }
            if (planted < plots) {
                throw progress.fail("only tilled and planted " + planted + " of " + plots + " near " + patch.center());
            }
            if (!cropWorkComplete(progress)) {
                awaitFarmlandMoisture(progress.plantedSoils, progress);
                verifyField(progress.waterAt != null ? progress.waterAt : patch.center(), reach, plots, seed);
            }
            return planted;
        } catch (ActionFailed failed) {
            throw progress.wrap(failed);
        }
    }

    static final class PlotProgress {
        final int need;
        int farmland;
        int crops;
        Pos waterAt;
        String blocked = "";
        final List<Pos> plantedSoils = new ArrayList<>();

        PlotProgress(int need) {
            this.need = need;
        }

        String summary() {
            String water = waterAt == null ? "not poured" : waterAt.toString();
            String block = blocked.isBlank() ? "" : "; blocked by " + blocked;
            return farmland + "/" + need + " farmland tilled; " + crops + "/" + need + " crops; water at " + water
                + block;
        }

        ActionFailed budgetFail(long budgetMs) {
            return new ActionFailed("crop plot budget exhausted after " + (budgetMs / 1000) + "s — " + summary());
        }

        ActionFailed fail(String detail) {
            return new ActionFailed(detail + " — " + summary());
        }

        ActionFailed wrap(ActionFailed failed) {
            String msg = failed.getMessage();
            if (msg != null && msg.contains("farmland tilled")) {
                return failed;
            }
            return new ActionFailed(msg + " — " + summary());
        }
    }

    /** Ground block that a hoe can turn into farmland. */
    public static boolean isTillableGround(Material type) {
        return type != null && TILLABLE.contains(type);
    }

    /** Soil block Y at a column, searching around feet height. */
    public static int soilSurfaceY(dev.minegoon.world.BlockReader live, int x, int z, int feetY) {
        for (int y = feetY + 1; y >= feetY - 6; y--) {
            Material type = live.type(x, y, z);
            if (isTillableGround(type) || type == Material.FARMLAND || type == Material.DIRT_PATH) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    record PlotPatch(Pos center, List<Pos> tillable) {
    }

    private PlotPatch findPatch(Pos tripFeet, int searchRadius, int patchRadius, int need) {
        return body.main().call(() -> {
            PlotPatch best = null;
            double bestScore = Double.MAX_VALUE;
            int reach = Math.max(searchRadius, patchRadius);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int x = tripFeet.x() + dx;
                    int z = tripFeet.z() + dz;
                    int waterY = soilSurfaceY(body.live(), x, z, tripFeet.y());
                    if (waterY == Integer.MIN_VALUE) {
                        continue;
                    }
                    PlotPatch candidate = clusterAroundWater(body.live(), x, waterY, z, need, tripFeet.y());
                    if (candidate == null) {
                        continue;
                    }
                    double score = patchScore(body.live(), candidate, tripFeet);
                    if (score < bestScore) {
                        bestScore = score;
                        best = candidate;
                    }
                }
            }
            if (best == null) {
                throw new ActionFailed("no dry plot with " + need + " hydrated tillable cells near " + tripFeet);
            }
            return best;
        });
    }

    /** Tillable cells within 4 blocks of a water hole whose Y can receive hydration from source at waterY. */
    static PlotPatch clusterAroundWater(dev.minegoon.world.BlockReader live, int waterX, int waterY, int waterZ,
                                        int need, int feetY) {
        Material atHole = live.type(waterX, waterY, waterZ);
        if (atHole == Material.DIRT_PATH || (Blocks.water(atHole) && atHole != Material.WATER)) {
            return null;
        }
        if (flowingWaterNear(live, waterX, waterY, waterZ, 2)) {
            return null;
        }
        if (!waterBasinWalled(live, waterX, waterY, waterZ)) {
            return null;
        }
        Pos water = new Pos(waterX, waterY, waterZ);
        List<Pos> tillable = new ArrayList<>();
        for (int dx = -WATER_NEAR; dx <= WATER_NEAR; dx++) {
            for (int dz = -WATER_NEAR; dz <= WATER_NEAR; dz++) {
                if (chebyshev(dx, dz) > WATER_NEAR) {
                    continue;
                }
                int x = waterX + dx;
                int z = waterZ + dz;
                if (x == waterX && z == waterZ) {
                    continue;
                }
                int y = soilSurfaceY(live, x, z, feetY);
                if (y == Integer.MIN_VALUE || y > waterY || !soilHydratesFromWater(y, waterY)) {
                    continue;
                }
                Material type = live.type(x, y, z);
                if (!isTillableGround(type) || Blocks.water(type)) {
                    continue;
                }
                Pos above = new Pos(x, y + 1, z);
                Material cover = live.type(above.x(), above.y(), above.z());
                if (cover != Material.AIR && !isFoliageOrReplaceable(cover)) {
                    continue;
                }
                tillable.add(new Pos(x, y, z));
            }
        }
        if (tillable.size() < need) {
            return null;
        }
        tillable.sort(Comparator.comparingDouble(p -> p.distanceSquared(water)));
        return new PlotPatch(water, tillable);
    }

  /** Water at {@code waterY} hydrates farmland at the same Y or one block below (vanilla spread). */
    static boolean soilHydratesFromWater(int soilY, int waterY) {
        return soilY == waterY || soilY == waterY - 1;
    }

    /** True when the four horizontal neighbours at source Y are solid so a 1×1 pour stays contained. */
    static boolean waterBasinWalled(dev.minegoon.world.BlockReader live, int waterX, int waterY, int waterZ) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            if (!solidBasinWall(live.type(waterX + d[0], waterY, waterZ + d[1]))) {
                return false;
            }
        }
        return solidBasinWall(live.type(waterX, waterY - 1, waterZ));
    }

    private static boolean solidBasinWall(Material material) {
        if (material == null || material == Material.AIR || Blocks.water(material)
            || material == Material.LAVA) {
            return false;
        }
        try {
            return material.isSolid() && !Blocks.passable(material);
        } catch (Throwable registryUnavailable) {
            return material == Material.DIRT || material == Material.GRASS_BLOCK
                || material == Material.STONE || material == Material.COBBLESTONE;
        }
    }

    static int chebyshev(int dx, int dz) {
        return Math.max(Math.abs(dx), Math.abs(dz));
    }

    private static boolean isFoliageOrReplaceable(Material cover) {
        try {
            return Blocks.passable(cover) || isFoliage(cover) || cover == Material.SNOW
                || Tag.REPLACEABLE.isTagged(cover);
        } catch (Throwable registryUnavailable) {
            return isFoliage(cover) || cover == Material.SHORT_GRASS || cover == Material.TALL_GRASS;
        }
    }

    private static boolean flowingWaterNear(dev.minegoon.world.BlockReader live, int cx, int cy, int cz, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Material type = live.type(cx + dx, cy, cz + dz);
                if (Blocks.water(type) && type != Material.WATER) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double patchScore(dev.minegoon.world.BlockReader live, PlotPatch patch, Pos tripFeet) {
        long leaves = patch.tillable().stream().filter(p -> {
            Material above = live.type(p.x(), p.y() + 1, p.z());
            try {
                return Tag.LEAVES.isTagged(above);
            } catch (Throwable registryUnavailable) {
                return false;
            }
        }).count();
        return tripFeet.distanceSquared(patch.center()) + leaves * 2.0;
    }

    private boolean hasFlowingWaterNear(Pos center, int radius) {
        return flowingWaterNear(body.live(), center.x(), center.y(), center.z(), radius);
    }

    private Pos prepareWater(PlotPatch patch, Pos tripAnchor, PlotProgress progress, Checkpoint checkpoint) {
        Pos center = patch.center();
        Pos existing = body.main().call(() -> waterSourceNear(body.live(), center, WATER_NEAR));
        if (existing == null) {
            existing = nearestWaterCell(center, WATER_NEAR);
        }
        if (existing != null) {
            progress.waterAt = existing;
            return existing;
        }
        if (body.main().call(() -> hasMoistureNear(center, WATER_NEAR))) {
            progress.waterAt = center;
            return center;
        }
        returnToAnchor(tripAnchor, checkpoint);
        Pos hole = digWaterHole(patch, checkpoint);
        if (body.main().call(() -> waterSourceAt(hole))) {
            progress.waterAt = hole;
            return hole;
        }
        fillBucketIfNeeded(tripAnchor, checkpoint);
        if (!body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            throw new ActionFailed("need a filled water bucket at the plot near " + center);
        }
        returnToAnchor(tripAnchor, checkpoint);
        clearColumnAbove(hole, checkpoint);
        walkNearCell(hole, checkpoint);
        interactor.pourWaterSource(hole, checkpoint);
        final Pos dug = hole;
        if (!body.main().call(() -> Interactor.waterSourceAtBasin(body.live(), dug))) {
            throw new ActionFailed("pouring at " + dug + " left no water source block in the basin");
        }
        Pos waterCell = dug;
        final Pos moistCheck = waterCell;
        if (!body.main().call(() -> hasMoistureNear(center, 4) || FarmlandHydration.waterInfluences(body.live(),
            center.x(), center.y(), center.z()))) {
            throw new ActionFailed("water at " + moistCheck + " did not moisten farmland near " + center);
        }
        return waterCell;
    }

    private int plantAroundWater(Pos water, PlotPatch patch, int plots, Material seed, PlotProgress progress,
                                 Checkpoint checkpoint) {
        List<Pos> ring = new ArrayList<>(patch.tillable());
        ring.sort(Comparator.comparingDouble(p -> p.distanceSquared(water)));
        int planted = 0;
        for (Pos soil : ring) {
            if (planted >= plots) {
                break;
            }
            checkpoint.check();
            if (isWaterColumn(soil, water)) {
                continue;
            }
            clearCover(soil, checkpoint);
            if (!tryTillAndPlant(soil, water, seed, progress, checkpoint)) {
                continue;
            }
            verifyPlot(soil, seed, water);
            progress.plantedSoils.add(soil);
            progress.crops++;
            planted++;
        }
        return planted;
    }

    private Pos nearestWaterCell(Pos center, int radius) {
        Pos water = nearestWater(center, radius);
        if (water == null || water.distanceSquared(center) > radius * radius) {
            return null;
        }
        return water;
    }

    private void fillBucketIfNeeded(Pos anchor, Checkpoint checkpoint) {
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            return;
        }
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)) == 0)) {
            throw new ActionFailed("need an empty bucket to carry water to the plot near " + anchor);
        }
        Pos water = nearestWater(anchor, WATER_NEAR);
        if (water == null) {
            water = nearestWater(anchor, WATER_FAR);
        }
        if (water == null) {
            throw new ActionFailed("no water source within " + WATER_FAR + " blocks of " + anchor);
        }
        if (water.distanceSquared(anchor) > 9) {
            if (!mover.walk(Goal.nearWithoutPillar(water, 2), checkpoint)) {
                throw new ActionFailed("could not reach water at " + water);
            }
            interactor.useBucket(water, false, checkpoint);
            verifyWaterBucket("scooping at " + water);
            returnToAnchor(anchor, checkpoint);
            return;
        }
        interactor.useBucket(water, false, checkpoint);
        verifyWaterBucket("scooping at " + water);
    }

    private boolean tryTillAndPlant(Pos soil, Pos water, Material seed, PlotProgress progress, Checkpoint checkpoint) {
        try {
            if (!approachDryAdjacent(soil, water, checkpoint)) {
                progress.blocked = "could not stand beside " + soil;
                return false;
            }
            interactor.tillSoilFromStand(soil, checkpoint);
            progress.farmland++;
            interactor.plantCropFromStand(soil, seed, checkpoint);
            return true;
        } catch (ActionFailed failed) {
            progress.blocked = failed.getMessage();
            return false;
        }
    }

    private boolean approachDryAdjacent(Pos soil, Pos water, Checkpoint checkpoint) {
        return approachAdjacentStand(soil, water, checkpoint, true)
            || approachAdjacentStand(soil, water, checkpoint, false);
    }

    /**
     * @param avoidFarmland when true, skip footing on existing farmland (prefer dry dirt/grass neighbours).
     */
    private boolean approachAdjacentStand(Pos soil, Pos water, Checkpoint checkpoint, boolean avoidFarmland) {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            Pos ground = soil.offset(d[0], 0, d[1]);
            if (water != null && (ground.equals(water) || isWaterColumn(ground, water))) {
                continue;
            }
            Material under = body.main().call(() -> body.live().type(ground.x(), ground.y(), ground.z()));
            if (Blocks.water(under) || Blocks.passable(under)) {
                continue;
            }
            boolean onFarmland = under == Material.FARMLAND;
            if (avoidFarmland && onFarmland) {
                continue;
            }
            Pos stand = new Pos(ground.x(), soil.y() + 1, ground.z());
            if (mover.walk(Goal.nearWithoutPillar(stand, STAND_RANGE), checkpoint) && canReachSoil(soil)) {
                return true;
            }
        }
        return false;
    }

    private boolean canReachSoil(Pos soil) {
        Pos feet = mover.feet();
        return body.main().call(() -> Goal.reach(soil).reached(body.live(), feet)
            && lineOfSightSoil(soil, feet));
    }

    private boolean lineOfSightSoil(Pos soil, Pos feet) {
        double ex = feet.x() + 0.5;
        double ey = feet.y() + Goal.EYE_HEIGHT;
        double ez = feet.z() + 0.5;
        double tx = soil.x() + 0.5;
        double ty = soil.y() + 0.5;
        double tz = soil.z() + 0.5;
        return Sight.clearIgnoring(body.live(), ex, ey, ez, tx, ty, tz, soil.x(), soil.y(), soil.z());
    }

    private boolean isWaterColumn(Pos cell, Pos water) {
        return cell.x() == water.x() && cell.z() == water.z();
    }

    private void returnToAnchor(Pos anchor, Checkpoint checkpoint) {
        Pos feet = mover.feet();
        if (feet.distanceSquared(anchor) > 9) {
            if (!mover.walk(Goal.nearWithoutPillar(anchor, 3), checkpoint)) {
                throw new ActionFailed("could not get back to the plot near " + anchor);
            }
        }
    }

    private void verifyField(Pos center, int radius, int plots, Material seed) {
        int farmland = 0;
        int crops = 0;
        int midY = center.y();
        int yMin = midY - 1;
        int yMax = midY + CROP_VERIFY_DY;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = center.x() + dx;
                int z = center.z() + dz;
                for (int y = yMin; y <= yMax; y++) {
                    final int soilY = y;
                    Material ground = body.main().call(() -> body.live().type(x, soilY, z));
                    if (ground != Material.FARMLAND) {
                        continue;
                    }
                    farmland++;
                    Material above = body.main().call(() -> body.live().type(x, soilY + 1, z));
                    if (above != Material.AIR) {
                        crops++;
                    }
                }
            }
        }
        if (farmland < plots) {
            throw new ActionFailed("only " + farmland + " farmland blocks near " + center + ", need " + plots);
        }
        if (crops < plots) {
            throw new ActionFailed("only " + crops + " crops planted near " + center + ", need " + plots);
        }
        int hydrated = body.main().call(() -> {
            List<Pos> soils = new ArrayList<>();
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int y = yMin; y <= yMax; y++) {
                        if (body.live().type(center.x() + dx, y, center.z() + dz) == Material.FARMLAND) {
                            soils.add(new Pos(center.x() + dx, y, center.z() + dz));
                        }
                    }
                }
            }
            return countHydratedPlanted(body.live(), soils);
        });
        if (hydrated < plots) {
            throw new ActionFailed("only " + hydrated + "/" + plots + " farmland blocks are hydrated near " + center
                + " — task NOT done yet");
        }
    }

    private void verifyWaterBucket(String step) {
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            return;
        }
        throw new ActionFailed(step + " did not fill a water bucket");
    }

    private Pos nearestWater(Pos anchor, int radius) {
        int cap = Math.min(radius, WATER_FAR);
        return body.main().call(() -> {
            World world = body.world();
            var live = body.live();
            WaterPick pick = new WaterPick();
            int ax = anchor.x();
            int az = anchor.z();
            for (int ring = 0; ring <= Math.min(cap, SURFACE_FINE_RADIUS); ring++) {
                scanWaterRing(ax, az, ring, 1, world, live, anchor, pick);
            }
            for (int ring = SURFACE_FINE_RADIUS + 2; ring <= cap; ring += 2) {
                scanWaterRing(ax, az, ring, 2, world, live, anchor, pick);
            }
            return pick.best;
        });
    }

    private static final class WaterPick {
        private Pos best;
        private double bestDist = Double.MAX_VALUE;

        private void offer(Pos cell, Pos anchor) {
            double dist = cell.distanceSquared(anchor);
            if (dist < bestDist) {
                bestDist = dist;
                best = cell;
            }
        }
    }

    private static void scanWaterRing(int ax, int az, int ring, int stride, World world,
                                      dev.minegoon.world.BlockReader live, Pos anchor, WaterPick pick) {
        if (ring == 0) {
            offerWaterColumn(ax, az, world, live, anchor, pick);
            return;
        }
        for (int dx = -ring; dx <= ring; dx += stride) {
            offerWaterColumn(ax + dx, az - ring, world, live, anchor, pick);
            offerWaterColumn(ax + dx, az + ring, world, live, anchor, pick);
        }
        for (int dz = -ring + stride; dz <= ring - stride; dz += stride) {
            offerWaterColumn(ax - ring, az + dz, world, live, anchor, pick);
            offerWaterColumn(ax + ring, az + dz, world, live, anchor, pick);
        }
    }

    private static void offerWaterColumn(int x, int z, World world, dev.minegoon.world.BlockReader live, Pos anchor,
                                           WaterPick pick) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        int topY = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        for (int dy = -1; dy <= 1; dy++) {
            int y = topY + dy;
            if (!Blocks.water(live.type(x, y, z))) {
                continue;
            }
            pick.offer(new Pos(x, y, z), anchor);
        }
    }

    private void clearColumnAbove(Pos cell, Checkpoint checkpoint) {
        for (int dy = 1; dy <= 3; dy++) {
            Pos above = cell.offset(0, dy, 0);
            Material cover = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
            if (cover.isAir()) {
                continue;
            }
            if (!isFoliage(cover) && cover != Material.SNOW && !Tag.REPLACEABLE.isTagged(cover)) {
                break;
            }
            if (!body.main().call(() -> body.policy().mayBreak(body.live(), above.x(), above.y(), above.z()))) {
                throw new ActionFailed("cannot clear " + ItemSet.key(cover) + " above water hole at " + cell);
            }
            if (!miner.mine(above).confirmed()) {
                throw new ActionFailed("could not clear " + ItemSet.key(cover) + " above water hole at " + cell);
            }
        }
    }

    private boolean existingWaterNearPatch(PlotPatch patch, int radius) {
        if (patch.tillable().size() < 4) {
            return false;
        }
        Pos center = patch.center();
        Pos water = nearestWater(center, radius);
        return water != null && water.distanceSquared(center) <= radius * radius;
    }

    private Pos digWaterHole(PlotPatch patch, Checkpoint checkpoint) {
        Set<Pos> tried = new HashSet<>();
        List<Pos> candidates = new ArrayList<>();
        candidates.add(patch.center());
        candidates.addAll(patch.tillable());
        String lastError = null;
        for (Pos cell : candidates) {
            if (!tried.add(cell)) {
                continue;
            }
            checkpoint.check();
            try {
                return openWaterHoleCell(cell, checkpoint);
            } catch (ActionFailed failed) {
                lastError = failed.getMessage();
            }
        }
        throw new ActionFailed(lastError == null ? "could not dig a water hole in the plot near " + patch.center()
            : lastError);
    }

    private Pos openWaterHoleCell(Pos center, Checkpoint checkpoint) {
        Material there = body.main().call(() -> body.live().type(center.x(), center.y(), center.z()));
        if (Blocks.passable(there) || Blocks.water(there)) {
            return center;
        }
        if (!isTillableGround(there)) {
            throw new ActionFailed("cannot dig a water hole through " + ItemSet.key(there) + " at " + center);
        }
        if (!mover.walk(Goal.reach(center), checkpoint)
            && !mover.walk(Goal.nearWithoutPillar(center, 2.2), checkpoint)) {
            throw new ActionFailed("could not reach " + center + " to dig for water");
        }
        Material below = body.main().call(() -> body.live().type(center.x(), center.y() - 1, center.z()));
        if (Blocks.passable(below) && !Blocks.water(below)) {
            throw new ActionFailed("water hole at " + center + " has no solid block below");
        }
        boolean allowWater = isTillableGround(there);
        Receipt dug = miner.mine(center, false, allowWater);
        if (!dug.confirmed()) {
            throw new ActionFailed(dug.observed() == null || dug.observed().isBlank()
                ? "could not dig a water hole at " + center
                : dug.observed());
        }
        Material after = body.main().call(() -> body.live().type(center.x(), center.y(), center.z()));
        if (!Blocks.passable(after)) {
            throw new ActionFailed("digging at " + center + " did not open a hole for water");
        }
        return center;
    }

    private boolean hasMoistureNear(Pos soil, int radius) {
        int y = soil.y();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = soil.x() + dx;
                int z = soil.z() + dz;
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
        if ((isFoliage(cover) || cover == Material.SNOW || Tag.REPLACEABLE.isTagged(cover))
            && body.main().call(() -> body.policy().mayBreak(body.live(), above.x(), above.y(), above.z()))) {
            if (!miner.mine(above).confirmed()) {
                throw new ActionFailed("could not clear " + ItemSet.key(cover) + " above " + soil);
            }
        }
    }

    private void verifyPlot(Pos soil, Material seed, Pos water) {
        Material ground = body.main().call(() -> body.live().type(soil.x(), soil.y(), soil.z()));
        if (ground != Material.FARMLAND) {
            throw new ActionFailed("expected farmland at " + soil + ", saw " + ItemSet.key(ground));
        }
        Pos above = soil.offset(0, 1, 0);
        Material crop = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
        if (crop.isAir()) {
            throw new ActionFailed("nothing planted above " + soil);
        }
        if (water != null && !soilHydratesFromWater(soil.y(), water.y())) {
            throw new ActionFailed("farmland at " + soil + " cannot hydrate from water at " + water);
        }
        if (!body.main().call(() -> FarmlandHydration.waterInfluences(body.live(), soil.x(), soil.y(), soil.z())
            || FarmlandHydration.moist(body.live(), soil.x(), soil.y(), soil.z()))) {
            throw new ActionFailed("farmland at " + soil + " is not near a water source");
        }
    }

    private void awaitFarmlandMoisture(List<Pos> plantedSoils, PlotProgress progress) {
        for (int tick = 0; tick < MOISTURE_WAIT_TICKS; tick++) {
            if (body.main().call(() -> hydrationSatisfied(body.live(), plantedSoils, progress.need))) {
                return;
            }
            body.main().sleep(1);
        }
        int hydrated = body.main().call(() -> countHydratedPlanted(body.live(), plantedSoils));
        throw new ActionFailed("only " + hydrated + "/" + progress.need + " farmland blocks are hydrated — task NOT done yet — "
            + progress.summary());
    }

    private boolean cropWorkComplete(PlotProgress progress) {
        if (progress.crops < progress.need || progress.plantedSoils.size() < progress.need) {
            return false;
        }
        return body.main().call(() -> hydrationSatisfied(body.live(), progress.plantedSoils, progress.need));
    }

    private boolean waterSourceAt(Pos cell) {
        return body.main().call(() -> {
            Material type = body.live().type(cell.x(), cell.y(), cell.z());
            return type == Material.WATER || Interactor.waterSourceAtBasin(body.live(), cell);
        });
    }

    private void walkNearCell(Pos cell, Checkpoint checkpoint) {
        if (!mover.walk(Goal.nearWithoutPillar(cell, 2.0), checkpoint)) {
            mover.walk(Goal.reach(cell.offset(0, -1, 0)), checkpoint);
        }
    }

    /** Source water within Chebyshev {@code radius} on the horizontal plane around {@code center}. */
    static Pos waterSourceNear(dev.minegoon.world.BlockReader live, Pos center, int radius) {
        int cx = center.x();
        int cy = center.y();
        int cz = center.z();
        Pos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (chebyshev(dx, dz) > radius) {
                    continue;
                }
                for (int dy = -2; dy <= 2; dy++) {
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    Material type = live.type(x, y, z);
                    if (type != Material.WATER) {
                        continue;
                    }
                    double dist = center.distanceSquared(new Pos(x, y, z));
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = new Pos(x, y, z);
                    }
                }
            }
        }
        return best;
    }

    static boolean hydrationSatisfied(dev.minegoon.world.BlockReader live, List<Pos> plantedSoils, int need) {
        if (enoughMoistPlanted(live, plantedSoils, need)) {
            return true;
        }
        return countHydratedPlanted(live, plantedSoils) >= need;
    }

    static int countHydratedPlanted(dev.minegoon.world.BlockReader live, List<Pos> plantedSoils) {
        int hydrated = 0;
        Set<Long> seen = new HashSet<>();
        for (Pos soil : plantedSoils) {
            long key = ((long) soil.x() & 0x3fffffL) << 42 | ((long) soil.y() & 0xfffl) << 22
                | ((long) soil.z() & 0x3fffffL);
            if (!seen.add(key)) {
                continue;
            }
            if (FarmlandHydration.moist(live, soil.x(), soil.y(), soil.z())
                || FarmlandHydration.waterInfluences(live, soil.x(), soil.y(), soil.z())) {
                hydrated++;
            }
        }
        return hydrated;
    }

  /** Moist planted farmland cells; ignores untilled cells mixed into larger patch lists. */
    static int countMoistPlanted(dev.minegoon.world.BlockReader live, List<Pos> plantedSoils) {
        int moist = 0;
        Set<Long> seen = new HashSet<>();
        for (Pos soil : plantedSoils) {
            long key = ((long) soil.x() & 0x3fffffL) << 42 | ((long) soil.y() & 0xfffl) << 22 | ((long) soil.z() & 0x3fffffL);
            if (!seen.add(key)) {
                continue;
            }
            if (FarmlandHydration.moist(live, soil.x(), soil.y(), soil.z())) {
                moist++;
            }
        }
        return moist;
    }

    static boolean enoughMoistPlanted(dev.minegoon.world.BlockReader live, List<Pos> plantedSoils, int need) {
        return countMoistPlanted(live, plantedSoils) >= need;
    }

    public static boolean isFoliage(Material type) {
        if (type.isAir()) {
            return false;
        }
        return Tag.REPLACEABLE.isTagged(type) || Tag.LEAVES.isTagged(type) || Tag.CLIMBABLE.isTagged(type);
    }
}