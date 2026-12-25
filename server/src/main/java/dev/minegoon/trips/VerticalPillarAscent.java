package dev.minegoon.trips;

import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Digging;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.actions.Receipt;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.BuildingBlocks;
import dev.minegoon.world.Pos;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** 1×1 pillar climb: clear headroom, jump-place underfoot — one block per vertical meter. */
public final class VerticalPillarAscent {

    private static final int MAX_STEPS = 140;

    private final Mover mover;
    private final Miner miner;
    private final Pickup pickup;
    private final BlockReader live;
    private final Player player;

    public VerticalPillarAscent(Mover mover, Miner miner, Pickup pickup, BlockReader live, Player player) {
        this.mover = mover;
        this.miner = miner;
        this.pickup = pickup;
        this.live = live;
        this.player = player;
    }

    /**
     * Climbs toward {@code targetY} from the worker thread; {@code bias} picks
     * which adjacent column to sidestep when headroom is unsafe.
     */
    public static boolean climb(Mover mover, Miner miner, Pickup pickup, dev.minegoon.actions.Body body, int targetY,
                                Pos bias, Checkpoint checkpoint) {
        for (int step = 0; step < MAX_STEPS; step++) {
            checkpoint.check();
            int y = mover.feet().y();
            if (y >= targetY - 2) {
                return true;
            }
            Boolean ok = body.main().call(() -> {
                Player p = body.player();
                VerticalPillarAscent climb = new VerticalPillarAscent(mover, miner, pickup, body.live(), p);
                if (climb.oneStep(bias)) {
                    return true;
                }
                return climb.shiftAndStep(bias);
            });
            if (ok == null || !ok) {
                return false;
            }
        }
        return mover.feet().y() >= targetY - 2;
    }

    boolean oneStep(Pos bias) {
        if (!canPillarHere()) {
            return false;
        }
        if (!clearHeadroom()) {
            return false;
        }
        Pos feet = mover.feet();
        return mover.pillar() && mover.feet().y() > feet.y();
    }

    boolean shiftAndStep(Pos bias) {
        Pos feet = mover.feet();
        int[][] headings = HomecomingAscent.orderedHeadings(live, feet, bias);
        for (int[] dir : headings) {
            Pos aside = feet.offset(dir[0], 0, dir[1]);
            if (!safeColumn(aside)) {
                continue;
            }
            if (mover.stepTo(aside) && oneStep(bias)) {
                return true;
            }
        }
        return false;
    }

    private boolean canPillarHere() {
        Pos feet = mover.feet();
        if (!Blocks.ground(live.type(feet.x(), feet.y() - 1, feet.z()))) {
            return false;
        }
        boolean needMine = !Blocks.passable(live.type(feet.x(), feet.y() + 1, feet.z()))
            || !Blocks.passable(live.type(feet.x(), feet.y() + 2, feet.z()));
        if (needMine && !hasPickaxe()) {
            return false;
        }
        return BuildingBlocks.countInInventory(player) > 0 || needMine;
    }

    private boolean hasPickaxe() {
        for (var stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType().name().endsWith("_PICKAXE")) {
                return true;
            }
        }
        return false;
    }

    private boolean clearHeadroom() {
        Pos feet = mover.feet();
        boolean cleared = false;
        for (int dy = 2; dy >= 1; dy--) {
            Pos cell = feet.offset(0, dy, 0);
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (Blocks.passable(type) && !(org.bukkit.Tag.CLIMBABLE.isTagged(type)
                && org.bukkit.Tag.REPLACEABLE.isTagged(type))) {
                continue;
            }
            if (!safeToBreak(cell)) {
                return false;
            }
            Receipt dug = miner.mine(cell);
            if (!dug.confirmed()) {
                return false;
            }
            pickup.collect(cell, 4, Checkpoint.NONE);
            cleared = true;
        }
        return true;
    }

    private boolean safeToBreak(Pos cell) {
        if (Digging.lavaBeside(live, cell.x(), cell.y(), cell.z()) || Digging.floodsIfOpened(live, cell.x(), cell.y(),
            cell.z())) {
            return false;
        }
        Material above = live.type(cell.x(), cell.y() + 1, cell.z());
        if (above == Material.GRAVEL || above == Material.SAND) {
            return false;
        }
        return true;
    }

    private boolean safeColumn(Pos stand) {
        if (!Blocks.ground(live.type(stand.x(), stand.y() - 1, stand.z()))) {
            return false;
        }
        if (Digging.lavaBeside(live, stand.x(), stand.y(), stand.z())) {
            return false;
        }
        for (int dy = 1; dy <= 2; dy++) {
            Pos head = stand.offset(0, dy, 0);
            Material type = live.type(head.x(), head.y(), head.z());
            if (Blocks.passable(type)) {
                continue;
            }
            if (!safeToBreak(head)) {
                return false;
            }
        }
        return true;
    }
}