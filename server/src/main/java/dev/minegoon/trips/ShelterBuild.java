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
        int y0 = centerY;
        int y1 = centerY + height - 1;
        List<Pos> walls = new ArrayList<>();
        for (int y = y0; y < y1; y++) {
            walls.addAll(wallRingAtY(centerX, centerY, centerZ, radius, y));
        }
        List<Pos> roof = new ArrayList<>();
        int roofY = y1;
        int x0 = centerX - radius;
        int x1 = centerX + radius;
        int z0 = centerZ - radius;
        int z1 = centerZ + radius;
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
     * One wall layer as a prefix-connected ring from the NW corner: north, east+SE south,
     * west+SW south (door gap splits the south edge on the two lower layers).
     */
    public static List<Pos> wallRingAtY(int centerX, int floorY, int centerZ, int radius, int y) {
        int x0 = centerX - radius;
        int x1 = centerX + radius;
        int z0 = centerZ - radius;
        int z1 = centerZ + radius;
        int doorX = centerX;
        int doorZ = z1;
        List<Pos> ring = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            addWallCell(ring, x, y, z0, doorX, doorZ, floorY);
        }
        for (int z = z0 + 1; z <= z1; z++) {
            addWallCell(ring, x1, y, z, doorX, doorZ, floorY);
        }
        for (int x = x1 - 1; x >= doorX + 1; x--) {
            addWallCell(ring, x, y, z1, doorX, doorZ, floorY);
        }
        if (y >= floorY + 2) {
            addWallCell(ring, doorX, y, z1, doorX, doorZ, floorY);
        }
        for (int z = z0 + 1; z <= z1; z++) {
            addWallCell(ring, x0, y, z, doorX, doorZ, floorY);
        }
        for (int x = x0 + 1; x <= doorX - 1; x++) {
            addWallCell(ring, x, y, z1, doorX, doorZ, floorY);
        }
        return ring;
    }

    private static void addWallCell(List<Pos> ring, int x, int y, int z, int doorX, int doorZ, int floorY) {
        if (!doorCell(x, z, y, doorX, doorZ, floorY)) {
            ring.add(new Pos(x, y, z));
        }
    }

    /** Each ring cell after the first is orthogonally adjacent to some earlier cell in the list. */
    static boolean wallRingPrefixConnected(List<Pos> ring) {
        for (int i = 1; i < ring.size(); i++) {
            Pos here = ring.get(i);
            boolean touches = false;
            for (int j = 0; j < i; j++) {
                if (orthogonalNeighbors(here, ring.get(j))) {
                    touches = true;
                    break;
                }
            }
            if (!touches) {
                return false;
            }
        }
        return true;
    }

    static boolean orthogonalNeighbors(Pos a, Pos b) {
        int dx = Math.abs(a.x() - b.x());
        int dy = Math.abs(a.y() - b.y());
        int dz = Math.abs(a.z() - b.z());
        return dx + dy + dz == 1;
    }

    static boolean doorCell(int x, int z, int y, int doorX, int doorZ, int floorY) {
        return z == doorZ && x == doorX && (y == floorY || y == floorY + 1);
    }

    /** Air cells left open on the south face for a 1×2-tall player doorway. */
    public static List<Pos> doorGapCells(int centerX, int floorY, int centerZ, int radius) {
        int doorZ = centerZ + radius;
        return List.of(new Pos(centerX, floorY, doorZ), new Pos(centerX, floorY + 1, doorZ));
    }

    static int roofY(int floorY, int height) {
        return floorY + height - 1;
    }

    static boolean isRoofCell(Pos cell, int floorY, int height) {
        return cell.y() == roofY(floorY, height);
    }

    /**
     * True when two cells on the same wall ring are consecutive on the perimeter (orthogonal
     * neighbours), or separated only by the 1×2 south door gap.
     */
    static boolean perimeterRingStepConnected(Pos a, Pos b) {
        if (a.y() != b.y()) {
            return false;
        }
        int dx = Math.abs(a.x() - b.x());
        int dy = Math.abs(a.y() - b.y());
        int dz = Math.abs(a.z() - b.z());
        int manhattan = dx + dy + dz;
        if (manhattan == 1) {
            return true;
        }
        return manhattan == 2 && dx == 2 && dz == 0 && dy == 0;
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