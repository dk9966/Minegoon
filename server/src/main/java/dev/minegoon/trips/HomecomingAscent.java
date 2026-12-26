package dev.minegoon.trips;

import dev.minegoon.world.BlockReader;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Clearance;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Terrain;
import dev.minegoon.world.path.CaveSafety;
import java.util.Arrays;
import org.bukkit.Material;
import java.util.Comparator;

/** Picks cardinal ascent headings toward a target, preferring lava- and drop-safe steps. */
final class HomecomingAscent {

    private static final int[][] CARDINALS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private HomecomingAscent() {
    }

    static int[][] orderedHeadings(BlockReader live, Pos feet, Pos toward) {
        Terrain terrain = Terrain.of(live, (world, x, y, z) -> Clearance.IMPOSSIBLE);
        int biasX = toward == null ? 0 : toward.x() - feet.x();
        int biasZ = toward == null ? 0 : toward.z() - feet.z();
        return Arrays.stream(CARDINALS)
            .map(dir -> new Scored(dir[0], dir[1], score(terrain, feet, dir[0], dir[1], biasX, biasZ)))
            .sorted(Comparator.comparingInt(Scored::score).reversed())
            .map(s -> new int[] {s.dx(), s.dz()})
            .toArray(int[][]::new);
    }

    static int scoreHeadingToward(int biasX, int biasZ, int dx, int dz) {
        return biasX * dx + biasZ * dz;
    }

    static boolean ascentStepLooksSafe(Terrain terrain, Pos feet, int dx, int dz) {
        Pos landing = feet.offset(dx, 1, dz);
        int x = landing.x();
        int y = landing.y();
        int z = landing.z();
        if (CaveSafety.lavaNear(terrain, x, y, z) || CaveSafety.lavaNear(terrain, x, y - 1, z)) {
            return false;
        }
        BlockReader blocks = terrain.blocks();
        Material feetCell = blocks.type(x, y, z);
        Material headCell = blocks.type(x, y + 1, z);
        if (feetCell == Material.LAVA || headCell == Material.LAVA || Blocks.harmful(feetCell)
            || Blocks.harmful(headCell)) {
            return false;
        }
        if (Blocks.water(feetCell) || Blocks.water(blocks.type(x, y - 1, z))) {
            return false;
        }
        return CaveSafety.openDrop(terrain, x, y, z) < CaveSafety.SHEER_DROP;
    }

    private static int score(Terrain terrain, Pos feet, int dx, int dz, int biasX, int biasZ) {
        int s = scoreHeadingToward(biasX, biasZ, dx, dz);
        if (ascentStepLooksSafe(terrain, feet, dx, dz)) {
            s += 1_000;
        }
        return s;
    }

    private record Scored(int dx, int dz, int score) {
    }
}