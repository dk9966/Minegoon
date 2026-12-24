package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.BlockData;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

/** Right-clicks blocks with tools: buckets, hoes, seeds, and general items. */
public final class Interactor {

    private final Body body;
    private final Mover mover;
    private final Miner miner;

    public Interactor(Body body, Mover mover, Miner miner) {
        this.body = body;
        this.mover = mover;
        this.miner = miner;
    }

  /** Walks into reach and uses the held item on a block face. */
    public void useItemOnBlock(Pos cell, Material item, BlockFace face, Checkpoint checkpoint) {
        useItemOnBlock(cell, item, face, checkpoint, false);
    }

    private void useItemOnBlock(Pos cell, Material item, BlockFace face, Checkpoint checkpoint, boolean skipWalk) {
        Pos feet = mover.feet();
        boolean inReach = body.main().call(() -> Goal.reach(cell).reached(body.live(), feet));
        if (!skipWalk) {
            if (!mover.walk(Goal.reach(cell), checkpoint)) {
                throw new ActionFailed("could not reach " + cell);
            }
        } else if (!inReach) {
            if (!mover.walk(Goal.reach(cell), checkpoint)) {
                throw new ActionFailed(ItemSet.key(body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z())))
                    + " at " + cell + " is out of reach from " + feet);
            }
        }
        boolean used = body.main().call(() -> {
            Player player = body.player();
            if (!Hands.hold(player, item)) {
                return false;
            }
            Block block = cell.block(player.getWorld());
            Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
            return FakePlayer.useOn(player, block, face == null ? BlockFace.UP : face);
        });
        if (!used) {
            throw new ActionFailed("using " + ItemSet.key(item) + " on " + cell + " did nothing");
        }
    }

    public void tillSoil(Pos cell, Checkpoint checkpoint) {
        tillSoil(cell, checkpoint, false);
    }

    /** Tills without walking onto the soil cell; the helper must already stand on dry ground in reach. */
    public void tillSoilFromStand(Pos cell, Checkpoint checkpoint) {
        tillSoil(cell, checkpoint, true);
    }

    private void tillSoil(Pos cell, Checkpoint checkpoint, boolean skipWalk) {
        Pos soil = body.main().call(() -> resolveSoilCell(cell));
        Material there = body.main().call(() -> body.live().type(soil.x(), soil.y(), soil.z()));
        if (there == Material.FARMLAND) {
            return;
        }
        if (there == Material.DIRT_PATH) {
            throw new ActionFailed("cannot till dirt path at " + cell + " — use grass or dirt");
        }
        if (!CropPlot.isTillableGround(there)) {
            throw new ActionFailed("cannot till " + ItemSet.key(there) + " at " + soil + " (need grass_block or dirt)");
        }
        clearTillCover(soil, checkpoint);
        Material hoe = body.main().call(() -> {
            for (Material tool : Tag.ITEMS_HOES.getValues()) {
                if (Hands.hold(body.player(), tool)) {
                    return tool;
                }
            }
            return null;
        });
        if (hoe == null) {
            throw new ActionFailed("need a hoe in the inventory to till soil");
        }
        useItemOnBlock(soil, hoe, BlockFace.UP, checkpoint, skipWalk);
        Material after = waitForFarmland(soil);
        if (after != Material.FARMLAND) {
            throw new ActionFailed("tilling at " + soil + " did not make farmland (saw " + ItemSet.key(after) + ")");
        }
    }

    public void plantCrop(Pos farmland, Material seed, Checkpoint checkpoint) {
        plantCrop(farmland, seed, checkpoint, false);
    }

    public void plantCropFromStand(Pos farmland, Material seed, Checkpoint checkpoint) {
        plantCrop(farmland, seed, checkpoint, true);
    }

    private void plantCrop(Pos farmland, Material seed, Checkpoint checkpoint, boolean skipWalk) {
        Material ground = body.main().call(() -> body.live().type(farmland.x(), farmland.y(), farmland.z()));
        if (ground != Material.FARMLAND) {
            throw new ActionFailed("no farmland at " + farmland);
        }
        Pos above = farmland.offset(0, 1, 0);
        Material cover = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
        if (!cover.isAir() && !Blocks.passable(cover)) {
            throw new ActionFailed("no room above " + farmland + " to plant");
        }
        useItemOnBlock(farmland, seed, BlockFace.UP, checkpoint, skipWalk);
        Material crop = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
        if (!isCropBlock(crop)) {
            throw new ActionFailed("planting " + ItemSet.key(seed) + " at " + farmland + " left " + ItemSet.key(crop));
        }
    }

    private static final long BUCKET_ACTION_BUDGET_MS = 22_000;

    public void useBucket(Pos cell, boolean pour, Checkpoint checkpoint) {
        long deadline = System.currentTimeMillis() + BUCKET_ACTION_BUDGET_MS;
        Checkpoint budget = () -> {
            checkpoint.check();
            if (System.currentTimeMillis() > deadline) {
                throw new ActionFailed("bucket action timed out near " + cell);
            }
        };
        if (pour) {
            pourOnto(new PourAim(cell, BlockFace.UP), budget);
        } else {
            scoopBucket(cell, budget);
        }
    }

    record PourAim(Pos block, BlockFace face) {
    }

    /**
     * Block and face to right-click so water places into an air cell {@code airHole}.
     * Clicks the UP face of the solid block below the basin (not the air block itself).
     */
    static PourAim primaryPourAim(Pos airHole) {
        return new PourAim(airHole.offset(0, -1, 0), BlockFace.UP);
    }

    static List<PourAim> pourAimsForAirCell(Pos airHole) {
        List<PourAim> aims = new ArrayList<>();
        aims.add(primaryPourAim(airHole));
        aims.add(new PourAim(airHole.offset(1, 0, 0), BlockFace.WEST));
        aims.add(new PourAim(airHole.offset(-1, 0, 0), BlockFace.EAST));
        aims.add(new PourAim(airHole.offset(0, 0, 1), BlockFace.NORTH));
        aims.add(new PourAim(airHole.offset(0, 0, -1), BlockFace.SOUTH));
        return aims;
    }

    /** Pours a water bucket into a one-block air basin, retrying aim if needed. */
    public void pourWaterSource(Pos airHole, Checkpoint checkpoint) {
        if (!body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)) > 0)) {
            throw new ActionFailed("need a water bucket to place a source at " + airHole);
        }
        if (body.main().call(() -> waterSourceAtBasin(body.live(), airHole))) {
            return;
        }
        ActionFailed last = null;
        for (PourAim aim : pourAimsForAirCell(airHole)) {
            checkpoint.check();
            Material under = body.main().call(() -> body.live().type(aim.block().x(), aim.block().y(),
                aim.block().z()));
            if (under == Material.AIR || (Blocks.passable(under) && under != Material.WATER)) {
                continue;
            }
            try {
                pourOnto(aim, checkpoint);
                if (body.main().call(() -> waterSourceAtBasin(airHole))) {
                    return;
                }
            } catch (ActionFailed failed) {
                last = failed;
            }
        }
        if (last != null) {
            throw last;
        }
        throw new ActionFailed("pouring at " + airHole + " left no water source");
    }

    static boolean waterSourceAtBasin(dev.minegoon.world.BlockReader live, Pos airHole) {
        Material type = live.type(airHole.x(), airHole.y(), airHole.z());
        if (type != Material.WATER) {
            return false;
        }
        BlockData data = live.data(airHole.x(), airHole.y(), airHole.z());
        if (data == null) {
            return true;
        }
        if (data instanceof Levelled levelled) {
            return levelled.getLevel() == 0;
        }
        return true;
    }

    private boolean waterSourceAtBasin(Pos airHole) {
        return body.main().call(() -> waterSourceAtBasin(body.live(), airHole));
    }

    private void pourOnto(PourAim aim, Checkpoint checkpoint) {
        Material held = body.main().call(() -> {
            Player player = body.player();
            if (Hands.hold(player, Material.WATER_BUCKET)) {
                return Material.WATER_BUCKET;
            }
            if (Hands.hold(player, Material.LAVA_BUCKET)) {
                return Material.LAVA_BUCKET;
            }
            return null;
        });
        if (held == null) {
            throw new ActionFailed("need a water or lava bucket to pour");
        }
        if (!approachForBucket(aim.block(), checkpoint)) {
            throw new ActionFailed("could not reach " + aim.block() + " to pour");
        }
        int filledBefore = body.main().call(() -> bucketFilledCount());
        int emptyBefore = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)));
        pourAt(aim.block(), held, aim.face(), true);
        int filledAfter = body.main().call(() -> bucketFilledCount());
        int emptyAfter = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)));
        if (filledAfter >= filledBefore && emptyAfter <= emptyBefore) {
            pourAt(aim.block(), held, aim.face(), false);
            filledAfter = body.main().call(() -> bucketFilledCount());
            emptyAfter = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)));
        }
        if (filledAfter >= filledBefore && emptyAfter <= emptyBefore) {
            throw new ActionFailed("pouring on " + aim.block() + " " + aim.face() + " did not empty the bucket");
        }
    }

    private void clearTillCover(Pos soil, Checkpoint checkpoint) {
        Pos above = soil.offset(0, 1, 0);
        Material cover = body.main().call(() -> body.live().type(above.x(), above.y(), above.z()));
        if (cover.isAir()) {
            return;
        }
        if (!Tag.REPLACEABLE.isTagged(cover) && cover != Material.SNOW && !CropPlot.isFoliage(cover)) {
            throw new ActionFailed("block " + ItemSet.key(cover) + " above " + soil + " blocks tilling");
        }
        if (!body.main().call(() -> body.policy().mayBreak(body.live(), above.x(), above.y(), above.z()))) {
            throw new ActionFailed("not allowed to clear " + ItemSet.key(cover) + " above " + soil);
        }
        checkpoint.check();
        if (!miner.mine(above).confirmed()) {
            throw new ActionFailed("could not clear " + ItemSet.key(cover) + " above " + soil);
        }
    }

    private boolean approachForBucket(Pos cell, Checkpoint checkpoint) {
        Goal[] tries = {
            Goal.nearWithoutPillar(cell, 2.2),
            Goal.near(cell, 2.2),
            Goal.horizontalNear(cell, 2.5)
        };
        for (Goal goal : tries) {
            checkpoint.check();
            if (mover.walk(goal, checkpoint)) {
                return true;
            }
        }
        return false;
    }

    private void pourAt(Pos cell, Material held, BlockFace face, boolean useOn) {
        body.main().run(() -> {
            Player player = body.player();
            if (!Hands.hold(player, held)) {
                throw new ActionFailed("could not hold " + ItemSet.key(held));
            }
            Block block = cell.block(player.getWorld());
            Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
            if (useOn) {
                FakePlayer.useOn(player, block, face);
            } else {
                FakePlayer.use(player);
            }
        });
    }

    private void scoopBucket(Pos cell, Checkpoint checkpoint) {
        if (!body.main().call(() -> Hands.hold(body.player(), Material.BUCKET))) {
            throw new ActionFailed("need an empty bucket to scoop");
        }
        int waterBefore = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)));
        int lavaBefore = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.LAVA_BUCKET)));
        int emptyBefore = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)));
        if (!approachForBucket(cell, checkpoint)) {
            throw new ActionFailed("could not reach " + cell + " to scoop");
        }
        body.main().run(() -> {
            Player player = body.player();
            if (!Hands.hold(player, Material.BUCKET)) {
                throw new ActionFailed("could not hold empty bucket to scoop");
            }
            Block block = cell.block(player.getWorld());
            Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
            FakePlayer.use(player);
        });
        int waterAfter = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET)));
        int lavaAfter = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.LAVA_BUCKET)));
        int emptyAfter = body.main().call(() -> Hands.count(body.player(), ItemSet.of(Material.BUCKET)));
        if (waterAfter <= waterBefore && lavaAfter <= lavaBefore) {
            throw new ActionFailed("scooping at " + cell + " did not fill the bucket");
        }
        if (waterAfter == waterBefore && lavaAfter == lavaBefore && emptyAfter >= emptyBefore) {
            throw new ActionFailed("scooping at " + cell + " left the bucket empty");
        }
    }

    private int bucketFilledCount() {
        return Hands.count(body.player(), ItemSet.of(Material.WATER_BUCKET))
            + Hands.count(body.player(), ItemSet.of(Material.LAVA_BUCKET));
    }

    private Material waitForFarmland(Pos soil) {
        Material last = Material.AIR;
        for (int attempt = 0; attempt < 4; attempt++) {
            last = body.main().call(() -> body.live().type(soil.x(), soil.y(), soil.z()));
            if (last == Material.FARMLAND) {
                return last;
            }
            body.main().sleep(1);
        }
        return last;
    }

    private Pos resolveSoilCell(Pos cell) {
        Material there = body.live().type(cell.x(), cell.y(), cell.z());
        if (CropPlot.isTillableGround(there) || there == Material.FARMLAND) {
            return cell;
        }
        Pos below = cell.offset(0, -1, 0);
        Material ground = body.live().type(below.x(), below.y(), below.z());
        if (CropPlot.isTillableGround(ground)) {
            return below;
        }
        return cell;
    }

    private static boolean isCropBlock(Material type) {
        if (type == null || !type.isBlock()) {
            return false;
        }
        return type == Material.WHEAT || type == Material.CARROTS || type == Material.POTATOES
            || type == Material.BEETROOTS || type == Material.NETHER_WART
            || Tag.CROPS.isTagged(type) || Tag.SAPLINGS.isTagged(type);
    }
}