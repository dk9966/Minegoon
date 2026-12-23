package dev.minegoon.safety;

import dev.minegoon.Database;
import dev.minegoon.world.BlockReader;
import dev.minegoon.trips.CropPlot;
import dev.minegoon.world.Blocks;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Entity;

/**
 * Decides, for every block, whether the helper may break it, and for every
 * animal, whether it may kill it. Nothing in someone's base is either, unless
 * an allow zone says so. The navigator, the miner, and a last-line event guard
 * ask it about blocks; the hunts ask it about animals.
 */
public final class BreakPolicy {

    private static final int TREE_REACH = 6;
    /** As far up a trunk as the leaves are looked for. Giant jungle trunks run about 30 logs. */
    private static final int TRUNK = 32;

    /** Ends a stretch of gentle work. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private final Database db;
    private final Zones zones;
    /** What the helper put where. A cell counts as its own only while that block is still there. */
    private final Map<String, Material> placed = new ConcurrentHashMap<>();
    private final Bases bases = new Bases((world, x, y, z, type) -> type == placed.get(key(world, x, y, z)));
    private volatile boolean gentle;
    /** With {@link #gentle}, foliage on a bridge approach may still be cleared. */
    private volatile boolean foliageBreaks;

    public BreakPolicy(Database db, Zones zones) {
        this.db = db;
        this.zones = zones;
        db.query("SELECT world, x, y, z, material FROM placed_blocks WHERE material IS NOT NULL",
            row -> new Placed(key(row.getString("world"), row.getInt("x"), row.getInt("y"), row.getInt("z")),
                Material.matchMaterial(row.getString("material"))))
            .stream()
            .filter(row -> row.material() != null)
            .forEach(row -> placed.put(row.key(), row.material()));
    }

    public boolean mayBreak(BlockReader world, int x, int y, int z) {
        Material material = world.type(x, y, z);
        if (material.isAir() || material.getHardness() < 0 || Blocks.fluid(material)) {
            return false;
        }
        if (zones.protects(world.world(), x, z)) {
            return false;
        }
        if (gentle) {
            if (foliageBreaks && CropPlot.isFoliage(material)) {
                return true;
            }
            return Blocks.crop(material) && Blocks.ripe(world.data(x, y, z));
        }
        if (material == placed.get(key(world.world(), x, y, z)) || zones.allows(world.world(), x, z)) {
            return true;
        }
        if (PlayerMade.is(material) || bases.contains(world.world(), x, z)) {
            return false;
        }
        if (Tag.LEAVES.isTagged(material)) {
            return !(world.data(x, y, z) instanceof Leaves leaves && leaves.isPersistent());
        }
        if (Tag.LOGS.isTagged(material)) {
            return partOfTree(world, x, y, z);
        }
        return true;
    }

    /** Someone's animals are off limits, as their builds are, unless an allow zone lets the helper in. Main thread. */
    public boolean mayHunt(Entity entity) {
        String world = entity.getWorld().getName();
        int x = entity.getLocation().getBlockX();
        int z = entity.getLocation().getBlockZ();
        if (zones.protects(world, x, z)) {
            return false;
        }
        return zones.allows(world, x, z) || !bases.contains(world, x, z) && !Livestock.kept(entity);
    }

    /** Whether a column is in someone's base: their builds and the ground around them. */
    public boolean inBase(String world, int x, int z) {
        return bases.contains(world, x, z);
    }

    /** Reads where players have built in a chunk just loaded or changed. Main thread. */
    public void survey(Chunk chunk) {
        bases.survey(chunk);
    }

    /**
     * For work in someone's farm: until closed, no block may be broken but a
     * ripe crop, and walks bridge and pillar nothing, so they go around what
     * is there.
     */
    public Scope gentle() {
        gentle = true;
        foliageBreaks = false;
        return () -> {
            gentle = false;
            foliageBreaks = false;
        };
    }

    /**
     * Sneak-bridging: routes may not bridge or pillar, but vines, leaves, and
     * other passable clutter on the path may be broken.
     */
    public Scope bridgeApproach() {
        gentle = true;
        foliageBreaks = true;
        return () -> {
            gentle = false;
            foliageBreaks = false;
        };
    }

    public boolean isGentle() {
        return gentle;
    }

    /** Remembers blocks the helper put down itself, such as its crafting table, so it may take them back. */
    public void recordPlaced(Block block) {
        String key = key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        if (placed.put(key, block.getType()) != block.getType()) {
            db.update("INSERT OR REPLACE INTO placed_blocks (world, x, y, z, material) VALUES (?, ?, ?, ?, ?)",
                block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), block.getType().name());
        }
    }

    public boolean placedByHelper(Block block) {
        return block.getType() == placed.get(key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ()));
    }

    public void forgetPlaced(Block block) {
        if (placed.remove(key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ())) != null) {
            db.update("DELETE FROM placed_blocks WHERE world = ? AND x = ? AND y = ? AND z = ?",
                block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        }
    }

    /**
     * A log counts as a tree only if leaves that grew naturally sit near the top
     * of its trunk, the logs straight above it. Log cabins have none.
     */
    private static boolean partOfTree(BlockReader world, int x, int y, int z) {
        int top = y;
        while (top - y < TRUNK && Tag.LOGS.isTagged(world.type(x, top + 1, z))) {
            top++;
        }
        for (int level = top + TREE_REACH; level >= y; level--) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (world.data(x + dx, level, z + dz) instanceof Leaves leaves && !leaves.isPersistent()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private record Placed(String key, Material material) {
    }

    private static String key(String world, int x, int y, int z) {
        return world + ':' + x + ':' + y + ':' + z;
    }
}
