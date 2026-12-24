package dev.minegoon.trips;

import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Cell order for a hollow starter shelter: walls bottom-up, then roof from edges inward. */
public final class ShelterBuild {

    private ShelterBuild() {
    }

    /**
     * Inclusive block coordinates for a hollow box, a 1×2 door gap on the south face (+Z),
     * and roof cells ordered so each has a neighbouring support on the layer below or beside.
     */
    public static List<Pos> cells(int centerX, int centerY, int centerZ, int radius, int height) {
        int x0 = centerX - radius;
        int x1 = centerX + radius;
        int z0 = centerZ - radius;
        int z1 = centerZ + radius;
        int y0 = centerY;
        int y1 = centerY + height - 1;
        int doorX = centerX;
        int doorZ = z1;
        List<Pos> walls = new ArrayList<>();
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                    if (!edge) {
                        continue;
                    }
                    if (z == doorZ && x == doorX && (y == y0 || y == y0 + 1)) {
                        continue;
                    }
                    walls.add(new Pos(x, y, z));
                }
            }
        }
        List<Pos> roof = new ArrayList<>();
        int roofY = y1;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                roof.add(new Pos(x, roofY, z));
            }
        }
        roof.sort(Comparator.comparingInt((Pos p) -> Math.abs(p.x() - centerX) + Math.abs(p.z() - centerZ)).reversed());
        List<Pos> ordered = new ArrayList<>(walls);
        ordered.addAll(roof);
        return ordered;
    }

    /**
     * Interior cells the harness counts as air for a hollow shelter: non-edge blocks
     * from floor through one block below the roof ({@code dy < height - 1}).
     */
    public static List<Pos> interiorCells(int centerX, int centerY, int centerZ, int radius, int height) {
        List<Pos> out = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
                if (edge) {
                    continue;
                }
                for (int dy = 0; dy < height - 1; dy++) {
                    out.add(new Pos(centerX + dx, centerY + dy, centerZ + dz));
                }
            }
        }
        return out;
    }

    /** Wall layers bottom-up, then the roof, so the builder never climbs unfinished walls. */
    public static List<List<Pos>> layers(int centerX, int centerY, int centerZ, int radius, int height) {
        List<Pos> all = cells(centerX, centerY, centerZ, radius, height);
        int y0 = centerY;
        int y1 = centerY + height - 1;
        List<List<Pos>> out = new ArrayList<>();
        for (int y = y0; y < y1; y++) {
            int layerY = y;
            out.add(all.stream().filter(p -> p.y() == layerY).toList());
        }
        out.add(all.stream().filter(p -> p.y() == y1).toList());
        return out;
    }
}