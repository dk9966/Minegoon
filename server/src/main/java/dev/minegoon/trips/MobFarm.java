package dev.minegoon.trips;

import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A mob farm with no water and no redstone, as a fixed blueprint and the order
 * to build it in. High up is a dark one-wide corridor, the only floor for mobs
 * to spawn on near whoever waits at the farm. An open trapdoor over the hole in
 * its middle is floor to a mob's pathfinding, so mobs crossing it drop down a
 * chute. The fall kills them, and their drops land in a hopper that fills a
 * chest at the foot.
 *
 * <p>Positions are relative to the hopper, at ground level. The corridor runs
 * east to west and the chest is north of the hopper.
 */
public final class MobFarm {

    /** Height of the corridor floor. The fall deals this less three in damage, and 26 kills a witch. */
    public static final int HEIGHT = 29;
    /** Cells in each arm of the corridor. */
    public static final int ARM = 10;
    /**
     * Where a player waits for the farm to run. Mobs spawn only 24 blocks or
     * more from every player, and stop wandering once no player has been within
     * 32 blocks for a few seconds, so every corridor cell is within that band.
     */
    public static final Pos WAIT = new Pos(0, 0, -2);

    /**
     * What goes in a cell, with its block state in the game's syntax. An open
     * trapdoor facing north has its panel along the south edge, out of the way
     * of a mob walking down the middle of the corridor, and the hopper feeds
     * the chest to its north.
     */
    public enum Part {
        COBBLESTONE(""), TRAPDOOR("[facing=north,open=true]"), HOPPER("[facing=north]"), CHEST("[facing=north]");

        private final String state;

        Part(String state) {
            this.state = state;
        }

        public String state() {
            return state;
        }
    }

    /** One thing the builder does, standing where the stages before it left it. */
    public sealed interface Stage {
    }

    public record Place(Pos cell, Part part) implements Stage {
    }

    /** Jumps and puts a throwaway block underfoot. */
    public record Climb() implements Stage {
    }

    /** A step to a neighbouring cell at the same height. */
    public record Walk(Pos feet) implements Stage {
    }

    /** Digs out the block underfoot and drops onto the one below. */
    public record Drop() implements Stage {
    }

    private static final Stage CLIMB = new Climb();
    private static final Stage DROP = new Drop();

    /** Ground the farm stands on: under the shaft, and under the cells the builder leaves by. */
    public static final List<Pos> GROUND = ground();
    public static final List<Stage> STAGES = Collections.unmodifiableList(stages());
    /** Every cell the farm fills or the builder passes through, which must be open before it starts. */
    public static final Set<Pos> SPACE = Collections.unmodifiableSet(space());

    private MobFarm() {
    }

    /** What the build spends. Climbing spends throwaway blocks that only a pickaxe gets back, so they count. */
    public static Map<Part, Integer> bill() {
        Map<Part, Integer> bill = new EnumMap<>(Part.class);
        for (Stage stage : STAGES) {
            switch (stage) {
                case Place place -> bill.merge(place.part(), 1, Integer::sum);
                case Climb climb -> bill.merge(Part.COBBLESTONE, 1, Integer::sum);
                case Walk walk -> { }
                case Drop drop -> { }
            }
        }
        return bill;
    }

    /**
     * Up the inside of the shaft, laying its wall a ring at a time, then out
     * along each arm laying the corridor ahead, back down the shaft taking the
     * pillar with it, and out through the gap at the foot, which the chest closes.
     */
    private static List<Stage> stages() {
        List<Stage> stages = new ArrayList<>();
        ring(stages, 0);
        ring(stages, 1);
        for (int y = 2; y < HEIGHT; y++) {
            stages.add(CLIMB);
            ring(stages, y);
        }
        stages.add(CLIMB);
        place(stages, Part.COBBLESTONE, new Pos(-1, HEIGHT, 0), new Pos(1, HEIGHT, 0),
            new Pos(0, HEIGHT, -1), new Pos(0, HEIGHT, 1));
        stages.add(CLIMB);
        for (int x : new int[] {0, -1, 1}) {
            place(stages, Part.COBBLESTONE, new Pos(x, HEIGHT + 1, -1), new Pos(x, HEIGHT + 1, 1));
        }
        stages.add(CLIMB);
        for (int x : new int[] {0, -1, 1}) {
            place(stages, Part.COBBLESTONE, new Pos(x, HEIGHT + 2, -1), new Pos(x, HEIGHT + 2, 1),
                new Pos(x, HEIGHT + 3, -1), new Pos(x, HEIGHT + 3, 1), new Pos(x, HEIGHT + 3, 0));
        }
        for (int side : new int[] {1, -1}) {
            for (int k = 1; k <= ARM; k++) {
                stages.add(new Walk(new Pos(side * k, HEIGHT + 1, 0)));
                section(stages, side * (k + 1), k == ARM);
            }
            for (int k = ARM - 1; k >= 0; k--) {
                stages.add(new Walk(new Pos(side * k, HEIGHT + 1, 0)));
            }
        }
        for (int drop = 0; drop < 3; drop++) {
            stages.add(DROP);
        }
        place(stages, Part.TRAPDOOR, new Pos(0, HEIGHT, 0));
        for (int feet = HEIGHT - 2; feet > 0; feet--) {
            stages.add(DROP);
        }
        stages.add(new Walk(new Pos(0, 0, -1)));
        stages.add(new Walk(WAIT));
        place(stages, Part.HOPPER, new Pos(0, 0, 0));
        place(stages, Part.CHEST, new Pos(0, 0, -1));
        place(stages, Part.TRAPDOOR, new Pos(0, 1, -1));
        return stages;
    }

    /** The shaft wall at one height, corners first so each block has a neighbour to go against. */
    private static void ring(List<Stage> stages, int y) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                boolean shaft = x == 0 && z == 0;
                boolean gap = x == 0 && z == -1 && y <= 1;
                if (!shaft && !gap) {
                    place(stages, Part.COBBLESTONE, new Pos(x, y, z));
                }
            }
        }
    }

    /** The corridor one cell along: floor, walls, and roof, or the wall closing the end. */
    private static void section(List<Stage> stages, int x, boolean end) {
        place(stages, Part.COBBLESTONE, new Pos(x, HEIGHT, 0));
        if (end) {
            place(stages, Part.COBBLESTONE, new Pos(x, HEIGHT + 1, 0), new Pos(x, HEIGHT + 2, 0));
            return;
        }
        place(stages, Part.COBBLESTONE, new Pos(x, HEIGHT + 1, -1), new Pos(x, HEIGHT + 1, 1),
            new Pos(x, HEIGHT + 2, -1), new Pos(x, HEIGHT + 2, 1),
            new Pos(x, HEIGHT + 3, -1), new Pos(x, HEIGHT + 3, 1), new Pos(x, HEIGHT + 3, 0));
    }

    private static void place(List<Stage> stages, Part part, Pos... cells) {
        for (Pos cell : cells) {
            stages.add(new Place(cell, part));
        }
    }

    private static List<Pos> ground() {
        List<Pos> ground = new ArrayList<>();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                ground.add(new Pos(x, -1, z));
            }
        }
        ground.add(WAIT.offset(0, -1, 0));
        return List.copyOf(ground);
    }

    private static Set<Pos> space() {
        Set<Pos> space = new LinkedHashSet<>();
        Pos feet = new Pos(0, 0, 0);
        space.add(feet);
        space.add(feet.offset(0, 1, 0));
        for (Stage stage : STAGES) {
            switch (stage) {
                case Place place -> space.add(place.cell());
                case Climb climb -> feet = feet.offset(0, 1, 0);
                case Walk walk -> feet = walk.feet();
                case Drop drop -> feet = feet.offset(0, -1, 0);
            }
            space.add(feet);
            space.add(feet.offset(0, 1, 0));
        }
        return space;
    }
}
