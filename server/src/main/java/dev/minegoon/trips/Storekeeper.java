package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Look;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.Receipt;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.IntStream;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.EnderChest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

/**
 * Chests, barrels, furnaces, hoppers, shulker boxes, ender chests, and every
 * other block that opens to a window of slots. The helper walks into reach and
 * right-clicks it open, so a locked or blocked one stays shut and a structure's
 * loot is rolled as its lid first opens. Items move one shift-click a tick, so
 * the window decides where they may go: ore to a furnace's top and fuel below
 * it, and no shulker box into another.
 */
public final class Storekeeper {

    /** A container of a kind, at a spot, or the nearest one in sight when {@code at} is null. */
    public record Spot(Material block, Pos at) {
    }

    private record Window(String name, InventoryView view) {
    }

    private final Body body;
    private final Mover mover;
    private final Vision vision;
    private final Checkpoint checkpoint;

    public Storekeeper(Body body, Mover mover, Vision vision, Checkpoint checkpoint) {
        this.body = body;
        this.mover = mover;
        this.vision = vision;
        this.checkpoint = checkpoint;
    }

    public Receipt look(Spot spot) {
        Window window = open(spot);
        return body.main().call(() -> {
            String holds = holds(window);
            close(window);
            return Receipt.confirmed("look in", "The " + window.name() + " holds " + holds + ".");
        });
    }

    public Receipt take(Spot spot, Material item, int count) {
        return move(spot, item, count, true);
    }

    public Receipt put(Spot spot, Material item, int count) {
        return move(spot, item, count, false);
    }

    /** {@code out} moves items from the container to the helper, otherwise the other way. */
    private Receipt move(Spot spot, Material item, int count, boolean out) {
        Window window = open(spot);
        int moved = 0;
        int clicked;
        do {
            int most = count - moved;
            clicked = body.main().tick(() -> shiftClick(window, item, most, out));
            moved += clicked;
        } while (clicked > 0 && moved < count);
        int total = moved;
        return body.main().call(() -> {
            String action = (out ? "take " : "put ") + ItemSet.key(item);
            String done = (out ? "Took " : "Put ") + (total == count ? "" : total + " of ") + count + " "
                + ItemSet.key(item) + (out ? " from" : " in") + " the " + window.name();
            if (!open(window)) {
                return Receipt.refused(action, done + ": it closed.");
            }
            String observed = done + (total == count ? "" : ": " + shortfall(window.view(), item, out))
                + ". It holds " + holds(window) + ".";
            close(window);
            return new Receipt(action, total == count, observed);
        });
    }

    /** Walks into reach of the container and right-clicks it open. */
    private Window open(Spot spot) {
        String kind = ItemSet.key(spot.block());
        if (!body.main().call(() -> opens(spot.block()))) {
            throw new ActionFailed(kind + " has no slots to open; chests, barrels, furnaces and the like do");
        }
        Pos at = spot.at() != null ? spot.at() : nearest(spot.block());
        String name = kind + " at " + at;
        if (!mover.walk(Goal.reach(at), checkpoint)) {
            throw new ActionFailed("I can't get to the " + name);
        }
        return body.main().call(() -> {
            Player player = body.player();
            Block block = at.block(player.getWorld());
            if (block.getType() != spot.block()) {
                throw new ActionFailed("the block at " + at + " is " + ItemSet.key(block.getType()) + ", not " + kind);
            }
            InventoryView before = player.getOpenInventory();
            // Sneaking with something in hand uses the item on the block instead of opening it.
            player.setSneaking(false);
            Look.at(player, block.getLocation().add(0.5, 0.5, 0.5));
            FakePlayer.useOn(player, block);
            InventoryView view = player.getOpenInventory();
            if (view == before) {
                throw new ActionFailed("the " + name + " would not open; something may be on its lid, or it is locked");
            }
            return new Window(name, view);
        });
    }

    private Pos nearest(Material block) {
        List<Pos> seen = vision.blocks(EnumSet.of(block), 1, candidate -> true);
        if (seen.isEmpty()) {
            throw new ActionFailed("there is no " + ItemSet.key(block) + " in sight");
        }
        return seen.getFirst();
    }

    /**
     * Shift-clicks the first stack of the item on the giving side, holding back
     * all but {@code most} of it the way a split stack is held on the cursor.
     * Returns how many arrived on the other side, which is not always every item
     * that left: a furnace sends what it can neither smelt nor burn to the
     * hotbar. Main thread.
     */
    private int shiftClick(Window window, Material item, int most, boolean out) {
        if (!open(window)) {
            return 0;
        }
        InventoryView view = window.view();
        int slot = slots(view, out).filter(raw -> is(view.getItem(raw), item)).findFirst().orElse(-1);
        if (slot < 0) {
            return 0;
        }
        int before = count(view, item, !out);
        ItemStack stack = view.getItem(slot).clone();
        int held = Math.max(0, stack.getAmount() - most);
        if (held > 0) {
            view.setItem(slot, stack.asQuantity(stack.getAmount() - held));
        }
        FakePlayer.quickMove(body.player(), slot);
        if (held > 0) {
            ItemStack left = view.getItem(slot);
            view.setItem(slot, stack.asQuantity(held + (is(left, item) ? left.getAmount() : 0)));
        }
        return count(view, item, !out) - before;
    }

    /** Why a move stopped short with the window still open. Main thread. */
    private static String shortfall(InventoryView view, Material item, boolean out) {
        if (out) {
            return count(view, item, true) == 0 ? "it had no more" : "I had no room for more";
        }
        return count(view, item, false) == 0 ? "I had no more" : "it took no more";
    }

    /** Main thread. */
    private boolean open(Window window) {
        return body.player().getOpenInventory() == window.view();
    }

    /** Main thread. */
    private void close(Window window) {
        if (open(window)) {
            body.player().closeInventory();
        }
    }

    private static String holds(Window window) {
        return Hands.tally(window.view().getTopInventory().getContents());
    }

    /**
     * The container's slots, or with {@code top} false the helper's own below
     * them. A window shows the pack and hotbar, not armor or the off hand.
     */
    private static IntStream slots(InventoryView view, boolean top) {
        int size = view.getTopInventory().getSize();
        return top ? IntStream.range(0, size)
            : IntStream.range(size, size + view.getBottomInventory().getStorageContents().length);
    }

    private static int count(InventoryView view, Material item, boolean top) {
        return slots(view, top).mapToObj(view::getItem).filter(stack -> is(stack, item))
            .mapToInt(ItemStack::getAmount).sum();
    }

    private static boolean is(ItemStack stack, Material item) {
        return stack != null && stack.getType() == item;
    }

    /** Blocks a right-click opens to a window of slots. Main thread. */
    private static boolean opens(Material block) {
        if (!block.isBlock()) {
            return false;
        }
        BlockState state = block.createBlockData().createBlockState();
        return state instanceof Container || state instanceof EnderChest;
    }
}
