package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Pickup;
import dev.minegoon.actions.Placer;
import dev.minegoon.actions.Receipt;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.ContainerMemory;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Scene;
import dev.minegoon.world.Surveyor;
import dev.minegoon.world.Timeline;
import dev.minegoon.world.Timeline.Frame;
import dev.minegoon.world.Vision;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Doing things to one block the way a player does: walking up to it, opening
 * it, clicking it, placing a block against it, breaking it. Each says what
 * changed, so the model can check it got what it meant.
 */
public final class Handiwork {

    public static final double NEAR = 2;
    private static final double DROPS = 3;
    /** Wrong-facing blocks broken back up before giving up on a placement. */
    private static final int WRONG_TRIES = 4;
    private static final Set<InventoryType> STORAGE = EnumSet.of(InventoryType.CHEST, InventoryType.BARREL,
        InventoryType.ENDER_CHEST, InventoryType.SHULKER_BOX, InventoryType.HOPPER, InventoryType.DISPENSER,
        InventoryType.DROPPER);
    private static final List<BlockFace> SIDES = List.of(BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH,
        BlockFace.EAST, BlockFace.WEST, BlockFace.UP);

    private enum Placed { RIGHT, WRONG, MISSED }

    private final Body body;
    private final Mover mover;
    private final Miner miner;
    private final Placer placer;
    private final Pickup pickup;
    private final Vision vision;
    private final ContainerMemory memory;
    private final Retreat retreat;

    public Handiwork(Body body, Mover mover, Miner miner, Placer placer, Pickup pickup, Vision vision,
                     ContainerMemory memory, Retreat retreat) {
        this.body = body;
        this.mover = mover;
        this.miner = miner;
        this.placer = placer;
        this.pickup = pickup;
        this.vision = vision;
        this.memory = memory;
        this.retreat = retreat;
    }

    /** Walks to within {@code within} blocks of {@code pos} and says where it stopped. */
    public Pos goTo(Pos pos, double within) {
        if (!mover.walk(Goal.near(pos, within), retreat)) {
            throw new ActionFailed("found no way to within " + within + " blocks of " + pos);
        }
        return mover.feet();
    }

    public String open(Pos pos) {
        return inside(pos, (player, items) -> {
            long free = Arrays.stream(items.getStorageContents()).filter(Handiwork::empty).count();
            return "it " + ContainerMemory.contents(counts(items)) + "; " + free + " of " + items.getSize()
                + " slots free";
        });
    }

    /** Puts up to {@code count} of {@code item} from the helper into the container. */
    public String put(Pos pos, Material item, int count) {
        return inside(pos, (player, items) -> {
            ItemSet wanted = ItemSet.of(item);
            if (Hands.count(player, wanted) == 0) {
                throw new ActionFailed("has no " + Scene.name(item) + " to put in");
            }
            List<ItemStack> moving = Hands.take(player, wanted, count);
            int moved = moving.stream().mapToInt(ItemStack::getAmount).sum();
            int stayed = 0;
            for (ItemStack left : items.addItem(moving.toArray(ItemStack[]::new)).values()) {
                stayed += left.getAmount();
                player.getInventory().addItem(left);
            }
            return "put in " + (moved - stayed) + " " + Scene.name(item)
                + (stayed > 0 ? ", and kept " + stayed + " because it is full" : "")
                + "; it now " + ContainerMemory.contents(counts(items));
        });
    }

    /** Takes up to {@code count} of {@code item}, or of everything when {@code item} is null. */
    public String take(Pos pos, Material item, int count) {
        return inside(pos, (player, items) -> {
            Map<Material, Integer> took = new EnumMap<>(Material.class);
            int left = count;
            boolean full = false;
            for (int slot = 0; slot < items.getSize() && left > 0 && !full; slot++) {
                ItemStack stack = items.getItem(slot);
                if (empty(stack) || item != null && stack.getType() != item) {
                    continue;
                }
                Material type = stack.getType();
                int portion = Math.min(left, stack.getAmount());
                int stayed = player.getInventory().addItem(stack.asQuantity(portion)).values().stream()
                    .mapToInt(ItemStack::getAmount).sum();
                int got = portion - stayed;
                full = stayed > 0;
                stack.setAmount(stack.getAmount() - got);
                items.setItem(slot, stack.getAmount() == 0 ? null : stack);
                left -= got;
                if (got > 0) {
                    took.merge(type, got, Integer::sum);
                }
            }
            if (took.isEmpty()) {
                throw new ActionFailed(full ? "the helper's inventory is full"
                    : item == null ? "it is empty" : "it has no " + Scene.name(item));
            }
            return "took out " + ContainerMemory.list(took)
                + (full ? ", then the helper's inventory was full" : "")
                + "; it now " + ContainerMemory.contents(counts(items));
        });
    }

    /**
     * Right-clicks the block, holding {@code holding} or with an empty hand
     * when null, and says how the block changed.
     */
    public String use(Pos pos, Material holding) {
        reach(pos);
        String said = body.main().call(() -> {
            Player player = body.player();
            Block block = pos.block(player.getWorld());
            String before = data(block);
            if (holding == null) {
                Hands.holdNothing(player);
            } else if (!Hands.hold(player, holding)) {
                throw new ActionFailed("has no " + Scene.name(holding) + " to use");
            }
            boolean used = click(player, block);
            boolean menu = player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING;
            if (menu) {
                player.closeInventory();
            }
            String after = data(block);
            String clicked = before + " at " + pos + (holding == null ? "" : " with " + Scene.name(holding));
            if (!used) {
                return "Clicked " + clicked + "; nothing happened.";
            }
            return "Used " + clicked + (before.equals(after) ? "; the block itself did not change" : "; it is now " + after)
                + (menu ? ". It opened a menu, closed again; open, put and take work containers." : ".");
        });
        vision.touched(pos);
        return said;
    }

    /**
     * Places {@code item} into the free cell {@code pos} against a solid
     * neighbour, the way a player does. A block takes its direction from where
     * the player looks or from the face clicked, depending on the block, so
     * with {@code facing} it tries the likely looks and faces in turn, checks
     * each result, and breaks a wrong one back up. When the face it needs to
     * click has no block behind it, it puts a throwaway block there for the
     * click and takes it away after.
     */
    public String place(Material item, Pos pos, BlockFace facing) {
        body.main().call(() -> {
            Player player = body.player();
            if (Hands.count(player, ItemSet.of(item)) == 0) {
                throw new ActionFailed("has no " + Scene.name(item) + " to place");
            }
            Material there = pos.block(player.getWorld()).getType();
            if (!Blocks.passable(there) && !Blocks.fluid(there)) {
                throw new ActionFailed("there is already " + Scene.name(there) + " at " + pos + "; break it first");
            }
            return null;
        });
        if (!mover.walk(beside(pos), retreat)) {
            throw new ActionFailed("found no spot within reach of " + pos);
        }
        Placement placement = new Placement(item, pos, facing);
        String placed = placement.against(supports(facing));
        if (placed == null && facing != null) {
            placed = placement.withTemporarySupport();
        }
        if (placed != null) {
            return placed;
        }
        throw new ActionFailed(placement.wrong == 0
            ? "the game would not let " + Scene.name(item) + " go at " + pos + "; it may need a different block under or beside it"
            : Scene.name(item) + " would not face " + name(facing) + " at " + pos + "; a throwaway block such as dirt "
                + "or cobblestone held lets it click against the side it needs");
    }

    /** One block to place: the looks and faces tried so far, and how many came out wrong. */
    private final class Placement {
        private final Material item;
        private final Pos pos;
        private final BlockFace facing;
        private final List<BlockFace> looks;
        private int wrong;

        Placement(Material item, Pos pos, BlockFace facing) {
            this.item = item;
            this.pos = pos;
            this.facing = facing;
            this.looks = facing == null ? Collections.singletonList(null) : List.of(facing, facing.getOppositeFace());
        }

        /** Tries every look against each of {@code sides}. The receipt text when placed right, else null. */
        String against(List<BlockFace> sides) {
            for (BlockFace look : looks) {
                for (BlockFace side : sides) {
                    if (wrong == WRONG_TRIES) {
                        return null;
                    }
                    Placed placed = body.main().call(() -> placeOnce(item, pos, facing, look, side));
                    if (placed == Placed.MISSED) {
                        continue;
                    }
                    vision.touched(pos);
                    String now = body.main().call(() -> data(pos.block(body.world())));
                    if (placed == Placed.RIGHT) {
                        return "Placed " + now + " at " + pos + ".";
                    }
                    wrong++;
                    takeAway(pos, "placed " + now + ", not facing " + name(facing) + ", and could not break it");
                }
            }
            return null;
        }

        /** A throwaway block in front of or behind the cell, clicked against, then broken again. */
        String withTemporarySupport() {
            for (BlockFace side : List.of(facing, facing.getOppositeFace())) {
                Pos cell = pos.offset(side.getModX(), side.getModY(), side.getModZ());
                boolean put = body.main().call(() -> Blocks.passable(cell.block(body.world()).getType())
                    && placer.placeAt(cell));
                if (!put) {
                    continue;
                }
                vision.touched(cell);
                try {
                    String placed = against(List.of(side));
                    if (placed != null) {
                        return placed + " A throwaway block at " + cell + " was used to click against and taken away.";
                    }
                } finally {
                    takeAway(cell, "could not take away the throwaway block at " + cell);
                }
            }
            return null;
        }
    }

    /** Breaks what was just placed at {@code pos} and picks it back up. */
    private void takeAway(Pos pos, String otherwise) {
        Receipt undone = miner.mine(pos);
        vision.touched(pos);
        if (!undone.confirmed()) {
            throw new ActionFailed(otherwise + ": " + undone.observed());
        }
        pickup.collect(pos, DROPS, retreat);
    }

    /**
     * Watches the box from {@code from} to {@code to} for {@code ticks},
     * after right-clicking {@code use} when given, and says what changed on
     * which tick.
     */
    public String watch(Pos from, Pos to, int ticks, Pos use) {
        if (use != null) {
            reach(use);
        }
        List<Frame> frames = new ArrayList<>(body.main().call(() -> {
            Frame before = frame(from, to);
            if (use == null) {
                return List.of(before);
            }
            Hands.holdNothing(body.player());
            click(body.player(), use.block(body.world()));
            return List.of(before, frame(from, to));
        }));
        frames.addAll(body.main().everyTick(ticks, () -> frame(from, to)));
        return (use == null ? "" : "Clicked the block at " + use + " on tick 0. ") + Timeline.describe(frames);
    }

    /** Every block in the box now, in a fixed order. Main thread. */
    private Frame frame(Pos a, Pos b) {
        Map<Pos, String> blocks = new LinkedHashMap<>();
        for (int y = Math.min(a.y(), b.y()); y <= Math.max(a.y(), b.y()); y++) {
            for (int z = Math.min(a.z(), b.z()); z <= Math.max(a.z(), b.z()); z++) {
                for (int x = Math.min(a.x(), b.x()); x <= Math.max(a.x(), b.x()); x++) {
                    Pos pos = new Pos(x, y, z);
                    blocks.put(pos, data(pos.block(body.world())));
                }
            }
        }
        return new Frame(Bukkit.getCurrentTick(), blocks);
    }

    public String breakAt(Pos pos) {
        reach(pos);
        Receipt mined = miner.mine(pos).orFail();
        vision.touched(pos);
        int picked = pickup.collect(pos, DROPS, retreat);
        return mined.observed() + " at " + pos + (picked > 0 ? " and picked up the drops" : "") + ".";
    }

    /** Opens a container, does {@code use} with it on the server thread, and remembers what it then holds. */
    private String inside(Pos pos, BiFunction<Player, Inventory, String> use) {
        reach(pos);
        return body.main().call(() -> {
            Player player = body.player();
            Block block = pos.block(player.getWorld());
            String name = Scene.name(block.getType()) + " at " + pos;
            if (!(block.getState() instanceof Container) && block.getType() != Material.ENDER_CHEST) {
                throw new ActionFailed("the " + name + " holds no items");
            }
            Hands.holdNothing(player);
            click(player, block);
            Inventory items = player.getOpenInventory().getTopInventory();
            if (!STORAGE.contains(items.getType())) {
                player.closeInventory();
                throw new ActionFailed("the " + name + " would not open as storage; a block or a cat on a chest keeps "
                    + "it shut, and furnaces and the like are worked with use_block");
            }
            try {
                String said = "The " + name + ": " + use.apply(player, items) + ".";
                List<Pos> cells = new ArrayList<>(List.of(pos));
                Pos partner = Surveyor.partner(pos, block.getBlockData());
                if (partner != null) {
                    cells.add(partner);
                }
                memory.saw(player.getWorld().getName(), cells, counts(items));
                return said;
            } finally {
                player.closeInventory();
            }
        });
    }

    /** One try at placing, clicking the neighbour on {@code side}. Main thread. */
    private Placed placeOnce(Material item, Pos pos, BlockFace facing, BlockFace look, BlockFace side) {
        Player player = body.player();
        Block target = pos.block(player.getWorld());
        Block support = target.getRelative(side);
        // Clicking a chest, a lever or a door works it instead of placing against it.
        if (!support.getType().isSolid() || Scene.kind(support.getType()) != Scene.Kind.OTHER) {
            return Placed.MISSED;
        }
        if (!Hands.hold(player, item)) {
            throw new ActionFailed("has no " + Scene.name(item) + " left to place");
        }
        BlockFace clicked = side.getOppositeFace();
        if (look == null) {
            Look.at(player, support.getLocation().add(0.5 + clicked.getModX() * 0.5, 0.5 + clicked.getModY() * 0.5,
                0.5 + clicked.getModZ() * 0.5));
        } else {
            FakePlayer.face(player, yaw(look), pitch(look));
        }
        Material was = target.getType();
        if (!FakePlayer.useOn(player, support, clicked) || target.getType() == was) {
            return Placed.MISSED;
        }
        body.policy().recordPlaced(target);
        player.swingMainHand();
        return facing == null || faces(target.getBlockData(), facing) ? Placed.RIGHT : Placed.WRONG;
    }

    /**
     * Neighbours to place against, best first. A torch, lever or sign facing a
     * way hangs on the block behind it; a hopper points away from the face
     * clicked, so the block in front comes next.
     */
    private static List<BlockFace> supports(BlockFace facing) {
        List<BlockFace> sides = new ArrayList<>(SIDES);
        if (facing != null) {
            sides.removeAll(List.of(facing, facing.getOppositeFace()));
            sides.addAll(0, List.of(facing.getOppositeFace(), facing));
        }
        return sides;
    }

    private static boolean faces(BlockData data, BlockFace facing) {
        return switch (data) {
            case Directional directional -> directional.getFacing() == facing;
            case Orientable orientable -> orientable.getAxis() == axis(facing);
            case Rotatable rotatable -> rotatable.getRotation() == facing;
            default -> true;
        };
    }

    private static Axis axis(BlockFace face) {
        return face.getModX() != 0 ? Axis.X : face.getModY() != 0 ? Axis.Y : Axis.Z;
    }

    /** Minecraft yaw: 0 looks south, 90 west, 180 north, -90 east. */
    private static float yaw(BlockFace look) {
        return switch (look) {
            case WEST -> 90;
            case NORTH -> 180;
            case EAST -> -90;
            default -> 0;
        };
    }

    private static float pitch(BlockFace look) {
        return look == BlockFace.UP ? -90 : look == BlockFace.DOWN ? 90 : 0;
    }

    /** Within reach of the block with a clear line, and not standing where it goes. */
    private static Goal beside(Pos block) {
        Goal reach = Goal.reach(block);
        return new Goal() {
            @Override
            public boolean reached(BlockReader world, Pos feet) {
                return !feet.equals(block) && !feet.offset(0, 1, 0).equals(block) && reach.reached(world, feet);
            }

            @Override
            public double estimate(Pos feet) {
                return reach.estimate(feet);
            }

            @Override
            public Pos focus() {
                return reach.focus();
            }
        };
    }

    private void reach(Pos pos) {
        if (!mover.walk(Goal.reach(pos), retreat)) {
            throw new ActionFailed("found no spot within reach of " + pos);
        }
    }

    /** Looks at the block and right-clicks the face turned toward the helper. Main thread. */
    private static boolean click(Player player, Block block) {
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        Look.at(player, center);
        Location eye = player.getEyeLocation();
        double dx = eye.getX() - center.getX();
        double dy = eye.getY() - center.getY();
        double dz = eye.getZ() - center.getZ();
        BlockFace face = Math.abs(dy) >= Math.abs(dx) && Math.abs(dy) >= Math.abs(dz) ? (dy > 0 ? BlockFace.UP : BlockFace.DOWN)
            : Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? BlockFace.EAST : BlockFace.WEST)
            : (dz > 0 ? BlockFace.SOUTH : BlockFace.NORTH);
        return FakePlayer.useOn(player, block, face);
    }

    private static Map<Material, Integer> counts(Inventory items) {
        Map<Material, Integer> counts = new EnumMap<>(Material.class);
        for (ItemStack stack : items.getStorageContents()) {
            if (!empty(stack)) {
                counts.merge(stack.getType(), stack.getAmount(), Integer::sum);
            }
        }
        return counts;
    }

    private static String data(Block block) {
        return block.getBlockData().getAsString().replace("minecraft:", "");
    }

    private static String name(BlockFace face) {
        return face.name().toLowerCase(Locale.ROOT);
    }

    private static boolean empty(ItemStack stack) {
        return stack == null || stack.getType().isAir();
    }
}
