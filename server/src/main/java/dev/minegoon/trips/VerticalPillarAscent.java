package dev.minegoon.trips;

import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.path.PillarPolicy;
import dev.minegoon.world.Pos;
import dev.minegoon.actions.Digging;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Player;

/** 1×1 pillar climb: clear headroom, jump-place underfoot — one block per vertical meter. */
public final class VerticalPillarAscent {

    private static final Logger LOG = Logger.getLogger("Minegoon");
    private static final int MAX_STEPS = 200;
    private static final int MAX_WALL_STOCK = 8;
    private static final int SAFE_COLUMN_RADIUS = 4;

    static int safeColumnSearchRadius() {
        return SAFE_COLUMN_RADIUS;
    }

    private VerticalPillarAscent() {
    }

    /** Next action the worker thread should take; planned on the main thread only. */
    record StepPlan(boolean atTarget, boolean giveUp, String giveUpReason, List<Pos> sidesteps, List<Pos> breakCells,
                    boolean pillar) {
        static StepPlan done() {
            return new StepPlan(true, false, null, List.of(), List.of(), false);
        }

        static StepPlan fail(String reason) {
            return new StepPlan(false, true, reason, List.of(), List.of(), false);
        }

        static StepPlan sidesteps(List<Pos> asides) {
            return new StepPlan(false, false, null, List.copyOf(asides), List.of(), false);
        }

        static StepPlan breakAndPillar(List<Pos> breakCells) {
            return new StepPlan(false, false, null, List.of(), List.copyOf(breakCells), true);
        }
    }

    /**
     * Climbs toward {@code targetY} from the worker thread; {@code bias} picks
     * which adjacent column to sidestep when headroom is unsafe.
     */
    public static boolean climb(Mover mover, Miner miner, Pickup pickup, Body body, int targetY, Pos bias,
                                Checkpoint checkpoint) {
        Pos start = mover.feet();
        LOG.info("pillar ascent started at " + start + " toward y>=" + (targetY - 2));
        try {
            body.main().run(() -> {
                if (BuildingBlocks.countInInventory(body.player()) >= PillarPolicy.MIN_PLACE_BLOCKS) {
                    mover.clearPlacementPillarAvoid();
                }
            });
            if (!moveToDryColumn(mover, body, bias, checkpoint)) {
                LOG.info("pillar ascent ended: no dry column from " + start);
                return false;
            }
            if (!ensureBuildingBlocks(mover, miner, pickup, body, checkpoint)) {
                LOG.info("pillar ascent ended: no building blocks from " + start);
                return false;
            }
            for (int step = 0; step < MAX_STEPS; step++) {
                checkpoint.check();
                if (mover.feet().y() >= targetY - 2) {
                    return true;
                }
                ensureBuildingBlocks(mover, miner, pickup, body, checkpoint);
                StepPlan plan = body.main().call(() -> planStep(body, targetY, bias));
                if (plan.atTarget()) {
                    return true;
                }
                if (plan.giveUp()) {
                    LOG.info("pillar ascent blocked: " + plan.giveUpReason() + " at " + mover.feet());
                    if (relocateToSafeColumn(mover, body, bias, checkpoint)) {
                        continue;
                    }
                    return false;
                }
                if (!plan.sidesteps().isEmpty()) {
                    if (!trySidesteps(mover, plan.sidesteps())) {
                        if (relocateToSafeColumn(mover, body, bias, checkpoint)) {
                            continue;
                        }
                        return false;
                    }
                    continue;
                }
                for (Pos cell : plan.breakCells()) {
                    if (!miner.mine(cell).confirmed()) {
                        LOG.info("pillar ascent ended: mine failed at " + cell);
                        return false;
                    }
                    pickup.collectNear(cell, 2, checkpoint);
                }
                if (plan.pillar() && !pillarUp(mover, body, miner, pickup, bias, checkpoint)) {
                    LOG.info("pillar ascent ended: pillarUp failed at " + mover.feet());
                    return false;
                }
            }
            return mover.feet().y() >= targetY - 2;
        } finally {
            LOG.info("pillar ascent ended at " + mover.feet());
        }
    }

    private static boolean trySidesteps(Mover mover, List<Pos> asides) {
        for (Pos aside : asides) {
            if (mover.stepTo(aside)) {
                return true;
            }
        }
        return false;
    }

    private static boolean pillarUp(Mover mover, Body body, Miner miner, Pickup pickup, Pos bias,
                                    Checkpoint checkpoint) {
        for (int attempt = 0; attempt < 3; attempt++) {
            Pos before = mover.feet();
            if (mover.pillarStep() && mover.feet().y() > before.y()) {
                return true;
            }
            if (!ensureBuildingBlocks(mover, miner, pickup, body, checkpoint)) {
                StepPlan retry = body.main().call(() -> planStep(body, before.y() + 32, bias));
                if (!retry.sidesteps().isEmpty() && trySidesteps(mover, retry.sidesteps())) {
                    continue;
                }
                LOG.info("pillar ascent pillarUp: no building blocks at " + mover.feet());
                return false;
            }
            LOG.info("pillar ascent pillarUp: jump-place miss at " + mover.feet() + " attempt " + (attempt + 1));
        }
        LOG.info("pillar ascent pillarUp: relocating after 3 misses at " + mover.feet());
        return relocateToSafeColumn(mover, body, bias, checkpoint);
    }

    static boolean ensureBuildingBlocks(Mover mover, Miner miner, Pickup pickup, Body body, Checkpoint checkpoint) {
        if (body.main().call(() -> BuildingBlocks.countInInventory(body.player()) > 0)) {
            return true;
        }
        if (!body.main().call(() -> needsWallStock(body))) {
            return true;
        }
        List<Pos> walls = body.main().call(() -> adjacentWallStock(body.live(),
            Pos.standing(body.player().getLocation()), MAX_WALL_STOCK));
        for (Pos cell : walls) {
            checkpoint.check();
            if (body.main().call(() -> BuildingBlocks.countInInventory(body.player())) >= MAX_WALL_STOCK) {
                break;
            }
            if (!miner.mine(cell).confirmed()) {
                continue;
            }
            pickup.collectNear(cell, 2, checkpoint);
        }
        return body.main().call(() -> BuildingBlocks.countInInventory(body.player()) > 0);
    }

    private static boolean moveToDryColumn(Mover mover, Body body, Pos bias, Checkpoint checkpoint) {
        DryColumn plan = body.main().call(() -> planDryColumn(body, bias));
        if (plan.dryStand() == null) {
            return false;
        }
        if (!plan.needsMove()) {
            return true;
        }
        Pos dry = plan.dryStand();
        if (mover.stepTo(dry)) {
            return true;
        }
        return mover.walk(Goal.near(dry, 1), checkpoint);
    }

    private static DryColumn planDryColumn(Body body, Pos bias) {
        BlockReader live = body.live();
        Pos feet = Pos.standing(body.player().getLocation());
        if (PillarColumnSafety.dryStand(live, feet)) {
            return new DryColumn(feet, false);
        }
        List<Pos> safe = rankedSafeColumns(live, feet, SAFE_COLUMN_RADIUS, bias);
        Pos dry = safe.isEmpty() ? null : safe.getFirst();
        if (dry == null) {
            dry = PillarColumnSafety.nearestDryStand(live, feet, 8);
        }
        if (dry == null) {
            return new DryColumn(null, false);
        }
        return new DryColumn(dry, !dry.equals(feet));
    }

    private record DryColumn(Pos dryStand, boolean needsMove) {
    }

    static boolean needsWallStock(Body body) {
        BlockReader live = body.live();
        Player player = body.player();
        Pos feet = Pos.standing(player.getLocation());
        boolean headroomOpen = Blocks.passable(live.type(feet.x(), feet.y() + 1, feet.z()))
            && Blocks.passable(live.type(feet.x(), feet.y() + 2, feet.z()));
        return headroomOpen && BuildingBlocks.countInInventory(player) == 0;
    }

    static List<Pos> adjacentWallStock(BlockReader live, Pos feet, int max) {
        List<Pos> blocks = new ArrayList<>();
        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    for (int dy = -1; dy <= 2; dy++) {
                        Pos cell = feet.offset(dx, dy, dz);
                        if (isUnderFootColumn(feet, cell)) {
                            continue;
                        }
                        if (!isWallStock(live, cell)) {
                            continue;
                        }
                        if (!dev.minegoon.world.MiningReach.gatherBurstReach(feet, cell)) {
                            continue;
                        }
                        blocks.add(cell);
                        if (blocks.size() >= max) {
                            return blocks;
                        }
                    }
                }
            }
        }
        return blocks;
    }

    private static boolean isUnderFootColumn(Pos feet, Pos cell) {
        return cell.x() == feet.x() && cell.z() == feet.z();
    }

    private static boolean isWallStock(BlockReader live, Pos cell) {
        Material type = live.type(cell.x(), cell.y(), cell.z());
        if (!pillarStockMaterial(type)) {
            return false;
        }
        return safeToBreak(live, cell);
    }

    private static boolean pillarStockMaterial(Material type) {
        if (type == null || type.isAir()) {
            return false;
        }
        return type == Material.STONE || type == Material.DEEPSLATE || type == Material.TUFF
            || type == Material.COBBLESTONE || type == Material.COBBLED_DEEPSLATE
            || type == Material.GRANITE || type == Material.DIORITE || type == Material.ANDESITE;
    }

    static StepPlan planStep(Body body, int targetY, Pos bias) {
        BlockReader live = body.live();
        Player player = body.player();
        Pos feet = Pos.standing(player.getLocation());
        if (feet.y() >= targetY - 2) {
            return StepPlan.done();
        }
        if (!PillarColumnSafety.dryStand(live, feet)) {
            return StepPlan.fail("water beside");
        }
        if (canPillarHere(live, feet, player)) {
            List<Pos> breaks = headroomBreaks(live, feet);
            if (breaks != null) {
                return StepPlan.breakAndPillar(breaks);
            }
            String blocked = headroomBlockReason(live, feet);
            if (blocked != null) {
                List<Pos> asides = rankedSafeColumns(live, feet, SAFE_COLUMN_RADIUS, bias);
                if (!asides.isEmpty()) {
                    return StepPlan.sidesteps(asides);
                }
                return StepPlan.fail(blocked);
            }
        }
        if (headroomNeedsMining(live, feet) && !hasPickaxe(player)) {
            return StepPlan.fail("no pickaxe");
        }
        if (BuildingBlocks.countInInventory(player) == 0 && !headroomNeedsMining(live, feet)) {
            return StepPlan.fail("no blocks");
        }
        List<Pos> asides = rankedSafeColumns(live, feet, SAFE_COLUMN_RADIUS, bias);
        if (asides.isEmpty()) {
            return StepPlan.fail("no dry sidestep");
        }
        return StepPlan.sidesteps(asides);
    }

    private static boolean headroomNeedsMining(BlockReader live, Pos feet) {
        return !Blocks.passable(live.type(feet.x(), feet.y() + 1, feet.z()))
            || !Blocks.passable(live.type(feet.x(), feet.y() + 2, feet.z()));
    }

    static String headroomBlockReason(BlockReader live, Pos feet) {
        for (int dy = 2; dy >= 1; dy--) {
            Pos cell = feet.offset(0, dy, 0);
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (Blocks.passable(type)) {
                continue;
            }
            if (Digging.lavaBeside(live, cell.x(), cell.y(), cell.z())) {
                return "lava beside";
            }
            Material above = live.type(cell.x(), cell.y() + 1, cell.z());
            if (above == Material.GRAVEL) {
                return "gravel above";
            }
            if (above == Material.SAND) {
                return "sand above";
            }
            if (!safeToBreak(live, cell)) {
                return "unsafe headroom";
            }
        }
        return "blocked headroom";
    }

    private static boolean relocateToSafeColumn(Mover mover, Body body, Pos bias, Checkpoint checkpoint) {
        List<Pos> options = body.main().call(() -> rankedSafeColumns(body.live(),
            Pos.standing(body.player().getLocation()), SAFE_COLUMN_RADIUS, bias));
        for (Pos column : options) {
            if (column.equals(mover.feet())) {
                continue;
            }
            if (mover.stepTo(column) || mover.walk(Goal.near(column, 1), checkpoint)) {
                return true;
            }
        }
        return false;
    }

    static List<Pos> rankedSafeColumns(BlockReader live, Pos feet, int radius, Pos bias) {
        List<Pos> columns = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    Pos stand = feet.offset(dx, dy, dz);
                    if (safeColumn(live, stand)) {
                        columns.add(stand);
                    }
                }
            }
        }
        columns.sort(Comparator.comparingInt((Pos stand) -> {
            int dx = stand.x() - feet.x();
            int dz = stand.z() - feet.z();
            return dx * dx + dz * dz + (stand.y() - feet.y()) * (stand.y() - feet.y());
        }));
        List<Pos> ranked = new ArrayList<>();
        for (int[] dir : HomecomingAscent.orderedHeadings(live, feet, bias)) {
            Pos ideal = feet.offset(dir[0], 0, dir[1]);
            columns.stream().filter(ideal::equals).findFirst().ifPresent(ranked::add);
        }
        for (Pos column : columns) {
            if (!ranked.contains(column)) {
                ranked.add(column);
            }
        }
        return ranked;
    }

    private static List<Pos> headroomBreaks(BlockReader live, Pos feet) {
        List<Pos> breaks = new ArrayList<>();
        for (int dy = 2; dy >= 1; dy--) {
            Pos cell = feet.offset(0, dy, 0);
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (Blocks.passable(type) && !(Tag.CLIMBABLE.isTagged(type) && Tag.REPLACEABLE.isTagged(type))) {
                continue;
            }
            if (!safeToBreak(live, cell)) {
                return null;
            }
            breaks.add(cell);
        }
        return breaks;
    }

    private static boolean canPillarHere(BlockReader live, Pos feet, Player player) {
        if (!PillarColumnSafety.dryStand(live, feet)) {
            return false;
        }
        if (!Blocks.ground(live.type(feet.x(), feet.y() - 1, feet.z()))) {
            return false;
        }
        boolean needMine = !Blocks.passable(live.type(feet.x(), feet.y() + 1, feet.z()))
            || !Blocks.passable(live.type(feet.x(), feet.y() + 2, feet.z()));
        if (needMine && !hasPickaxe(player)) {
            return false;
        }
        return BuildingBlocks.countInInventory(player) > 0 || needMine;
    }

    private static boolean hasPickaxe(Player player) {
        for (var stack : player.getInventory().getStorageContents()) {
            if (stack != null && Tag.ITEMS_PICKAXES.isTagged(stack.getType())) {
                return true;
            }
        }
        return false;
    }

    private static boolean safeToBreak(BlockReader live, Pos cell) {
        if (dev.minegoon.actions.Digging.lavaBeside(live, cell.x(), cell.y(), cell.z())
            || dev.minegoon.actions.Digging.floodsIfOpened(live, cell.x(), cell.y(), cell.z())) {
            return false;
        }
        Material above = live.type(cell.x(), cell.y() + 1, cell.z());
        return above != Material.GRAVEL && above != Material.SAND;
    }

    private static boolean safeColumn(BlockReader live, Pos stand) {
        if (!PillarColumnSafety.dryStand(live, stand)) {
            return false;
        }
        if (!Blocks.ground(live.type(stand.x(), stand.y() - 1, stand.z()))) {
            return false;
        }
        if (dev.minegoon.actions.Digging.lavaBeside(live, stand.x(), stand.y(), stand.z())) {
            return false;
        }
        for (int dy = 1; dy <= 2; dy++) {
            Pos head = stand.offset(0, dy, 0);
            Material type = live.type(head.x(), head.y(), head.z());
            if (Blocks.passable(type)) {
                continue;
            }
            if (!safeToBreak(live, head)) {
                return false;
            }
        }
        return true;
    }
}