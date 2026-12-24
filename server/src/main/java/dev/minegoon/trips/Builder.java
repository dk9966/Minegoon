package dev.minegoon.trips;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Crafter;
import dev.minegoon.actions.Miner;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.SurvivalPlace;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.world.Blocks;
import dev.minegoon.world.Goal;
import dev.minegoon.world.PlacementStand;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/** Walks into reach and places blocks for shelters, floors, and sneak-bridges. */
public final class Builder {

    private static final int MAX_BRIDGE = 16;
    private static final int GAP_SEARCH = 12;
    private static final int MAX_FILL = 512;
    private static final int MAX_FILL_PASSES = 12;
    private static final long SHELTER_BUDGET_MS = 120_000;
    private static final long SHELTER_INTERIOR_WALK_CAP_MS = 1_500;
    private static final int MAX_INTERIOR_STAND_ATTEMPTS_PER_CELL = 3;
    private static final double SHELTER_EXTERIOR_FALLBACK_BUDGET_FRACTION = 0.6;
    private static final long SHELTER_EXTERIOR_WALK_CAP_MS = 2_000;
    private static final long SHELTER_PREP_BUDGET_MS = 12_000;
    private static final long SHELTER_CLEAR_BUDGET_MS = 18_000;
    private static final int SHELTER_MAX_INTERIOR_MINES = 48;
    private static final int SHELTER_PRE_SHELL_INTERIOR_MINES = 96;
    private static final int MAX_INTERIOR_PLACE_STANDS = 3;
    private static final int EXISTING_SHELL_FOOT_BONUS = 15;
    private static final int SHELTER_SHELL_PLACE_ATTEMPTS = 2;
    private static final int SHELTER_MAX_VOLUME_CLEARS = 48;
    private static final long SHELTER_CELL_CLEAR_MS = 2_500;
    private static final long BRIDGE_BUDGET_MS = 60_000;
    private static final int SHELTER_RADIUS = 3;
    private static final int SHELTER_HEIGHT = 3;
    private static final int SHELTER_PLANK_BUFFER = 8;
    private static final FakePlayer.Controls SNEAK_STILL = new FakePlayer.Controls(0, 0, false, false, true);
    private static final double PLACE_REACH = 4.2;

    private final Body body;
    private final Mover mover;
    private final SurvivalPlace place;
    private final Miner miner;

    public Builder(Body body, Mover mover, SurvivalPlace place, Miner miner) {
        this.body = body;
        this.mover = mover;
        this.place = place;
        this.miner = miner;
    }

    /** Walks near {@code cell} and places {@code material} there once. */
    public void placeBlock(Pos cell, Material material, Checkpoint checkpoint) {
        walkToPlace(cell, checkpoint, false, 8_000);
        clearPlacementLineOfSight(cell, checkpoint);
        if (!body.main().call(() -> inPlaceReach(cell))) {
            throw new ActionFailed("no line of sight to place at " + cell);
        }
        placeBlockAt(cell, material);
    }

    private void placeShelterShellBlock(Pos cell, Material material, Pos base, int radius, int height,
                                      Checkpoint checkpoint, boolean allowExteriorFallback) {
        clearShellObstruction(cell, material, checkpoint);
        ensureShellPlacementSupport(cell, material, base, radius, height, checkpoint);
        stepOutOfPlacement(cell, checkpoint, true);
        boolean roofCell = ShelterBuild.isRoofCell(cell, base.y(), height);
        InteriorPlaceResult interior = attemptInteriorPlacement(cell, material, base, radius, height, checkpoint);
        if (interior.placed()) {
            return;
        }
        if (roofCell) {
            ensureInsideShelter(base, radius, checkpoint);
            interior = attemptInteriorPlacement(cell, material, base, radius, height, checkpoint);
            if (interior.placed()) {
                return;
            }
            throw new ActionFailed(shelterInteriorDeferMessage(material, cell, interior.lastSkip()));
        }
        if (!mayUseExteriorFallback(allowExteriorFallback)) {
            throw new ActionFailed(shelterInteriorDeferMessage(material, cell, interior.lastSkip()));
        }
        walkToPlace(cell, checkpoint, true, SHELTER_EXTERIOR_WALK_CAP_MS);
        clearShellObstruction(cell, material, checkpoint);
        placeBlockAt(cell, material);
        returnToShelterInterior(base, radius, checkpoint);
    }

    static String shelterInteriorDeferMessage(Material material, Pos cell, String detail) {
        String msg = "could not place " + ItemSet.key(material) + " at " + cell + " from interior yet";
        if (detail != null && !detail.isBlank()) {
            msg += " (" + detail + ")";
        }
        return msg;
    }

    /**
     * After an interior-only pass placed nothing, walk outside for any remaining shell cell,
     * then return inside via {@link #returnToShelterInterior}.
     */
    static boolean mayUseExteriorFallback(boolean allowExteriorFallback) {
        return allowExteriorFallback;
    }

    record InteriorPlaceResult(boolean placed, String lastSkip) {
    }

    private void returnToShelterInterior(Pos base, int radius, Checkpoint checkpoint) {
        ensureInsideShelter(base, radius, checkpoint);
    }

    static Pos shelterDoorFloor(Pos base, int radius) {
        return new Pos(base.x(), base.y(), base.z() + radius);
    }

    static boolean isInsideShelterInterior(Pos feet, Pos base, int radius) {
        if (feet.y() != base.y()) {
            return false;
        }
        int inner = radius - 1;
        int dx = feet.x() - base.x();
        int dz = feet.z() - base.z();
        return Math.abs(dx) <= inner && Math.abs(dz) <= inner;
    }

    private void ensureInsideShelter(Pos base, int radius, Checkpoint checkpoint) {
        if (body.main().call(() -> isInsideShelterInterior(mover.feet(), base, radius))) {
            return;
        }
        Pos door = shelterDoorFloor(base, radius);
        walkWithTimeCap(Goal.near(door, 1.2), checkpoint, 5_000);
        Pos center = new Pos(base.x(), base.y(), base.z());
        if (!moveToInteriorStand(center, checkpoint)) {
            walkWithTimeCap(Goal.nearWithoutPillar(center, 1.2), checkpoint, 4_000);
        }
    }

    private boolean tryShelterPlaceAtCell(Pos cell, Material material, Checkpoint checkpoint) {
        if (!body.main().call(() -> inPlaceReach(cell)) || body.main().call(() -> occupiesPlayer(cell))) {
            return false;
        }
        try {
            placeBlockAt(cell, material);
            return true;
        } catch (ActionFailed fastMiss) {
            if (!shelterPlacementRetryable(fastMiss)) {
                throw fastMiss;
            }
            return false;
        }
    }

    private InteriorPlaceResult attemptInteriorPlacement(Pos cell, Material material, Pos base, int radius, int height,
                                                       Checkpoint checkpoint) {
        String lastSkip = tryPlaceFromCurrentStand(cell, material, checkpoint, true);
        if (lastSkip == null) {
            return new InteriorPlaceResult(true, null);
        }
        List<Pos> stands = body.main().call(
            () -> shelterInteriorStandCandidates(body.live(), base, radius, height, cell));
        if (stands.isEmpty()) {
            return new InteriorPlaceResult(false, "no interior stands");
        }
        int standAttempts = 0;
        for (Pos stand : stands) {
            if (standAttempts >= MAX_INTERIOR_STAND_ATTEMPTS_PER_CELL) {
                break;
            }
            checkpoint.check();
            if (!body.main().call(() -> interiorStandUsable(body.live(), stand, cell, base, radius))) {
                lastSkip = "no usable interior stand at " + stand;
                continue;
            }
            standAttempts++;
            if (!moveToInteriorStand(stand, checkpoint)) {
                lastSkip = "could not reach stand " + stand;
                continue;
            }
            lastSkip = tryPlaceFromCurrentStand(cell, material, checkpoint, true);
            if (lastSkip == null) {
                return new InteriorPlaceResult(true, null);
            }
        }
        return new InteriorPlaceResult(false, lastSkip);
    }

    /**
     * Tries placing from the current feet with optional foliage clearing on the sight line.
     * Returns {@code null} on success, otherwise the skip reason.
     */
    private String tryPlaceFromCurrentStand(Pos cell, Material material, Checkpoint checkpoint,
                                            boolean clearSightLine) {
        for (int sightTry = 0; sightTry < 2; sightTry++) {
            if (clearSightLine && sightTry == 1) {
                clearPlacementLineOfSight(cell, checkpoint);
            } else if (clearSightLine && !body.main().call(() -> inPlaceReach(cell))) {
                clearPlacementLineOfSight(cell, checkpoint);
            }
            if (!body.main().call(() -> inPlaceReach(cell))) {
                return "not in reach";
            }
            if (body.main().call(() -> occupiesPlayer(cell))) {
                return "occupies player";
            }
            try {
                placeBlockAt(cell, material);
                return null;
            } catch (ActionFailed fastMiss) {
                if (!shelterPlacementRetryable(fastMiss)) {
                    throw fastMiss;
                }
                String lastSkip = fastMiss.getMessage();
                if (lastSkip == null || lastSkip.isBlank()) {
                    lastSkip = body.main().call(() -> place.lastFailure());
                }
                if (clearSightLine && sightTry == 0 && lineOfSightPlacementFailure(lastSkip)) {
                    continue;
                }
                return lastSkip == null || lastSkip.isBlank() ? "placement failed" : lastSkip;
            }
        }
        return "not in reach";
    }

    static boolean lineOfSightPlacementFailure(String message) {
        return message != null && message.toLowerCase(Locale.ROOT).contains("line of sight");
    }

    private boolean tryShelterPlaceFromInteriorStands(Pos cell, Material material, Pos base, int radius, int height,
                                                      Checkpoint checkpoint) {
        return attemptInteriorPlacement(cell, material, base, radius, height, checkpoint).placed();
    }

    private boolean moveToInteriorStand(Pos stand, Checkpoint checkpoint) {
        if (stand.equals(mover.feet())) {
            return true;
        }
        if (mover.stepTo(stand)) {
            return true;
        }
        return walkWithTimeCap(Goal.nearWithoutPillar(stand, 0.45), checkpoint, SHELTER_INTERIOR_WALK_CAP_MS);
    }

    /**
     * Up to {@link #MAX_INTERIOR_PLACE_STANDS} interior stands: center first, then well-spaced
     * alternates that do not clip {@code cell}.
     */
    static List<Pos> shelterInteriorStandCandidates(dev.minegoon.world.BlockReader live, Pos base, int radius,
                                                    int height, Pos cell) {
        List<Pos> out = new ArrayList<>(MAX_INTERIOR_PLACE_STANDS);
        Pos center = new Pos(base.x(), base.y(), base.z());
        boolean roofCell = ShelterBuild.isRoofCell(cell, base.y(), height);
        if (interiorStandUsable(live, center, cell, base, radius)) {
            out.add(center);
        }
        List<Pos> alternates = new ArrayList<>();
        for (Pos stand : interiorFeetStands(base.x(), base.y(), base.z(), radius)) {
            if (stand.equals(center)) {
                continue;
            }
            int horizontal = horizontalDistanceSquared(stand, cell);
            if (!roofCell && horizontal < 2) {
                continue;
            }
            if (roofCell && horizontal == 0) {
                continue;
            }
            if (!interiorStandUsable(live, stand, cell, base, radius)) {
                continue;
            }
            if (eyeToCellDistance(stand, cell) > PLACE_REACH) {
                continue;
            }
            alternates.add(stand);
        }
        alternates.sort(Comparator
            .comparingInt((Pos s) -> horizontalDistanceSquared(s, cell))
            .thenComparingDouble(s -> s.distanceSquared(cell)));
        for (Pos stand : alternates) {
            if (out.size() >= MAX_INTERIOR_PLACE_STANDS) {
                break;
            }
            boolean separated = true;
            for (Pos chosen : out) {
                if (stand.distanceSquared(chosen) < 2) {
                    separated = false;
                    break;
                }
            }
            if (separated) {
                out.add(stand);
            }
        }
        return out;
    }

    private void ensureShellPlacementSupport(Pos cell, Material material, Pos base, int radius, int height,
                                             Checkpoint checkpoint) {
        if (body.main().call(() -> shellHasSolidNeighbor(body.live(), cell))) {
            return;
        }
        Pos below = cell.offset(0, -1, 0);
        Material under = body.main().call(() -> body.live().type(below.x(), below.y(), below.z()));
        if (!Blocks.passable(under) && under != Material.AIR) {
            return;
        }
        clearShellObstruction(below, material, checkpoint);
        try {
            if (tryShelterPlaceAtCell(below, material, checkpoint)) {
                return;
            }
            if (tryShelterPlaceFromInteriorStands(below, material, base, radius, height, checkpoint)) {
                return;
            }
        } catch (ActionFailed ignored) {
            // ring order or a later pass may provide side support
        }
    }

    /** Interior feet positions at {@code floorY} (air the player stands in). */
    static List<Pos> interiorFeetStands(int centerX, int floorY, int centerZ, int radius) {
        int inner = radius - 1;
        List<Pos> stands = new ArrayList<>();
        for (int dx = -inner; dx <= inner; dx++) {
            for (int dz = -inner; dz <= inner; dz++) {
                stands.add(new Pos(centerX + dx, floorY, centerZ + dz));
            }
        }
        return stands;
    }

    static boolean interiorStandUsable(dev.minegoon.world.BlockReader live, Pos feet, Pos cell, Pos base, int radius) {
        int inner = radius - 1;
        int dx = feet.x() - base.x();
        int dz = feet.z() - base.z();
        if (Math.abs(dx) > inner || Math.abs(dz) > inner) {
            return false;
        }
        if (feet.y() != base.y()) {
            return false;
        }
        if (feet.x() == cell.x() && feet.z() == cell.z() && cell.y() >= feet.y()) {
            return false;
        }
        Material atFeet = live.type(feet.x(), feet.y(), feet.z());
        if (!blockPassableForStand(atFeet)) {
            return false;
        }
        Material head = live.type(feet.x(), feet.y() + 1, feet.z());
        if (!blockPassableForStand(head)) {
            return false;
        }
        Material ground = live.type(feet.x(), feet.y() - 1, feet.z());
        return solidSoilColumn(ground);
    }

    private static boolean blockPassableForStand(Material type) {
        if (type == null || type == Material.AIR) {
            return true;
        }
        try {
            return Blocks.passable(type);
        } catch (Throwable registryUnavailable) {
            return false;
        }
    }

    static boolean shellHasSolidNeighbor(dev.minegoon.world.BlockReader live, Pos cell) {
        int[][] offsets = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] o : offsets) {
            Material type = live.type(cell.x() + o[0], cell.y() + o[1], cell.z() + o[2]);
            if (type != Material.AIR && !Blocks.passable(type)) {
                return true;
            }
        }
        return false;
    }

    static int horizontalDistanceSquared(Pos a, Pos b) {
        int dx = a.x() - b.x();
        int dz = a.z() - b.z();
        return dx * dx + dz * dz;
    }

    static double eyeToCellDistance(Pos feet, Pos cell) {
        double ex = feet.x() + 0.5;
        double ey = feet.y() + Goal.EYE_HEIGHT;
        double ez = feet.z() + 0.5;
        double tx = cell.x() + 0.5;
        double ty = cell.y() + 0.5;
        double tz = cell.z() + 0.5;
        double ddx = tx - ex;
        double ddy = ty - ey;
        double ddz = tz - ez;
        return Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
    }

    static boolean shellReachableFromInterior(Pos shellCell, int centerX, int floorY, int centerZ, int radius,
                                            double reach) {
        for (Pos feet : interiorFeetStands(centerX, floorY, centerZ, radius)) {
            if (eyeToCellDistance(feet, shellCell) <= reach) {
                return true;
            }
        }
        return false;
    }

    /** When the in-reach shell fast path fails, walk to a better stand and try again. */
    static boolean shelterPlacementRetryable(ActionFailed failed) {
        if (failed == null) {
            return true;
        }
        String msg = failed.getMessage();
        if (msg == null || msg.isBlank()) {
            return true;
        }
        return msg.contains("could not place") || msg.contains("no line of sight")
            || msg.contains("world shows");
    }

    private void placeBlockAt(Pos cell, Material material) {
        if (!body.main().call(() -> place.place(cell, material))) {
            String detail = body.main().call(() -> place.lastFailure());
            if (detail != null && !detail.isBlank()) {
                throw new ActionFailed(
                    "could not place " + ItemSet.key(material) + " at " + cell + ": " + detail);
            }
            throw new ActionFailed("could not place " + ItemSet.key(material) + " at " + cell);
        }
        verifyBlock(cell, material);
    }

    /** True when {@code there} must be removed before placing {@code shellMaterial} on the cell. */
    static boolean shouldAbortShelterOnCell(Material blocking, int fails) {
        if (fails < SHELTER_SHELL_PLACE_ATTEMPTS) {
            return false;
        }
        if (blocking == null || blocking == Material.AIR) {
            return false;
        }
        return true;
    }

    static boolean shellCellBlocksPlacement(Material there, Material shellMaterial) {
        if (there == null || there == Material.AIR) {
            return false;
        }
        return there != shellMaterial;
    }

    public static boolean isJunglePlantBlock(Material type) {
        if (type == null || type == Material.AIR) {
            return false;
        }
        return type == Material.BAMBOO || type == Material.BAMBOO_SAPLING || type == Material.SUGAR_CANE
            || type == Material.COCOA || type == Material.MELON || type == Material.PUMPKIN
            || type == Material.CACTUS;
    }

    static boolean shellObstructionMineable(Material there) {
        if (there == null || there.isAir()) {
            return false;
        }
        if (isJunglePlantBlock(there) || there == Material.VINE || there == Material.SHORT_GRASS
            || there == Material.TALL_GRASS || there == Material.FERN || there == Material.LARGE_FERN
            || there == Material.PODZOL || there == Material.MOSS_BLOCK) {
            return true;
        }
        if (isNaturalTerrain(there)) {
            return true;
        }
        try {
            if (CropPlot.isFoliage(there)) {
                return true;
            }
        } catch (Throwable registryUnavailable) {
            // headless unit tests
        }
        try {
            return Tag.LEAVES.isTagged(there) || Tag.LOGS.isTagged(there) || Tag.PLANKS.isTagged(there)
                || (Tag.REPLACEABLE.isTagged(there) && there != Material.WATER);
        } catch (Throwable registryUnavailable) {
            return there.name().endsWith("_LOG") || there.name().endsWith("_PLANKS")
                || there.name().endsWith("_LEAVES");
        }
    }

    static boolean isLightShelterFoliage(Material there) {
        if (there == null || there.isAir()) {
            return false;
        }
        if (there == Material.BAMBOO_SAPLING || there == Material.SHORT_GRASS || there == Material.TALL_GRASS
            || there == Material.FERN || there == Material.LARGE_FERN || there == Material.VINE) {
            return true;
        }
        if (CropPlot.isFoliage(there)) {
            return true;
        }
        try {
            return Tag.LEAVES.isTagged(there)
                || (Tag.REPLACEABLE.isTagged(there) && there != Material.WATER);
        } catch (Throwable registryUnavailable) {
            return false;
        }
    }

    private void clearShellObstruction(Pos cell, Material shellMaterial, Checkpoint checkpoint) {
        Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
        if (!shellCellBlocksPlacement(there, shellMaterial)) {
            return;
        }
        if (!body.main().call(() -> body.policy().mayBreak(body.live(), cell.x(), cell.y(), cell.z()))) {
            throw new ActionFailed("not allowed to clear " + ItemSet.key(there) + " blocking " + cell);
        }
        if (isLightShelterFoliage(there)) {
            clearBlockingFoliage(cell, checkpoint);
            return;
        }
        if (!shellObstructionMineable(there)) {
            throw new ActionFailed(ItemSet.key(there) + " at " + cell + " cannot be replaced with "
                + ItemSet.key(shellMaterial));
        }
        if (!body.main().call(() -> inMineReach(cell))) {
            if (!mover.walk(Goal.near(cell, 1.5), checkpoint)) {
                throw new ActionFailed("could not reach " + cell + " to mine " + ItemSet.key(there));
            }
        }
        checkpoint.check();
        if (!miner.mine(cell).confirmed()) {
            throw new ActionFailed("could not mine " + ItemSet.key(there) + " at " + cell);
        }
    }

    /**
     * From the helper's feet, places solid blocks along {@code axis} (+/- x/z) on the
     * floor level, stepping forward and sneaking at the edge so each span crosses air.
     * When {@code axis} is blank, picks the direction with the widest air gap ahead.
     */
    public BridgeResult bridgeGap(String axis, int length, Material material, Checkpoint checkpoint) {
        if (length < 1 || length > MAX_BRIDGE) {
            throw new ActionFailed("bridge length must be 1.." + MAX_BRIDGE);
        }
        long deadline = System.currentTimeMillis() + BRIDGE_BUDGET_MS;
        Checkpoint budget = () -> {
            checkpoint.check();
            if (System.currentTimeMillis() > deadline) {
                throw new ActionFailed("bridge budget exhausted after " + (BRIDGE_BUDGET_MS / 1000) + "s");
            }
        };
        Pos searchFrom = mover.feet();
        GapEdge edge = body.main().call(() -> findGapEdge(searchFrom, axis, length));
        Pos edgeStand = edge.stand();
        int dx = edge.dx();
        int dz = edge.dz();
        String label = axisLabel(dx, dz);
        int floorY = edgeStand.y() - 1;
        int maxSteps = Math.min(length, edge.airSpans());
        try (var bridgeMode = body.policy().bridgeApproach()) {
            if (!mover.walk(Goal.nearWithoutPillar(edgeStand, 1.1), budget)) {
                throw new ActionFailed("could not reach the gap lip at " + edgeStand);
            }
            int placedOverAir = 0;
            for (Pos cell : bridgeFloorCells(edgeStand, dx, dz, maxSteps)) {
                budget.check();
                if (!body.main().call(() -> chasmDeckNeedsBridge(body.live(), cell.x(), floorY, cell.z()))) {
                    if (placedOverAir > 0) {
                        break;
                    }
                    continue;
                }
                clearBlockingFoliage(cell.offset(0, 1, 0), budget);
                clearBlockingFoliage(cell.offset(0, 2, 0), budget);
                bridgeOne(cell, material, dx, dz, budget);
                if (!body.main().call(() -> placedDeckSpansChasm(body.live(), cell.x(), floorY, cell.z()))) {
                    throw new ActionFailed("bridge at " + cell + " did not span open air beneath the deck");
                }
                placedOverAir++;
                if (!stepOntoBridge(cell.offset(0, 1, 0), budget)) {
                    throw new ActionFailed("could not step onto the bridge at " + cell);
                }
            }
            if (placedOverAir < 2) {
                throw new ActionFailed("No open gap found nearby to bridge.");
            }
            int spansPlaced = placedOverAir;
            int verified = body.main().call(() -> countDeckSpansAt(edgeStand, dx, dz, spansPlaced));
            if (verified < 2) {
                throw new ActionFailed("No open gap found nearby to bridge.");
            }
            return new BridgeResult(verified, label);
        }
    }

    /** Floor cells outward from a solid lip, one step at a time along {@code dx}/{@code dz}. */
    static List<Pos> bridgeFloorCells(Pos edgeStand, int dx, int dz, int length) {
        int floorY = edgeStand.y() - 1;
        List<Pos> cells = new ArrayList<>(length);
        for (int step = 1; step <= length; step++) {
            cells.add(new Pos(edgeStand.x() + dx * step, floorY, edgeStand.z() + dz * step));
        }
        return cells;
    }

    /** Placed deck is solid with open air or fluid directly below. */
    static boolean deckBlockOverDrop(dev.minegoon.world.BlockReader types, int x, int floorY, int z) {
        Material floor = types.type(x, floorY, z);
        Material below = types.type(x, floorY - 1, z);
        if (Blocks.passable(floor) || Blocks.water(floor)) {
            return false;
        }
        return Blocks.passable(below) || Blocks.water(below);
    }

    /** Two consecutive open cells directly under deck level — not a shallow terrain step. */
    static boolean deepChasmBelow(dev.minegoon.world.BlockReader types, int x, int deckY, int z) {
        return chasmCellOpen(types.type(x, deckY - 1, z)) && chasmCellOpen(types.type(x, deckY - 2, z));
    }

  /** Air or fluid under a bridge deck; solid grass or stone one block down is not a chasm. */
    static boolean chasmCellOpen(Material material) {
        return material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR
            || Blocks.water(material);
    }

    static boolean placedDeckSpansChasm(dev.minegoon.world.BlockReader types, int x, int deckY, int z) {
        Material deck = types.type(x, deckY, z);
        if (Blocks.passable(deck) || Blocks.water(deck)) {
            return false;
        }
        return deepChasmBelow(types, x, deckY, z);
    }

    static boolean chasmDeckNeedsBridge(dev.minegoon.world.BlockReader types, int x, int floorY, int z) {
        Material floor = types.type(x, floorY, z);
        if (!Blocks.passable(floor) && !Blocks.water(floor)) {
            return false;
        }
        return deepChasmBelow(types, x, floorY, z);
    }

    private boolean stepOntoBridge(Pos stand, Checkpoint checkpoint) {
        if (body.main().call(() -> occupiesPlayer(stand))) {
            return true;
        }
        if (mover.stepTo(stand)) {
            return true;
        }
        return mover.walk(Goal.near(stand, 1.05), checkpoint);
    }

    public record BridgeResult(int spansOverAir, String direction) {
    }

    /** Solid edge beside a drop, facing across a gap. */
    record GapEdge(Pos stand, int dx, int dz, int airSpans) {
    }

    static String axisLabel(int dx, int dz) {
        if (dx > 0) {
            return "east";
        }
        if (dx < 0) {
            return "west";
        }
        if (dz > 0) {
            return "south";
        }
        if (dz < 0) {
            return "north";
        }
        return "unknown";
    }

    /**
     * Hollow starter shelter centered on {@code center}: walls, south doorway gap, roof
     * from edges inward. Verifies wall and roof coverage before returning.
     */
    public int buildHollowBox(Pos center, int radius, int height, Material material, Checkpoint checkpoint) {
        if (radius < 2 || radius > 6 || height < 2 || height > 6) {
            throw new ActionFailed("shelter radius 2..6, height 2..6");
        }
        long deadline = System.currentTimeMillis() + SHELTER_BUDGET_MS;
        final int[] placedCount = {0};
        final int[] shellTotal = {0};
        final List<Pos> pendingCells = new ArrayList<>();
        final Pos[] baseRef = new Pos[1];
        final String[] lastFail = new String[1];
        Checkpoint budget = () -> {
            checkpoint.check();
            if (System.currentTimeMillis() > deadline) {
                throw shelterBudgetExhaustedNow(placedCount[0], shellTotal[0], pendingCells, baseRef[0], lastFail[0]);
            }
        };
        Pos base = body.main().call(() -> shelterBase(center, material, radius, height));
        baseRef[0] = base;
        List<Pos> shellOrder = ShelterBuild.cells(base.x(), base.y(), base.z(), radius, height);
        int shellCells = shellOrder.size();
        shellTotal[0] = shellCells;
        ensureBlocks(material, budget, shellCells);
        long prepUntil = System.currentTimeMillis() + SHELTER_PREP_BUDGET_MS;
        clearBuildVolume(base, radius, height, prepUntil, budget);
        ensureInteriorFloor(base, radius, material, budget);
        ensureInsideShelter(base, radius, budget);
        clearShelterInterior(base, radius, height, deadline, budget, SHELTER_PRE_SHELL_INTERIOR_MINES);
        int placed = 0;
        List<Pos> pending = new ArrayList<>();
        for (Pos cell : shellOrder) {
            Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
            if (there != material) {
                pending.add(cell);
            } else {
                placed++;
            }
        }
        placedCount[0] = placed;
        pendingCells.clear();
        pendingCells.addAll(pending);
        Map<Long, Integer> placeFailures = new HashMap<>();
        long shelterStarted = System.currentTimeMillis();
        boolean allowExteriorFallback = false;
        for (int pass = 0; pass < MAX_FILL_PASSES && !pending.isEmpty(); pass++) {
            budget.check();
            if (shelterExteriorFallbackTimeElapsed(shelterStarted, System.currentTimeMillis())) {
                allowExteriorFallback = true;
            }
            int passPlaced = processShelterPendingPass(pending, material, base, radius, height, budget, shellCells,
                placedCount, pendingCells, placeFailures, lastFail, allowExteriorFallback);
            placed = placedCount[0];
            if (passPlaced > 0) {
                if (!shelterExteriorFallbackTimeElapsed(shelterStarted, System.currentTimeMillis())) {
                    allowExteriorFallback = false;
                }
                continue;
            }
            if (!pending.isEmpty()) {
                allowExteriorFallback = true;
                passPlaced = processShelterPendingPass(pending, material, base, radius, height, budget, shellCells,
                    placedCount, pendingCells, placeFailures, lastFail, true);
                placed = placedCount[0];
                if (passPlaced > 0) {
                    continue;
                }
            }
            break;
        }
        if (!pending.isEmpty()) {
            Pos stuck = pending.getFirst();
            Material blocking = body.main().call(() -> body.live().type(stuck.x(), stuck.y(), stuck.z()));
            String msg = "shelter incomplete: " + pending.size() + " cells left, e.g. "
                + ItemSet.key(blocking) + " at " + stuck;
            if (lastFail[0] != null && !lastFail[0].isBlank()) {
                msg += ", last=" + lastFail[0];
            }
            throw new ActionFailed(msg);
        }
        clearShelterInterior(base, radius, height, deadline, budget, SHELTER_MAX_INTERIOR_MINES);
        verifyInteriorAir(base, radius, height);
        verifyShelter(base, radius, height, material);
        return placedCount[0];
    }

    /** True when a blocked cell was cleared to air (success), false when nothing changed or failed. */
    static boolean volumeClearSucceeded(Material before, Material after) {
        return before != null && after != null && before != Material.AIR && after == Material.AIR;
    }

    private Pos shelterBase(Pos feetCenter, Material material, int radius, int height) {
        return body.main().call(() -> flattestShelterFoot(body.live(), feetCenter, 3, radius, height, material));
    }

    static List<Pos> interiorFloorCells(int centerX, int floorY, int centerZ, int radius) {
        int inner = radius - 1;
        List<Pos> under = new ArrayList<>((inner * 2 + 1) * (inner * 2 + 1));
        for (int dx = -inner; dx <= inner; dx++) {
            for (int dz = -inner; dz <= inner; dz++) {
                under.add(new Pos(centerX + dx, floorY - 1, centerZ + dz));
            }
        }
        return under;
    }

    private void ensureInteriorFloor(Pos base, int radius, Material material, Checkpoint checkpoint) {
        for (Pos under : interiorFloorCells(base.x(), base.y(), base.z(), radius)) {
            boolean needsFloor = body.main().call(() -> !solidSoilColumn(body.live().type(under.x(), under.y(), under.z())));
            if (!needsFloor) {
                continue;
            }
            clearShellObstruction(under, material, checkpoint);
            if (tryPlaceFloorCell(under, material)) {
                continue;
            }
            walkWithTimeCap(Goal.near(base, 2.5), checkpoint, 2_000);
            clearShellObstruction(under, material, checkpoint);
            tryPlaceFloorCell(under, material);
        }
    }

    private boolean tryPlaceFloorCell(Pos under, Material material) {
        try {
            placeBlockAt(under, material);
            return true;
        } catch (ActionFailed ignored) {
            return false;
        }
    }

    private int processShelterPendingPass(List<Pos> pending, Material material, Pos base, int radius, int height,
                                          Checkpoint budget, int shellCells, int[] placedCount,
                                          List<Pos> pendingCells, Map<Long, Integer> placeFailures, String[] lastFail,
                                          boolean allowExteriorFallback) {
        int passPlaced = 0;
        int placed = placedCount[0];
        Iterator<Pos> cells = pending.iterator();
        while (cells.hasNext()) {
            Pos cell = cells.next();
            budget.check();
            Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
            if (there == material) {
                cells.remove();
                placed++;
                placeFailures.remove(cellKey(cell));
                continue;
            }
            ensureBlocks(material, budget, shellCells - placed);
            try {
                placeShelterShellBlock(cell, material, base, radius, height, budget, allowExteriorFallback);
                passPlaced++;
                placed++;
                cells.remove();
                placeFailures.remove(cellKey(cell));
                pendingCells.clear();
                pendingCells.addAll(pending);
            } catch (ActionFailed skipped) {
                if (isShelterBudgetExhausted(skipped.getMessage())) {
                    throw skipped;
                }
                lastFail[0] = skipped.getMessage();
                long key = cellKey(cell);
                int fails = placeFailures.merge(key, 1, Integer::sum);
                Material blocking = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                if (shouldAbortShelterOnCell(blocking, fails)) {
                    throw new ActionFailed("blocked by " + ItemSet.key(blocking) + " at " + cell + " after "
                        + fails + " placement attempts");
                }
            }
        }
        placedCount[0] = placed;
        return passPlaced;
    }

    static boolean isShelterBudgetExhausted(String message) {
        return message != null && message.startsWith("shelter build budget exhausted");
    }

    static boolean shelterExteriorFallbackTimeElapsed(long shelterStartedMs, long nowMs) {
        if (shelterStartedMs <= 0 || nowMs <= shelterStartedMs) {
            return false;
        }
        return (nowMs - shelterStartedMs) >= (long) (SHELTER_BUDGET_MS * SHELTER_EXTERIOR_FALLBACK_BUDGET_FRACTION);
    }

    static int maxInteriorStandAttemptsPerCell() {
        return MAX_INTERIOR_STAND_ATTEMPTS_PER_CELL;
    }

    /**
     * Natural foliage, vines, leaves, bamboo, and replaceable plants along a placement sight line
     * may be mined; solid terrain, logs, and planks may not.
     */
    static boolean placementLosMineable(Material type) {
        if (type == null || type == Material.AIR) {
            return false;
        }
        if (isNaturalTerrain(type)) {
            return false;
        }
        String name = type.name();
        if (name.endsWith("_LOG") || name.endsWith("_PLANKS") || name.endsWith("_WOOD")) {
            return false;
        }
        if (name.endsWith("_LEAVES")) {
            return true;
        }
        if (type == Material.VINE || type == Material.SHORT_GRASS || type == Material.TALL_GRASS
            || type == Material.FERN || type == Material.LARGE_FERN) {
            return true;
        }
        if (isJunglePlantBlock(type)) {
            return true;
        }
        try {
            if (Tag.LOGS.isTagged(type) || Tag.PLANKS.isTagged(type)) {
                return false;
            }
            if (CropPlot.isFoliage(type) || Tag.LEAVES.isTagged(type)) {
                return true;
            }
            return Tag.REPLACEABLE.isTagged(type) && type != Material.WATER;
        } catch (Throwable registryUnavailable) {
            return name.contains("GRASS") || name.equals("VINE") || name.contains("FERN");
        }
    }

    static List<Pos> placementSightFoliageToClear(dev.minegoon.world.BlockReader live, double eyeX, double eyeY,
                                                  double eyeZ, double targetX, double targetY, double targetZ,
                                                  int cellX, int cellY, int cellZ) {
        List<Pos> toClear = new ArrayList<>();
        for (Pos along : dev.minegoon.world.Sight.segmentCells(live, eyeX, eyeY, eyeZ, targetX, targetY, targetZ,
            cellX, cellY, cellZ)) {
            Material type = live.type(along.x(), along.y(), along.z());
            if (placementLosMineable(type)) {
                toClear.add(along);
            } else if (!Blocks.passable(type)) {
                break;
            }
        }
        return toClear;
    }

    private void clearPlacementLineOfSight(Pos cell, Checkpoint checkpoint) {
        Player player = body.player();
        if (player == null) {
            return;
        }
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Location target = cell.feet(world).add(0.5, 0.5, 0.5);
        List<Pos> along = body.main().call(() -> placementSightFoliageToClear(body.live(), eye.getX(), eye.getY(),
            eye.getZ(), target.getX(), target.getY(), target.getZ(), cell.x(), cell.y(), cell.z()));
        for (Pos obstruction : along) {
            clearMineableFoliageAt(obstruction, checkpoint, false);
        }
        clearMineableFoliageAt(cell, checkpoint, false);
        clearMineableFoliageAt(cell.offset(0, 1, 0), checkpoint, false);
    }

    private ActionFailed shelterBudgetExhaustedNow(int placed, int shellCells, List<Pos> pending, Pos base,
                                                   String lastFail) {
        StringBuilder detail = new StringBuilder("shelter build budget exhausted after ")
            .append(SHELTER_BUDGET_MS / 1000).append("s: placed ").append(placed).append("/").append(shellCells);
        detail.append(", pending ").append(pending == null ? 0 : pending.size());
        detail.append(", base ").append(base == null ? "?" : base);
        if (pending != null) {
            int samples = Math.min(2, pending.size());
            for (int i = 0; i < samples; i++) {
                Pos cell = pending.get(i);
                Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                detail.append(", pending[").append(i).append("]=").append(cell).append("(")
                    .append(ItemSet.key(there)).append(")");
            }
        }
        if (lastFail != null && !lastFail.isBlank()) {
            detail.append(", last=").append(lastFail);
        }
        return new ActionFailed(detail.toString());
    }

    static boolean footWithinSearchRadius(Pos feetCenter, int candidateX, int candidateZ, int searchRadius) {
        return Math.abs(candidateX - feetCenter.x()) <= searchRadius
            && Math.abs(candidateZ - feetCenter.z()) <= searchRadius;
    }

    static Pos flattestShelterFoot(dev.minegoon.world.BlockReader live, Pos feetCenter, int searchRadius,
                                   int boxRadius) {
        return flattestShelterFoot(live, feetCenter, searchRadius, boxRadius, SHELTER_HEIGHT, null);
    }

    static Pos flattestShelterFoot(dev.minegoon.world.BlockReader live, Pos feetCenter, int searchRadius,
                                   int boxRadius, int shelterHeight, Material shellMaterial) {
        Pos best = null;
        int bestScore = Integer.MAX_VALUE;
        int feetY = feetCenter.y();
        for (int dx = -searchRadius; dx <= searchRadius; dx++) {
            for (int dz = -searchRadius; dz <= searchRadius; dz++) {
                int x = feetCenter.x() + dx;
                int z = feetCenter.z() + dz;
                int ground = soilSurfaceY(live, x, z, feetY, shellMaterial);
                if (ground == Integer.MIN_VALUE) {
                    continue;
                }
                int floorY = ground + 1;
                int spread = soilHeightSpread(live, x, z, boxRadius, feetY, shellMaterial);
                int foliage = foliageLoad(live, x, floorY, z, boxRadius, boxRadius + 2);
                int interiorSolid = interiorSolidLoad(live, x, floorY, z, boxRadius, shelterHeight);
                int dist = dx * dx + dz * dz;
                int yDrift = Math.abs(ground - (feetY - 1));
                int score = spread * 10 + foliage + interiorSolid * 6 + dist + yDrift * 4;
                if (shellMaterial != null) {
                    score -= existingShellBlocks(live, x, floorY, z, boxRadius, shelterHeight, shellMaterial)
                        * EXISTING_SHELL_FOOT_BONUS;
                }
                if (score < bestScore) {
                    bestScore = score;
                    best = new Pos(x, floorY, z);
                }
            }
        }
        if (best != null) {
            return best;
        }
        int ground = soilSurfaceY(live, feetCenter.x(), feetCenter.z(), feetY, shellMaterial);
        if (ground == Integer.MIN_VALUE) {
            return feetCenter;
        }
        return new Pos(feetCenter.x(), ground + 1, feetCenter.z());
    }

    static int existingShellBlocks(dev.minegoon.world.BlockReader live, int centerX, int centerY, int centerZ,
                                   int radius, int height, Material material) {
        int count = 0;
        for (Pos cell : ShelterBuild.cells(centerX, centerY, centerZ, radius, height)) {
            if (live.type(cell.x(), cell.y(), cell.z()) == material) {
                count++;
            }
        }
        return count;
    }

    static int soilHeightSpread(dev.minegoon.world.BlockReader live, int cx, int cz, int radius, int feetY,
                                Material shellMaterial) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int y = soilSurfaceY(live, cx + dx, cz + dz, feetY, shellMaterial);
                if (y == Integer.MIN_VALUE) {
                    return Integer.MAX_VALUE;
                }
                min = Math.min(min, y);
                max = Math.max(max, y);
            }
        }
        return max - min;
    }

    static int interiorSolidLoad(dev.minegoon.world.BlockReader live, int cx, int cy, int cz, int radius,
                                 int height) {
        int solid = 0;
        for (Pos cell : ShelterBuild.interiorCells(cx, cy, cz, radius, height)) {
            Material type = live.type(cell.x(), cell.y(), cell.z());
            if (solidSoilColumn(type)) {
                solid++;
            }
        }
        return solid;
    }

    static int foliageLoad(dev.minegoon.world.BlockReader live, int cx, int cy, int cz, int radius, int headroom) {
        int count = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = 0; dy <= headroom; dy++) {
                    Material type = live.type(cx + dx, cy + dy, cz + dz);
                    if (type == null || type == Material.AIR) {
                        continue;
                    }
                    if (CropPlot.isFoliage(type) || type == Material.VINE || isJunglePlantBlock(type)) {
                        count++;
                    } else {
                        try {
                            if (Tag.LEAVES.isTagged(type) || Tag.LOGS.isTagged(type)) {
                                count++;
                            }
                        } catch (Throwable registryUnavailable) {
                            // unit tests without a live server
                        }
                    }
                }
            }
        }
        return count;
    }

    private void clearBuildVolume(Pos base, int radius, int height, long prepUntil, Checkpoint checkpoint) {
        int cx = base.x();
        int cy = base.y();
        int cz = base.z();
        Set<Long> giveUp = new HashSet<>();
        int cleared = 0;
        for (int dy = 0; dy <= height && System.currentTimeMillis() < prepUntil
            && cleared < SHELTER_MAX_VOLUME_CLEARS; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (System.currentTimeMillis() >= prepUntil || cleared >= SHELTER_MAX_VOLUME_CLEARS) {
                        return;
                    }
                    Pos cell = new Pos(cx + dx, cy + dy, cz + dz);
                    long cellDeadline = Math.min(prepUntil, System.currentTimeMillis() + SHELTER_CELL_CLEAR_MS);
                    if (clearVolumeCell(cell, giveUp, cellDeadline, checkpoint)) {
                        cleared++;
                    }
                }
            }
        }
    }

    private boolean clearVolumeCell(Pos cell, Set<Long> giveUp, long deadline, Checkpoint checkpoint) {
        if (giveUp.contains(cellKey(cell))) {
            return false;
        }
        Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
        if (there.isAir()) {
            return false;
        }
        if (!shellObstructionMineable(there)) {
            giveUp.add(cellKey(cell));
            return false;
        }
        if (System.currentTimeMillis() > deadline) {
            giveUp.add(cellKey(cell));
            return false;
        }
        Material before = there;
        try {
            if (isLightShelterFoliage(there)) {
                clearBlockingFoliage(cell, checkpoint);
                Material after = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                return volumeClearSucceeded(before, after);
            }
            if (!body.main().call(() -> inMineReach(cell))) {
                if (!mover.walk(Goal.near(cell, 1.5), checkpoint)) {
                    giveUp.add(cellKey(cell));
                    return false;
                }
            }
            checkpoint.check();
            if (!miner.mine(cell).confirmed()) {
                giveUp.add(cellKey(cell));
                return false;
            }
            Material after = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
            return volumeClearSucceeded(before, after);
        } catch (ActionFailed failed) {
            giveUp.add(cellKey(cell));
            return false;
        }
    }

    private void clearShelterInterior(Pos base, int radius, int height, long shellDeadline, Checkpoint shellBudget,
                                      int maxMines) {
        long clearUntil = Math.min(System.currentTimeMillis() + SHELTER_CLEAR_BUDGET_MS, shellDeadline - 8_000);
        if (clearUntil <= System.currentTimeMillis()) {
            return;
        }
        List<Pos> interior = ShelterBuild.interiorCells(base.x(), base.y(), base.z(), radius, height);
        Set<Long> giveUp = new HashSet<>();
        int mines = 0;
        for (Pos cell : interior) {
            if (System.currentTimeMillis() >= clearUntil || mines >= maxMines) {
                return;
            }
            shellBudget.check();
            while (System.currentTimeMillis() < clearUntil && mines < maxMines) {
                if (clearInteriorCell(cell, giveUp, shellBudget)) {
                    mines++;
                } else {
                    break;
                }
            }
        }
    }

    static boolean isInteriorLightObstruction(Material there) {
        if (there == null || there.isAir()) {
            return false;
        }
        if (Blocks.passable(there) || CropPlot.isFoliage(there) || there == Material.VINE
            || there == Material.BAMBOO_SAPLING) {
            return true;
        }
        try {
            return Tag.LEAVES.isTagged(there);
        } catch (Throwable registryUnavailable) {
            return there == Material.BAMBOO_SAPLING;
        }
    }

    private boolean clearInteriorCell(Pos cell, Set<Long> giveUp, Checkpoint checkpoint) {
        long key = cellKey(cell);
        if (giveUp.contains(key)) {
            return false;
        }
        Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
        if (there.isAir()) {
            return false;
        }
        if (isInteriorLightObstruction(there)) {
            try {
                clearBlockingFoliage(cell, checkpoint);
                Material after = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                if (volumeClearSucceeded(there, after)) {
                    return true;
                }
                giveUp.add(key);
                return false;
            } catch (ActionFailed ignored) {
                // fall through to mine path for logs/bamboo stems
            }
        }
        there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
        if (there.isAir() || Blocks.passable(there)) {
            return false;
        }
        if (!body.main().call(() -> body.policy().mayBreak(body.live(), cell.x(), cell.y(), cell.z()))) {
            giveUp.add(key);
            return false;
        }
        if (!shellObstructionMineable(there) && !isNaturalTerrain(there)) {
            giveUp.add(key);
            return false;
        }
        checkpoint.check();
        if (!body.main().call(() -> inMineReach(cell))) {
            if (!mover.walk(Goal.near(cell, 1.5), checkpoint)) {
                giveUp.add(key);
                return false;
            }
        }
        if (!miner.mine(cell).confirmed()) {
            giveUp.add(key);
            return false;
        }
        return true;
    }

    private void verifyInteriorAir(Pos base, int radius, int height) {
        List<Pos> interior = ShelterBuild.interiorCells(base.x(), base.y(), base.z(), radius, height);
        int open = 0;
        for (Pos cell : interior) {
            Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
            if (there.isAir() || Blocks.passable(there)) {
                open++;
            }
        }
        if (open < interior.size()) {
            throw new ActionFailed("shelter interior air " + open + " of " + interior.size() + " (need open room)");
        }
    }

    private static long cellKey(Pos cell) {
        return ((long) cell.x() & 0x3fffffL) << 42 | ((long) cell.y() & 0xfffl) << 22 | ((long) cell.z() & 0x3fffffL);
    }

    static boolean isNaturalTerrain(Material type) {
        if (type == null || type == Material.AIR) {
            return false;
        }
        if (type == Material.DIRT || type == Material.GRASS_BLOCK || type == Material.STONE
            || type == Material.COBBLESTONE || type == Material.GRAVEL || type == Material.SAND
            || type == Material.DEEPSLATE || type == Material.TUFF || type == Material.MUD
            || type == Material.ROOTED_DIRT || type == Material.COARSE_DIRT || type == Material.PODZOL) {
            return true;
        }
        try {
            return Tag.DIRT.isTagged(type);
        } catch (Throwable registryUnavailable) {
            return false;
        }
    }

    private static int soilSurfaceY(dev.minegoon.world.BlockReader live, int x, int z, int aroundY,
                                    Material shellMaterial) {
        for (int y = aroundY + 1; y >= aroundY - 6; y--) {
            Material type = live.type(x, y, z);
            if (isCanopyOrShelterBlock(type, shellMaterial)) {
                continue;
            }
            if (solidSoilColumn(type)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    public static boolean isCanopyOrShelterBlock(Material type, Material shellMaterial) {
        if (type == null || type.isAir()) {
            return false;
        }
        if (shellMaterial != null && type == shellMaterial) {
            return true;
        }
        if (isJunglePlantBlock(type)) {
            return true;
        }
        try {
            return Tag.LEAVES.isTagged(type) || Tag.LOGS.isTagged(type) || Tag.PLANKS.isTagged(type);
        } catch (Throwable registryUnavailable) {
            return type == Material.OAK_PLANKS || type.name().endsWith("_PLANKS")
                || type.name().endsWith("_LEAVES") || type.name().endsWith("_LOG")
                || type.name().contains("BAMBOO");
        }
    }

    private static boolean solidSoilColumn(Material type) {
        if (type == null || type == Material.AIR) {
            return false;
        }
        try {
            return !Blocks.passable(type) && !Blocks.water(type);
        } catch (Throwable registryUnavailable) {
            return isNaturalTerrain(type) || type == Material.STONE;
        }
    }

    private void ensureBlocks(Material material, Checkpoint checkpoint, int blocksStillNeeded) {
        checkpoint.check();
        int need = Math.max(blocksStillNeeded, SHELTER_PLANK_BUFFER);
        craftPlanksForNeed(material, need);
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(material)) > 0)) {
            return;
        }
        craftPlanksForNeed(material, need);
        if (body.main().call(() -> Hands.count(body.player(), ItemSet.of(material)) > 0)) {
            return;
        }
        throw new ActionFailed("out of " + ItemSet.key(material) + " for the shelter");
    }

    /**
     * Crafts every matching log in inventory into planks until the count meets {@code needAtLeast}.
     * Package-visible for unit tests that simulate inventory counts.
     */
    static int planksAfterCraftingLogs(int planks, int logsInInventory, int needAtLeast) {
        int count = planks;
        int logs = logsInInventory;
        while (count < needAtLeast && logs > 0) {
            count += 4;
            logs--;
        }
        return count;
    }

    private void craftPlanksForNeed(Material material, int needAtLeast) {
        if (!Tag.PLANKS.isTagged(material)) {
            return;
        }
        body.main().run(() -> {
            Player player = body.player();
            while (Hands.count(player, ItemSet.of(material)) < needAtLeast
                && Crafter.craftPlanksInInventory(player, material)) {
                // Fill the 2x2 grid from logs until enough planks for the remaining shell.
            }
        });
    }

    /** Floor block has a deep open drop beneath it (at least two blocks of air/fluid). */
    static boolean deckSpansOpenAir(dev.minegoon.world.BlockReader types, int x, int floorY, int z) {
        return deepChasmBelow(types, x, floorY, z)
            && (Blocks.passable(types.type(x, floorY, z)) || deckBlockOverDrop(types, x, floorY, z));
    }

    /**
     * Fills the axis-aligned box from {@code from} to {@code to} inclusive with
     * {@code material}. When {@code hollow} is true, only the outer shell is filled.
     */
    public int fillBox(Pos from, Pos to, Material material, boolean hollow, Checkpoint checkpoint) {
        int x0 = Math.min(from.x(), to.x());
        int x1 = Math.max(from.x(), to.x());
        int y0 = Math.min(from.y(), to.y());
        int y1 = Math.max(from.y(), to.y());
        int z0 = Math.min(from.z(), to.z());
        int z1 = Math.max(from.z(), to.z());
        int volume = (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (volume > MAX_FILL) {
            throw new ActionFailed("box is too large (" + volume + " cells, max " + MAX_FILL + ")");
        }
        List<Pos> pending = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    if (hollow && x > x0 && x < x1 && y > y0 && y < y1 && z > z0 && z < z1) {
                        continue;
                    }
                    Pos cell = new Pos(x, y, z);
                    int bx = x;
                    int by = y;
                    int bz = z;
                    Material there = body.main().call(() -> body.live().type(bx, by, bz));
                    if (Blocks.passable(there)) {
                        pending.add(cell);
                    }
                }
            }
        }
        int placed = 0;
        for (int pass = 0; pass < MAX_FILL_PASSES && !pending.isEmpty(); pass++) {
            int passPlaced = 0;
            Iterator<Pos> cells = pending.iterator();
            while (cells.hasNext()) {
                Pos cell = cells.next();
                Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
                if (!Blocks.passable(there)) {
                    cells.remove();
                    continue;
                }
                checkpoint.check();
                try {
                    placeBlock(cell, material, checkpoint);
                    passPlaced++;
                    cells.remove();
                } catch (ActionFailed skipped) {
                    // Try again on a later pass once neighbours exist.
                }
            }
            placed += passPlaced;
            if (passPlaced == 0) {
                break;
            }
        }
        return placed;
    }

    static boolean standClear(dev.minegoon.world.BlockReader types, int x, int floorY, int z) {
        return Blocks.passable(types.type(x, floorY + 1, z)) && Blocks.passable(types.type(x, floorY + 2, z));
    }

    /** Air or fluid beside a solid lip with a drop of at least two blocks. */
    static boolean isGapStep(dev.minegoon.world.BlockReader types, int lipX, int floorY, int lipZ, int dx, int dz) {
        int ax = lipX + dx;
        int az = lipZ + dz;
        Material step = types.type(ax, floorY, az);
        if (!Blocks.passable(step) && !Blocks.water(step)) {
            return false;
        }
        return deepChasmBelow(types, ax, floorY, az);
    }

    static int gapAlong(dev.minegoon.world.BlockReader types, int lipX, int floorY, int lipZ, int dx, int dz,
                        int length) {
        if (!isGapStep(types, lipX, floorY, lipZ, dx, dz)) {
            return 0;
        }
        int air = 0;
        for (int step = 1; step <= length; step++) {
            int x = lipX + dx * step;
            int z = lipZ + dz * step;
            if (deepChasmBelow(types, x, floorY, z)) {
                air++;
            } else if (!Blocks.passable(types.type(x, floorY, z)) && !Blocks.water(types.type(x, floorY, z))) {
                break;
            }
        }
        return air;
    }

    static int scoreGap(dev.minegoon.world.BlockReader types, int feetX, int floorY, int feetZ, int dx, int dz,
                        int length) {
        return gapAlong(types, feetX, floorY, feetZ, dx, dz, length);
    }

    /** Air or fluid cells straight down from the floor block; solid floor counts from one below. */
    static int openDropBelow(dev.minegoon.world.BlockReader types, int x, int floorY, int z) {
        Material floor = types.type(x, floorY, z);
        int start = (Blocks.passable(floor) || Blocks.water(floor)) ? floorY : floorY - 1;
        int depth = 0;
        for (int y = start; y >= start - 16; y--) {
            Material there = types.type(x, y, z);
            if (!Blocks.passable(there) && !Blocks.water(there)) {
                break;
            }
            depth++;
        }
        return depth;
    }

    private static final int MIN_CHASM_SPAN = 2;

    private int countDeckSpansAt(Pos lipFeet, int dx, int dz, int maxSteps) {
        var live = body.live();
        int floorY = lipFeet.y() - 1;
        int count = 0;
        for (int step = 1; step <= maxSteps; step++) {
            int x = lipFeet.x() + dx * step;
            int z = lipFeet.z() + dz * step;
            if (placedDeckSpansChasm(live, x, floorY, z)) {
                count++;
            }
        }
        return count;
    }

    private GapEdge findGapEdge(Pos feet, String axis, int length) {
        int floorY = feet.y() - 1;
        var live = body.live();
        int[][] dirs;
        if (axis == null || axis.isBlank()) {
            dirs = new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        } else {
            dirs = switch (axis.toLowerCase(Locale.ROOT)) {
                case "east", "+x", "x" -> new int[][] {{1, 0}};
                case "west", "-x" -> new int[][] {{-1, 0}};
                case "south", "+z", "z" -> new int[][] {{0, 1}};
                case "north", "-z" -> new int[][] {{0, -1}};
                default -> throw new ActionFailed("axis is east, west, north, or south");
            };
        }
        GapEdge best = null;
        for (int step = 1; step <= GAP_SEARCH; step++) {
            for (int[] d : dirs) {
                int x = feet.x() + d[0] * step;
                int z = feet.z() + d[1] * step;
                Material floor = live.type(x, floorY, z);
                if (Blocks.passable(floor) || Blocks.water(floor)) {
                    continue;
                }
                if (!standClear(live, x, floorY, z)) {
                    continue;
                }
                for (int[] face : dirs) {
                    int spans = gapAlong(live, x, floorY, z, face[0], face[1], length);
                    if (spans < MIN_CHASM_SPAN) {
                        continue;
                    }
                    Pos stand = new Pos(x, floorY + 1, z);
                    GapEdge edge = new GapEdge(stand, face[0], face[1], spans);
                    double dist = stand.distanceSquared(feet);
                    if (best == null) {
                        best = edge;
                        continue;
                    }
                    double bestDist = best.stand().distanceSquared(feet);
                    if (dist < bestDist
                        || dist == bestDist && spans < best.airSpans()
                        || dist == bestDist && spans == best.airSpans() && face[0] != 0) {
                        best = edge;
                    }
                }
            }
        }
        if (best == null || best.airSpans() < MIN_CHASM_SPAN) {
            throw new ActionFailed("No open gap found nearby to bridge.");
        }
        return best;
    }

    private void verifyBlock(Pos cell, Material material) {
        Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
        if (there != material) {
            throw new ActionFailed("placed " + ItemSet.key(material) + " at " + cell + " but world shows "
                + ItemSet.key(there));
        }
    }

    private void verifyShelter(Pos center, int radius, int height, Material material) {
        int walls = 0;
        int roof = 0;
        int cx = center.x();
        int cy = center.y();
        int cz = center.z();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
                for (int dy = 0; dy < height; dy++) {
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    Material there = body.main().call(() -> body.live().type(x, y, z));
                    if (edge && dy < height - 1 && there == material) {
                        walls++;
                    }
                    if (dy == height - 1 && there == material) {
                        roof++;
                    }
                }
            }
        }
        int perimeter = (radius * 2 + 1) * 4 - 4;
        int minWalls = (int) (perimeter * (height - 1) * 0.8);
        int minRoof = (int) ((radius * 2 + 1) * (radius * 2 + 1) * 0.7);
        if (walls < minWalls) {
            throw new ActionFailed("shelter walls incomplete (" + walls + " of ~" + minWalls + ")");
        }
        if (roof < minRoof) {
            throw new ActionFailed("shelter roof incomplete (" + roof + " of ~" + minRoof + ")");
        }
    }

    private boolean spansAir(Pos floor) {
        return body.main().call(() -> {
            Material there = body.live().type(floor.x(), floor.y(), floor.z());
            Material below = body.live().type(floor.x(), floor.y() - 1, floor.z());
            return !Blocks.passable(there) && !Blocks.water(there)
                && (Blocks.passable(below) || Blocks.water(below));
        });
    }

    /** Floor cell that still needs a block placed (air or fluid), not solid approach ground. */
    private boolean needsBridge(Pos floor) {
        return body.main().call(() -> {
            Material there = body.live().type(floor.x(), floor.y(), floor.z());
            return Blocks.passable(there) || Blocks.water(there);
        });
    }

    private void bridgeOne(Pos cell, Material material, int dx, int dz, Checkpoint checkpoint) {
        Pos stand = cell.offset(-dx, 1, -dz);
        clearBlockingFoliage(stand, checkpoint);
        try (var noPlace = body.policy().bridgeApproach()) {
            if (!mover.walk(Goal.near(stand, 1.2), checkpoint)) {
                throw new ActionFailed("could not reach the edge to bridge at " + cell);
            }
        }
        int before = body.main().call(() -> Hands.count(body.player(), ItemSet.of(material)));
        for (int attempt = 0; attempt < 4; attempt++) {
            checkpoint.check();
            body.main().run(() -> {
                LookToward(body.player(), cell, dx, dz);
                body.helper().drive(SNEAK_STILL);
            });
            body.main().sleep(1);
            if (body.main().call(() -> place.place(cell, material))) {
                int after = body.main().call(() -> Hands.count(body.player(), ItemSet.of(material)));
                if (after < before || spansAir(cell)) {
                    verifyBlock(cell, material);
                    return;
                }
            }
            body.main().sleep(1);
        }
        throw new ActionFailed("could not bridge at " + cell);
    }

    private void stepOutOfPlacement(Pos cell, Checkpoint checkpoint) {
        stepOutOfPlacement(cell, checkpoint, false);
    }

    private void stepOutOfPlacement(Pos cell, Checkpoint checkpoint, boolean noPillar) {
        if (!body.main().call(() -> occupiesPlayer(cell))) {
            return;
        }
        Pos feet = mover.feet();
        Pos aside = feet.x() == cell.x() && feet.z() == cell.z()
            ? cell.offset(0, 0, 1)
            : feet;
        Goal asideGoal = noPillar ? Goal.nearWithoutPillar(aside, 2) : Goal.near(aside, 2);
        if (!walkWithTimeCap(asideGoal, checkpoint, 4_000)) {
            if (!mover.stepTo(aside)) {
                throw new ActionFailed("could not step out of the way to place at " + cell);
            }
        }
    }

    private boolean occupiesPlayer(Pos cell) {
        Player player = body.player();
        if (player == null) {
            return false;
        }
        BoundingBox box = player.getBoundingBox();
        return boxOverlapsCell(box.getMinX(), box.getMinY(), box.getMinZ(), box.getMaxX(), box.getMaxY(), box.getMaxZ(),
            cell);
    }

    static boolean boxOverlapsCell(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                   Pos cell) {
        double cMinX = cell.x();
        double cMinY = cell.y();
        double cMinZ = cell.z();
        double cMaxX = cell.x() + 1.0;
        double cMaxY = cell.y() + 1.0;
        double cMaxZ = cell.z() + 1.0;
        return minX < cMaxX && maxX > cMinX && minY < cMaxY && maxY > cMinY && minZ < cMaxZ && maxZ > cMinZ;
    }

    private boolean walkWithTimeCap(Goal goal, Checkpoint checkpoint, long maxMs) {
        long deadline = System.currentTimeMillis() + maxMs;
        Checkpoint capped = () -> {
            checkpoint.check();
            if (System.currentTimeMillis() > deadline) {
                throw new ActionFailed("walk timed out toward " + goal.focus());
            }
        };
        try {
            return mover.walk(goal, capped);
        } catch (ActionFailed failed) {
            String msg = failed.getMessage();
            if (msg != null && (msg.contains("budget exhausted") || msg.contains("shelter build budget"))) {
                throw failed;
            }
            return false;
        }
    }

    private void clearBlockingFoliage(Pos cell, Checkpoint checkpoint) {
        clearMineableFoliageAt(cell, checkpoint, true);
    }

    private void clearMineableFoliageAt(Pos cell, Checkpoint checkpoint, boolean throwOnFail) {
        Material there = body.main().call(() -> body.live().type(cell.x(), cell.y(), cell.z()));
        if (!placementLosMineable(there)) {
            return;
        }
        if (!body.main().call(() -> inMineReach(cell))) {
            if (!mover.walk(Goal.near(cell, 1.4), checkpoint)) {
                if (throwOnFail) {
                    throw new ActionFailed("could not reach foliage at " + cell);
                }
                return;
            }
        }
        try (var approach = body.policy().bridgeApproach()) {
            checkpoint.check();
            if (!body.main().call(() -> body.policy().mayBreak(body.live(), cell.x(), cell.y(), cell.z()))) {
                if (throwOnFail) {
                    throw new ActionFailed("not allowed to clear " + ItemSet.displayName(there) + " at " + cell);
                }
                return;
            }
            if (!miner.mine(cell).confirmed()) {
                if (throwOnFail) {
                    throw new ActionFailed("could not clear " + ItemSet.displayName(there) + " blocking " + cell);
                }
            }
        }
    }

    private boolean inMineReach(Pos cell) {
        Player player = body.player();
        if (player == null) {
            return false;
        }
        Location center = cell.feet(player.getWorld()).add(0.5, 0.5, 0.5);
        return player.getEyeLocation().distance(center) <= Goal.REACH + 0.5;
    }

    private void walkToPlace(Pos cell, Checkpoint checkpoint, boolean noPillar, long walkCapMs) {
        Pos feet = mover.feet();
        Pos stand = body.main().call(() -> PlacementStand.best(body.live(), feet, cell));
        if (stand == null) {
            stand = cell.offset(0, 1, 0);
        }
        clearBlockingFoliage(stand, checkpoint);
        if (body.main().call(() -> inPlaceReach(cell))) {
            return;
        }
        Goal reach = noPillar ? Goal.nearWithoutPillar(stand, 1.4) : Goal.near(stand, 1.4);
        if (!walkWithTimeCap(reach, checkpoint, walkCapMs)) {
            throw new ActionFailed("could not reach " + cell + " to place a block");
        }
        clearPlacementLineOfSight(cell, checkpoint);
        if (!body.main().call(() -> inPlaceReach(cell))) {
            throw new ActionFailed("no line of sight to place at " + cell);
        }
    }

    private boolean inPlaceReach(Pos cell) {
        Player player = body.player();
        if (player == null) {
            return false;
        }
        Location eye = player.getEyeLocation();
        Location target = cell.feet(player.getWorld()).add(0.5, 0.5, 0.5);
        double distance = eye.distance(target);
        return distance <= PLACE_REACH
            && dev.minegoon.world.Sight.clearIgnoring(body.live(), eye.getX(), eye.getY(), eye.getZ(),
            target.getX(), target.getY(), target.getZ(), cell.x(), cell.y(), cell.z());
    }

    private static void LookToward(Player player, Pos cell, int dx, int dz) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Location target = cell.feet(world).add(0.5 + dx * 0.3, 0.5, 0.5 + dz * 0.3);
        float yaw = (float) Math.toDegrees(Math.atan2(-(target.getX() - eye.getX()), target.getZ() - eye.getZ()));
        float pitch = (float) Math.toDegrees(
            -Math.atan2(target.getY() - eye.getY(), Math.hypot(target.getX() - eye.getX(), target.getZ() - eye.getZ())));
        FakePlayer.face(player, yaw, pitch);
    }

}