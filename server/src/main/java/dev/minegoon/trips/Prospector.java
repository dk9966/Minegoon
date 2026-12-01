package dev.minegoon.trips;

import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Mover;
import dev.minegoon.knowledge.Knowledge;
import dev.minegoon.knowledge.Knowledge.Find;
import dev.minegoon.knowledge.Knowledge.Supply;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.knowledge.Lessons;
import dev.minegoon.planner.Step;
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
import java.util.function.ToIntFunction;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.EntityType;

/**
 * Takes the helper somewhere worth looking from, one move per call: the move
 * the model chose. What the knowledge and the lessons say about the thing
 * shapes each move: a cave walk does not go below where the thing stops
 * showing up, a roam goes to its biomes. The ground already looked at, the
 * places gone to look from, and the ways down seen are remembered for the
 * whole session, so a move does not walk back to where one went before.
 */
public final class Prospector {

    private static final int[][] COMPASS = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    private static final int FRONTIER = 48;
    private static final int BEEN_THERE = 8;
    /** Ending a walk this close to a place to look from is as good as getting there. */
    private static final int CLOSE_ENOUGH = 8;
    private static final int PEAK_ABOVE = 10;
    /** How far above the best height a cave is still worth walking through. */
    private static final int CAVERN_ABOVE = 16;
    /** How far a structure seen before is worth walking back to. */
    private static final int REMEMBERED_WITHIN = 1024;
    private static final int BURIED = 8;
    private static final int STAIRS = 16;
    private static final int TUNNEL = 16;
    private static final int TARGETS = 8;
    /** How far below the feet the bottom of a ravine or pit must be to count as a way down. */
    private static final int SHAFT_DEPTH = 10;
    /** How far sideways a way down seen before is worth walking back to. */
    private static final int OPENING_WITHIN = 160;
    /**
     * A search for something that is best below this height is a search for
     * a way under the ground: a big cave, a deep ravine, a cliff. Near spawn
     * the cave mouths can all be shallow, so new ground for it is further
     * away and toward mountains.
     */
    private static final int DEEP_BEST = 32;
    private static final int DEEP_FRONTIER = 96;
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

    private final Knowledge knowledge;
    private final Lessons lessons;
    private final Mover mover;
    private final Vision vision;
    private final Structures structures;
    private final Tunneler tunneler;
    private final String who;
    private final Logger log;
    private final Set<Long> seen = new HashSet<>();
    private final Map<String, List<Pos>> visits = new HashMap<>();
    /** Ways down seen by any search, so a search for something else can go back to one out of sight. */
    private final List<Pos> knownOpenings = new ArrayList<>();
    private int heading = -1;
    /** The last move ended in a tunnel at the best height, so the next dig branches off it. */
    private boolean tunnelled;

    public Prospector(Knowledge knowledge, Lessons lessons, Mover mover, Vision vision, Structures structures,
                      Tunneler tunneler, String who, Logger log) {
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
     * One move toward a better place to look for {@code names}, the game's
     * names for one thing, such as iron_ore and deepslate_iron_ore. Biomes,
     * when given, replace the known ones. Returns where the move ended, and
     * throws when it has nowhere to go from here.
     */
    public Pos explore(Way way, List<String> names, List<String> biomes, Checkpoint checkpoint) {
        String what = knowledge.canonical(names.getFirst());
        Find known = find(names);
        Search search = new Search(what, biomes.isEmpty() ? known
            : new Find(known.ways(), known.low(), known.high(), known.best(), biomes, known.visit(), known.trip()));
        remember();
        boolean moved = switch (way) {
            case CLIFF -> search.walkToFirst(vision.cliffs(TARGETS).stream().map(Vision.Cliff::foot)
                .filter(search.inland()).toList(), checkpoint);
            case PEAK -> search.peak(checkpoint);
            case CAVE -> search.cave(checkpoint);
            case CAVERN -> search.cavern(checkpoint);
            case DIG -> search.dig(checkpoint);
            case ROAM -> search.roam(checkpoint);
            case VISIT -> search.visit(checkpoint);
            case NEW_GROUND -> search.newGround(checkpoint);
        };
        if (!moved) {
            throw new ActionFailed(search.nowhere(way));
        }
        tunnelled = way == Way.DIG && mover.feet().y() <= search.best();
        remember();
        log.info(who + " exploring for " + what + ": " + way.key() + " to " + mover.feet());
        return mover.feet();
    }

    /**
     * Where a step's thing is found and how it is looked for, from the
     * knowledge and the lessons, and what to carry for that trip, in words a
     * plan can use. Null for steps made from what is held.
     */
    public String where(Step step) {
        List<String> names = subjects(step);
        if (names.isEmpty()) {
            return null;
        }
        Find find = find(names);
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
        if (!find.ways().isEmpty()) {
            parts.add("explore by " + String.join(", then ", find.ways().stream().map(Way::key).toList()));
        }
        lessons.get(knowledge.canonical(names.getFirst())).map(Lessons.Lesson::note).filter(note -> !note.isBlank())
            .ifPresent(note -> parts.add("learned: " + note));
        List<Supply> supplies = knowledge.trip(find.trip());
        if (!supplies.isEmpty()) {
            parts.add("carry for the trip: " + String.join(", ", supplies.stream()
                .map(supply -> supply.needed(amount(step)) + " " + String.join(" or ", supply.items())
                    + (supply.optional() ? " if cheap" : "") + (supply.upTop() ? " (only found up top)" : ""))
                .toList()));
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    private Find find(List<String> names) {
        return lessons.apply(knowledge.canonical(names.getFirst()), knowledge.find(names));
    }

    private static int amount(Step step) {
        return switch (step) {
            case Step.Gather gather -> gather.count();
            case Step.Hunt hunt -> hunt.count();
            default -> 1;
        };
    }

    /** What a step looks for, in the game's names. Empty for steps made from what is held. */
    public static List<String> subjects(Step step) {
        return switch (step) {
            case Step.Gather gather -> gather.blocks().stream().sorted().map(block -> block.getKey().value()).toList();
            case Step.Hunt hunt -> hunt.mobs().stream().sorted().map(Prospector::key).toList();
            case Step.Fill fill -> List.of(fill.fluid().getKey().value());
            case Step.Grow grow -> List.of(SOIL);
            case Step.Craft craft -> List.of();
            case Step.Smelt smelt -> List.of();
        };
    }

    public static String key(EntityType type) {
        return type.getKey().value();
    }

    /**
     * One move's view of the thing: what is known about it, and where earlier
     * moves for the same thing went to look from, shared with them all.
     */
    private final class Search {
        private final String what;
        private final Find find;
        private final List<Pos> been;

        private Search(String what, Find find) {
            this.what = what;
            this.find = find;
            this.been = visits.computeIfAbsent(what, key -> new ArrayList<>());
        }

        int best() {
            return find.best() != null ? find.best() : mover.feet().y();
        }

        String nowhere(Way way) {
            String thing = what.replace('_', ' ');
            return switch (way) {
                case CLIFF -> "no bare rock face in sight that I haven't looked from";
                case PEAK -> "no high ground in sight worth climbing for " + thing;
                case CAVE -> "no way down in sight toward where " + thing + " is";
                case CAVERN -> "I'm not in a cave that reaches toward where " + thing + " is";
                case DIG -> tunneler.armed() ? "every way to dig from here is blocked" : "I have no pickaxe to dig with";
                case ROAM -> find.biomes().isEmpty() ? "no biomes are known for " + thing + "; name some"
                    : "no " + String.join(" or ", find.biomes()) + " in sight that I haven't looked at";
                case VISIT -> find.visit().isEmpty() ? "no structures are known to have " + thing
                    : "no " + String.join(" or ", find.visit()) + " in sight or remembered nearby";
                case NEW_GROUND -> "I can't find a way out of here to new ground";
            };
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
        Predicate<Pos> inland() {
            if (waterside()) {
                return at -> true;
            }
            WorldView view = vision.around();
            return at -> !shore(view, at);
        }

        /** To a listed structure in sight, or else one seen before. */
        boolean visit(Checkpoint checkpoint) {
            Set<String> wanted = Set.copyOf(find.visit());
            if (wanted.isEmpty()) {
                return false;
            }
            List<Structures.Sighting> sightings = structures.inSight(wanted);
            if (sightings.isEmpty()) {
                sightings = structures.remembered(wanted, mover.feet(), REMEMBERED_WITHIN);
            }
            return walkToFirst(sightings.stream().map(Structures.Sighting::at).toList(), checkpoint);
        }

        /**
         * Down the open way in sight that gains the most depth for the walk to
         * it: a cave floor, or the bottom of a ravine or pit, but not below
         * where the thing stops showing up, and not on a shore, where the lowest
         * dry ground is only a river bank or a beach. A way down seen before,
         * now out of sight, comes next. Nothing is dug.
         */
        boolean cave(Checkpoint checkpoint) {
            Pos feet = mover.feet();
            if (find.best() != null && feet.y() <= find.best() + 2) {
                return false;
            }
            List<Pos> openings = new ArrayList<>(vision.shafts(feet.y() - SHAFT_DEPTH, TARGETS));
            openings.addAll(vision.caves(feet.y() - 3, TARGETS));
            openings.removeIf(inland().negate());
            openings.forEach(Prospector.this::rememberOpening);
            openings.removeIf(pos -> pos.y() < find.low());
            Comparator<Pos> down = worthTheWalk(feet, pos -> feet.y() - pos.y());
            openings.sort(down);
            List<Pos> deeper = openings.stream().filter(pos -> pos.y() <= feet.y() - 4).toList();
            if (walkToFirst(deeper, checkpoint)) {
                return true;
            }
            List<Pos> remembered = knownOpenings.stream()
                .filter(pos -> pos.y() >= find.low() && pos.y() <= feet.y() - 4)
                .filter(pos -> Math.hypot(pos.x() - feet.x(), pos.z() - feet.z()) <= OPENING_WITHIN)
                .sorted(down)
                .toList();
            return walkToFirst(remembered, checkpoint) || walkToFirst(openings, checkpoint);
        }

        /** High ground, while still on the surface. Climbing back out of a hole does not find more ore. */
        boolean peak(Checkpoint checkpoint) {
            Pos feet = mover.feet();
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
        boolean cavern(Checkpoint checkpoint) {
            Pos feet = mover.feet();
            if (find.best() == null || surface(feet) - feet.y() <= BURIED) {
                return false;
            }
            List<Pos> lookouts = lookouts();
            int high = Math.max(feet.y(), find.best() + CAVERN_ABOVE);
            return walkToFirst(vision.floors(find.low(), high, at -> nearest(lookouts, at), TARGETS), checkpoint);
        }

        /** Stairs down to the best height, then a tunnel there, branching off the last one. */
        boolean dig(Checkpoint checkpoint) {
            if (!tunneler.armed()) {
                return false;
            }
            if (mover.feet().y() > best()) {
                return tunneler.down(best(), STAIRS, checkpoint);
            }
            if (tunnelled) {
                tunneler.turn();
            }
            return tunneler.ahead(TUNNEL, checkpoint);
        }

        /**
         * To the nearest ground in sight of a listed biome that is half a sight
         * from every place already looked from, so the walk shows new ground,
         * also when the helper is already in that biome. A biome listed earlier
         * goes first, however far.
         */
        boolean roam(Checkpoint checkpoint) {
            if (find.biomes().isEmpty()) {
                return false;
            }
            List<Pos> lookouts = lookouts();
            double apart = Math.pow(vision.radius() / 2.0, 2);
            List<Pos> patches = vision.patches().stream()
                .filter(patch -> find.biomes().contains(patch.biome()))
                .sorted(Comparator.comparingInt(patch -> find.biomes().indexOf(patch.biome())))
                .map(Vision.Patch::at)
                .filter(inland())
                .filter(at -> nearest(lookouts, at) >= apart)
                .limit(TARGETS)
                .toList();
            return walkToFirst(patches, checkpoint);
        }

        /**
         * Toward the compass direction with the most ground not yet looked at,
         * keeping the last heading when it is as good. On the surface that
         * ground is weighed by the land out to the horizon that way, so the walk
         * heads inland, and for a deep search toward mountains, walking twice as
         * far. Underground that is a walk along the cave. When no walk gets
         * anywhere, out to the surface by stairs: being shut in is never a
         * reason to stay.
         */
        boolean newGround(Checkpoint checkpoint) {
            Pos feet = mover.feet();
            int surface = surface(feet);
            boolean buried = surface - feet.y() > BURIED;
            int[] unseen = unseen(vision.radius() / 16 + 6,
                (dx, dz) -> seen.contains(WorldView.key((feet.x() >> 4) + dx, (feet.z() >> 4) + dz)));
            double[] land = land(buried ? List.of() : vision.horizon(HORIZON, HORIZON_STEP), feet, deep(),
                waterside());
            double[] worth = new double[COMPASS.length];
            for (int i = 0; i < COMPASS.length; i++) {
                worth[i] = unseen[i] * land[i] + (i == heading ? 1 : 0);
            }
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < COMPASS.length; i++) {
                order.add(i);
            }
            order.sort((a, b) -> Double.compare(worth[b], worth[a]));
            int reach = deep() && !buried ? DEEP_FRONTIER : FRONTIER;
            for (int direction : order) {
                int[] step = COMPASS[direction];
                int distance = step[0] != 0 && step[1] != 0 ? (int) Math.round(reach * Math.sqrt(2)) : reach;
                if (mover.walk(Goal.away(feet, step[0], step[1], distance), checkpoint)) {
                    heading = direction;
                    return true;
                }
            }
            return buried && tunneler.armed() && tunneler.up(surface, surface - feet.y(), checkpoint);
        }

        /** Every place this search has looked from, and here. */
        private List<Pos> lookouts() {
            List<Pos> places = new ArrayList<>(been);
            places.add(mover.feet());
            return places;
        }

        boolean walkToFirst(List<Pos> targets, Checkpoint checkpoint) {
            for (Pos target : targets) {
                if (visited(target)) {
                    continue;
                }
                been.add(target);
                if (mover.walk(Goal.near(target, 2), checkpoint)
                    || mover.feet().distanceSquared(target) <= CLOSE_ENOUGH * CLOSE_ENOUGH) {
                    return true;
                }
            }
            return false;
        }

        private boolean visited(Pos target) {
            return been.stream().anyMatch(pos -> pos.distanceSquared(target) <= BEEN_THERE * BEEN_THERE);
        }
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
     * A {@code waterside} search counts water as land. With nothing in sight
     * that way, a chunk is worth one.
     */
    static double[] land(List<Vision.Column> horizon, Pos feet, boolean deep, boolean waterside) {
        int[] all = new int[COMPASS.length];
        int[] high = new int[COMPASS.length];
        int[] wet = new int[COMPASS.length];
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
            } else if (MOUNTAINS.contains(column.biome()) || at.y() >= feet.y() + MOUNTAIN_ABOVE) {
                high[direction]++;
            }
        }
        double[] land = new double[COMPASS.length];
        for (int i = 0; i < COMPASS.length; i++) {
            double dry = waterside ? all[i] : all[i] - wet[i];
            land[i] = all[i] == 0 ? 1 : (dry + (deep ? MOUNTAIN_PULL * high[i] : 0)) / all[i];
        }
        return land;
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
        tunnelled = false;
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
