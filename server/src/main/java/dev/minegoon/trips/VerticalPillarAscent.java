package dev.minegoon.trips;

import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Player;

/** 1×1 pillar climb: clear headroom, jump-place underfoot — one block per vertical meter. */
public final class VerticalPillarAscent {

    private static final int MAX_STEPS = 140;

    private VerticalPillarAscent() {
    }

    /** Next action the worker thread should take; planned on the main thread only. */
    record StepPlan(boolean atTarget, boolean giveUp, Pos sidestep, List<Pos> breakCells, boolean pillar) {
        static StepPlan done() {
            return new StepPlan(true, false, null, List.of(), false);
        }

        static StepPlan fail() {
            return new StepPlan(false, true, null, List.of(), false);
        }

        static StepPlan sidestep(Pos aside) {
            return new StepPlan(false, false, aside, List.of(), false);
        }

        static StepPlan breakAndPillar(List<Pos> breakCells) {
            return new StepPlan(false, false, null, List.copyOf(breakCells), true);
        }
    }

    /**
     * Climbs toward {@code targetY} from the worker thread; {@code bias} picks
     * which adjacent column to sidestep when headroom is unsafe.
     */
    public static boolean climb(Mover mover, Miner miner, Pickup pickup, Body body, int targetY, Pos bias,
                                Checkpoint checkpoint) {
        for (int step = 0; step < MAX_STEPS; step++) {
            checkpoint.check();
            if (mover.feet().y() >= targetY - 2) {
                return true;
            }
            StepPlan plan = body.main().call(() -> planStep(body, targetY, bias));
            if (plan.atTarget()) {
                return true;
            }
            if (plan.giveUp()) {
                return false;
            }
            if (plan.sidestep() != null) {
                if (!mover.stepTo(plan.sidestep())) {
                    return false;
                }
                continue;
            }
            for (Pos cell : plan.breakCells()) {
                if (!miner.mine(cell).confirmed()) {
                    return false;
                }
                pickup.collect(cell, 4, checkpoint);
            }
            if (plan.pillar()) {
                Pos before = mover.feet();
                if (!mover.pillar() || mover.feet().y() <= before.y()) {
                    return false;
                }
            }
        }
        return mover.feet().y() >= targetY - 2;
    }

    static StepPlan planStep(Body body, int targetY, Pos bias) {
        BlockReader live = body.live();
        Player player = body.player();
        Pos feet = Pos.standing(player.getLocation());
        if (feet.y() >= targetY - 2) {
            return StepPlan.done();
        }
        if (canPillarHere(live, feet, player)) {
            List<Pos> breaks = headroomBreaks(live, feet);
            if (breaks != null) {
                return StepPlan.breakAndPillar(breaks);
            }
        }
        Pos aside = firstSafeAside(live, feet, bias);
        if (aside == null) {
            return StepPlan.fail();
        }
        return StepPlan.sidestep(aside);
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

    private static Pos firstSafeAside(BlockReader live, Pos feet, Pos bias) {
        for (int[] dir : HomecomingAscent.orderedHeadings(live, feet, bias)) {
            Pos aside = feet.offset(dir[0], 0, dir[1]);
            if (safeColumn(live, aside)) {
                return aside;
            }
        }
        return null;
    }

    private static boolean canPillarHere(BlockReader live, Pos feet, Player player) {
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