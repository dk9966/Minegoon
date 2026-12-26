package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Mover;
import dev.minegoon.actions.StationSites;
import dev.minegoon.actions.WalkBudget;
import dev.minegoon.jobs.Step;
import dev.minegoon.knowledge.Knowledge;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.SearchOrders;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.knowledge.Lessons;
import dev.minegoon.world.Goal;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Structures;
import dev.minegoon.world.Vision;
import dev.minegoon.world.WorldView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.EntityType;

/**
 * Takes the helper somewhere worth looking from, one move at a time, using the
 * moves the knowledge lists for the thing it wants. After the last move it
 * walks toward ground it has not seen and starts the list again, so a search
 * never runs out. The ground it has already looked at, and the places it has
 * gone to look from, are remembered for the whole session.
 */
public final class Prospector {

    private static final int[][] COMPASS = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    private static final int FRONTIER = 48;
    private static final int BEEN_THERE = 8;
    /** Ending a walk this close to a place to look from is as good as getting there. */
    private static final int CLOSE_ENOUGH = 8;
    private static final int UNREACHED_NEAR = 3;
    private static final int MISSES_HERE = 3;
    private static final int PEAK_ABOVE = 10;
    /** How far above the best height a cave is still worth walking through. */
    private static final int CAVERN_ABOVE = 16;
    /**
     * How a cave mouth shows up when the opening itself is not in sight. Noise
     * caves and ravines break the surface as a dry notch, or as bare rock on a
     * slope. Sampled across the horizon, and again for the walk between looks.
     */
    private static final int CUT_STEP = 8;
    private static final int NOTCH_REACH = 32;
    private static final int CUT_DROP = 8;
    private static final int ROCK_DROP = 4;
    private static final double RELIEF_FULL = 48;
    private static final double NOTCH_FULL = 16;
    /** How far a structure seen before is worth walking back to. */
    private static final int REMEMBERED_WITHIN = 1024;
    private static final int BURIED = 8;
    private static final int STAIRS = 16;
    private static final int TUNNEL = 16;
    private static final int TUNNELS_PER_PASS = 4;
    private static final int TARGETS = 8;
    /** How far below the feet the bottom of a ravine or pit must be to count as a way down. */
    private static final int SHAFT_DEPTH = 10;
    /** How far sideways a way down seen before is worth walking back to. */
    private static final int OPENING_WITHIN = 160;
    private static final int DRY_PASSES = 2;
    /** Livestock hunts roam farther on dry land before giving up. */
    private static final int ANIMAL_HUNT_DRY_PASSES = 8;
    /**
     * A search for something that is best below this height is a search for
     * a way under the ground: a big cave, a deep ravine, a cliff. Near spawn
     * the cave mouths can all be shallow, so it walks further each time, heads
     * for mountains, and keeps going longer before it gives up.
     */
    private static final int DEEP_BEST = 32;
    private static final int DEEP_FRONTIER = 96;
    private static final int DEEP_DRY_PASSES = 8;
    /** Ground this far above the feet is a mountain, where ravines and cave mouths cut deepest. */
    private static final int MOUNTAIN_ABOVE = 20;
    /**
     * How far the helper reads the shape of the land, as a player would at a
     * render distance of 16 chunks, and how often it samples it.
     */
    private static final int HORIZON = 256;
    private static final int HORIZON_STEP = 16;
    /**
     * How much more an unseen chunk toward mountains is worth than one toward
     * plain land, for a search that wants a way underground. Toward water an
     * unseen chunk is worth nothing: a walk out to sea finds no caves, ore or
     * herds.
     */
    private static final double MOUNTAIN_PULL = 2;
    private static final int SHORE = 6;
    /** Blocks of walking that one block of height is worth, down a way under the ground or up to a view. */
    private static final double WALK_PER_BLOCK = 4;
    private static final Set<String> MOUNTAINS = Set.of("jagged_peaks", "frozen_peaks", "stony_peaks",
        "snowy_slopes", "grove", "meadow", "cherry_grove", "windswept_hills", "windswept_gravelly_hills",
        "windswept_forest", "windswept_savanna");
    /** Biomes by the water. A search that roams one of these goes to the shore instead of away from it. */
    private static final Set<String> WATERSIDE = Set.of("river", "frozen_river", "beach", "snowy_beach",
        "stony_shore", "swamp", "mangrove_swamp", "ocean", "deep_ocean", "warm_ocean", "lukewarm_ocean",
        "deep_lukewarm_ocean", "cold_ocean", "deep_cold_ocean", "frozen_ocean", "deep_frozen_ocean");
    /** The knowledge entry for ground a seed can be planted in. */
    public static final String SOIL = "soil";

    /** Failed or timed-out prospect walks mark a target so {@link Search} tries the next one. */
    static void noteAbandonedProspect(List<Pos> been, Pos target) {
        been.add(target);
    }

    /** After this many failed cave-floor walks underground, dig toward fresh rock instead. */
    static final int CAVE_WALK_TUNNEL_AFTER = 2;

    static boolean shouldTunnelAfterCaveWalkFailures(int failures, boolean tunnelerArmed, int depthBelowSurface) {
        return failures >= CAVE_WALK_TUNNEL_AFTER && tunnelerArmed && depthBelowSurface > BURIED;
    }

    private final Knowledge knowledge;
    private final Lessons lessons;
    private final Mover mover;
    private final Vision vision;
    private final Structures structures;
    private final Tunneler tunneler;
    private final Supplier<String> who;
    private final Logger log;
    private final Set<Long> seen = new HashSet<>();
    private final Map<String, List<Pos>> visits = new HashMap<>();
    /** Ways down seen by any search, so a search for something else can go back to one out of sight. */
    private final List<Pos> knownOpenings = new ArrayList<>();
    private int heading = -1;
    private SearchOrders orders = SearchOrders.NONE;
    private int controlledDescentFloorY = Integer.MAX_VALUE;

    public void setControlledDescentFloorY(int descentFloorY) {
        this.controlledDescentFloorY = descentFloorY;
    }

    /** Pulls the floor down to current feet y; call before choosing or walking to a cave target. */
    public int touchControlledDescentFloorY() {
        int y = mover.feet().y();
        if (y < controlledDescentFloorY) {
            controlledDescentFloorY = y;
        }
        return controlledDescentFloorY;
    }

    public void clearControlledDescentFloorY() {
        this.controlledDescentFloorY = Integer.MAX_VALUE;
    }

    public Prospector(Knowledge knowledge, Lessons lessons, Mover mover, Vision vision, Structures structures,
                      Tunneler tunneler, Supplier<String> who, Logger log) {
        this.knowledge = knowledge;
        this.lessons = lessons;
        this.mover = mover;
        this.vision = vision;
        this.structures = structures;
        this.tunneler = tunneler;
        this.who = who;
        this.log = log;
    }

    /**
     * A search came up empty {@link #DRY_PASSES} times over. Not the end: the
     * foreman can try another way to get the item, or ask for advice, and look again.
     */
    public static final class Dry extends ActionFailed {
        public Dry(String message) {
            super(message);
        }
    }

    /** The search for what a step is after, named the way a player would say it: iron ore, cow. */
    public Search search(Step step) {
        List<String> names = subjects(step);
        if (step instanceof Step.Hunt hunt) {
            if (hunt.item().contains(Material.BLAZE_ROD)) {
                names = List.of("blaze_rod");
            } else if (hunt.item().contains(Material.ENDER_PEARL)) {
                names = List.of("ender_pearl");
            } else if (hunt.item().contains(Material.STRING) || hunt.item().contains(Material.BONE)) {
                names = hunt.item().contains(Material.BONE) ? List.of("skeleton") : List.of("spider");
            }
        }
        List<String> spoken = names.stream().map(knowledge::canonical).distinct()
            .map(name -> name.replace('_', ' ')).toList();
        Find find = names.isEmpty()
            ? Find.ANYWHERE
            : orders.over(lessons.apply(knowledge.canonical(names.getFirst()), knowledge.find(names)));
        boolean shallowCobble = false;
        boolean shallowIron = false;
        boolean surfaceLogs = false;
        boolean diamondDepth = false;
        if (step instanceof Step.Gather gather) {
            shallowCobble = ShallowCobbleProspectPolicy.shallowCobbleGather(gather);
            if (shallowCobble) {
                find = ShallowCobbleProspectPolicy.adjustFind(find);
            }
            shallowIron = IronOreProspectPolicy.shallowIronGather(gather);
            surfaceLogs = SurfaceLogProspectPolicy.surfaceLogGather(gather);
            if (surfaceLogs) {
                find = SurfaceLogProspectPolicy.adjustFind(find);
            }
            diamondDepth = DiamondDepthProspectPolicy.diamondGather(gather);
            if (diamondDepth) {
                find = DiamondDepthProspectPolicy.adjustFind(find);
            }
        }
        boolean animalHunt = step instanceof Step.Hunt hunt && animalHuntStep(hunt);
        return new Search(spoken.isEmpty() ? step.describe() : String.join(" or ", spoken), find, shallowCobble,
            shallowIron, surfaceLogs, diamondDepth, false, animalHunt);
    }

    private static boolean animalHuntStep(Step.Hunt hunt) {
        return hunt.mobs().stream().anyMatch(Prospector::overworldLivestock);
    }

    private static boolean overworldLivestock(EntityType type) {
        return type == EntityType.COW || type == EntityType.PIG || type == EntityType.SHEEP
            || type == EntityType.CHICKEN || type == EntityType.RABBIT || type == EntityType.GOAT;
    }

    static int animalHuntDryPassLimit() {
        return ANIMAL_HUNT_DRY_PASSES;
    }

    /** Walks down to {@code targetY} using caves and short stair legs. */
    public void reachDepth(int targetY, Checkpoint outer) {
        new DepthDescent(this, mover, tunneler).toY(targetY, outer);
    }

    /** Search profile for mission depth goals: caves first, short stair legs when they end. */
    public Search depthSearch() {
        Find base = orders.over(lessons.apply(knowledge.canonical("diamond"), knowledge.find(List.of("diamond"))));
        Find find = new Find(List.of(Way.CAVE, Way.CAVERN), base.low(), base.high(), base.best(),
            base.biomes(), base.visit(), base.trip());
        return new Search("mining depth", find, false, false, false, false, true, false);
    }

    public Search search(String what, List<String> names) {
        String subject = names.isEmpty() ? what : knowledge.canonical(names.getFirst());
        return new Search(what, orders.over(lessons.apply(subject, knowledge.find(names))), false, false, false, false,
            false, false);
    }

    /** What the player asked for about how to search, until the task ends. */
    public void orders(SearchOrders orders) {
        this.orders = orders;
    }

    /**
     * Where a step's search looks and how, from the knowledge and the lessons
     * learned, in words a plan can use. Null for steps that do not search.
     */
    public String where(Step step) {
        List<String> names = subjects(step);
        if (names.isEmpty()) {
            return null;
        }
        Find find = orders.over(lessons.apply(knowledge.canonical(names.getFirst()), knowledge.find(names)));
        List<String> parts = new ArrayList<>();
        if (find.best() != null) {
            parts.add("most at y=" + find.best()
                + (find.low() > Integer.MIN_VALUE && find.high() < Integer.MAX_VALUE
                    ? " (y " + find.low() + " to " + find.high() + ")" : ""));
        }
        if (!find.biomes().isEmpty()) {
            parts.add("in " + String.join(", ", find.biomes()));
        }
        if (!find.visit().isEmpty()) {
            parts.add("at " + String.join(", ", find.visit()));
        }
        List<String> ways = find.ways().stream().map(Prospector::means).toList();
        if (!ways.isEmpty()) {
            parts.add("looked for " + String.join(", then ", ways));
        }
        if (find.best() != null && find.best() < DEEP_BEST) {
            parts.add("from the surface it heads for mountains, away from water, up to " + DEEP_FRONTIER
                + " blocks a walk");
        }
        if (find.trip() != null) {
            parts.add("packs for a " + find.trip() + " trip first");
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    private static String means(Way way) {
        return switch (way) {
            case CAVE -> "down cave mouths, ravines, and ground shaped like one";
            case CAVERN -> "through big caves underground";
            case CLIFF -> "on bare rock faces";
            case PEAK -> "from high ground";
            case ROAM -> "by walking the biomes listed";
            case VISIT -> "at the structures listed";
            case DIG -> "by digging stairs and tunnels";
        };
    }

    /** The knowledge entry that speaks for a step, or null for steps that do not search. */
    public String subject(Step step) {
        List<String> names = subjects(step);
        return names.isEmpty() ? null : knowledge.canonical(names.getFirst());
    }

    /** The search for what a step is after goes down through caves, where night makes no difference. */
    public boolean underground(Step step) {
        List<String> names = subjects(step);
        if (names.isEmpty() || !(step instanceof Step.Gather)) {
            return false;
        }
        List<Way> ways = orders.over(lessons.apply(knowledge.canonical(names.getFirst()), knowledge.find(names))).ways();
        return ways.contains(Way.CAVE) || ways.contains(Way.CAVERN);
    }

    /** What a step looks for, in the game's names. */
    public static List<String> subjects(Step step) {
        return switch (step) {
            case Step.Gather gather -> gather.blocks().stream().sorted().map(block -> block.getKey().value()).toList();
            case Step.Hunt hunt -> hunt.mobs().stream().sorted().map(Prospector::key).toList();
            case Step.Fill fill -> List.of(fill.fluid().getKey().value());
            case Step.Grow grow -> List.of(SOIL);
            case Step.Meal meal -> Gatherer.MEALS.stream().map(Prospector::key).toList();
            default -> List.of();
        };
    }

    public static String key(EntityType type) {
        return type.getKey().value();
    }

    /**
     * One search: where it is in the list of moves. Where it has already gone to
     * look from is shared with every earlier search for the same thing, so a
     * search started over does not walk back to the same places.
     */
    public final class Search {
        private final String what;
        private final Find find;
        private final boolean shallowCobble;
        private final boolean shallowIron;
        private final boolean surfaceLogs;
        private final boolean diamondDepth;
        private final boolean controlledDescent;
        private final boolean animalHunt;
        private final List<Pos> been;
        private final List<Pos> unreached = new ArrayList<>();
        private int missesHere;
        private int rung;
        private int movesOnRung;
        private int dryPasses;
        private int places;
        private Pos pocketCenter;
        private int movesInPocket;
        private int caveWalkFailures;

        private Search(String what, Find find, boolean shallowCobble, boolean shallowIron, boolean surfaceLogs,
                       boolean diamondDepth, boolean controlledDescent, boolean animalHunt) {
            this.what = what;
            this.find = find;
            this.shallowCobble = shallowCobble;
            this.shallowIron = shallowIron;
            this.surfaceLogs = surfaceLogs;
            this.diamondDepth = diamondDepth;
            this.controlledDescent = controlledDescent;
            this.animalHunt = animalHunt;
            // Each log-gather step gets a fresh lookout list; other searches share session memory.
            this.been = surfaceLogs ? new ArrayList<>() : visits.computeIfAbsent(what, key -> new ArrayList<>());
        }

        /** Controlled descent: cave and cavern moves only; stairs come from {@link DepthDescent}. */
        public void nextDepth(Checkpoint checkpoint, int targetY) {
            if (mover.feet().y() <= targetY) {
                return;
            }
            next(checkpoint);
        }

        /** One cave/cavern walk toward a floor still within drop policy; no roaming or surface peak. */
        public boolean tryOneDeeperCaveMove(Checkpoint checkpoint, int targetY) {
            if (mover.feet().y() <= targetY) {
                return false;
            }
            if (cave(checkpoint)) {
                return true;
            }
            return cavern(checkpoint);
        }

        /** Places looked from so far. */
        public int places() {
            return places;
        }

        /** Something turned up, so the search is not dry. */
        public void found() {
            dryPasses = 0;
            missesHere = 0;
            pocketCenter = null;
            movesInPocket = 0;
            caveWalkFailures = 0;
        }

        /**
         * A target in sight the helper could not get to. Its neighbours are
         * likely out of reach too, such as the rest of a lake, so they are
         * passed over as well. After a few misses in a row, it looks from
         * somewhere else.
         */
        public void missed(Pos target, Checkpoint checkpoint) {
            unreached.add(target);
            if (++missesHere >= MISSES_HERE) {
                missesHere = 0;
                next(checkpoint);
            }
        }

        /** Not next to a target the helper already failed to get to. */
        public boolean reachable(Pos target) {
            return unreached.stream().noneMatch(pos -> pos.distanceSquared(target) <= UNREACHED_NEAR * UNREACHED_NEAR);
        }

        /**
         * Moves to the next place worth looking from. Throws {@link Dry} once every
         * move came up empty {@link #DRY_PASSES} times in a row.
         */
        public void next(Checkpoint checkpoint) {
            if (dryPasses >= dryPassLimit()) {
                dryPasses = 0;
                throw new Dry("I found no " + what + " after looking from " + places + " places");
            }
            if (shallowIron && IronOreProspectPolicy.stillAboveIronSearchBand(mover.feet().y())) {
                if (tryShallowIronDescend(checkpoint)) {
                    return;
                }
                dryPasses++;
                String stair = tunneler.lastStairFailure();
                log.info(who.get() + " shallow iron descent idle " + dryPasses + "/"
                    + IronOreProspectPolicy.HIGH_BAND_STAIR_STALL_LIMIT + " at " + mover.feet()
                    + (stair != null ? ": " + stair : ""));
                if (dryPasses < IronOreProspectPolicy.HIGH_BAND_STAIR_STALL_LIMIT) {
                    return;
                }
                throw new Dry("no deeper route toward iron from " + mover.feet());
            }
            if (CavePocketPolicy.exhausted(movesInPocket)) {
                exhaustPocket(checkpoint);
                return;
            }
            remember();
            while (rung < find.ways().size()) {
                Way way = find.ways().get(rung);
                if (movesOnRung < limit(way) && move(way, checkpoint)) {
                    movesOnRung++;
                    places++;
                    log.info(who.get() + " looking for " + what + ": " + way.key() + " to " + mover.feet());
                    trackPocketMove();
                    return;
                }
                rung++;
                movesOnRung = 0;
            }
            if (!controlledDescent && descend(checkpoint)) {
                places++;
                log.info(who.get() + " looking for " + what + ": stairs to " + mover.feet());
                rung = 0;
                movesOnRung = 0;
                trackPocketMove();
                return;
            }
            if (controlledDescent) {
                dryPasses++;
                rung = 0;
                movesOnRung = 0;
                if (dryPasses >= DepthDescentPolicy.caveAttemptsBeforeStairs(mover.feet().y())) {
                    throw new Dry("no deeper cave route from " + mover.feet());
                }
                return;
            }
            frontier(checkpoint, deep(), waterside(), surfaceLogs);
            log.info(who.get() + " looking for " + what + ": new ground at " + mover.feet());
            places++;
            dryPasses++;
            rung = 0;
            movesOnRung = 0;
            trackPocketMove();
        }

        private int dryPassLimit() {
            if (animalHunt) {
                return ANIMAL_HUNT_DRY_PASSES;
            }
            return deep() ? DEEP_DRY_PASSES : DRY_PASSES;
        }

        private void trackPocketMove() {
            Pos feet = mover.feet();
            if (pocketCenter == null || !CavePocketPolicy.inSamePocket(pocketCenter, feet)) {
                pocketCenter = feet;
                movesInPocket = 1;
            } else {
                movesInPocket++;
            }
        }

        private void exhaustPocket(Checkpoint checkpoint) {
            Pos center = pocketCenter;
            log.info(who.get() + " cave pocket exhausted at " + center + " after " + movesInPocket
                + " search moves without ore");
            markPocketVisited(center);
            pocketCenter = null;
            movesInPocket = 0;
            escapePocket(checkpoint, center);
        }

        private void markPocketVisited(Pos center) {
            for (int dx = -CavePocketPolicy.RADIUS; dx <= CavePocketPolicy.RADIUS; dx++) {
                for (int dz = -CavePocketPolicy.RADIUS; dz <= CavePocketPolicy.RADIUS; dz++) {
                    if (dx * dx + dz * dz > CavePocketPolicy.RADIUS_SQ) {
                        continue;
                    }
                    for (int dy = -4; dy <= 4; dy++) {
                        been.add(center.offset(dx, dy, dz));
                    }
                }
            }
        }

        private void escapePocket(Checkpoint checkpoint, Pos center) {
            Pos feet = mover.feet();
            int sx = feet.x() == center.x() ? 1 : Integer.signum(feet.x() - center.x());
            int sz = feet.z() == center.z() ? 0 : Integer.signum(feet.z() - center.z());
            if (sz == 0) {
                sz = 1;
            }
            if (surface(feet) - feet.y() > BURIED && tunneler.armed() && tunneler.toward(sx, sz, 14, checkpoint)) {
                log.info(who.get() + " leaving exhausted cave pocket toward " + sx + " " + sz);
                return;
            }
            mover.walk(Goal.away(feet, sx, sz, 32), checkpoint);
            rung = 0;
            movesOnRung = 0;
        }

        private boolean deep() {
            return find.best() != null && find.best() < DEEP_BEST;
        }

        private boolean waterside() {
            return find.biomes().stream().anyMatch(WATERSIDE::contains);
        }

        /**
         * Spots worth walking to look from: off the shore, where a look shows
         * land, unless the search is for something found by the water.
         */
        private Predicate<Pos> inland() {
            if (waterside()) {
                return at -> true;
            }
            WorldView view = vision.around();
            return at -> !shore(view, at);
        }

        private int limit(Way way) {
            if (controlledDescent) {
                return switch (way) {
                    case CAVE, CAVERN -> 12;
                    case PEAK, CLIFF -> 4;
                    default -> 3;
                };
            }
            return switch (way) {
                case CLIFF, PEAK, ROAM, VISIT -> 3;
                case CAVE, CAVERN -> 6;
                case DIG -> TUNNELS_PER_PASS;
            };
        }

        private void syncDescentFloorIfNeeded() {
            if (controlledDescent) {
                Prospector.this.touchControlledDescentFloorY();
            }
        }

        /** Descending cave at y≤40 only, else mined stairs toward y≈20–24. */
        private boolean tryShallowIronDescend(Checkpoint checkpoint) {
            if (shallowIronDescendingCave(checkpoint)) {
                places++;
                dryPasses = 0;
                trackPocketMove();
                log.info(who.get() + " looking for " + what + ": shallow iron cave to " + mover.feet());
                return true;
            }
            if (!tunneler.armed()) {
                log.info(who.get() + " shallow iron descend: no pickaxe at " + mover.feet());
                return false;
            }
            int feetY = mover.feet().y();
            int floor = IronOreProspectPolicy.shallowIronMineFloor(feetY);
            int steps = IronOreProspectPolicy.shallowIronMineSteps(feetY);
            if (steps <= 0) {
                log.info(who.get() + " shallow iron descend: already at floor y=" + feetY);
                return false;
            }
            if (!ensureDryGroundForShallowIronStairs(checkpoint)) {
                log.info(who.get() + " shallow iron descend: wet shore blocked stairs at " + mover.feet());
                return false;
            }
            if (tunneler.down(floor, steps, checkpoint)) {
                places++;
                dryPasses = 0;
                trackPocketMove();
                log.info(who.get() + " looking for " + what + ": shallow iron stairs to " + mover.feet());
                return true;
            }
            String fail = tunneler.lastStairFailure();
            log.info(who.get() + " shallow iron stairs failed at " + mover.feet()
                + (fail != null ? ": " + fail : ""));
            return false;
        }

        private boolean ensureDryGroundForShallowIronStairs(Checkpoint checkpoint) {
            Body body = tunneler.body();
            Pos feet = mover.feet();
            boolean unsafe = body.main().call(() -> ShallowIronStairDryGroundPolicy.unsafeToMineStairs(
                body.player(), body.live(), feet));
            if (!unsafe) {
                return true;
            }
            Pos stand = body.main().call(() -> ShallowIronStairDryGroundPolicy.nearestDryMineStand(body.live(), feet)
                .orElse(null));
            if (stand == null) {
                return false;
            }
            log.info(who.get() + " leaving wet shore from " + feet + " toward dry stand " + stand + " before iron stairs");
            return mover.walk(StationSites.dryStandGoal(stand), checkpoint);
        }

        /** Never surface mouths or upward cave targets while hunting shallow iron. */
        private boolean shallowIronDescendingCave(Checkpoint checkpoint) {
            Pos feet = mover.feet();
            if (find.best() != null && feet.y() <= find.best() + 2) {
                return false;
            }
            List<Pos> openings = new ArrayList<>(vision.shafts(feet.y() - SHAFT_DEPTH, TARGETS));
            openings.addAll(vision.caves(feet.y() - 3, TARGETS));
            openings.removeIf(inland().negate());
            openings.removeIf(pos -> pos.y() < find.low());
            openings.removeIf(pos -> !IronOreProspectPolicy.allowShallowIronCaveTarget(feet, pos));
            Comparator<Pos> down = worthTheWalk(feet, pos -> feet.y() - pos.y());
            openings.sort(down);
            List<Pos> deeper = openings.stream().filter(pos -> pos.y() < feet.y()).toList();
            if (shallowIronCaveProspectWalk(deeper, checkpoint, feet)) {
                return true;
            }
            List<Pos> remembered = knownOpenings.stream()
                .filter(pos -> pos.y() >= find.low() && pos.y() < feet.y())
                .filter(pos -> IronOreProspectPolicy.allowShallowIronCaveTarget(feet, pos))
                .filter(pos -> Math.hypot(pos.x() - feet.x(), pos.z() - feet.z()) <= OPENING_WITHIN)
                .sorted(down)
                .toList();
            if (shallowIronCaveProspectWalk(remembered, checkpoint, feet)) {
                return true;
            }
            return shallowIronCavernFloor(checkpoint);
        }

        private boolean shallowIronCaveProspectWalk(List<Pos> targets, Checkpoint checkpoint, Pos feetBefore) {
            if (!caveProspectWalk(targets, checkpoint)) {
                return false;
            }
            if (IronOreProspectPolicy.shallowIronCaveProgressOk(feetBefore, mover.feet())) {
                return true;
            }
            log.info(who.get() + " shallow iron cave lacked descent " + feetBefore + " -> " + mover.feet());
            return false;
        }

        private boolean shallowIronCavernFloor(Checkpoint checkpoint) {
            syncDescentFloorIfNeeded();
            Pos feet = mover.feet();
            if (find.best() == null || surface(feet) - feet.y() <= BURIED) {
                return false;
            }
            List<Pos> floors = vision.floors(find.low(), feet.y(), at -> nearest(lookouts(), at), TARGETS).stream()
                .filter(pos -> IronOreProspectPolicy.allowShallowIronCaveTarget(feet, pos))
                .toList();
            return shallowIronCaveProspectWalk(floors, checkpoint, feet);
        }

        private boolean move(Way way, Checkpoint checkpoint) {
            syncDescentFloorIfNeeded();
            return switch (way) {
                case CLIFF -> walkToFirst(vision.cliffs(TARGETS).stream().map(Vision.Cliff::foot).filter(inland())
                    .toList(), checkpoint);
                case PEAK -> peak(checkpoint);
                case CAVE -> cave(checkpoint);
                case CAVERN -> cavern(checkpoint);
                case DIG -> dig(checkpoint);
                case ROAM -> roam(checkpoint);
                case VISIT -> visit(checkpoint);
            };
        }

        /** To a listed structure in sight, or else one seen before. */
        private boolean visit(Checkpoint checkpoint) {
            Set<String> wanted = Set.copyOf(find.visit());
            List<Structures.Sighting> sightings = structures.inSight(wanted);
            if (sightings.isEmpty()) {
                sightings = structures.remembered(wanted, mover.feet(), REMEMBERED_WITHIN);
            }
            return walkToFirst(sightings.stream().map(Structures.Sighting::at).toList(), checkpoint);
        }

        /** A player asked for digging. Otherwise every way down is a walk through open ground. */
        private boolean digging() {
            if (controlledDescent) {
                return false;
            }
            return diamondDepth || (find.ways().contains(Way.DIG) && tunneler.armed());
        }

        /**
         * Still well above the best height after the listed moves, and a player
         * asked for digging. Another staircase, not a side tunnel.
         */
        private boolean descend(Checkpoint checkpoint) {
            if (find.best() == null || !digging()) {
                return false;
            }
            Pos feet = mover.feet();
            if (feet.y() <= find.best() + BURIED) {
                return false;
            }
            int leg = controlledDescent ? DepthDescentPolicy.STAIR_LEG : STAIRS;
            return tunneler.down(Math.max(find.best(), feet.y() - leg), leg, checkpoint);
        }

        /**
         * Down the open way in sight that gains the most depth for the walk to
         * it: a cave floor, or the bottom of a ravine or pit, but not below
         * where the thing stops showing up, and not on a shore, where the lowest
         * dry ground is only a river bank or a beach. Big caves reach the surface
         * through ravines and wide mouths, so those come first. Nothing is dug
         * unless a player asked for digging. With no mouth in sight it walks to
         * the ground whose shape is most like one: a dry notch, or bare rock on
         * a slope. That is where a cave breaks the surface even when the hole
         * itself is still over the next ridge.
         */
        private boolean cave(Checkpoint checkpoint) {
            if (shallowIron) {
                return shallowIronDescendingCave(checkpoint);
            }
            syncDescentFloorIfNeeded();
            Pos feet = mover.feet();
            if (find.best() != null && feet.y() < find.best() - CAVERN_ABOVE && digging()
                    && tunneler.up(Math.min(find.best(), feet.y() + STAIRS), STAIRS, checkpoint)) {
                return true;
            }
            if (shallowCobble && feet.y() < ShallowCobbleProspectPolicy.MIN_PROSPECT_Y) {
                return false;
            }
            if (find.best() != null && feet.y() <= find.best() + 2) {
                return false;
            }
            List<Pos> openings = new ArrayList<>(vision.shafts(feet.y() - SHAFT_DEPTH, TARGETS));
            openings.addAll(vision.caves(feet.y() - 3, TARGETS));
            openings.removeIf(inland().negate());
            openings.forEach(Prospector.this::rememberOpening);
            openings.removeIf(pos -> pos.y() < find.low());
            if (shallowCobble) {
                openings.removeIf(pos -> !ShallowCobbleProspectPolicy.allowCaveTarget(feet, pos));
            }
            if (shallowIron) {
                openings.removeIf(pos -> !IronOreProspectPolicy.allowCaveTarget(feet, pos));
            }
            if (controlledDescent) {
                openings.removeIf(pos -> !descentCaveTargetAllowed(feet.y(), pos.y()));
            }
            Comparator<Pos> down = worthTheWalk(feet, pos -> feet.y() - pos.y());
            openings.sort(down);
            List<Pos> deeper = openings.stream()
                .filter(pos -> pos.y() <= feet.y() - 4)
                .filter(pos -> !controlledDescent || !DiamondDepthProspectPolicy.preferDescendOverCave(feet, pos))
                .toList();
            if (caveProspectWalk(deeper, checkpoint) || tunnelAfterFailedCaveWalks(checkpoint)) {
                return true;
            }
            List<Pos> remembered = knownOpenings.stream()
                .filter(pos -> pos.y() >= find.low() && pos.y() <= feet.y() - 4)
                .filter(pos -> Math.hypot(pos.x() - feet.x(), pos.z() - feet.z()) <= OPENING_WITHIN)
                .sorted(down)
                .toList();
            if (caveProspectWalk(remembered, checkpoint) || tunnelAfterFailedCaveWalks(checkpoint)) {
                return true;
            }
            if (caveProspectWalk(likelyMouths(feet), checkpoint) || tunnelAfterFailedCaveWalks(checkpoint)) {
                return true;
            }
            if (!shallowCobble && find.best() != null && feet.y() > find.best() + 8 && digging()
                && tunneler.down(Math.max(find.best(), feet.y() - STAIRS), STAIRS, checkpoint)) {
                return true;
            }
            if (tunnelAfterFailedCaveWalks(checkpoint)) {
                return true;
            }
            return caveProspectWalk(openings, checkpoint);
        }

        /**
         * Places to walk to when no cave mouth is actually in sight. Only on the
         * surface: underground, the cavern move follows the cave the helper is in.
         * The best few, closest and deepest first, so a ravine across the valley
         * is not a walk to every dip along the way.
         */
        private List<Pos> likelyMouths(Pos feet) {
            if (surface(feet) - feet.y() > BURIED) {
                return List.of();
            }
            return cuts(vision.horizon(HORIZON, CUT_STEP), feet).stream()
                .filter(inland())
                .filter(pos -> pos.y() >= find.low())
                .sorted(worthTheWalk(feet, pos -> feet.y() - pos.y()))
                .limit(TARGETS)
                .toList();
        }

        /** High ground, while still on the surface. Climbing back out of a hole does not find more ore. */
        private boolean peak(Checkpoint checkpoint) {
            if (controlledDescent) {
                return false;
            }
            Pos feet = mover.feet();
            if (diamondDepth && feet.y() <= DiamondDepthProspectPolicy.DEEPSLATE_DEPTH) {
                return false;
            }
            if (surface(feet) - feet.y() > BURIED) {
                return false;
            }
            if (find.best() != null && feet.y() <= find.best() + CAVERN_ABOVE) {
                return false;
            }
            return walkToFirst(vision.peaks(feet.y() + PEAK_ABOVE, TARGETS).stream().filter(inland())
                .sorted(worthTheWalk(feet, pos -> pos.y() - feet.y())).toList(), checkpoint);
        }

        /**
         * Through the cave the helper is in, to the floor in sight furthest from
         * every place it has looked from. Only a large cave lets the eyes reach
         * far, and its far end shows the most new wall. It does not climb above
         * where it stands unless that is still close to the best height.
         */
        private boolean cavern(Checkpoint checkpoint) {
            if (shallowCobble) {
                return false;
            }
            syncDescentFloorIfNeeded();
            Pos feet = mover.feet();
            if (diamondDepth && !DiamondDepthProspectPolicy.allowCavernClimb(feet.y())) {
                return dig(checkpoint);
            }
            if (find.best() == null || surface(feet) - feet.y() <= BURIED) {
                return false;
            }
            List<Pos> lookouts = lookouts();
            int high = Math.max(feet.y(), find.best() + CAVERN_ABOVE);
            if (controlledDescent
                && Prospector.this.controlledDescentFloorY <= DepthDescentPolicy.DESCENT_UNDERGROUND_BEST_Y) {
                int floor = DepthDescentPolicy.effectiveDescentFloor(Prospector.this.controlledDescentFloorY, feet.y());
                high = Math.min(high, floor + DepthDescentPolicy.MAX_CAVE_TARGET_ABOVE_FLOOR);
            }
            List<Pos> floors = vision.floors(find.low(), high, at -> nearest(lookouts, at), TARGETS);
            if (shallowIron) {
                floors = floors.stream().filter(pos -> IronOreProspectPolicy.allowCaveTarget(feet, pos)).toList();
            }
            if (controlledDescent) {
                floors = floors.stream().filter(pos -> descentCaveTargetAllowed(feet.y(), pos.y())).toList();
            }
            if (caveProspectWalk(floors, checkpoint)) {
                return true;
            }
            return tunnelAfterFailedCaveWalks(checkpoint);
        }

        /** Stairs down to the best height, then tunnels there. Not by hand. */
        private boolean dig(Checkpoint checkpoint) {
            if (!digging()) {
                return false;
            }
            int best = find.best() != null ? find.best() : mover.feet().y();
            if (mover.feet().y() > best) {
                int leg = controlledDescent || diamondDepth ? DepthDescentPolicy.STAIR_LEG : STAIRS;
                return tunneler.down(best, leg, checkpoint);
            }
            if (movesOnRung > 0) {
                tunneler.turn();
            }
            int length = diamondDepth ? DiamondDepthProspectPolicy.TUNNEL_BLOCKS : TUNNEL;
            return tunneler.ahead(length, checkpoint);
        }

        /**
         * To the nearest ground in sight of a listed biome that is half a sight
         * from every place already looked from, so the walk shows new ground,
         * also when the helper is already in that biome. A biome listed earlier
         * goes first, however far: when several things are wanted, it is where
         * more of them live.
         */
        private boolean roam(Checkpoint checkpoint) {
            if (find.biomes().isEmpty()) {
                return false;
            }
            List<Pos> lookouts = lookouts();
            double apart = Math.pow(vision.radius() / 2.0, 2);
            Pos feet = mover.feet();
            List<Pos> patches;
            if (surfaceLogs) {
                List<Pos> inland = vision.patches().stream()
                    .filter(patch -> find.biomes().contains(patch.biome()))
                    .map(Vision.Patch::at)
                    .filter(inland())
                    .toList();
                patches = SurfaceLogProspectPolicy.selectRoamPatches(feet, inland, been, TARGETS);
            } else {
                patches = vision.patches().stream()
                    .filter(patch -> find.biomes().contains(patch.biome()))
                    .sorted(Comparator.comparingInt(patch -> find.biomes().indexOf(patch.biome())))
                    .map(Vision.Patch::at)
                    .filter(inland())
                    .filter(at -> nearest(lookouts, at) >= apart)
                    .limit(TARGETS)
                    .toList();
            }
            if (animalHunt) {
                WorldView view = vision.around();
                patches = patches.stream()
                    .filter(at -> HuntRoamLandPolicy.withinAnimalRoamReach(feet, at))
                    .filter(at -> HuntRoamLandPolicy.dryLandPatch(view, at))
                    .sorted(Comparator.comparingDouble(at -> horizontalDistSq(feet, at)))
                    .limit(TARGETS)
                    .toList();
            }
            return walkToFirst(patches, checkpoint);
        }

        private static double horizontalDistSq(Pos from, Pos to) {
            int dx = to.x() - from.x();
            int dz = to.z() - from.z();
            return dx * dx + dz * dz;
        }

        /** Every place this search has looked from, and here. */
        private List<Pos> lookouts() {
            List<Pos> places = new ArrayList<>(been);
            places.add(mover.feet());
            return places;
        }

        private boolean caveProspectWalk(List<Pos> targets, Checkpoint checkpoint) {
            if (targets.isEmpty()) {
                return false;
            }
            if (walkToFirst(targets, checkpoint)) {
                caveWalkFailures = 0;
                return true;
            }
            caveWalkFailures++;
            return false;
        }

        /**
         * When cave mouths and floors are unreachable by walking, branch a tunnel at
         * the ore band instead of pacing on ledges.
         */
        private boolean tunnelAfterFailedCaveWalks(Checkpoint checkpoint) {
            if (controlledDescent) {
                return false;
            }
            Pos feet = mover.feet();
            int depth = surface(feet) - feet.y();
            if (!Prospector.shouldTunnelAfterCaveWalkFailures(caveWalkFailures, tunneler.armed(), depth)) {
                return false;
            }
            log.info(who.get() + " cave walks failed " + caveWalkFailures + " times at " + feet + ", tunneling for "
                + what);
            caveWalkFailures = 0;
            int bestY = find.best() != null ? find.best() : feet.y();
            int low = find.low();
            if (feet.y() > bestY + 4 && tunneler.down(Math.max(low, bestY), STAIRS, checkpoint)) {
                return true;
            }
            if (!controlledDescent && feet.y() < low && tunneler.up(low, STAIRS, checkpoint)) {
                return true;
            }
            if (movesOnRung > 0) {
                tunneler.turn();
            }
            return tunneler.ahead(TUNNEL, checkpoint);
        }

        private boolean walkToFirst(List<Pos> targets, Checkpoint checkpoint) {
            syncDescentFloorIfNeeded();
            Pos feet = mover.feet();
            for (Pos target : targets) {
                if (animalHunt && !HuntRoamLandPolicy.withinAnimalRoamReach(feet, target)) {
                    abandonProspectTarget(target);
                    continue;
                }
                if (controlledDescent && !descentCaveTargetAllowed(feet.y(), target.y())) {
                    continue;
                }
                if (visited(target)) {
                    continue;
                }
                Pos start = mover.feet();
                Checkpoint bounded = surfaceLogs
                    ? WalkBudget.gatherTarget(checkpoint, target, mover::feet)
                    : shallowIron
                    ? WalkBudget.shallowIronProspect(checkpoint, target, mover::feet)
                    : controlledDescent
                    ? WalkBudget.controlledDescentProspect(checkpoint, target, mover::feet,
                    Prospector.this::touchControlledDescentFloorY)
                    : WalkBudget.prospect(checkpoint, target, mover::feet);
                try {
                    if (mover.walk(Goal.near(target, 2), bounded)
                        || mover.feet().distanceSquared(target) <= CLOSE_ENOUGH * CLOSE_ENOUGH) {
                        been.add(target);
                        return true;
                    }
                    log.info(who.get() + " prospect walk gave up on " + target);
                    abandonProspectTarget(target);
                } catch (WalkBudget.WalkStall stall) {
                    log.info(who.get() + " prospect walk stalled toward " + target + ": " + stall.getMessage());
                    abandonProspectTarget(target);
                }
            }
            return false;
        }

        private void abandonProspectTarget(Pos target) {
            Prospector.noteAbandonedProspect(been, target);
        }

        private boolean visited(Pos target) {
            return SurfaceLogProspectPolicy.alreadyTriedLookout(been, target);
        }

        private boolean descentCaveTargetAllowed(int feetY, int targetY) {
            return DepthDescentPolicy.caveWalkTargetAllowedForDescent(feetY, targetY,
                Prospector.this.controlledDescentFloorY);
        }
    }

    /**
     * Toward the compass direction with the most ground not yet looked at,
     * keeping the last heading when it is as good. On the surface that ground
     * is weighed by the land out to the horizon that way, so the walk heads
     * inland, and for a {@code deep} search toward mountains, bare rock, and
     * ground that rises and drops like a ravine. Underground that is a walk
     * along the cave; a tunnel only when a player asked for digging. When no
     * walk gets anywhere, out to the surface,
     * by stairs only if nothing else works: being shut in is never a reason to
     * stay. Not {@link Dry}: the thing may be out there, the helper just cannot
     * move, and nobody's advice changes that.
     */
    private void frontier(Checkpoint checkpoint, boolean deep, boolean waterside, boolean surfaceLogs) {
        Pos feet = mover.feet();
        int surface = surface(feet);
        boolean buried = surface - feet.y() > BURIED;
        boolean far = deep && !buried;
        int[] unseen = unseen(vision.radius() / 16 + 6,
            (dx, dz) -> seen.contains(WorldView.key((feet.x() >> 4) + dx, (feet.z() >> 4) + dz)));
        double[] land = land(buried ? List.of() : vision.horizon(HORIZON, HORIZON_STEP), feet, deep, waterside);
        double[] worth = new double[COMPASS.length];
        for (int i = 0; i < COMPASS.length; i++) {
            worth[i] = unseen[i] * land[i] + (i == heading ? 1 : 0);
        }
        boolean digging = orders.ways().contains(Way.DIG) && tunneler.armed();
        if (buried && digging) {
            tunneler.turn();
            if (tunneler.ahead(FRONTIER, checkpoint)) {
                return;
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < COMPASS.length; i++) {
            order.add(i);
        }
        order.sort((a, b) -> Double.compare(worth[b], worth[a]));
        int reach = surfaceLogs ? SurfaceLogProspectPolicy.FRONTIER : (far ? DEEP_FRONTIER : FRONTIER);
        for (int direction : order) {
            int[] step = COMPASS[direction];
            int distance = step[0] != 0 && step[1] != 0 ? (int) Math.round(reach * Math.sqrt(2)) : reach;
            if (mover.walk(Goal.away(feet, step[0], step[1], distance), checkpoint)) {
                heading = direction;
                remember();
                return;
            }
        }
        if (buried && tunneler.armed() && tunneler.up(surface, surface - feet.y(), checkpoint)) {
            remember();
            return;
        }
        for (int direction : digging ? order : List.<Integer>of()) {
            int[] step = COMPASS[direction];
            if (tunneler.toward(step[0], step[1], FRONTIER, checkpoint)) {
                heading = direction;
                remember();
                return;
            }
        }
        if (escapeOverWater(checkpoint, worth, order)) {
            remember();
            return;
        }
        throw new ActionFailed("I can't find a way out of here to new ground");
    }

    /**
     * Open water with planks or a boat: row toward the compass bearing with the
     * most unseen land instead of giving up (diamond_kit ocean spawns).
     */
    private boolean escapeOverWater(Checkpoint checkpoint, double[] worth, List<Integer> order) {
        Pos feet = mover.feet();
        if (!surroundedByWater(feet)) {
            return false;
        }
        int reach = DEEP_FRONTIER * 2;
        for (int direction : order) {
            if (worth[direction] <= 0) {
                continue;
            }
            int[] step = COMPASS[direction];
            int distance = step[0] != 0 && step[1] != 0 ? (int) Math.round(reach * Math.sqrt(2)) : reach;
            if (mover.walk(Goal.away(feet, step[0], step[1], distance), checkpoint)) {
                heading = direction;
                return true;
            }
        }
        return false;
    }

    private boolean surroundedByWater(Pos feet) {
        WorldView view = vision.around();
        if (shore(view, feet)) {
            return true;
        }
        if (!view.covers(feet.x(), feet.z())) {
            return false;
        }
        Material at = view.type(feet.x(), feet.y(), feet.z());
        Material below = view.type(feet.x(), feet.y() - 1, feet.z());
        return at == Material.WATER || below == Material.WATER;
    }

    /**
     * Water, or land a few steps from it: beaches and river banks, where a
     * walk shows mostly water. A cave well under the ground is not on a shore,
     * whatever is above it.
     */
    private static boolean shore(WorldView view, Pos at) {
        if (ground(view, at.x(), at.z()) - at.y() > BURIED) {
            return false;
        }
        for (int[] d : new int[][] {{0, 0}, {SHORE, 0}, {-SHORE, 0}, {0, SHORE}, {0, -SHORE}}) {
            int x = at.x() + d[0];
            int z = at.z() + d[1];
            if (view.covers(x, z) && view.type(x, view.highest(x, z), z) == Material.WATER) {
                return true;
            }
        }
        return false;
    }

    /** The first open block over the ground above the feet. */
    private int surface(Pos feet) {
        return ground(vision.around(), feet.x(), feet.z()) + 1;
    }

    /** Squared distance from a spot to the nearest of some places. */
    private static double nearest(List<Pos> places, Pos at) {
        return places.stream().mapToDouble(at::distanceSquared).min().orElse(Double.MAX_VALUE);
    }

    /** The top block of the ground in a column. Under a canopy of leaves and logs the helper is not buried. */
    private static int ground(WorldView view, int x, int z) {
        int y = view.highest(x, z);
        while (y > view.minY() && !earth(view.type(x, y, z))) {
            y--;
        }
        return y;
    }

    private static boolean earth(Material type) {
        return type.isSolid() && !Tag.LEAVES.isTagged(type) && !Tag.LOGS.isTagged(type);
    }

    /**
     * For each compass direction, what one unseen chunk that way is worth,
     * judged from the land out to the horizon there: the share of it that is
     * land, with mountain, a mountain biome or ground well above the feet,
     * counting {@link #MOUNTAIN_PULL} times extra for a {@code deep} search.
     * The same pull applies to bare rock and to ground that rises and falls,
     * because that is the shape a cave or a ravine cuts into the surface.
     * A {@code waterside} search counts water as land. With nothing in sight
     * that way, a chunk is worth one.
     */
    static double[] land(List<Vision.Column> horizon, Pos feet, boolean deep, boolean waterside) {
        int[] all = new int[COMPASS.length];
        int[] high = new int[COMPASS.length];
        int[] wet = new int[COMPASS.length];
        int[] rock = new int[COMPASS.length];
        int[] maxY = new int[COMPASS.length];
        int[] minY = new int[COMPASS.length];
        for (int i = 0; i < COMPASS.length; i++) {
            maxY[i] = Integer.MIN_VALUE;
            minY[i] = Integer.MAX_VALUE;
        }
        List<Vision.Column> dry = new ArrayList<>();
        List<Integer> directionOf = new ArrayList<>();
        for (Vision.Column column : horizon) {
            Pos at = column.at();
            int dx = at.x() - feet.x();
            int dz = at.z() - feet.z();
            if (dx * dx + dz * dz < HORIZON_STEP * HORIZON_STEP) {
                continue;
            }
            int direction = compass(dx, dz);
            all[direction]++;
            if (column.water()) {
                wet[direction]++;
                continue;
            }
            if (MOUNTAINS.contains(column.biome()) || at.y() >= feet.y() + MOUNTAIN_ABOVE) {
                high[direction]++;
            }
            if (column.rock()) {
                rock[direction]++;
            }
            maxY[direction] = Math.max(maxY[direction], at.y());
            minY[direction] = Math.min(minY[direction], at.y());
            dry.add(column);
            directionOf.add(direction);
        }
        int[] below = drops(dry);
        int[] notch = new int[COMPASS.length];
        for (int i = 0; i < dry.size(); i++) {
            notch[directionOf.get(i)] = Math.max(notch[directionOf.get(i)], below[i]);
        }
        double[] land = new double[COMPASS.length];
        for (int i = 0; i < COMPASS.length; i++) {
            double share = waterside ? all[i] : all[i] - wet[i];
            double shape = 0;
            if (deep && all[i] > 0 && maxY[i] >= minY[i]) {
                double relief = Math.min(1, (maxY[i] - minY[i]) / RELIEF_FULL);
                double cut = Math.min(1, notch[i] / NOTCH_FULL);
                shape = MOUNTAIN_PULL * (high[i] + rock[i] + all[i] * relief + all[i] * cut);
            }
            land[i] = all[i] == 0 ? 1 : (share + shape) / all[i];
        }
        return land;
    }

    /**
     * Dry columns that sit in a notch or on a rocky slope: the surface shape of
     * a cave mouth or a ravine, whether or not the hole itself can be seen.
     * One the helper is already standing on is left out.
     */
    static List<Pos> cuts(List<Vision.Column> horizon, Pos feet) {
        List<Vision.Column> dry = horizon.stream().filter(column -> !column.water()).toList();
        int[] drop = drops(dry);
        List<Pos> found = new ArrayList<>();
        for (int i = 0; i < dry.size(); i++) {
            Vision.Column column = dry.get(i);
            if (drop[i] < CUT_DROP && !(column.rock() && drop[i] >= ROCK_DROP)) {
                continue;
            }
            Pos at = column.at();
            if (at.distanceSquared(feet) <= BEEN_THERE * BEEN_THERE && at.y() >= feet.y() - 2) {
                continue;
            }
            found.add(at);
        }
        return found;
    }

    /** How far each dry column sits below the highest dry ground within {@link #NOTCH_REACH}. */
    private static int[] drops(List<Vision.Column> dry) {
        int[] drop = new int[dry.size()];
        for (int i = 0; i < dry.size(); i++) {
            Pos at = dry.get(i).at();
            int below = 0;
            for (int j = 0; j < dry.size(); j++) {
                if (i == j) {
                    continue;
                }
                Pos other = dry.get(j).at();
                int dx = other.x() - at.x();
                int dz = other.z() - at.z();
                if (dx * dx + dz * dz <= NOTCH_REACH * NOTCH_REACH) {
                    below = Math.max(below, other.y() - at.y());
                }
            }
            drop[i] = below;
        }
        return drop;
    }

    /**
     * Best first, trading height against the walk: each block a spot is
     * {@code gain} blocks closer to where the search wants to be counts as
     * {@link #WALK_PER_BLOCK} blocks less walking. A way down at hand beats one
     * a little deeper across the valley.
     */
    static Comparator<Pos> worthTheWalk(Pos feet, ToIntFunction<Pos> gain) {
        return Comparator.comparingDouble(
            pos -> Math.hypot(pos.x() - feet.x(), pos.z() - feet.z()) / WALK_PER_BLOCK - gain.applyAsInt(pos));
    }

    /** The {@link #COMPASS} direction nearest to an offset. */
    static int compass(int dx, int dz) {
        double turns = Math.atan2(dz, dx) / (2 * Math.PI);
        return Math.floorMod((int) Math.round(turns * COMPASS.length), COMPASS.length);
    }

    /**
     * For each compass direction, the chunks within {@code far} chunks, in the
     * eighth of the circle around that direction, whose offset was not
     * {@code seen}. Every direction counts the same area, so a diagonal is not
     * favoured for reaching further.
     */
    static int[] unseen(int far, BiPredicate<Integer, Integer> seen) {
        int[] count = new int[COMPASS.length];
        for (int dx = -far; dx <= far; dx++) {
            for (int dz = -far; dz <= far; dz++) {
                int d = dx * dx + dz * dz;
                if (d > 0 && d <= far * far && !seen.test(dx, dz)) {
                    count[compass(dx, dz)]++;
                }
            }
        }
        return count;
    }

    /** Forgets the ground looked at, for a world that was replaced. */
    public void forget() {
        seen.clear();
        visits.clear();
        knownOpenings.clear();
        heading = -1;
    }

    private void rememberOpening(Pos opening) {
        if (knownOpenings.stream().noneMatch(pos -> pos.distanceSquared(opening) <= BEEN_THERE * BEEN_THERE)) {
            knownOpenings.add(opening);
        }
    }

    /** Marks every chunk in sight as looked at. */
    private void remember() {
        Pos feet = mover.feet();
        int reach = vision.radius() >> 4;
        for (int cx = -reach; cx <= reach; cx++) {
            for (int cz = -reach; cz <= reach; cz++) {
                if (cx * cx + cz * cz <= reach * reach) {
                    seen.add(WorldView.key((feet.x() >> 4) + cx, (feet.z() >> 4) + cz));
                }
            }
        }
    }
}
