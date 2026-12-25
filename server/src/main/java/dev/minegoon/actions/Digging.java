package dev.minegoon.actions;

import dev.minegoon.safety.BreakPolicy;
import dev.minegoon.trips.CropPlot;
import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Clearance;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/**
 * Costs of digging through blocks with the tools the helper is carrying, for
 * route planning. Built on the main thread, then read on the search thread.
 */
public final class Digging implements Clearance {

    private static final ItemStack BARE_HAND = ItemStack.empty();
    /** Blocks at least this hard are rock: a route goes round them through open caves when it can. */
    private static final float ROCK = 1;
    /**
     * About fifty blocks of sprinting for each block of rock, so a walk does
     * not turn into a tunnel or a shaft: it digs only a notch where going
     * round is very much longer, such as out of a pit.
     */
    private static final double ROCK_DETOUR = 180;
    /** Dirt, sand and gravel: soft, but a run of them dug out is still a tunnel through a hill. */
    private static final float EARTH = 0.5f;
    private static final double EARTH_DETOUR = 40;
    /** Blocks that drop cobblestone when mined (not granite family). */
    public static final Set<Material> COBBLE_PRODUCT = EnumSet.of(Material.STONE, Material.COBBLESTONE);

    private static final Set<Material> SHALLOW_STONE = EnumSet.of(
        Material.STONE, Material.COBBLESTONE, Material.ANDESITE, Material.DIORITE, Material.GRANITE);
    private static final Set<Material> SURFACE_SOIL = EnumSet.of(
        Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL, Material.ROOTED_DIRT,
        Material.MYCELIUM);

    private final List<ItemStack> tools;
    private final BreakPolicy policy;
    private final boolean fragilePickPath;
    private final Map<BlockData, Double> cache = new HashMap<>();

    private Digging(List<ItemStack> tools, BreakPolicy policy, boolean fragilePickPath) {
        this.tools = tools;
        this.policy = policy;
        this.fragilePickPath = fragilePickPath;
    }

    /** Main thread. */
    public static Digging of(Player player, BreakPolicy policy) {
        return of(player, policy, false);
    }

    /** Main thread. When true, route planning treats rock-hard blocks as impassable. */
    public static Digging of(Player player, BreakPolicy policy, boolean fragilePickPath) {
        return new Digging(Hands.tools(player), policy, fragilePickPath);
    }

    static Digging forTools(List<ItemStack> tools, BreakPolicy policy, boolean fragilePickPath) {
        return new Digging(tools, policy, fragilePickPath);
    }

    /**
     * Rock a wooden pick would burn on; vines, grass, dirt, and leaves stay cheap
     * so jungle paths do not trap the body against soft blocks.
     */
    static boolean fragilePickSkipsRouteDig(Material material) {
        if (material == null || material.isAir() || Blocks.passable(material)) {
            return false;
        }
        return fragilePickSkipsRouteDigName(material.name());
    }

    /** Rock-like blocks that need a pickaxe; soft blocks return false. */
    public static boolean requiresPickaxeToMine(BlockReader world, int x, int y, int z) {
        return fragilePickSkipsRouteDig(world.type(x, y, z));
    }

    static boolean fragilePickSkipsRouteDigName(String materialName) {
        if (materialName == null || materialName.isEmpty()) {
            return false;
        }
        if (materialName.equals("GRASS_BLOCK") || materialName.equals("DIRT") || materialName.equals("VINE")
            || materialName.equals("BAMBOO") || materialName.endsWith("_LEAVES") || materialName.endsWith("_SAPLING")) {
            return false;
        }
        return materialName.equals("STONE") || materialName.equals("DEEPSLATE") || materialName.equals("COBBLESTONE")
            || materialName.equals("COBBLED_DEEPSLATE") || materialName.equals("TUFF") || materialName.equals("CALCITE")
            || materialName.contains("DEEPSLATE") || materialName.equals("GRANITE") || materialName.equals("DIORITE")
            || materialName.equals("ANDESITE");
    }

    @Override
    public double cost(BlockReader world, int x, int y, int z) {
        Material material = world.type(x, y, z);
        if (Blocks.passable(material)) {
            return 0;
        }
        if (!policy.mayBreak(world, x, y, z)) {
            return IMPOSSIBLE;
        }
        if (fragilePickPath && fragilePickSkipsRouteDig(material)) {
            return IMPOSSIBLE;
        }
        if (floodsIfOpened(world, x, y, z) && !shallowSurfaceTillableWithWater(world, x, y, z)) {
            return IMPOSSIBLE;
        }
        if (submergedRouteDig(world, x, y, z)) {
            return IMPOSSIBLE;
        }
        return cache.computeIfAbsent(world.data(x, y, z), data -> {
            double best = ticks(data, BARE_HAND);
            for (ItemStack tool : tools) {
                best = Math.min(best, ticks(data, tool));
            }
            float hardness = data.getMaterial().getHardness();
            return hardness >= ROCK ? best * 2 + ROCK_DETOUR : hardness >= EARTH ? best + EARTH_DETOUR : best;
        });
    }

    /** Lava or water next to this block would pour in once it is gone (route / dig cost). */
    public static boolean floodsIfOpened(BlockReader world, int x, int y, int z) {
        return lavaBeside(world, x, y, z) || waterBeside(world, x, y, z);
    }

    /** True when the miner refused because breaking would let liquid in. */
    public static boolean liquidBehindFailure(String observed) {
        if (observed == null || observed.isBlank()) {
            return false;
        }
        return observed.contains("water behind") || observed.contains("lava behind");
    }

    /**
     * Sort key for gather targets: nearer is better; water-adjacent and offshore
     * stone are pushed behind dry inland blocks.
     */
    public static double gatherSortPenalty(BlockReader world, int x, int y, int z) {
        if (floodsIfOpened(world, x, y, z)) {
            return 1_000_000;
        }
        if (offshoreStone(world, x, y, z)) {
            return 50_000;
        }
        return 0;
    }

    /** Stone with open water at the surface within a few blocks (beach / ocean wall). */
    public static boolean offshoreStone(BlockReader world, int x, int y, int z) {
        Material block = world.type(x, y, z);
        if (block != Material.STONE && block != Material.COBBLESTONE && block != Material.ANDESITE
            && block != Material.DIORITE && block != Material.GRANITE) {
            return false;
        }
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) > 4) {
                    continue;
                }
                int sx = x + dx;
                int sz = z + dz;
                int surface = surfaceY(world, sx, sz, y);
                if (surface == Integer.MIN_VALUE) {
                    continue;
                }
                Material top = world.type(sx, surface, sz);
                if (Blocks.water(top) || top == Material.WATER) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean wantsShallowCobbleGather(Set<Material> blocks) {
        return blocks.stream().anyMatch(Digging::isStoneGatherBlock);
    }

    /** Narrow harvest targets to blocks that actually yield cobblestone. */
    public static Set<Material> cobbleProductHarvest(Set<Material> minable) {
        Set<Material> product = EnumSet.noneOf(Material.class);
        for (Material material : minable) {
            if (COBBLE_PRODUCT.contains(material)) {
                product.add(material);
            }
        }
        return product.isEmpty() ? minable : product;
    }

    public static boolean isStoneGatherBlock(Material block) {
        return block == Material.STONE || block == Material.COBBLESTONE
            || block == Material.COBBLED_DEEPSLATE || block == Material.DEEPSLATE;
    }

    /**
     * Shallow stone directly under a soil column, within {@code maxDepth} below {@code feetY}.
     */
    /** How far below the feet shallow cobble scans (under soil or exposed faces). */
    public static final int SHALLOW_STONE_MAX_BELOW_FEET = 5;
    /** Horizontal radius for shallow cobble before a long prospected trek. */
    public static final int SHALLOW_COBBLE_COLUMN_RADIUS = 12;

    public static boolean isUnderFeetColumn(int feetX, int feetZ, int columnX, int columnZ) {
        return feetX == columnX && feetZ == columnZ;
    }

    /** Floor support and anything below it in the feet column — must not be mined from above. */
    public static boolean isUnderFeetColumn(int feetX, int feetY, int feetZ, int blockX, int blockY, int blockZ) {
        return feetX == blockX && feetZ == blockZ && blockY <= feetY;
    }

    /** Cover blocks above stone, highest Y first, for top-down mining. */
    public static java.util.List<Pos> soilCoversTopDown(BlockReader live, Pos stone, int searchTop) {
        java.util.List<Pos> covers = new java.util.ArrayList<>();
        int top = stone.y();
        for (int y = stone.y() + 1; y < searchTop; y++) {
            Material probe = live.type(stone.x(), y, stone.z());
            if (probe == Material.AIR) {
                break;
            }
            if (!SURFACE_SOIL.contains(probe)) {
                break;
            }
            top = y;
        }
        if (top == stone.y()) {
            return covers;
        }
        for (int y = top; y > stone.y(); y--) {
            Material type = live.type(stone.x(), y, stone.z());
            if (type == Material.AIR) {
                continue;
            }
            if (!SURFACE_SOIL.contains(type)) {
                return java.util.List.of();
            }
            covers.add(new Pos(stone.x(), y, stone.z()));
        }
        return covers;
    }

    public static Optional<Pos> shallowStoneUnderSoil(BlockReader live, int columnX, int columnZ, int feetY,
                                                      int maxDepth) {
        for (int dy = 0; dy <= maxDepth; dy++) {
            int y = feetY - dy;
            Material type = live.type(columnX, y, columnZ);
            if (COBBLE_PRODUCT.contains(type)) {
                if (floodsIfOpened(live, columnX, y, columnZ)) {
                    return Optional.empty();
                }
                return Optional.of(new Pos(columnX, y, columnZ));
            }
            if (SURFACE_SOIL.contains(type) || Blocks.passable(type)) {
                continue;
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** Column offsets within {@code radius}, nearest columns first (excluding 0,0). */
    public static java.util.List<int[]> shallowCobbleColumns(int feetX, int feetZ, int radius) {
        java.util.List<int[]> offsets = new java.util.ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                offsets.add(new int[] {dx, dz});
            }
        }
        offsets.sort(java.util.Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return offsets;
    }

    /**
     * Shallow stone in one column: exposed faces first, then soil-covered stone.
     */
    public static Optional<Pos> shallowCobbleAtColumn(BlockReader live, int columnX, int columnZ, int feetY,
                                                    int maxDepthBelow) {
        for (int dy = 0; dy <= maxDepthBelow; dy++) {
            int y = feetY - dy;
            if (!stoneExposedAt(live, columnX, y, columnZ)) {
                continue;
            }
            if (floodsIfOpened(live, columnX, y, columnZ)) {
                continue;
            }
            return Optional.of(new Pos(columnX, y, columnZ));
        }
        return shallowStoneUnderSoil(live, columnX, columnZ, feetY, maxDepthBelow);
    }

    /** Every mineable exposed stone near the feet, nearest first. */
    public static java.util.List<Pos> exposedShallowStones(BlockReader live, int feetX, int feetY, int feetZ,
                                                           int radius, int maxDepthBelow) {
        java.util.List<Pos> stones = new java.util.ArrayList<>();
        for (int[] offset : shallowCobbleColumns(feetX, feetZ, radius)) {
            int colX = feetX + offset[0];
            int colZ = feetZ + offset[1];
            for (int dy = 0; dy <= maxDepthBelow; dy++) {
                int y = feetY - dy;
                if (!cobbleExposedAt(live, colX, y, colZ) || floodsIfOpened(live, colX, y, colZ)) {
                    continue;
                }
                stones.add(new Pos(colX, y, colZ));
            }
        }
        stones.sort(java.util.Comparator.comparingInt(
            stone -> (stone.x() - feetX) * (stone.x() - feetX) + (stone.z() - feetZ) * (stone.z() - feetZ)
                + Math.abs(stone.y() - feetY)));
        return stones;
    }

    /** Soil-covered shallow stone with the fewest cover blocks, then nearest column. */
    public static Optional<Pos> shallowestSoilCoveredStone(BlockReader live, int feetX, int feetY, int feetZ,
                                                           int radius, int maxDepthBelow) {
        Pos bestStone = null;
        int fewestSoil = Integer.MAX_VALUE;
        int nearestColumn = Integer.MAX_VALUE;
        for (int[] offset : shallowCobbleColumns(feetX, feetZ, radius)) {
            int colX = feetX + offset[0];
            int colZ = feetZ + offset[1];
            Optional<Pos> stone = shallowStoneUnderSoil(live, colX, colZ, feetY, maxDepthBelow);
            if (stone.isEmpty() || stoneExposedAt(live, stone.get().x(), stone.get().y(), stone.get().z())) {
                continue;
            }
            int soil = soilCoversTopDown(live, stone.get(), feetY + 3).size();
            int columnDist = offset[0] * offset[0] + offset[1] * offset[1];
            if (soil < fewestSoil || soil == fewestSoil && columnDist < nearestColumn) {
                fewestSoil = soil;
                nearestColumn = columnDist;
                bestStone = stone.get();
            }
        }
        return Optional.ofNullable(bestStone);
    }

    /** Stone with air on top or on a side — already dug out or at a cliff face. */
    /** Stone faces beside a block just mined, still within shallow cobble depth. */
    /**
     * Every exposed gather block within mining reach from a stand spot, nearest first.
     * Used to mine contiguous stone/cobble in a burst without walking per block.
     */
    public static java.util.List<Pos> reachableExposedGatherBlocks(BlockReader live, Pos feet,
                                                                   java.util.Set<Material> minable) {
        java.util.List<Pos> blocks = new java.util.ArrayList<>();
        int horizontal = 4;
        for (int dx = -horizontal; dx <= horizontal; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -horizontal; dz <= horizontal; dz++) {
                    int x = feet.x() + dx;
                    int y = feet.y() + dy;
                    int z = feet.z() + dz;
                    Material type = live.type(x, y, z);
                    if (!minable.contains(type)) {
                        continue;
                    }
                    if (isUnderFeetColumn(feet.x(), feet.y(), feet.z(), x, y, z)) {
                        continue;
                    }
                    Pos block = new Pos(x, y, z);
                    if (!dev.minegoon.world.MiningReach.gatherBurstReach(feet, block)
                        || !Goal.reach(block).reached(live, feet)) {
                        continue;
                    }
                    if (!gatherBlockExposed(live, type, x, y, z) || floodsIfOpened(live, x, y, z)) {
                        continue;
                    }
                    blocks.add(block);
                }
            }
        }
        blocks.sort(java.util.Comparator.comparingInt(
            p -> (p.x() - feet.x()) * (p.x() - feet.x()) + (p.z() - feet.z()) * (p.z() - feet.z())
                + Math.abs(p.y() - feet.y())));
        return blocks;
    }

    private static boolean gatherBlockExposed(BlockReader live, Material type, int x, int y, int z) {
        if (isStoneGatherBlock(type)) {
            return cobbleExposedAt(live, x, y, z) || stoneExposedAt(live, x, y, z);
        }
        return dev.minegoon.world.Sight.open(live, x, y, z);
    }

    public static java.util.List<Pos> adjacentExposedShallowStones(BlockReader live, Pos mined, int maxBelowMined,
                                                                  java.util.Set<Material> minable, Pos feet) {
        java.util.List<Pos> neighbors = new java.util.ArrayList<>();
        for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}}) {
            int x = mined.x() + d[0];
            int y = mined.y() + d[1];
            int z = mined.z() + d[2];
            if (y < mined.y() - maxBelowMined) {
                continue;
            }
            Material type = live.type(x, y, z);
            if (!minable.contains(type) || !SHALLOW_STONE.contains(type)) {
                continue;
            }
            if (isUnderFeetColumn(feet.x(), feet.y(), feet.z(), x, y, z)) {
                continue;
            }
            if (!stoneExposedAt(live, x, y, z) || floodsIfOpened(live, x, y, z)) {
                continue;
            }
            neighbors.add(new Pos(x, y, z));
        }
        return neighbors;
    }

    /** Log trunk blocks without touching Bukkit tags (safe in unit tests). */
    static boolean isLogBlock(Material type) {
        if (type == null || type == Material.AIR) {
            return false;
        }
        String name = type.name();
        return name.endsWith("_LOG") || name.endsWith("_WOOD");
    }

    /** Log columns within horizontal reach from a pit, from feet up to {@code maxUp}. */
    public static java.util.List<Pos> nearbyColumnLogs(BlockReader live, int feetX, int feetY, int feetZ, int horizontal,
                                                       int maxUp) {
        int radiusSq = horizontal * horizontal;
        java.util.List<Pos> logs = new java.util.ArrayList<>();
        for (int dx = -horizontal; dx <= horizontal; dx++) {
            for (int dz = -horizontal; dz <= horizontal; dz++) {
                if (dx * dx + dz * dz > radiusSq) {
                    continue;
                }
                int x = feetX + dx;
                int z = feetZ + dz;
                for (int y = feetY; y <= feetY + maxUp; y++) {
                    Material type = live.type(x, y, z);
                    if (isLogBlock(type)) {
                        logs.add(new Pos(x, y, z));
                    }
                }
            }
        }
        logs.sort(java.util.Comparator.comparingInt(p -> (p.x() - feetX) * (p.x() - feetX) + (p.z() - feetZ) * (p.z() - feetZ)
            + Math.abs(p.y() - feetY)));
        return logs;
    }

    public static boolean cobbleExposedAt(BlockReader live, int x, int y, int z) {
        Material type = live.type(x, y, z);
        if (!COBBLE_PRODUCT.contains(type)) {
            return false;
        }
        return stoneFaceExposed(live, x, y, z);
    }

    public static boolean stoneExposedAt(BlockReader live, int x, int y, int z) {
        Material type = live.type(x, y, z);
        if (!SHALLOW_STONE.contains(type)) {
            return false;
        }
        return stoneFaceExposed(live, x, y, z);
    }

    private static boolean stoneFaceExposed(BlockReader live, int x, int y, int z) {
        return dev.minegoon.world.Sight.open(live, x, y, z);
    }

    /** Blocks a gather step may break to open sight to ore or shallow stone. */
    public static boolean gatherLineOfSightDiggable(Material material) {
        return gatherLineOfSightDiggable(material, false);
    }

  /** When {@code clearFoliage}, also punch leaves and vines blocking log chops. */
    public static boolean gatherLineOfSightDiggable(Material material, boolean clearFoliage) {
        if (material == null || material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR) {
            return false;
        }
        if (clearFoliage && gatherFoliageBlocker(material)) {
            return true;
        }
        try {
            if (Blocks.passable(material)) {
                return false;
            }
        } catch (Throwable registryUnavailable) {
            // Unit tests without a live server still classify stone and soil by name.
        }
        if (SHALLOW_STONE.contains(material) || material == Material.DEEPSLATE || material == Material.GRAVEL) {
            return true;
        }
        if (SURFACE_SOIL.contains(material)) {
            return true;
        }
        String name = material.name();
        return name.endsWith("_ORE") || name.contains("DEEPSLATE");
    }

    public static boolean gatherFoliageBlocker(Material material) {
        if (material == null) {
            return false;
        }
        String name = material.name();
        return name.endsWith("_LEAVES") || "VINE".equals(name) || "GLOW_LICHEN".equals(name);
    }

    public static boolean isSoilCover(Material type) {
        return SURFACE_SOIL.contains(type) || type == Material.AIR
            || Tag.REPLACEABLE.isTagged(type) || Tag.LEAVES.isTagged(type);
    }

    /** Puts a shovel or bare hand on soil so a pickaxe is not wasted clearing cover. */
    public static void holdSoilTool(Player player, Material block) {
        if (!SURFACE_SOIL.contains(block)) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        int bestSlot = -1;
        double best = Double.MAX_VALUE;
        ItemStack[] storage = inventory.getStorageContents();
        for (int slot = 0; slot < storage.length; slot++) {
            ItemStack stack = storage[slot];
            if (stack == null || stack.getType() == Material.AIR) {
                continue;
            }
            if (Tag.ITEMS_PICKAXES.isTagged(stack.getType()) || Tag.ITEMS_SWORDS.isTagged(stack.getType())) {
                continue;
            }
            BlockData data = block.createBlockData();
            double cost = ticks(data, stack);
            if (cost < best) {
                best = cost;
                bestSlot = slot;
            }
        }
        if (bestSlot >= 0) {
            Hands.hold(player, bestSlot);
        } else {
            int empty = inventory.firstEmpty();
            if (empty >= 0) {
                Hands.hold(player, empty);
            }
        }
    }

    /** When stone is mineable, skip deepslate-only targets that need a better pick. */
    public static java.util.Set<Material> preferSurfaceStoneHarvest(java.util.Set<Material> minable) {
        boolean surfaceStone = minable.contains(Material.STONE) || minable.contains(Material.COBBLESTONE)
            || minable.contains(Material.ANDESITE) || minable.contains(Material.GRANITE)
            || minable.contains(Material.DIORITE);
        if (!surfaceStone) {
            return minable;
        }
        java.util.Set<Material> narrowed = java.util.EnumSet.copyOf(minable);
        narrowed.remove(Material.DEEPSLATE);
        narrowed.remove(Material.COBBLED_DEEPSLATE);
        return narrowed.isEmpty() ? minable : narrowed;
    }

    /** Block has open water above it — digging here usually fails with water behind stone. */
    public static boolean submergedRouteDig(BlockReader world, int x, int y, int z) {
        for (int dy = 1; dy <= 10; dy++) {
            Material above = world.type(x, y + dy, z);
            if (above == Material.WATER || Blocks.water(above)) {
                return true;
            }
            if (above == Material.AIR) {
                continue;
            }
            if (!Blocks.passable(above)) {
                return false;
            }
        }
        return false;
    }

    private static int surfaceY(BlockReader world, int x, int z, int nearY) {
        for (int y = nearY + 2; y >= nearY - 8; y--) {
            Material type = world.type(x, y, z);
            if (Blocks.water(type) || type == Material.WATER) {
                return y;
            }
            if (!Blocks.passable(type)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** Standing or flowing water beside this block. */
    public static boolean waterBeside(BlockReader world, int x, int y, int z) {
        return Blocks.water(world.type(x, y + 1, z))
            || Blocks.water(world.type(x + 1, y, z))
            || Blocks.water(world.type(x - 1, y, z))
            || Blocks.water(world.type(x, y, z + 1))
            || Blocks.water(world.type(x, y, z - 1));
    }

    /**
     * Would breaking this block let lava in, or water when {@code allowAdjacentWater} is false?
     * Surface water beside grass or dirt for a one-block farm hole is allowed.
     */
    public static boolean miningHazard(BlockReader world, int x, int y, int z, boolean allowAdjacentWater) {
        if (lavaBeside(world, x, y, z)) {
            return true;
        }
        if (allowAdjacentWater || shallowSurfaceTillableWithWater(world, x, y, z)) {
            return false;
        }
        return waterBeside(world, x, y, z);
    }

    /**
     * Surface grass or dirt with shallow water beside it (not lava). Safe for a one-block farm
     * hole and for route digs that would otherwise retry forever on jungle edges.
     */
    public static boolean shallowSurfaceTillableWithWater(BlockReader world, int x, int y, int z) {
        Material block = world.type(x, y, z);
        if (!CropPlot.isTillableGround(block)) {
            return false;
        }
        if (lavaBeside(world, x, y, z)) {
            return false;
        }
        return waterBeside(world, x, y, z);
    }

    /** Lava next to this block. Water the body is already in does not count. */
    public static boolean lavaBeside(BlockReader world, int x, int y, int z) {
        return world.type(x, y + 1, z) == Material.LAVA
            || world.type(x, y - 1, z) == Material.LAVA
            || world.type(x + 1, y, z) == Material.LAVA
            || world.type(x - 1, y, z) == Material.LAVA
            || world.type(x, y, z + 1) == Material.LAVA
            || world.type(x, y, z - 1) == Material.LAVA;
    }

    /** Vanilla's break time for a grounded player holding {@code tool}. */
    public static double ticks(BlockData block, ItemStack tool) {
        float hardness = block.getMaterial().getHardness();
        if (hardness < 0) {
            return IMPOSSIBLE;
        }
        if (hardness == 0) {
            return 1;
        }
        boolean harvests = !block.requiresCorrectToolForDrops() || block.isPreferredTool(tool);
        double perTick = block.getDestroySpeed(tool, true) / hardness / (harvests ? 30 : 100);
        return Math.max(1, Math.ceil(1 / perTick));
    }
}
