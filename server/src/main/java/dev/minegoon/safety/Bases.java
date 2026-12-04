package dev.minegoon.safety;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;

/**
 * Where players live: their builds and the ground around them, such as the
 * trees in the yard, the fields, and the pens. A column is built when the top
 * few blocks of it hold a player-made block or farmland that the helper did not
 * put there. Built blocks count only in a cluster, so a lone torch or crafting
 * table out in the wild is no base. The base reaches {@link #YARD} blocks past
 * every built column. Villages and other structures count too, as they do for
 * {@link PlayerMade}. Only the surface is read, so a base dug underground goes
 * unseen. Built columns are kept per chunk and the yard is worked out from
 * them once per chunk, so asking is a lookup, safe from any thread.
 */
final class Bases {

    /** How far a base reaches past its builds. Under a chunk's width, so only neighbouring chunks matter. */
    static final int YARD = 12;
    /** Built blocks in a chunk and the chunks around it that make a base. */
    static final int CLUSTER = 8;
    /** How far below the top of a column a build is looked for: a roof and the walls under it. */
    private static final int DEPTH = 6;
    private static final long[] NONE = new long[4];

    /** Blocks the helper put down itself. */
    interface Placed {
        boolean byHelper(String world, int x, int y, int z, Material type);
    }

    /** One chunk's built columns, one bit each, and how many built blocks they hold. */
    private record Built(long[] columns, int blocks) {
    }

    private final Placed placed;
    private final Map<String, Map<Long, Built>> built = new ConcurrentHashMap<>();
    private final Map<String, Map<Long, long[]>> yards = new ConcurrentHashMap<>();

    Bases(Placed placed) {
        this.placed = placed;
    }

    /** Reads the top of every column of a loaded chunk. Main thread. */
    void survey(Chunk chunk) {
        World world = chunk.getWorld();
        String name = world.getName();
        long[] columns = new long[4];
        int blocks = 0;
        for (int column = 0; column < 256; column++) {
            int x = (chunk.getX() << 4) + (column & 15);
            int z = (chunk.getZ() << 4) + (column >> 4);
            int top = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            int found = 0;
            for (int y = top - DEPTH; y <= top + 1; y++) {
                Material type = world.getType(x, y, z);
                if ((type == Material.FARMLAND || PlayerMade.is(type)) && !placed.byHelper(name, x, y, z, type)) {
                    found++;
                }
            }
            if (found > 0) {
                columns[column >> 6] |= 1L << (column & 63);
                blocks += found;
            }
        }
        record(name, chunk.getX(), chunk.getZ(), columns, blocks);
    }

    /** Whether a column is in someone's base. */
    boolean contains(String world, int x, int z) {
        long[] yard = yards.computeIfAbsent(world, any -> new ConcurrentHashMap<>())
            .computeIfAbsent(key(x >> 4, z >> 4), any -> yard(world, x >> 4, z >> 4));
        int column = (z & 15) << 4 | (x & 15);
        return (yard[column >> 6] >>> (column & 63) & 1) != 0;
    }

    /** What a survey found in one chunk. A chunk's yard depends on the clusters around it, two chunks out. */
    void record(String world, int cx, int cz, long[] columns, int blocks) {
        Map<Long, Built> chunks = built.computeIfAbsent(world, any -> new ConcurrentHashMap<>());
        if (blocks == 0) {
            chunks.remove(key(cx, cz));
        } else {
            chunks.put(key(cx, cz), new Built(columns.clone(), blocks));
        }
        Map<Long, long[]> stale = yards.get(world);
        if (stale != null) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    stale.remove(key(cx + dx, cz + dz));
                }
            }
        }
    }

    /** Every column of a chunk within the yard of a built column that is part of a cluster. */
    private long[] yard(String world, int cx, int cz) {
        Map<Long, Built> chunks = built.getOrDefault(world, Map.of());
        long[] yard = new long[4];
        boolean any = false;
        for (int nx = cx - 1; nx <= cx + 1; nx++) {
            for (int nz = cz - 1; nz <= cz + 1; nz++) {
                Built near = chunks.get(key(nx, nz));
                if (near == null || cluster(chunks, nx, nz) < CLUSTER) {
                    continue;
                }
                for (int column = 0; column < 256; column++) {
                    if ((near.columns()[column >> 6] >>> (column & 63) & 1) != 0) {
                        any |= reach(yard, cx, cz, (nx << 4) + (column & 15), (nz << 4) + (column >> 4));
                    }
                }
            }
        }
        return any ? yard : NONE;
    }

    /** Marks the columns of chunk cx, cz within the yard of the built column at bx, bz. */
    private static boolean reach(long[] yard, int cx, int cz, int bx, int bz) {
        boolean any = false;
        for (int x = Math.max(bx - YARD, cx << 4); x <= Math.min(bx + YARD, (cx << 4) + 15); x++) {
            for (int z = Math.max(bz - YARD, cz << 4); z <= Math.min(bz + YARD, (cz << 4) + 15); z++) {
                if ((x - bx) * (x - bx) + (z - bz) * (z - bz) <= YARD * YARD) {
                    int column = (z & 15) << 4 | (x & 15);
                    yard[column >> 6] |= 1L << (column & 63);
                    any = true;
                }
            }
        }
        return any;
    }

    private static int cluster(Map<Long, Built> chunks, int cx, int cz) {
        int blocks = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Built near = chunks.get(key(cx + dx, cz + dz));
                blocks += near == null ? 0 : near.blocks();
            }
        }
        return blocks;
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }
}
