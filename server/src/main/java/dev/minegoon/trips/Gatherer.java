package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Boating;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.WalkBudget;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Crafter;
import dev.minegoon.actions.Digging;
import dev.minegoon.actions.PickaxeReplenish;
import dev.minegoon.jobs.IronGatherPreparePolicy;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Receipt;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.jobs.Step;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import dev.minegoon.world.WorldView;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World.Environment;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ItemStack;

/**
 * Trips out into the world: finding blocks or animals that drop what a job
 * needs, walking to them, and collecting the drops. What it looks for is
 * whatever is in sight; when nothing is, the prospector takes it somewhere
 * better to look from.
 */
public final class Gatherer {

    private static final Logger LOG = Logger.getLogger("Minegoon");

    private static final int MAX_CANDIDATES = 64;
    private static final int RESCAN_EVERY = 8;
    private static final double HIT_RANGE = 2.8;
    private static final int MAX_CHASES = 24;
    private static final int BITE_TICKS = 40;
    public static final Set<EntityType> MEALS = EnumSet.of(
        EntityType.COW, EntityType.PIG, EntityType.SHEEP, EntityType.CHICKEN);
    private static final int SIDE_REACH = 8;
    private static final List<SideOre> SIDE_ORES = List.of(
        new SideOre(EnumSet.of(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE),
            ItemSet.of(List.of(Material.RAW_IRON, Material.IRON_INGOT)), 9),
        new SideOre(EnumSet.of(Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE),
            ItemSet.of(List.of(Material.COAL, Material.CHARCOAL)), 8));

    private final Body body;
    private final Mover mover;
    private final Miner miner;
    private final Pickup pickup;
    private final Retreat retreat;
    private final Vision vision;
    private final Prospector prospector;
    private final Tunneler tunneler;
    private final Fighter fighter;
    private final Crafter crafter;
    /** Looks for a detour when a scan finds nothing. May take one, then returns. */
    private Runnable glance = () -> {
    };

    public Gatherer(Body body, Mover mover, Miner miner, Pickup pickup, Retreat retreat, Vision vision,
                    Prospector prospector, Tunneler tunneler, Fighter fighter, Crafter crafter) {
        this.body = body;
        this.mover = mover;
        this.miner = miner;
        this.pickup = pickup;
        this.retreat = retreat;
        this.vision = vision;
        this.prospector = prospector;
        this.tunneler = tunneler;
        this.fighter = fighter;
        this.crafter = crafter;
    }

    /** Called when a scan of the current step finds nothing, before walking on. */
    public void whenIdle(Runnable glance) {
        this.glance = glance == null ? () -> {
        } : glance;
    }

    /** Mines until the inventory holds {@code target} of the item. */
    public void gather(Step.Gather step, int target) {
        Set<Material> minable = body.main().call(() -> harvestTargets(step));
        if (minable.isEmpty()) {
            throw new ActionFailed("I don't have a tool that can harvest " + step.item().name());
        }
        Set<Material> reserve = GatherRouteReserve.forGather(step.blocks(), step.item());
        if (body.main().call(() -> fragileStoneGatherWalk(step))) {
            reserve = GatherRouteReserve.withCobbleReserved(reserve);
        }
        Set<Material> planReserve = body.main().call(mover::reservedPlaceMaterials);
        mover.mergeReservedPlaceMaterials(reserve);
        mover.setFragileStoneGatherWalk(body.main().call(() -> fragileStoneGatherWalk(step)));
        boolean suppressBoats = GatherBoatPolicy.suppressBoatsDuringGather(step);
        mover.setForbidBoatCrossing(suppressBoats);
        try {
            maybeReplenishStonePickForIron(step, target);
            gatherLoop(step, target);
        } finally {
            mover.setForbidBoatCrossing(false);
            mover.setFragileStoneGatherWalk(false);
            mover.setReservedPlaceMaterials(planReserve);
        }
    }

    private void gatherLoop(Step.Gather step, int target) {
        Deque<Pos> candidates = new ArrayDeque<>();
        Prospector.Search search = prospector.search(step);
        Set<Pos> skipped = new HashSet<>();
        GatherProgressWatch watch = new GatherProgressWatch(
            body.main().call(() -> body.player().getName()), count(step.item()));
        LogGatherStuckPolicy.Tracker logStuck = wantsSurfaceLogs(step) ? new LogGatherStuckPolicy.Tracker() : null;
        if (logStuck != null) {
            logStuck.onProgress(count(step.item()));
        }
        Checkpoint checkpoint = gatherCheckpoint(step, candidates, watch, search, skipped, logStuck);
        Set<UUID> chased = new HashSet<>();
        int minedSinceLook = 0;
        Set<Material> minable = body.main().call(() -> harvestTargets(step));
        boolean toppedUpCaveBlocks = false;
        Set<UUID> failedGatherDrops = new HashSet<>();
        int[] shallowCobbleStallWalks = {0};
        boolean bulkCobble = BulkCobbleEntryTunnel.applies(target, step.blocks());
        boolean chainedCobble = ChainedSurfaceCobblePolicy.applies(target, step.blocks());
        boolean cobbleTunnelMode = bulkCobble;
        if (bulkCobble) {
            ensureHarvestTool(step);
            tryDryBulkCobbleTunnel(step, target, minable, skipped, checkpoint, watch, search, failedGatherDrops);
        } else if (Digging.wantsShallowCobbleGather(step.blocks())
            && shallowSurfaceStonePass(step, target, minable, skipped, checkpoint, watch, search)) {
            minedSinceLook++;
        }
        while (count(step.item()) < target) {
            try {
            checkpoint.check();
            watch.noteItemCount(count(step.item()));
            long gatherNow = System.currentTimeMillis();
            if (ShallowIronGatherStallPolicy.shouldForceProspect(step, mover.feet().y(), watch.lastProgressMs(),
                gatherNow)) {
                Pos stuck = candidates.peekFirst();
                if (stuck != null) {
                    failTarget(stuck, "high iron stall, prospecting deeper", search, skipped, checkpoint, watch);
                }
                candidates.clear();
                advanceProspect(step, search, watch);
                continue;
            }
            if (chainedCobble && !bulkCobble) {
                ensureHarvestTool(step);
                if (gatherBurstReachableStone(step, target, minable, skipped, checkpoint, watch, search)) {
                    minedSinceLook++;
                    continue;
                }
                if (gatherHorizontalStonePocket(step, target, minable, skipped, checkpoint, watch, search)) {
                    minedSinceLook++;
                    continue;
                }
            }
            if (bulkCobble) {
                ensureHarvestTool(step);
                if (tryCobbleTunnelMining(step, target, minable, skipped, checkpoint, watch, search,
                    shallowCobbleStallWalks, true, failedGatherDrops)) {
                    cobbleTunnelMode = true;
                    shallowCobbleStallWalks[0] = 0;
                    minedSinceLook++;
                    continue;
                }
                if (gatherBurstReachableStone(step, target, minable, skipped, checkpoint, watch, search)) {
                    minedSinceLook++;
                    continue;
                }
                if (gatherHorizontalStonePocket(step, target, minable, skipped, checkpoint, watch, search)) {
                    minedSinceLook++;
                    continue;
                }
                Set<Material> bulkMinable = minable;
                Pos bulkFeet = mover.feet();
                boolean nearStone = body.main().call(() -> BulkCobbleEntryTunnel.stoneBesideOrUnder(body.live(),
                    bulkFeet, bulkMinable));
                if (!nearStone) {
                    tryDryBulkCobbleTunnel(step, target, minable, skipped, checkpoint, watch, search, failedGatherDrops);
                    Pos afterTunnelFeet = mover.feet();
                    nearStone = body.main().call(() -> BulkCobbleEntryTunnel.stoneBesideOrUnder(body.live(),
                        afterTunnelFeet, bulkMinable));
                }
                if (nearStone
                    && gatherBulkCobbleEntry(step, target, minable, skipped, checkpoint, watch, search,
                        failedGatherDrops)) {
                    minedSinceLook++;
                    continue;
                }
                long bulkNow = System.currentTimeMillis();
                if (GatherTargetPolicy.stalledSince(watch.lastProgressMs(), bulkNow)) {
                    if (count(step.item()) < target) {
                        collectLooseGatherDrops(step, failedGatherDrops, checkpoint);
                    }
                    glance.run();
                    if (count(step.item()) >= target) {
                        continue;
                    }
                    advanceProspect(step, search, watch);
                }
                continue;
            }
            if (tryCobbleTunnelMining(step, target, minable, skipped, checkpoint, watch, search, shallowCobbleStallWalks,
                cobbleTunnelMode, failedGatherDrops)) {
                cobbleTunnelMode = true;
                shallowCobbleStallWalks[0] = 0;
                minedSinceLook++;
                continue;
            }
            if (!toppedUpCaveBlocks && maybeTopUpCaveBuildingBlocksUnderground(step)) {
                toppedUpCaveBlocks = true;
            }
            if (count(step.item()) < target) {
                collectLooseGatherDrops(step, failedGatherDrops, checkpoint);
            }
            minable = body.main().call(() -> harvestTargets(step));
            if (candidates.isEmpty() || minedSinceLook == RESCAN_EVERY) {
                candidates.clear();
                boolean shallowCobble = Digging.wantsShallowCobbleGather(step.blocks());
                List<Pos> found = vision.blocks(minable, MAX_CANDIDATES,
                    takeable(skipped, step.ripe(), shallowCobble).and(candidate -> search.reachable(candidate.pos()))
                        .and(this::ironOreHeightOk).and(candidate -> shallowStoneFor(step, candidate))
                        .and(candidate -> wantedBlockForGather(step, candidate))
                        .and(candidate -> logGatherCandidateOk(step, candidate)));
                found.sort(Comparator.comparingDouble(p -> gatherCandidateScore(step, p, shallowCobble)));
                candidates.addAll(found);
                minedSinceLook = 0;
                Pos side = sideOre(step.blocks(), skipped);
                if (side != null) {
                    if (walkToGatherTarget(Goal.reach(side), step, checkpoint, side, watch, search, skipped)
                        && miner.mine(side).confirmed()) {
                        vision.touched(side);
                        body.main().sleep(10);
                        pickup.collect(side, 4, checkpoint, step.item());
                        search.found();
                    } else {
                        failTarget(side, "side ore unreachable", search, skipped, checkpoint, watch);
                    }
                    continue;
                }
                UUID meal = sideMeal(chased);
                if (meal != null) {
                    chased.add(meal);
                    Pos fell = chase(meal, checkpoint);
                    if (fell != null) {
                        body.main().sleep(10);
                        pickup.collect(fell, 5, checkpoint);
                    }
                    continue;
                }
            }
            if (candidates.isEmpty()) {
                if (tryCobbleTunnelMining(step, target, minable, skipped, checkpoint, watch, search,
                    shallowCobbleStallWalks, cobbleTunnelMode || bulkCobble, failedGatherDrops)) {
                    cobbleTunnelMode = true;
                    minedSinceLook++;
                    continue;
                }
                if (Digging.wantsShallowCobbleGather(step.blocks())
                    && shallowSurfaceStonePass(step, target, minable, skipped, checkpoint, watch, search)) {
                    minedSinceLook++;
                    continue;
                }
                if (tryNearbySurfaceLogs(step, minable, skipped, checkpoint)) {
                    minedSinceLook++;
                    continue;
                }
                glance.run();
                if (count(step.item()) >= target) {
                    continue;
                }
                advanceProspect(step, search, watch);
                continue;
            }
            Pos seen = candidates.poll();
            Pos foot = body.main().call(() -> foot(seen));
            Pos block = skipped.contains(foot) ? seen : foot;
            skipped.add(block);
            Set<Material> canMine = minable;
            boolean still = body.main().call(() -> canMine.contains(body.live().type(block.x(), block.y(), block.z())));
            if (!still) {
                failTarget(block, "block gone or wrong tool", search, skipped, checkpoint, watch, logStuck, step);
                continue;
            }
            Pos moverFeet = mover.feet();
            Goal walkGoal = wantsSurfaceLogs(step)
                ? body.main().call(() -> logGatherWalkGoal(body.live(), moverFeet, block, seen))
                : Goal.reach(block);
            boolean walked = walkToGatherTarget(walkGoal, step, checkpoint, block, watch, search, skipped,
                shallowCobbleStallWalks, logStuck);
            if (!walked) {
                if (mover.avoidingPillars()) {
                    skipped.add(block);
                }
                continue;
            }
            int beforeMine = count(step.item());
            if (wantsSurfaceLogs(step)) {
                if (!chopSurfaceLogs(step, target, block, search, skipped, checkpoint, watch, logStuck)) {
                    continue;
                }
            } else {
                MinedBlock mined = mineAt(block, checkpoint);
                if (mined.dug().confirmed()) {
                    minedSinceLook++;
                    search.found();
                    vision.touched(block);
                    body.main().sleep(10);
                    pickup.collect(block, 4, checkpoint, step.item());
                    watch.noteItemCount(count(step.item()));
                    if (logStuck != null) {
                        logStuck.onProgress(count(step.item()));
                    }
                    if (count(step.item()) <= beforeMine) {
                        noteNonProductiveMine(block, mined.type(), mined.held(), mined.mineMs(), search, skipped,
                            checkpoint, watch, logStuck, step);
                    }
                } else if (Digging.liquidBehindFailure(mined.dug().observed())) {
                    skipped.add(block);
                    skipped.add(seen);
                    search.missed(block, checkpoint);
                    candidates.clear();
                } else {
                    ensureHarvestTool(step);
                    failTarget(block, mineFailureReason(mined.dug()), search, skipped, checkpoint, watch, logStuck,
                        step);
                }
                continue;
            }
            if (count(step.item()) > beforeMine) {
                minedSinceLook++;
                search.found();
            }
            } catch (GatherProgressWatch.GatherTargetTimedOut timedOut) {
                // failTarget already logged from gatherCheckpoint.
            }
        }
    }

    private static String mineFailureReason(Receipt dug) {
        return "mine failed: " + dug.reason();
    }

    private void collectLooseGatherDrops(Step.Gather step, Set<UUID> failedDrops, Checkpoint checkpoint) {
        pickup.collectLoose(step.item(), mover.feet(), failedDrops, checkpoint);
    }

    /** Failed loose-drop UUIDs must not be retried every gather-loop tick. */
    static boolean shouldSkipFailedGatherDrop(UUID dropId, Set<UUID> failedDrops) {
        return failedDrops.contains(dropId);
    }

    private record MinedBlock(Material type, Material held, long mineMs, Receipt dug) {
    }

    /**
     * Mines every exposed stone/cobble within reach from the current stand, without walking per block.
     */
    private void tryDryBulkCobbleTunnel(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                        Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search,
                                        Set<UUID> failedGatherDrops) {
        if (!ShallowCobbleGatherFallback.wantsShallowCobble(minable)) {
            return;
        }
        boolean nearDryStone = body.main().call(() -> {
            Pos feet = Pos.standing(body.player().getLocation());
            return BulkCobbleEntryTunnel.stoneBesideOrUnder(body.live(), feet, minable)
                && BulkCobbleEntryTunnel.safeShallowEntryDig(body.live(), feet);
        });
        if (!nearDryStone && !walkToNearbyDryStone(step, minable, skipped, checkpoint)) {
            return;
        }
        gatherBulkCobbleEntry(step, target, minable, skipped, checkpoint, watch, search, failedGatherDrops);
    }

    private boolean walkToNearbyDryStone(Step.Gather step, Set<Material> minable, Set<Pos> skipped,
                                         Checkpoint checkpoint) {
        Pos feet = mover.feet();
        List<Pos> exposed = body.main().call(() -> Digging.exposedShallowStones(body.live(), feet.x(), feet.y(),
            feet.z(), Digging.SHALLOW_COBBLE_COLUMN_RADIUS * 2, Digging.SHALLOW_STONE_MAX_BELOW_FEET));
        for (Pos stone : exposed) {
            if (skipped.contains(stone)) {
                continue;
            }
            Checkpoint guarded = WalkBudget.gatherTarget(checkpoint, stone, mover::feet);
            if (mover.walk(Gatherer.shallowStoneGatherGoal(stone), guarded)) {
                return true;
            }
        }
        return false;
    }

    private boolean tryCobbleTunnelMining(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                          Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search,
                                          int[] shallowStallWalks, boolean inTunnel, Set<UUID> failedGatherDrops) {
        if (!ShallowCobbleGatherFallback.wantsShallowCobble(minable)) {
            return false;
        }
        long now = System.currentTimeMillis();
        boolean stalled = GatherTargetPolicy.stalledSince(watch.lastProgressMs(), now)
            || ShallowCobbleGatherFallback.entryDigNow(watch.lastProgressMs(), shallowStallWalks[0], now);
        boolean bulk = BulkCobbleEntryTunnel.applies(target, step.blocks())
            || ChainedSurfaceCobblePolicy.applies(target, step.blocks());
        if (!inTunnel && !stalled && !bulk) {
            return false;
        }
        if (gatherBulkCobbleEntry(step, target, minable, skipped, checkpoint, watch, search, failedGatherDrops)) {
            return true;
        }
        if (gatherHorizontalStonePocket(step, target, minable, skipped, checkpoint, watch, search)) {
            return true;
        }
        return gatherBurstReachableStone(step, target, minable, skipped, checkpoint, watch, search);
    }

    private boolean gatherBulkCobbleEntry(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                          Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search,
                                          Set<UUID> failedGatherDrops) {
        if (!ShallowCobbleGatherFallback.wantsShallowCobble(minable)) {
            return false;
        }
        boolean bulkFast = BulkCobbleEntryTunnel.applies(target, step.blocks());
        boolean nearStone = body.main().call(() -> BulkCobbleEntryTunnel.stoneBesideOrUnder(body.live(),
            Pos.standing(body.player().getLocation()), minable));
        if (!nearStone) {
            return false;
        }
        boolean minedAny = false;
        boolean canDigIn = body.main().call(() -> BulkCobbleEntryTunnel.safeShallowEntryDig(body.live(),
            Pos.standing(body.player().getLocation())));
        if (canDigIn) {
            for (int drop = 0; drop < 2 && count(step.item()) < target; drop++) {
                if (mover.digDown()) {
                    minedAny = true;
                    search.found();
                }
            }
        }
        int[] heading = body.main().call(() -> BulkCobbleEntryTunnel.entryTunnelHeading(body.live(),
            Pos.standing(body.player().getLocation()), minable));
        if (heading == null) {
            return minedAny;
        }
        int dirX = heading[0];
        int dirZ = heading[1];
        int slices = bulkFast ? BulkCobbleEntryTunnel.BULK_TUNNEL_SLICES_PER_PASS
            : BulkCobbleEntryTunnel.DEFAULT_SLICES;
        int beforePass = count(step.item());
        for (int slice = 0; slice < slices && count(step.item()) < target; slice++) {
            checkpoint.check();
            final int sliceDirX = dirX;
            final int sliceDirZ = dirZ;
            List<Pos> faces = body.main().call(() -> BulkCobbleEntryTunnel.forwardSlice(body.live(),
                Pos.standing(body.player().getLocation()), sliceDirX, sliceDirZ, minable));
            if (faces.isEmpty()) {
                int[] turned = turnTunnelHeading(dirX, dirZ);
                dirX = turned[0];
                dirZ = turned[1];
                continue;
            }
            Pos feet = mover.feet();
            boolean waterHit = false;
            for (Pos block : faces) {
                if (!canMineGatherBlock(feet, block)) {
                    skipped.add(block);
                    continue;
                }
                boolean mined = bulkFast
                    ? mineBulkTunnelBlock(step, minable, skipped, checkpoint, search, block)
                    : mineGatherBlockInPlace(step, minable, skipped, checkpoint, watch, search, block);
                if (mined) {
                    minedAny = true;
                } else if (body.main().call(() -> Digging.floodsIfOpened(body.live(), block.x(), block.y(), block.z()))) {
                    waterHit = true;
                }
            }
            if (bulkFast) {
                pickup.collectLoose(step.item(), mover.feet(), failedGatherDrops, checkpoint);
                watch.noteItemCount(count(step.item()));
            }
            if (waterHit) {
                int[] turned = turnTunnelHeading(dirX, dirZ);
                dirX = turned[0];
                dirZ = turned[1];
                continue;
            }
            if (count(step.item()) >= target) {
                return true;
            }
            Pos next = mover.feet().offset(dirX, 0, dirZ);
            if (!mover.stepTo(next)) {
                int[] turned = turnTunnelHeading(dirX, dirZ);
                dirX = turned[0];
                dirZ = turned[1];
            } else if (bulkFast) {
                pickup.collectLoose(step.item(), mover.feet(), failedGatherDrops, checkpoint);
                watch.noteItemCount(count(step.item()));
            }
        }
        if (bulkFast && count(step.item()) > beforePass) {
            watch.noteItemCount(count(step.item()));
        }
        return minedAny;
    }

    /** Bulk tunnel: mine ahead without per-block pickup or sleeps; caller sweeps drops each slice. */
    private boolean mineBulkTunnelBlock(Step.Gather step, Set<Material> minable, Set<Pos> skipped,
                                        Checkpoint checkpoint, Prospector.Search search, Pos block) {
        if (!body.main().call(() -> body.policy().mayBreak(body.live(), block.x(), block.y(), block.z()))) {
            skipped.add(block);
            return false;
        }
        if (!body.main().call(() -> minable.contains(body.live().type(block.x(), block.y(), block.z())))) {
            skipped.add(block);
            return false;
        }
        Pos feet = mover.feet();
        if (!canMineGatherBlock(feet, block)) {
            skipped.add(block);
            return false;
        }
        ensureHarvestTool(step);
        Receipt dug = miner.mine(block, false, false, checkpoint);
        if (!dug.confirmed()) {
            skipped.add(block);
            return false;
        }
        skipped.add(block);
        vision.touched(block);
        search.found();
        return true;
    }

    private static int[] turnTunnelHeading(int dirX, int dirZ) {
        if (dirX == 1) {
            return new int[] {0, 1};
        }
        if (dirZ == 1) {
            return new int[] {-1, 0};
        }
        if (dirX == -1) {
            return new int[] {0, -1};
        }
        return new int[] {1, 0};
    }

    private boolean gatherHorizontalStonePocket(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                                Checkpoint checkpoint, GatherProgressWatch watch,
                                                Prospector.Search search) {
        if (!Digging.wantsShallowCobbleGather(step.blocks())) {
            return false;
        }
        int[] heading = body.main().call(() -> {
            Pos feet = Pos.standing(body.player().getLocation());
            return SurfaceStonePocket.tunnelHeading(body.live(), feet, minable);
        });
        if (heading == null) {
            return false;
        }
        int dirX = heading[0];
        int dirZ = heading[1];
        boolean minedAny = false;
        int length = SurfaceStonePocket.pocketLength(target);
        for (int slice = 0; slice < length && count(step.item()) < target; slice++) {
            checkpoint.check();
            List<Pos> faces = body.main().call(() -> {
                Pos feet = Pos.standing(body.player().getLocation());
                return SurfaceStonePocket.forwardFaces(body.live(), feet, dirX, dirZ, minable);
            });
            Pos feet = mover.feet();
            for (Pos block : faces) {
                if (count(step.item()) >= target) {
                    return minedAny;
                }
                if (skipped.contains(block)) {
                    continue;
                }
                if (!canMineGatherBlock(feet, block)) {
                    skipped.add(block);
                    continue;
                }
                if (mineGatherBlockInPlace(step, minable, skipped, checkpoint, watch, search, block)) {
                    minedAny = true;
                    search.found();
                }
            }
            if (count(step.item()) >= target) {
                return true;
            }
            Pos next = mover.feet().offset(dirX, 0, dirZ);
            if (!mover.stepTo(next)) {
                break;
            }
        }
        return minedAny;
    }

    private boolean gatherBurstReachableStone(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                              Checkpoint checkpoint, GatherProgressWatch watch,
                                              Prospector.Search search) {
        if (!Digging.wantsShallowCobbleGather(step.blocks())) {
            return false;
        }
        List<Pos> reachable = body.main()
            .call(() -> Digging.reachableExposedGatherBlocks(body.live(), mover.feet(), minable));
        if (reachable.isEmpty()) {
            return false;
        }
        boolean minedAny = false;
        for (Pos block : reachable) {
            if (count(step.item()) >= target) {
                return minedAny;
            }
            if (skipped.contains(block)) {
                continue;
            }
            if (mineGatherBlockInPlace(step, minable, skipped, checkpoint, watch, search, block)) {
                minedAny = true;
                search.found();
            }
        }
        return minedAny;
    }

    private boolean canMineGatherBlock(Pos feet, Pos block) {
        return body.main().call(() -> GatherReach.canMineFromFeet(body.live(), feet, block));
    }

    private static boolean outOfReachMineFailure(Receipt dug) {
        String reason = dug.reason();
        return reason != null && reason.contains("out of reach");
    }

    private boolean mineGatherBlockInPlace(Step.Gather step, Set<Material> minable, Set<Pos> skipped,
                                           Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search,
                                           Pos block) {
        if (!body.main().call(() -> body.policy().mayBreak(body.live(), block.x(), block.y(), block.z()))) {
            skipped.add(block);
            return false;
        }
        if (!body.main().call(() -> minable.contains(body.live().type(block.x(), block.y(), block.z())))) {
            skipped.add(block);
            return false;
        }
        Pos feet = mover.feet();
        if (!canMineGatherBlock(feet, block)) {
            skipped.add(block);
            return false;
        }
        Material blockType = body.main().call(() -> body.live().type(block.x(), block.y(), block.z()));
        if (StonePickaxeGatherPolicy.skipCopperWhenGatheringIron(blockType,
            step.item().contains(Material.RAW_IRON))) {
            skipped.add(block);
            return false;
        }
        ensureHarvestTool(step);
        int before = count(step.item());
        MinedBlock mined = mineAt(block, checkpoint);
        if (!mined.dug().confirmed()) {
            if (Digging.liquidBehindFailure(mined.dug().observed())) {
                blacklistColumn(block, skipped);
            } else if (outOfReachMineFailure(mined.dug())) {
                skipped.add(block);
                if (Digging.wantsShallowCobbleGather(step.blocks())) {
                    ShallowCobbleGatherFallback.skipCliffCluster(skipped, block);
                }
            } else {
                failTarget(block, mineFailureReason(mined.dug()), search, skipped, checkpoint, watch);
            }
            return false;
        }
        skipped.add(block);
        vision.touched(block);
        body.main().sleep(10);
        pickup.collect(block, 6, checkpoint, step.item());
        watch.noteItemCount(count(step.item()));
        if (count(step.item()) <= before) {
            noteNonProductiveMine(block, mined.type(), mined.held(), mined.mineMs(), search, skipped, checkpoint,
                watch);
            return false;
        }
        return true;
    }

    private MinedBlock mineAt(Pos pos, Checkpoint checkpoint) {
        Material type = body.main().call(() -> body.live().type(pos.x(), pos.y(), pos.z()));
        long start = System.currentTimeMillis();
        Receipt dug = miner.mine(pos, false, false, checkpoint);
        long mineMs = System.currentTimeMillis() - start;
        Material held = body.main().call(() -> body.player().getInventory().getItemInMainHand().getType());
        return new MinedBlock(type, held, mineMs, dug);
    }

    private void noteNonProductiveMine(Pos block, Material minedType, Material held, long mineMs,
                                       Prospector.Search search, Set<Pos> skipped, Checkpoint checkpoint,
                                       GatherProgressWatch watch) {
        noteNonProductiveMine(block, minedType, held, mineMs, search, skipped, checkpoint, watch, null, null);
    }

    private void noteNonProductiveMine(Pos block, Material minedType, Material held, long mineMs,
                                       Prospector.Search search, Set<Pos> skipped, Checkpoint checkpoint,
                                       GatherProgressWatch watch, LogGatherStuckPolicy.Tracker logStuck,
                                       Step.Gather step) {
        int digs = watch.recordNonProductiveDig(block);
        String detail = "mined " + minedType + " with " + held + " in " + mineMs + "ms but no pickup";
        String reason = GatherTargetPolicy.tooManyNonProductiveDigs(digs) ? "repeated wrong dig" : detail;
        failTarget(block, reason, search, skipped, checkpoint, watch, logStuck, step);
    }

    private Checkpoint gatherCheckpoint(Step.Gather step, Deque<Pos> candidates, GatherProgressWatch watch,
                                        Prospector.Search search, Set<Pos> skipped,
                                        LogGatherStuckPolicy.Tracker logStuck) {
        return () -> {
            ensureHarvestTool(step);
            int items = count(step.item());
            maybeReplenishStonePickForIron(step, Math.max(items, step.count()));
            try {
                watch.checkpoint(items);
            } catch (GatherProgressWatch.GatherTargetTimedOut timedOut) {
                failTarget(timedOut.target(), "timed out on target", search, skipped, Checkpoint.NONE, watch,
                    logStuck, step);
                throw timedOut;
            }
            Set<Material> tools = body.main().call(() -> harvestTargets(step));
            retreat.guarding(neededFor(tools), () -> !candidates.isEmpty()).check();
        };
    }

    private void advanceProspect(Step.Gather step, Prospector.Search search, GatherProgressWatch watch) {
        search.next(prospectCheckpoint(step));
        watch.resetAfterProspect(count(step.item()));
    }

    /** Retreat and tools only, for long prospect walks during {@link Prospector.Search#next}. */
    private Checkpoint prospectCheckpoint(Step.Gather step) {
        return () -> {
            ensureHarvestTool(step);
            Set<Material> tools = body.main().call(() -> harvestTargets(step));
            retreat.guarding(neededFor(tools), () -> true).check();
        };
    }

    private void failTarget(Pos block, String reason, Prospector.Search search, Set<Pos> skipped, Checkpoint checkpoint,
                            GatherProgressWatch watch) {
        failTarget(block, reason, search, skipped, checkpoint, watch, null, null);
    }

    private void failTarget(Pos block, String reason, Prospector.Search search, Set<Pos> skipped, Checkpoint checkpoint,
                            GatherProgressWatch watch, LogGatherStuckPolicy.Tracker logStuck, Step.Gather step) {
        int attempts = watch.recordTargetFailure(block);
        LOG.info(body.main().call(() -> body.player().getName()) + " gather skip " + block + " (" + reason + ", try "
            + attempts + ")");
        skipped.add(block);
        if (GatherTargetPolicy.exhaustedTargetAttempts(attempts)) {
            search.missed(block, checkpoint);
        }
        if (logStuck != null && step != null) {
            logStuck.onSkip(mover.feet(), count(step.item()), () -> advanceProspect(step, search, watch));
        }
    }

    private boolean walkToGatherTarget(Goal goal, Step.Gather step, Checkpoint outer, Pos target,
                                       GatherProgressWatch watch, Prospector.Search search, Set<Pos> skipped) {
        return walkToGatherTarget(goal, step, outer, target, watch, search, skipped, null, null);
    }

    private boolean walkToGatherTarget(Goal goal, Step.Gather step, Checkpoint outer, Pos target,
                                       GatherProgressWatch watch, Prospector.Search search, Set<Pos> skipped,
                                       int[] shallowStallWalks, LogGatherStuckPolicy.Tracker logStuck) {
        if (wantsSurfaceLogs(step)) {
            watch.beginTarget(target, count(step.item()), LogGatherReachPolicy.MAX_TARGET_ATTEMPT_MS,
                LogGatherReachPolicy.STALL_LOG_MS);
        } else {
            watch.beginTarget(target, count(step.item()));
        }
        if (tryOpenGatherMine(target, outer)) {
            return true;
        }
        if (body.main().call(() -> goal.reached(body.live(), mover.feet()))) {
            return true;
        }
        Checkpoint guarded = WalkBudget.gatherTarget(outer, target, mover::feet);
        try {
            boolean reached = mover.walk(goal, guarded);
            if (!reached && approachWallOreAfterWalkFail(target, outer, step)) {
                return body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), target));
            }
            if (!reached) {
                failTarget(target, "walk failed", search, skipped, outer, watch, logStuck, step);
            }
            return reached || body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), target));
        } catch (WalkBudget.WalkStall stall) {
            if (approachWallOreAfterWalkFail(target, outer, step)) {
                return body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), target));
            }
            noteShallowCobbleWalkStall(step, target, search, skipped, outer, watch, shallowStallWalks, logStuck);
            return false;
        }
    }

    private void noteShallowCobbleWalkStall(Step.Gather step, Pos target, Prospector.Search search, Set<Pos> skipped,
                                            Checkpoint outer, GatherProgressWatch watch, int[] shallowStallWalks,
                                            LogGatherStuckPolicy.Tracker logStuck) {
        if (Digging.wantsShallowCobbleGather(step.blocks())) {
            ShallowCobbleGatherFallback.skipCliffCluster(skipped, target);
            if (shallowStallWalks != null) {
                shallowStallWalks[0]++;
            }
        }
        failTarget(target, "stalled walk", search, skipped, outer, watch, logStuck, step);
    }

    static Goal shallowStoneGatherGoal(Pos stone) {
        return Goal.reach(stone);
    }

    private boolean tryOpenGatherMine(Pos target, Checkpoint checkpoint) {
        return tryOpenGatherMine(target, checkpoint, null, false);
    }

    private boolean tryOpenGatherMine(Pos target, Checkpoint checkpoint, String wallOreLog) {
        return tryOpenGatherMine(target, checkpoint, wallOreLog, false);
    }

    private boolean tryOpenGatherMine(Pos target, Checkpoint checkpoint, String wallOreLog, boolean clearFoliage) {
        if (body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), target))) {
            return true;
        }
        List<Pos> blockers = body.main()
            .call(() -> GatherMiningAccess.blockersOnMineRay(body.live(), mover.feet(), target, clearFoliage));
        int cleared = 0;
        int clearCap = clearFoliage
            ? GatherMiningAccess.MAX_LOG_FOLIAGE_BLOCKERS_TO_CLEAR
            : GatherMiningAccess.MAX_BLOCKERS_TO_CLEAR;
        for (Pos blocker : blockers) {
            checkpoint.check();
            if (cleared >= clearCap) {
                break;
            }
            if (body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), target))) {
                return true;
            }
            Receipt dug = miner.mine(blocker);
            if (!dug.confirmed()) {
                break;
            }
            cleared++;
            vision.touched(blocker);
            if (wallOreLog != null) {
                LOG.info(wallOreLog + " cleared " + blocker);
            }
        }
        return body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), target));
    }

    private boolean approachWallOreAfterWalkFail(Pos target, Checkpoint outer, Step.Gather step) {
        if (tryOpenGatherMine(target, outer)) {
            return true;
        }
        return tryApproachWallOre(target, outer);
    }

    private boolean maybeTopUpCaveBuildingBlocksUnderground(Step.Gather step) {
        if (!CaveBuildingBlocksPolicy.deepOreGather(step)) {
            return false;
        }
        boolean underground = body.main().call(() -> {
            Pos feet = mover.feet();
            int surface = openSurfaceY(feet.x(), feet.z());
            return feet.y() < surface - CaveBuildingBlocksPolicy.UNDER_SURFACE_DEPTH;
        });
        if (!underground) {
            return false;
        }
        int held = body.main().call(() -> BuildingBlocks.countInInventory(body.player()));
        if (!CaveBuildingBlocksPolicy.needsTopUp(step, held)) {
            return false;
        }
        runCaveBuildingBlockTopUp(step);
        return true;
    }

    private int openSurfaceY(int x, int z) {
        WorldView view = vision.around();
        int ground = view.highest(x, z);
        while (ground > view.minY()) {
            Material type = view.type(x, ground, z);
            if (type.isSolid() && !Tag.LEAVES.isTagged(type) && !Tag.LOGS.isTagged(type)) {
                break;
            }
            ground--;
        }
        return ground + 1;
    }

    private void runCaveBuildingBlockTopUp(Step.Gather step) {
        int before = body.main().call(() -> BuildingBlocks.countInInventory(body.player()));
        if (!CaveBuildingBlocksPolicy.needsTopUp(step, before)) {
            return;
        }
        long deadline = System.currentTimeMillis() + CaveBuildingBlocksPolicy.TOP_UP_BUDGET_MS;
        Checkpoint capped = () -> {
            prospectCheckpoint(step).check();
            if (System.currentTimeMillis() >= deadline) {
                throw new ActionFailed("cave block top-up time cap");
            }
        };
        try {
            topUpCaveBuildingBlocks(step, capped, Set.of());
        } catch (ActionFailed cap) {
            if (!"cave block top-up time cap".equals(cap.getMessage())) {
                throw cap;
            }
        }
        int after = body.main().call(() -> BuildingBlocks.countInInventory(body.player()));
        LOG.info(body.main().call(() -> body.player().getName()) + " cave block top-up: now holding " + after
            + " blocks");
    }

    static boolean shouldTopUpCaveBlocks(int feetY, int surfaceY, int buildingBlocksHeld, boolean alreadyToppedUp,
                                         boolean deepOreGather) {
        if (alreadyToppedUp || !deepOreGather) {
            return false;
        }
        if (feetY >= surfaceY - CaveBuildingBlocksPolicy.UNDER_SURFACE_DEPTH) {
            return false;
        }
        return buildingBlocksHeld < CaveBuildingBlocksPolicy.MIN_BLOCKS;
    }

    private void topUpCaveBuildingBlocks(Step.Gather step, Checkpoint checkpoint, Set<Pos> skipped) {
        int held = body.main().call(() -> BuildingBlocks.countInInventory(body.player()));
        if (!CaveBuildingBlocksPolicy.needsTopUp(step, held)) {
            return;
        }
        Set<Material> topUpHarvestable = body.main().call(() -> harvestable(CaveBuildingBlocksPolicy.TOP_UP_BLOCKS));
        List<Pos> stones = vision.blocks(CaveBuildingBlocksPolicy.TOP_UP_BLOCKS, 24, takeable(skipped, step.ripe()));
        for (Pos stone : stones) {
            Material block = body.main().call(() -> body.live().type(stone.x(), stone.y(), stone.z()));
            if (!CaveBuildingBlocksPolicy.acceptsTopUpCandidate(block, topUpHarvestable)) {
                continue;
            }
            checkpoint.check();
            held = body.main().call(() -> BuildingBlocks.countInInventory(body.player()));
            if (held >= CaveBuildingBlocksPolicy.TARGET_BLOCKS) {
                return;
            }
            if (!body.main().call(() -> GatherReach.canMineFromFeet(body.live(), mover.feet(), stone))) {
                continue;
            }
            Receipt dug = miner.mine(stone);
            if (!dug.confirmed()) {
                continue;
            }
            vision.touched(stone);
            body.main().sleep(10);
            pickup.collect(stone, 4, checkpoint, step.item());
        }
    }

    private boolean tryApproachWallOre(Pos target, Checkpoint outer) {
        Pos feet = mover.feet();
        int dist = (int) Math.round(Math.sqrt(feet.distanceSquared(target)));
        int blocks = body.main().call(() -> BuildingBlocks.countInInventory(body.player()));
        String log = body.main().call(() -> body.player().getName()) + " wall ore " + target + " from " + feet
            + " (dist=" + dist + ", blocks=" + blocks + "):";
        LOG.info(log + " start");
        if (!WallOreApproach.withinApproachRadius(feet, target)) {
            LOG.info(log + " too far");
            return false;
        }
        Material type = body.main().call(() -> body.live().type(target.x(), target.y(), target.z()));
        boolean ore = body.main().call(() -> CaveBuildingBlocksPolicy.isOreBlock(type));
        if (!ore) {
            LOG.info(log + " skip (not ore)");
            return false;
        }
        if (tryOpenGatherMine(target, outer, log)) {
            return true;
        }
        Optional<Pos> stand = body.main().call(() -> GatherMiningAccess.standWithLineToOre(body.live(), target));
        if (stand.isPresent()) {
            Checkpoint standWalk = WalkBudget.gatherStandWalk(outer, stand.get(), mover::feet);
            try {
                if (mover.walk(Goal.near(stand.get(), 0.6), standWalk)) {
                    LOG.info(log + " stand " + stand.get());
                    if (tryOpenGatherMine(target, outer, log)) {
                        return true;
                    }
                }
            } catch (WalkBudget.WalkStall ignored) {
                // Fall through to tunnel.
            }
        }
        if (!tunneler.armed()) {
            LOG.info(log + " no pickaxe");
            return false;
        }
        WallOreApproach.Tunnel kind = WallOreApproach.tunnelKind(feet, target);
        int steps = WallOreApproach.tunnelSteps(feet, target);
        LOG.info(log + " tunnel " + kind + " steps=" + steps);
        boolean tunneled = switch (kind) {
            case UP -> tunneler.up(target.y(), steps, outer);
            case DOWN -> tunneler.down(target.y(), steps, outer);
            case HORIZONTAL -> {
                int dx = Integer.signum(target.x() - feet.x());
                int dz = Integer.signum(target.z() - feet.z());
                if (dx == 0 && dz == 0) {
                    yield false;
                }
                tunneler.face(dx, dz);
                yield tunneler.toward(dx, dz, steps, outer);
            }
        };
        if (!tunneled) {
            LOG.info(log + " tunnel failed");
            return false;
        }
        return tryOpenGatherMine(target, outer, log);
    }

    private void ensureHarvestTool(Step.Gather step) {
        Set<Material> tools = body.main().call(() -> harvestTargets(step));
        GatherHarvestGuard.requireHarvestTool(tools, step.item().name());
    }

    /**
     * Eats until health can come back, and hunts a cow, pig, sheep, or chicken
     * until some food is carried, so the next dip in health has food to mend it.
     * The rest of a stock comes from animals passed on the way to work.
     */
    /** True when {@link #forage()} need not run before risky work or {@code recover} can finish. */
    public boolean recoverSatisfied() {
        return body.main().call(() -> {
            Vitals vitals = Vitals.of(body.player());
            return vitals.forageComplete() && vitals.health() >= 8;
        });
    }

    public void forage() {
        if (body.main().call(() -> Vitals.of(body.player()).forageComplete())) {
            return;
        }
        body.main().run(() -> Arms.holdForHunt(body.player()));
        long deadline = System.currentTimeMillis() + ForagePolicies.MAX_FORAGE_MS;
        Checkpoint checkpoint = () -> {
            retreat.ignoringHunger().check();
            if (System.currentTimeMillis() > deadline) {
                throw new ActionFailed("gave up looking for food after "
                    + (ForagePolicies.MAX_FORAGE_MS / 1000) + " seconds");
            }
        };
        Prospector.Search search = prospector.search("animals to eat", MEALS.stream().map(Prospector::key).toList());
        ForageRoamGuard roamGuard = new ForageRoamGuard();
        while (!body.main().call(() -> Vitals.of(body.player()).forageComplete())) {
            checkpoint.check();
            roamGuard.note(mover.feet());
            if (body.main().call(this::biteToMend)) {
                body.main().sleep(BITE_TICKS);
                continue;
            }
            List<UUID> prey = vision.creatures(MEALS, body.policy()::mayHunt, 1);
            if (prey.isEmpty()) {
                glance.run();
                if (body.main().call(() -> Food.any(body.player()))) {
                    continue;
                }
                if (body.main().call(() -> ForagePolicies.openOceanBiome(vision.biomeHere()))) {
                    Pos inland = nearestLandBiomePatch();
                    if (inland != null && mover.walk(Goal.near(inland, 3), checkpoint)) {
                        continue;
                    }
                    break;
                }
                maybeBreakForageRoamStall(roamGuard, search, checkpoint);
                search.next(checkpoint);
                continue;
            }
            Pos fell = chase(prey.getFirst(), checkpoint);
            if (fell != null) {
                search.found();
                roamGuard.note(mover.feet());
                body.main().sleep(10);
                pickup.collect(fell, 5, checkpoint);
            }
        }
    }

    /** The tool a gather is about to break, or null when the helper can keep digging. */
    public Material replacementFor(Set<Material> blocks) {
        return retreat.wornTool(neededFor(blocks));
    }

    /** Hunts animals until the inventory holds {@code target} of the item. */
    public void hunt(Step.Hunt step, int target) {
        if (step.mobs().contains(EntityType.PIGLIN) && step.item().contains(Material.ENDER_PEARL)) {
            barterForPearls(step, target);
            return;
        }
        body.main().run(() -> Arms.holdForHunt(body.player()));
        Prospector.Search search = prospector.search(step);
        ForageRoamGuard roamGuard = new ForageRoamGuard();
        int emptyRoamMoves = 0;
        while (count(step.item()) < target) {
            retreat.check();
            roamGuard.note(mover.feet());
            if (body.main().call(this::biteToMend)) {
                body.main().sleep(BITE_TICKS);
                continue;
            }
            List<UUID> prey = nearbyHuntPrey(step);
            if (prey.isEmpty()) {
                prey = vision.creatures(step.mobs(), dropping(step.item()), 1);
            }
            if (prey.isEmpty()) {
                glance.run();
                if (count(step.item()) >= target) {
                    continue;
                }
                if (step.mobs().contains(EntityType.BLAZE) && scoutNetherFortress(retreat)) {
                    continue;
                }
                if (step.item().contains(Material.STRING) && climbForSpiders(retreat)) {
                    continue;
                }
                Pos roamAnchor = mover.feet();
                Checkpoint roamWalk = WalkBudget.huntRoam(retreat, roamAnchor, mover::feet);
                maybeBreakForageRoamStall(roamGuard, search, roamWalk);
                try {
                    search.next(roamWalk);
                    emptyRoamMoves++;
                } catch (Prospector.Dry dry) {
                    throw new ActionFailed(dry.getMessage());
                } catch (WalkBudget.WalkStall stalled) {
                    roamGuard.resetStallClock(System.currentTimeMillis());
                    maybeBreakForageRoamStall(roamGuard, search, roamWalk);
                    emptyRoamMoves++;
                }
                if (emptyRoamMoves >= HuntRoamLandPolicy.MAX_EMPTY_HUNT_ROAM_MOVES) {
                    throw new ActionFailed("no animals nearby for " + step.describe());
                }
                roamGuard.note(mover.feet());
                continue;
            }
            emptyRoamMoves = 0;
            Pos fell = chase(prey.getFirst(), retreat);
            if (fell != null) {
                search.found();
                roamGuard.note(mover.feet());
                body.main().sleep(10);
                pickup.collect(fell, 5, retreat);
            }
        }
    }

    private static final double HUNT_SCAN_RADIUS = 48;

    private List<UUID> nearbyHuntPrey(Step.Hunt step) {
        for (EntityType mob : step.mobs()) {
            List<UUID> found = vision.creaturesWithin(mob, HUNT_SCAN_RADIUS, dropping(step.item()), 1);
            if (!found.isEmpty()) {
                return found;
            }
        }
        return List.of();
    }

    private void maybeBreakForageRoamStall(ForageRoamGuard guard, Prospector.Search search,
                                          Checkpoint checkpoint) {
        long now = System.currentTimeMillis();
        if (!guard.stalled(now, ForagePolicies.ROAM_STALL_MS)) {
            return;
        }
        Pos feet = mover.feet();
        LOG.info(body.main().call(() -> body.player().getName()) + " animal roam stalled at " + feet + ", leaving shore");
        body.main().run(() -> {
            if (Boating.ridden(body.player()) != null) {
                new Boating(body).land(mover.feet());
            }
        });
        List<int[]> dryHeadings = body.main()
            .call(() -> ForageRoamGuard.dryLandHeadings(body.live(), feet));
        if (ForageRoamGuard.breakShoreStalemate(feet, dryHeadings, mover, checkpoint)) {
            search.found();
            guard.note(mover.feet());
        } else {
            guard.resetStallClock(now);
        }
    }

    /**
     * Harvests ripe crops already in sight, walking to {@code near} first when
     * the fields are beside a structure rather than underfoot. Does not go
     * looking anywhere else: a detour that finds nothing returns to the step.
     */
    public void gatherNear(Step.Gather step, Pos near) {
        if (near != null) {
            mover.walk(Goal.near(near, 8), retreat.ignoringHunger());
        }
        Set<Material> minable = body.main().call(() -> harvestTargets(step));
        if (minable.isEmpty()) {
            return;
        }
        int goal = count(step.item()) + step.count();
        Checkpoint checkpoint = retreat.ignoringHunger();
        for (Pos block : vision.blocks(minable, MAX_CANDIDATES, takeable(Set.of(), step.ripe()))) {
            checkpoint.check();
            if (count(step.item()) >= goal) {
                return;
            }
            boolean still = body.main().call(() -> minable.contains(body.live().type(block.x(), block.y(), block.z())));
            if (still && mover.walk(Goal.reach(block), checkpoint) && miner.mine(block).confirmed()) {
                vision.touched(block);
                body.main().sleep(10);
                pickup.collect(block, 4, checkpoint);
            }
        }
    }

    /**
     * Fights one mob already in sight and picks up what it drops. A neutral mob
     * is fought on purpose here; reflexes still never start that fight themselves.
     * Does not go looking for another.
     */
    public void huntInSight(Step.Hunt step) {
        List<UUID> prey = vision.creatures(step.mobs(), dropping(step.item()), 1);
        if (prey.isEmpty()) {
            return;
        }
        UUID id = prey.getFirst();
        Glance seen = body.main().call(() -> glance(id));
        if (seen == null) {
            return;
        }
        EntityType type = body.main().call(() -> {
            Entity entity = Bukkit.getEntity(id);
            return entity == null ? null : entity.getType();
        });
        if (type != null && Bestiary.of(type).tactic() == Bestiary.Tactic.NEUTRAL) {
            Fighter.Tally tally = fighter.fight(id);
            if (tally.won()) {
                Pos fell = body.main().call(() -> {
                    Entity entity = Bukkit.getEntity(id);
                    return entity == null ? Pos.of(seen.at()) : Pos.of(entity.getLocation());
                });
                pickup.collect(fell, 5, retreat);
            }
            return;
        }
        Pos fell = chase(id, retreat);
        if (fell != null) {
            body.main().sleep(10);
            pickup.collect(fell, 5, retreat);
        }
    }

    /** Barters gold ingots with adult piglins for ender pearls. Worker thread. */
    private void barterForPearls(Step.Hunt step, int target) {
        ItemSet pearls = ItemSet.of(Material.ENDER_PEARL);
        Prospector.Search search = prospector.search(step);
        while (count(pearls) < target) {
            retreat.check();
            if (body.main().call(() -> body.player().isInLava())) {
                leaveLava(retreat);
                continue;
            }
            if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.GOLD_INGOT))) < 1) {
                throw new ActionFailed("out of gold ingots to barter for ender pearls");
            }
            body.main().run(this::wearGoldArmor);
            List<UUID> traders = vision.creatures(Set.of(EntityType.PIGLIN),
                entity -> entity instanceof Piglin piglin && !piglin.isBaby(), 1);
            if (traders.isEmpty()) {
                search.next(retreat);
                continue;
            }
            UUID piglin = traders.getFirst();
            Pos at = body.main().call(() -> {
                Entity entity = Bukkit.getEntity(piglin);
                return entity == null ? null : Pos.of(entity.getLocation());
            });
            if (at == null || !mover.walk(Goal.near(at, 2.5), retreat)) {
                continue;
            }
            int before = count(pearls);
            body.main().run(() -> {
                Player player = body.player();
                Hands.hold(player, Material.GOLD_INGOT);
                player.dropItem(false);
            });
            body.main().run(this::wearGoldArmor);
            for (int tick = 0; tick < 160 && count(pearls) < target; tick++) {
                body.main().sleep(5);
                retreat.check();
                pickup.collect(at, 10, retreat);
                if (count(pearls) > before) {
                    break;
                }
            }
            if (count(pearls) > before) {
                search.found();
            }
        }
    }

    private void wearGoldArmor() {
        Player player = body.player();
        PlayerInventory inv = player.getInventory();
        equipGold(player, inv.getHelmet(), Material.GOLDEN_HELMET, inv::setHelmet);
        equipGold(player, inv.getChestplate(), Material.GOLDEN_CHESTPLATE, inv::setChestplate);
        equipGold(player, inv.getLeggings(), Material.GOLDEN_LEGGINGS, inv::setLeggings);
        equipGold(player, inv.getBoots(), Material.GOLDEN_BOOTS, inv::setBoots);
    }

    private void equipGold(Player player, ItemStack worn, Material piece, java.util.function.Consumer<ItemStack> slot) {
        if (worn != null && worn.getType().name().startsWith("GOLDEN_")) {
            return;
        }
        if (Hands.count(player, ItemSet.of(piece)) < 1) {
            return;
        }
        Hands.hold(player, piece);
        ItemStack stack = player.getInventory().getItemInMainHand();
        if (stack.getType() == piece) {
            player.getInventory().setItemInMainHand(null);
            slot.accept(stack);
        }
    }

    /** Someone's own animals are left alone. A sheep drops wool of its own colour only, and none once sheared. */
    private Predicate<Entity> dropping(ItemSet items) {
        boolean wool = items.members().stream().anyMatch(Tag.WOOL::isTagged);
        return entity -> body.policy().mayHunt(entity) && (!wool || !(entity instanceof Sheep sheep)
            || !sheep.isSheared() && items.contains(Material.matchMaterial(sheep.getColor().name() + "_WOOL")));
    }

    /** How many matching blocks are in sight from here, capped at the search limit. */
    public int visible(Set<Material> wanted, boolean ripe) {
        return vision.blocks(wanted, MAX_CANDIDATES, takeable(Set.of(), ripe)).size();
    }

    private Predicate<Vision.Candidate> takeable(Set<Pos> skipped, boolean ripe) {
        return takeable(skipped, ripe, false);
    }

    private Predicate<Vision.Candidate> takeable(Set<Pos> skipped, boolean ripe, boolean rejectOffshoreStone) {
        return candidate -> {
            Pos pos = candidate.pos();
            WorldView view = candidate.view();
            return !skipped.contains(pos)
                && (!ripe || mature(view, pos))
                && body.policy().mayBreak(view, pos.x(), pos.y(), pos.z())
                && !Digging.floodsIfOpened(view, pos.x(), pos.y(), pos.z())
                && (!rejectOffshoreStone || !Digging.offshoreStone(view, pos.x(), pos.y(), pos.z()));
        };
    }

    private static final int[][] SKY_FACE = {
        {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
    };

    private double gatherCandidateScore(Step.Gather step, Pos block, boolean preferSunlit) {
        return body.main().call(() -> {
            BlockReader live = body.live();
            double score = block.distanceSquared(mover.feet()) + Digging.gatherSortPenalty(live, block.x(), block.y(), block.z());
            if (preferSunlit) {
                score += shallowCobbleSunlightPenalty(sunlitAt(block), skyLightAt(block));
            }
            if (wantsSurfaceLogs(step)) {
                score += LogGatherReachPolicy.vineWalkPenalty(live, block);
            }
            return score;
        });
    }

    static double shallowCobbleSunlightPenalty(boolean sunlit, int skyLight) {
        if (sunlit) {
            return 0;
        }
        int shade = Math.max(0, 15 - Math.min(15, skyLight));
        return 10_000 + shade * 5_000;
    }

    private boolean sunlitAt(Pos block) {
        return skyLightAt(block) >= 12;
    }

    private int skyLightAt(Pos block) {
        var world = body.player().getWorld();
        int best = world.getBlockAt(block.x(), block.y(), block.z()).getLightFromSky();
        for (int[] face : SKY_FACE) {
            best = Math.max(best, world.getBlockAt(block.x() + face[0], block.y() + face[1], block.z() + face[2])
                .getLightFromSky());
        }
        return best;
    }

    private boolean shallowSurfaceStonePass(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                            Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search) {
        try {
            return tryShallowSurfaceStone(step, target, minable, skipped, checkpoint, watch, search);
        } catch (GatherProgressWatch.GatherTargetTimedOut timedOut) {
            return false;
        }
    }

    /**
     * Clears a few blocks of soil above shallow stone and mines it — typical jungle floor cobble.
     */
    private boolean tryShallowSurfaceStone(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                           Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search) {
        if (count(step.item()) >= target) {
            return false;
        }
        Pos feet = mover.feet();
        List<Pos> exposed = body.main().call(() -> Digging.exposedShallowStones(body.live(), feet.x(), feet.y(), feet.z(),
            Digging.SHALLOW_COBBLE_COLUMN_RADIUS, Digging.SHALLOW_STONE_MAX_BELOW_FEET));
        for (Pos stone : exposed) {
            try {
                checkpoint.check();
                if (count(step.item()) >= target) {
                    return true;
                }
                if (Digging.isUnderFeetColumn(feet.x(), feet.z(), stone.x(), stone.z()) || skipped.contains(stone)) {
                    continue;
                }
                if (mineOneShallowStone(step, target, minable, skipped, checkpoint, watch, search, stone, feet, true)) {
                    return true;
                }
            } catch (GatherProgressWatch.GatherTargetTimedOut timedOut) {
                // failTarget already logged from gatherCheckpoint; try the next stone.
            }
        }
        Pos soilStone = body.main().call(() -> Digging.shallowestSoilCoveredStone(body.live(), feet.x(), feet.y(), feet.z(),
            Digging.SHALLOW_COBBLE_COLUMN_RADIUS, Digging.SHALLOW_STONE_MAX_BELOW_FEET).orElse(null));
        if (soilStone != null && !skipped.contains(soilStone)) {
            try {
                checkpoint.check();
                return mineOneShallowStone(step, target, minable, skipped, checkpoint, watch, search, soilStone, feet,
                    false);
            } catch (GatherProgressWatch.GatherTargetTimedOut timedOut) {
                return false;
            }
        }
        return false;
    }

    private boolean mineOneShallowStone(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                        Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search,
                                        Pos stone, Pos feet, boolean alreadyExposed) {
        try {
            return mineOneShallowStoneWork(step, target, minable, skipped, checkpoint, watch, search, stone, feet,
                alreadyExposed);
        } catch (GatherProgressWatch.GatherTargetTimedOut timedOut) {
            return false;
        }
    }

    private boolean mineOneShallowStoneWork(Step.Gather step, int target, Set<Material> minable, Set<Pos> skipped,
                                          Checkpoint checkpoint, GatherProgressWatch watch, Prospector.Search search,
                                          Pos stone, Pos feet, boolean alreadyExposed) {
        if (!walkToGatherTarget(shallowStoneGatherGoal(stone), step, checkpoint, stone, watch, search, skipped)) {
            return false;
        }
        if (!alreadyExposed && !clearSoilDownTo(stone, feet.y(), skipped, checkpoint)) {
            blacklistColumn(stone, skipped);
            return false;
        }
        ensureHarvestTool(step);
        if (!body.main().call(() -> harvestTargets(step).contains(body.live().type(stone.x(), stone.y(), stone.z())))) {
            skipped.add(stone);
            return false;
        }
        int before = count(step.item());
        MinedBlock mined = mineAt(stone, checkpoint);
        if (!mined.dug().confirmed()) {
            ensureHarvestTool(step);
            if (Digging.liquidBehindFailure(mined.dug().observed())) {
                blacklistColumn(stone, skipped);
            } else {
                failTarget(stone, mineFailureReason(mined.dug()), search, skipped, checkpoint, watch);
            }
            return false;
        }
        skipped.add(stone);
        vision.touched(stone);
        body.main().sleep(10);
        pickup.collect(stone, 6, checkpoint, step.item());
        if (count(step.item()) <= before) {
            noteNonProductiveMine(stone, mined.type(), mined.held(), mined.mineMs(), search, skipped, checkpoint,
                watch);
            return false;
        }
        boolean gained = true;
        if (count(step.item()) < target) {
            Set<Material> stillMinable = body.main().call(() -> harvestTargets(step));
            Pos stand = mover.feet();
            List<Pos> vein = body.main().call(() -> Digging.adjacentExposedShallowStones(body.live(), stone,
                Digging.SHALLOW_STONE_MAX_BELOW_FEET, stillMinable, stand));
            for (Pos next : vein) {
                if (Digging.isUnderFeetColumn(stand.x(), stand.y(), stand.z(), next.x(), next.y(), next.z())) {
                    continue;
                }
                if (!skipped.contains(next)) {
                    mineGatherBlockInPlace(step, stillMinable, skipped, checkpoint, watch, search, next);
                    if (count(step.item()) >= target) {
                        break;
                    }
                }
            }
        }
        return gained || count(step.item()) >= target;
    }

    private boolean wantsSurfaceLogs(Step.Gather step) {
        return step.blocks().stream().anyMatch(Tag.LOGS::isTagged);
    }

    /** In a pit or cave, chop jungle trees above before roaming across the world for logs. */
    private boolean tryNearbySurfaceLogs(Step.Gather step, Set<Material> minable, Set<Pos> skipped, Checkpoint checkpoint) {
        if (!wantsSurfaceLogs(step)) {
            return false;
        }
        Pos feet = mover.feet();
        boolean underground = body.main().call(() -> body.player().getLocation().getBlock().getLightFromSky() < 12);
        if (underground && feet.y() < ShallowCobbleProspectPolicy.MIN_PROSPECT_Y && tunneler.armed()) {
            if (tunneler.up(ShallowCobbleProspectPolicy.MIN_PROSPECT_Y + 8, 32, checkpoint)) {
                return true;
            }
        }
        if (!underground) {
            return false;
        }
        List<Pos> logs = body.main().call(() -> Digging.nearbyColumnLogs(body.live(), feet.x(), feet.y(), feet.z(), 24, 20));
        for (Pos log : logs) {
            checkpoint.check();
            Pos block = body.main().call(() -> foot(log));
            if (skipped.contains(block)) {
                continue;
            }
            skipped.add(block);
            if (!walkTo(Goal.reach(block), step, checkpoint)) {
                continue;
            }
            if (miner.mine(block).confirmed()) {
                vision.touched(block);
                body.main().sleep(10);
                pickup.collect(block, 5, checkpoint);
                return true;
            }
        }
        Pos up = feet.offset(0, 6, 0);
        if (walkTo(Goal.near(up, 2.5), step, checkpoint)) {
            return true;
        }
        return tunneler.armed() && tunneler.up(feet.y() + 10, 16, checkpoint);
    }

    private boolean walkTo(Goal goal, Step.Gather step, Checkpoint checkpoint) {
        return mover.walk(goal, checkpoint);
    }

    private Pos nearestLandBiomePatch() {
        Pos feet = mover.feet();
        return vision.biomes().stream()
            .filter(patch -> !ForagePolicies.openOceanBiome(patch.biome()))
            .min(Comparator.comparingDouble(patch -> patch.at().distanceSquared(feet)))
            .map(Vision.Patch::at)
            .orElse(null);
    }

    /** Wooden or gold pick routes must not dig through stone just to reach ore. */
    private boolean fragileStoneGatherWalk(Step.Gather step) {
        if (!step.blocks().stream().anyMatch(Digging::isStoneGatherBlock)) {
            return false;
        }
        return body.main().call(() -> {
            Player player = body.player();
            List<ItemStack> tools = Hands.tools(player);
            boolean fragile = tools.stream().map(ItemStack::getType)
                .anyMatch(m -> m == Material.WOODEN_PICKAXE || m == Material.GOLDEN_PICKAXE);
            boolean strong = tools.stream().map(ItemStack::getType)
                .anyMatch(m -> m.name().endsWith("_PICKAXE")
                    && m != Material.WOODEN_PICKAXE && m != Material.GOLDEN_PICKAXE);
            return fragile && !strong;
        });
    }

    private static void blacklistColumn(Pos stone, Set<Pos> skipped) {
        skipped.add(stone);
        for (int y = stone.y() + 1; y <= stone.y() + 8; y++) {
            skipped.add(new Pos(stone.x(), y, stone.z()));
        }
    }

    private boolean clearSoilDownTo(Pos stone, int feetY, Set<Pos> skipped, Checkpoint checkpoint) {
        List<Pos> covers = body.main().call(() -> Digging.soilCoversTopDown(body.live(), stone,
            Math.max(feetY + 3, stone.y() + 8)));
        for (Pos cover : covers) {
            if (!body.main().call(() -> body.policy().mayBreak(body.live(), cover.x(), cover.y(), cover.z()))) {
                return false;
            }
            checkpoint.check();
            Material coverType = body.main().call(() -> body.live().type(cover.x(), cover.y(), cover.z()));
            body.main().run(() -> Digging.holdSoilTool(body.player(), coverType));
            Receipt dug = miner.mine(cover);
            if (!dug.confirmed()) {
                if (Digging.liquidBehindFailure(dug.observed())) {
                    blacklistColumn(stone, skipped);
                }
                return false;
            }
            vision.touched(cover);
        }
        return true;
    }

    /**
     * The lowest log of the trunk this log is in, so a tree seen through its
     * leaves is walked to and chopped from the ground up. Any other block is
     * its own foot. Main thread.
     */
    private Pos foot(Pos block) {
        BlockReader world = body.live();
        Material type = world.type(block.x(), block.y(), block.z());
        if (!Tag.LOGS.isTagged(type)) {
            return block;
        }
        Pos foot = block;
        while (world.type(foot.x(), foot.y() - 1, foot.z()) == type
            && body.policy().mayBreak(world, foot.x(), foot.y() - 1, foot.z())) {
            foot = foot.offset(0, -1, 0);
        }
        return foot;
    }

    private int count(ItemSet item) {
        return body.main().call(() -> Hands.count(body.player(), item));
    }

    /** Shallow iron is near y 16; skip deepslate iron when already far underground by mistake. */
    /** Stone pickaxe goals need overworld stone/cobble, not deepslate underground. */
    private boolean shallowStoneFor(Step.Gather step, Vision.Candidate candidate) {
        boolean wantsCobble = step.blocks().contains(Material.COBBLESTONE)
            || step.blocks().contains(Material.STONE);
        if (!wantsCobble || step.item().contains(Material.DEEPSLATE)) {
            return true;
        }
        Material type = candidate.view().type(candidate.pos().x(), candidate.pos().y(), candidate.pos().z());
        if (type == Material.DEEPSLATE || type == Material.COBBLED_DEEPSLATE) {
            return false;
        }
        return candidate.pos().y() >= -8 || mover.feet().y() >= 40;
    }

    private boolean wantedBlockForGather(Step.Gather step, Vision.Candidate candidate) {
        Material type = candidate.view().type(candidate.pos().x(), candidate.pos().y(), candidate.pos().z());
        return !StonePickaxeGatherPolicy.skipCopperWhenGatheringIron(type,
            step.item().contains(Material.RAW_IRON));
    }

    private boolean chopSurfaceLogs(Step.Gather step, int target, Pos firstChop, Prospector.Search search,
                                    Set<Pos> skipped, Checkpoint checkpoint, GatherProgressWatch watch,
                                    LogGatherStuckPolicy.Tracker logStuck) {
        if (!mineOneSurfaceLog(step, firstChop, search, skipped, checkpoint, watch, logStuck)) {
            return false;
        }
        Pos column = firstChop;
        for (int extra = 0; extra < 16 && count(step.item()) < target; extra++) {
            Pos up = column.offset(0, 1, 0);
            boolean logAbove = body.main().call(() -> Tag.LOGS.isTagged(body.live().type(up.x(), up.y(), up.z())));
            if (!logAbove) {
                break;
            }
            column = up;
            if (!mineOneSurfaceLog(step, column, search, skipped, checkpoint, watch, logStuck)) {
                break;
            }
        }
        return true;
    }

    private boolean mineOneSurfaceLog(Step.Gather step, Pos block, Prospector.Search search, Set<Pos> skipped,
                                      Checkpoint checkpoint, GatherProgressWatch watch,
                                      LogGatherStuckPolicy.Tracker logStuck) {
        watch.noteActiveMining();
        tryOpenGatherMine(block, checkpoint, null, true);
        Pos chopFeet = mover.feet();
        boolean mineable = body.main().call(() -> LogGatherReachPolicy.mineableTrunkLogFromFeet(
            body.live(), chopFeet, block));
        if (!mineable) {
            failTarget(block, "log out of mining reach from here", search, skipped, checkpoint, watch, logStuck, step);
            return false;
        }
        int beforeMine = count(step.item());
        watch.noteActiveMining();
        MinedBlock mined = mineAt(block, checkpoint);
        if (!mined.dug().confirmed()) {
            if (Digging.liquidBehindFailure(mined.dug().observed())) {
                skipped.add(block);
                search.missed(block, checkpoint);
                return false;
            }
            ensureHarvestTool(step);
            failTarget(block, mineFailureReason(mined.dug()), search, skipped, checkpoint, watch, logStuck, step);
            return false;
        }
        vision.touched(block);
        body.main().sleep(10);
        pickup.collect(block, 4, checkpoint, step.item());
        watch.noteItemCount(count(step.item()));
        if (logStuck != null) {
            logStuck.onProgress(count(step.item()));
        }
        if (count(step.item()) <= beforeMine) {
            noteNonProductiveMine(block, mined.type(), mined.held(), mined.mineMs(), search, skipped, checkpoint,
                watch, logStuck, step);
        }
        return true;
    }

    private Goal logGatherWalkGoal(BlockReader live, Pos feet, Pos chop, Pos seen) {
        if (LogGatherReachPolicy.mineableTrunkLogFromFeet(live, feet, chop)) {
            return Goal.reach(chop);
        }
        if (!chop.equals(seen) && LogGatherReachPolicy.mineableTrunkLogFromFeet(live, feet, seen)) {
            return Goal.reach(seen);
        }
        return Goal.reach(chop);
    }

    private boolean logGatherCandidateOk(Step.Gather step, Vision.Candidate candidate) {
        if (!wantsSurfaceLogs(step)) {
            return true;
        }
        return body.main().call(() -> {
            Pos seen = candidate.pos();
            Pos trunkFoot = foot(seen);
            return LogGatherReachPolicy.acceptableLogGatherCandidate(body.live(), seen, trunkFoot);
        });
    }

    private void maybeReplenishStonePickForIron(Step.Gather step, int gatherTarget) {
        if (crafter == null || !IronGatherPreparePolicy.gathersIronOre(step)) {
            return;
        }
        if (!body.main().call(() -> DefendUnderFirePolicy.safeToCraftReplacement(body.player()))) {
            return;
        }
        if (body.main().call(() -> StonePickaxeGatherPolicy.hasIronOrDiamondPick(
            body.player().getInventory().getStorageContents()))) {
            return;
        }
        StonePickaxeGatherPolicy.StonePickState stone = body.main().call(() -> StonePickaxeGatherPolicy.fromInventory(
            body.player().getInventory().getStorageContents()));
        boolean need = StonePickaxeGatherPolicy.shouldReplaceDuringGather(stone, false)
            || StonePickaxeGatherPolicy.needsSpareBeforeIronDescent(Math.max(gatherTarget,
                StonePickaxeGatherPolicy.IRON_GATHER_MIN_COUNT), stone, false);
        if (!need) {
            return;
        }
        if (PickaxeReplenish.ensureSpareStonePickaxe(body, crafter)) {
            ensureHarvestTool(step);
        }
    }

    private boolean ironOreHeightOk(Vision.Candidate candidate) {
        Material type = candidate.view().type(candidate.pos().x(), candidate.pos().y(), candidate.pos().z());
        if (type != Material.IRON_ORE && type != Material.DEEPSLATE_IRON_ORE) {
            return true;
        }
        if (mover.avoidingPillars() && candidate.pos().y() > mover.feet().y() + 1) {
            return false;
        }
        int feet = mover.feet().y();
        if (feet >= IronOreProspectPolicy.HIGH_BAND_DESCEND_Y && candidate.pos().y() > feet + 2) {
            return false;
        }
        if (feet <= 32) {
            return true;
        }
        return type != Material.DEEPSLATE_IRON_ORE && candidate.pos().y() >= -16 && candidate.pos().y() <= 48;
    }

    private void leaveLava(Checkpoint checkpoint) {
        Pos feet = mover.feet();
        for (int[] dir : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}}) {
            Pos dry = feet.offset(dir[0], 0, dir[1]);
            if (body.main().call(() -> body.live().type(dry.x(), dry.y(), dry.z()) != Material.LAVA
                && body.live().type(dry.x(), dry.y() - 1, dry.z()) != Material.LAVA)) {
                if (mover.walk(Goal.near(dry, 1.5), checkpoint)) {
                    return;
                }
            }
        }
        if (tunneler.armed()) {
            tunneler.up(feet.y() + 4, 4, checkpoint);
        }
    }

    /** Spiders spawn on the surface; get out of deep caves before roaming further. */
    private boolean climbForSpiders(Checkpoint checkpoint) {
        if (!tunneler.armed() || mover.feet().y() >= 58) {
            return false;
        }
        return tunneler.up(62, 32, checkpoint);
    }

    /** Walk toward nether brick or along the fortress axis before roaming for blazes. */
    private boolean scoutNetherFortress(Checkpoint checkpoint) {
        if (body.main().call(() -> body.player().getWorld().getEnvironment() != Environment.NETHER)) {
            return false;
        }
        Set<Material> fortress = Set.of(Material.NETHER_BRICKS, Material.NETHER_BRICK_FENCE,
            Material.NETHER_BRICK_STAIRS, Material.NETHER_BRICK_SLAB, Material.CRACKED_NETHER_BRICKS,
            Material.CHISELED_NETHER_BRICKS);
        List<Pos> brick = body.main().call(() -> vision.blocks(fortress, 64, candidate -> true));
        if (!brick.isEmpty()) {
            Pos nearest = brick.stream().min(Comparator.comparingDouble(p -> p.distanceSquared(mover.feet()))).orElseThrow();
            return mover.walk(Goal.near(nearest, 5), checkpoint);
        }
        int dirX = body.main().call(() -> body.player().getLocation().getBlockX() >= 0 ? 1 : -1);
        Pos ahead = mover.feet().offset(dirX * 32, 0, 0);
        return mover.walk(Goal.near(ahead, 8), checkpoint);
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

    /**
     * Harvestable blocks for this gather step. When regular stone is mineable,
     * deepslate variants that need a better pick are dropped so the step does not die on them alone.
     */
    private Set<Material> harvestTargets(Step.Gather step) {
        Set<Material> narrowed = Digging.preferSurfaceStoneHarvest(harvestable(step.blocks()));
        if (step.item().contains(Material.COBBLESTONE) && Digging.wantsShallowCobbleGather(step.blocks())) {
            narrowed = Digging.cobbleProductHarvest(narrowed);
        }
        return narrowed;
    }

    private Checkpoint digging(Set<Material> minable, BooleanSupplier oreInSight) {
        return retreat.guarding(neededFor(minable), oreInSight);
    }

    /**
     * Ore worth a few steps aside while looking for something else: iron for a
     * better or replacement pickaxe, sword, shield, and bucket, and coal to smelt
     * it, each until a small stock is held. Only what is close and in sight.
     */
    private Pos sideOre(Set<Material> wanted, Set<Pos> skipped) {
        Set<Material> worth = body.main().call(() -> {
            Player player = body.player();
            Set<Material> ores = EnumSet.noneOf(Material.class);
            List<ItemStack> tools = Hands.tools(player);
            for (SideOre side : SIDE_ORES) {
                if (Hands.count(player, side.stock()) < side.keep()) {
                    side.blocks().stream()
                        .filter(block -> !wanted.contains(block))
                        .filter(block -> tools.stream().anyMatch(block.createBlockData()::isPreferredTool))
                        .forEach(ores::add);
                }
            }
            return ores;
        });
        if (worth.isEmpty()) {
            return null;
        }
        Pos feet = mover.feet();
        return vision.blocks(worth, 4, takeable(skipped, false)).stream()
            .filter(pos -> pos.distanceSquared(feet) <= SIDE_REACH * SIDE_REACH)
            .findFirst().orElse(null);
    }

    private record SideOre(Set<Material> blocks, ItemSet stock, int keep) {
    }

    /**
     * An animal to eat a few steps aside, while short of a full stock of food,
     * so the stock fills on the way to work instead of on a hunt of its own.
     */
    private UUID sideMeal(Set<UUID> chased) {
        if (body.main().call(() -> Vitals.of(body.player()).stocked())) {
            return null;
        }
        return vision.creatures(MEALS, animal -> {
            Location self = body.player().getLocation();
            if (!dev.minegoon.world.WorldLocations.sameWorld(self, animal.getLocation())) {
                return false;
            }
            return !chased.contains(animal.getUniqueId())
                && body.policy().mayHunt(animal)
                && dev.minegoon.world.WorldLocations.sameWorld(self, animal.getLocation())
                && self.distanceSquared(animal.getLocation()) <= SIDE_REACH * SIDE_REACH;
        }, 1)
            .stream().findFirst().orElse(null);
    }

    private static Predicate<ItemStack> neededFor(Set<Material> blocks) {
        List<BlockData> picky = blocks.stream()
            .map(Material::createBlockData)
            .filter(BlockData::requiresCorrectToolForDrops)
            .toList();
        return stack -> !picky.isEmpty() && picky.stream().anyMatch(data -> data.isPreferredTool(stack));
    }

    /** Takes a bite while the bar is too low for health to come back. Main thread. */
    private boolean biteToMend() {
        Player player = body.player();
        return player.getFoodLevel() < Vitals.REGENERATES_AT && Food.any(player)
            && Reflexes.eat(player, Vitals.REGENERATES_AT);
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
        body.main().run(() -> Arms.holdForHunt(body.player()));
        Pos last = null;
        for (int attempt = 0; attempt < MAX_CHASES; attempt++) {
            checkpoint.check();
            Glance seen = body.main().call(() -> glance(id));
            if (seen == null || !seen.alive()) {
                return seen == null ? last : Pos.of(seen.at());
            }
            last = Pos.of(seen.at());
            boolean close = body.main().call(() -> {
                Location self = body.player().getLocation();
                Double dist = dev.minegoon.world.WorldLocations.distanceOrNull(self, seen.at());
                return dist != null && dist <= HIT_RANGE;
            });
            if (!close) {
                Checkpoint chaseWalk = WalkBudget.forageChase(checkpoint, last, mover::feet);
                try {
                    mover.walk(Goal.near(last, HIT_RANGE - 0.5), chaseWalk);
                } catch (WalkBudget.WalkStall ignored) {
                    // Try another chase tick or the next animal.
                }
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
    private Glance glance(UUID id) {
        Player self = body.player();
        if (!(Bukkit.getEntity(id) instanceof LivingEntity prey)) {
            return null;
        }
        if (!dev.minegoon.world.WorldLocations.sameWorld(self.getLocation(), prey.getLocation())) {
            return null;
        }
        return new Glance(prey.getLocation(), !prey.isDead());
    }

    /**
     * One full swing with the best hunting tool. Null when that swing left it
     * standing, or when the tool was just drawn: drawing resets the cooldown,
     * and a half-charged hit is what a bare hand looks like.
     */
    private Pos strike(UUID id) {
        Player player = body.player();
        if (Arms.holdForHunt(player) || player.getAttackCooldown() < 0.9f) {
            return null;
        }
        if (!(Bukkit.getEntity(id) instanceof LivingEntity prey)) {
            return null;
        }
        if (!dev.minegoon.world.WorldLocations.sameWorld(player.getLocation(), prey.getLocation())) {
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
