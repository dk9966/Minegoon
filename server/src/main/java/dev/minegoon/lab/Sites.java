package dev.minegoon.lab;

import dev.minegoon.MainThread;
import dev.minegoon.world.WorldView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.plugin.Plugin;

/**
 * Finds places in a world that suit a scenario: somewhere a base can stand
 * (flat, dry ground, not in a biome to avoid) with what the task needs at the
 * distance it asks for, such as 40 oak logs between 80 and 200 blocks away and
 * none closer. Reads chunk copies, generating the land first where nobody has
 * been, so a template world answers once and keeps those chunks. Worker thread.
 */
public final class Sites {

    private static final int BATCH = 16;
    /** Blocks under and over the surface a surface count reads: trees and the dirt and stone under them. */
    private static final int SURFACE_BELOW = 12;
    private static final int SURFACE_ABOVE = 24;
    private static final int BASE_HALF = 4;
    /** Picked places are at least this far apart, so repeats do not all start on one spot. */
    private static final int SPREAD = 64;
    private static final Set<Material> WET = Set.of(Material.WATER, Material.LAVA, Material.ICE, Material.PACKED_ICE,
        Material.BLUE_ICE, Material.SEAGRASS, Material.TALL_SEAGRASS, Material.KELP, Material.KELP_PLANT,
        Material.BUBBLE_COLUMN);

    /** {@code blocks} are item ids or #tags; {@code biomes} ids. Null ends mean no bound. */
    public record Need(String name, List<String> blocks, List<String> biomes, int atLeast, int from, int to,
                       Integer insideAtMost, int[] band) {
    }

    public record Base(int flat, boolean dry, List<String> avoidBiomes) {
    }

    public record Query(String id, int[] center, int radius, int step, Base base, List<Need> needs, int pick) {
    }

    /** {@code nearest} is, for each need, a matching block in the ring's closest chunk that has one. */
    public record Found(int[] at, int distance, Map<String, Integer> counts, Map<String, int[]> nearest) {
    }

    public record Answer(String id, List<Found> found, int chunks, long seconds) {
    }

    /**
     * One chunk read down to what the search needs: per need a count and one
     * matching block, highest first. Surface heights only near the centre.
     */
    private record Read(int[] counts, int[][] samples, int[] heights, boolean[] dry, String[] biomes) {
    }

    private final MainThread main;
    private final Plugin plugin;

    public Sites(MainThread main, Plugin plugin) {
        this.main = main;
        this.plugin = plugin;
    }

    public Answer find(World world, Query query) {
        long began = System.currentTimeMillis();
        List<Matcher> needs = query.needs().stream().map(Matcher::new).toList();
        int reach = query.needs().stream().mapToInt(Need::to).max().orElse(0);
        int cx = query.center()[0];
        int cz = query.center()[1];
        int outer = query.radius() + reach + 16;
        List<Long> keys = new ArrayList<>();
        for (long key : Loaded.around(cx - outer, cz - outer, cx + outer, cz + outer)) {
            if (Math.hypot(centre(WorldView.chunkX(key)) - cx, centre(WorldView.chunkZ(key)) - cz) <= outer) {
                keys.add(key);
            }
        }
        Map<Long, Read> reads = new HashMap<>();
        for (int from = 0; from < keys.size(); from += BATCH) {
            List<Long> batch = keys.subList(from, Math.min(keys.size(), from + BATCH));
            try (Loaded ignored = Loaded.chunks(main, plugin, world, batch)) {
                Map<Long, ChunkSnapshot> copies = WorldView.copy(main, world, batch, true);
                copies.forEach((key, copy) -> reads.put(key, read(world, copy, needs,
                    Math.hypot(centre(WorldView.chunkX(key)) - cx, centre(WorldView.chunkZ(key)) - cz)
                        <= query.radius() + 16)));
            }
        }
        List<Found> found = new ArrayList<>();
        for (int[] spot : candidates(query)) {
            if (found.size() >= query.pick()) {
                break;
            }
            if (found.stream().anyMatch(other -> Math.hypot(other.at()[0] - spot[0], other.at()[2] - spot[1]) < SPREAD)) {
                continue;
            }
            Integer y = base(reads, query.base(), spot[0], spot[1]);
            if (y == null) {
                continue;
            }
            Map<String, Integer> counts = new LinkedHashMap<>();
            Map<String, int[]> nearest = new LinkedHashMap<>();
            if (counts(reads, needs, spot[0], spot[1], counts, nearest)) {
                found.add(new Found(new int[] {spot[0], y, spot[1]},
                    (int) Math.round(Math.hypot(spot[0] - cx, spot[1] - cz)), counts, nearest));
            }
        }
        return new Answer(query.id(), found, reads.size(), (System.currentTimeMillis() - began) / 1000);
    }

    /** Grid points within the radius, nearest the centre first. */
    private static List<int[]> candidates(Query query) {
        List<int[]> spots = new ArrayList<>();
        int cx = query.center()[0];
        int cz = query.center()[1];
        int step = Math.max(8, query.step());
        for (int dx = -query.radius(); dx <= query.radius(); dx += step) {
            for (int dz = -query.radius(); dz <= query.radius(); dz += step) {
                if (Math.hypot(dx, dz) <= query.radius()) {
                    spots.add(new int[] {cx + dx, cz + dz});
                }
            }
        }
        spots.sort((a, b) -> Double.compare(Math.hypot(a[0] - cx, a[1] - cz), Math.hypot(b[0] - cx, b[1] - cz)));
        return spots;
    }

    /** The y to stand on, when the ground around the spot suits a base. */
    private static Integer base(Map<Long, Read> reads, Base base, int x, int z) {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int dx = -BASE_HALF; dx <= BASE_HALF; dx++) {
            for (int dz = -BASE_HALF; dz <= BASE_HALF; dz++) {
                Read read = reads.get(WorldView.key((x + dx) >> 4, (z + dz) >> 4));
                if (read == null || read.heights() == null) {
                    return null;
                }
                int column = column(x + dx, z + dz);
                if (base.dry() && !read.dry()[column]) {
                    return null;
                }
                if (base.avoidBiomes() != null && base.avoidBiomes().contains(read.biomes()[column])) {
                    return null;
                }
                low = Math.min(low, read.heights()[column]);
                high = Math.max(high, read.heights()[column]);
            }
        }
        if (high - low > base.flat()) {
            return null;
        }
        return reads.get(WorldView.key(x >> 4, z >> 4)).heights()[column(x, z)] + 1;
    }

    /** Fills each need's count in its ring around the spot and its nearest block. False when one falls short. */
    private static boolean counts(Map<Long, Read> reads, List<Matcher> needs, int x, int z,
                                  Map<String, Integer> counts, Map<String, int[]> nearest) {
        for (int i = 0; i < needs.size(); i++) {
            Need need = needs.get(i).need;
            int ring = 0;
            int inside = 0;
            double closest = Double.MAX_VALUE;
            int[] sample = null;
            for (Map.Entry<Long, Read> entry : reads.entrySet()) {
                double distance = Math.hypot(centre(WorldView.chunkX(entry.getKey())) - x,
                    centre(WorldView.chunkZ(entry.getKey())) - z);
                int count = entry.getValue().counts()[i];
                if (distance < need.from()) {
                    inside += count;
                } else if (distance <= need.to()) {
                    ring += count;
                    if (count > 0 && distance < closest) {
                        closest = distance;
                        sample = entry.getValue().samples()[i];
                    }
                }
            }
            if (ring < need.atLeast() || need.insideAtMost() != null && inside > need.insideAtMost()) {
                return false;
            }
            counts.put(need.name(), ring);
            if (sample != null) {
                nearest.put(need.name(), sample);
            }
        }
        return true;
    }

    private static Read read(World world, ChunkSnapshot copy, List<Matcher> needs, boolean surface) {
        int[] counts = new int[needs.size()];
        int[][] samples = new int[needs.size()][];
        int[] heights = surface ? new int[256] : null;
        boolean[] dry = surface ? new boolean[256] : null;
        String[] biomes = surface ? new String[256] : null;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int top = copy.getHighestBlockYAt(x, z);
                int column = (z << 4) | x;
                String biome = biome(copy, x, top, z);
                if (surface) {
                    heights[column] = top;
                    dry[column] = !WET.contains(copy.getBlockType(x, top, z))
                        && !Tag.LEAVES.isTagged(copy.getBlockType(x, top, z));
                    biomes[column] = biome;
                }
                for (int i = 0; i < needs.size(); i++) {
                    int[] found = needs.get(i).find(world, copy, x, z, top, biome);
                    counts[i] += found[0];
                    if (found[0] > 0 && (samples[i] == null || found[1] > samples[i][1])) {
                        samples[i] = new int[] {copy.getX() * 16 + x, found[1], copy.getZ() * 16 + z};
                    }
                }
            }
        }
        return new Read(counts, samples, heights, dry, biomes);
    }

    private static String biome(ChunkSnapshot copy, int x, int y, int z) {
        Biome biome = copy.getBiome(x, y, z);
        return biome == null ? "" : biome.getKey().value();
    }

    private static int column(int x, int z) {
        return ((z & 15) << 4) | (x & 15);
    }

    private static double centre(int chunk) {
        return chunk * 16 + 8;
    }

    /** One need, with its block names and tags turned into materials. */
    private static final class Matcher {
        final Need need;
        final Set<Material> blocks = new HashSet<>();
        final Set<String> biomes;

        Matcher(Need need) {
            this.need = need;
            this.biomes = need.biomes() == null ? Set.of() : Set.copyOf(need.biomes());
            for (String name : need.blocks() == null ? List.<String>of() : need.blocks()) {
                if (name.startsWith("#")) {
                    Tag<Material> tag = Bukkit.getTag(Tag.REGISTRY_BLOCKS, NamespacedKey.minecraft(name.substring(1)),
                        Material.class);
                    if (tag == null) {
                        throw new IllegalArgumentException("no block tag " + name);
                    }
                    blocks.addAll(tag.getValues());
                } else {
                    Material type = Material.matchMaterial(name);
                    if (type == null || !type.isBlock()) {
                        throw new IllegalArgumentException("no block " + name);
                    }
                    blocks.add(type);
                }
            }
        }

        /** In one column: how many match, and the height of the highest that does. */
        int[] find(World world, ChunkSnapshot copy, int x, int z, int top, String biome) {
            if (blocks.isEmpty()) {
                return biomes.contains(biome) ? new int[] {1, top} : new int[] {0, 0};
            }
            int low = need.band() == null ? top - SURFACE_BELOW : need.band()[0];
            int high = need.band() == null ? top + SURFACE_ABOVE : need.band()[1];
            int found = 0;
            int highest = 0;
            for (int y = Math.max(world.getMinHeight(), low); y <= Math.min(world.getMaxHeight() - 1, high); y++) {
                if (blocks.contains(copy.getBlockType(x, y, z))) {
                    found++;
                    highest = y;
                }
            }
            return new int[] {found, highest};
        }
    }
}
