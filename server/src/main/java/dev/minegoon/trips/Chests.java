package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Mover;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Lidded;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * A player's chests and barrels: where they are, what is in one, and taking
 * from one. Taking is for what a player said the helper may have; nothing
 * here decides that.
 */
public final class Chests {

    private static final Set<Material> CONTAINERS = EnumSet.of(Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL);
    private static final int MAX_RADIUS = 24;
    private static final int OPEN_TICKS = 10;

    private final Body body;
    private final Mover mover;

    public Chests(Body body, Mover mover) {
        this.body = body;
        this.mover = mover;
    }

    /** Every chest and barrel within {@code radius} blocks of a spot, nearest first. */
    public List<Pos> find(Location around, int radius) {
        int reach = Math.min(radius, MAX_RADIUS);
        return body.main().call(() -> {
            World world = around.getWorld();
            List<Pos> found = new ArrayList<>();
            int x = around.getBlockX();
            int y = around.getBlockY();
            int z = around.getBlockZ();
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    for (int dy = -reach / 2; dy <= reach / 2; dy++) {
                        if (CONTAINERS.contains(world.getType(x + dx, y + dy, z + dz))) {
                            found.add(new Pos(x + dx, y + dy, z + dz));
                        }
                    }
                }
            }
            Pos center = Pos.of(around);
            found.sort(Comparator.comparingDouble(center::distanceSquared));
            return found;
        });
    }

    /** Walks to the chest and reads what is in it. */
    public Map<Material, Integer> look(Pos chest, Checkpoint checkpoint) {
        walkTo(chest, checkpoint);
        return body.main().call(() -> {
            Map<Material, Integer> contents = new EnumMap<>(Material.class);
            for (ItemStack stack : inventory(chest).getContents()) {
                if (stack != null && !stack.getType().isAir()) {
                    contents.merge(stack.getType(), stack.getAmount(), Integer::sum);
                }
            }
            return contents;
        });
    }

    /** Walks to the chest, opens it, moves up to {@code count} of the items over, and closes it. Returns how many. */
    public int take(Pos chest, ItemSet items, int count, Checkpoint checkpoint) {
        walkTo(chest, checkpoint);
        body.main().run(() -> lid(chest, true));
        body.main().sleep(OPEN_TICKS);
        int taken = body.main().call(() -> move(chest, items, count));
        body.main().run(() -> lid(chest, false));
        return taken;
    }

    private void walkTo(Pos chest, Checkpoint checkpoint) {
        if (!body.main().call(() -> CONTAINERS.contains(body.world().getType(chest.x(), chest.y(), chest.z())))) {
            throw new ActionFailed("there is no chest at " + chest);
        }
        if (!mover.walk(Goal.reach(chest), checkpoint)) {
            throw new ActionFailed("I can't get to the chest at " + chest);
        }
    }

    private int move(Pos chest, ItemSet items, int count) {
        Inventory from = inventory(chest);
        Player self = body.player();
        int left = count;
        for (int slot = 0; slot < from.getSize() && left > 0; slot++) {
            ItemStack stack = from.getItem(slot);
            if (stack == null || !items.contains(stack.getType())) {
                continue;
            }
            int moving = Math.min(left, stack.getAmount());
            ItemStack part = stack.clone();
            part.setAmount(moving);
            int kept = self.getInventory().addItem(part).values().stream().mapToInt(ItemStack::getAmount).sum();
            stack.setAmount(stack.getAmount() - (moving - kept));
            from.setItem(slot, stack.getAmount() == 0 ? null : stack);
            left -= moving - kept;
            if (kept > 0) {
                break;
            }
        }
        return count - left;
    }

    private Inventory inventory(Pos chest) {
        BlockState state = body.world().getBlockAt(chest.x(), chest.y(), chest.z()).getState();
        if (!(state instanceof Container container)) {
            throw new ActionFailed("there is no chest at " + chest);
        }
        return container.getInventory();
    }

    private void lid(Pos chest, boolean open) {
        if (body.world().getBlockAt(chest.x(), chest.y(), chest.z()).getState() instanceof Lidded lidded) {
            if (open) {
                lidded.open();
            } else {
                lidded.close();
            }
        }
    }
}
