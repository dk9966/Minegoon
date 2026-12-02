package dev.minegoon.agent;

import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.knowledge.Guides;
import dev.minegoon.knowledge.Guides.Guide;
import dev.minegoon.trips.Handiwork;
import dev.minegoon.world.Layout;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Surveyor;
import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;

/**
 * Seeing what is around as things, and doing what a player's hands do to one
 * block. Most of what the model wants done in the world is these verbs in some
 * order; the guides say which order.
 */
public final class WorldTools {

    /** A double chest's worth of items, the most one put or take can move. */
    private static final int MOST = 54 * 64;
    private static final int MOST_WATCHED = 1024;
    private static final int MOST_TICKS = 200;
    private static final String AT = """
        "at": {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3,
               "description": "The block's x, y and z, as survey and scan give them"}""";

    private final Surveyor surveyor;
    private final Handiwork hands;
    private final Guides guides;

    public WorldTools(Surveyor surveyor, Handiwork hands, Guides guides) {
        this.surveyor = surveyor;
        this.hands = hands;
        this.guides = guides;
    }

    public List<Tool<Speaker>> all() {
        return List.of(survey(), scan(), goTo(), open(), put(), take(), useBlock(), placeBlock(), breakBlock(),
            watch(), guide());
    }

    private Tool<Speaker> survey() {
        return Tool.of("survey", """
            Says what is in sight within %d blocks, as things rather than blocks: each container once (a \
            double chest is one) with the item frames, signs and names that label it and what it held when \
            last opened; workstations; redstone circuits with each part's state and the box around them; \
            fields with how many plants are ripe; beds, doors, loose signs and frames; and a count of every \
            other block. Does not move the helper.""".formatted(Surveyor.RADIUS),
            (args, speaker) -> Receipt.confirmed("survey", surveyor.survey()));
    }

    private Tool<Speaker> scan() {
        return Tool.of("scan", """
            Gives the exact blocks in a box, with their states, one layer per height: the way to read a \
            circuit or a build precisely, and the same format a layout to build from uses. Blocks the helper \
            cannot see from where it stands are marked hidden. At most %d blocks along a side and %d in all.\
            """.formatted(Layout.MAX_SIDE, Layout.MAX_CELLS), """
            {"type": "object", "properties": {
              "from": {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3,
                       "description": "One corner's x, y and z"},
              "to": {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3,
                     "description": "The opposite corner's x, y and z"}
            }, "required": ["from", "to"]}""", (args, speaker) -> {
                Pos from = args.pos("from");
                Pos to = args.pos("to");
                Layout.problem(from, to).ifPresent(problem -> {
                    throw new Args.Refused(problem);
                });
                return Receipt.confirmed("scan", surveyor.scan(from, to));
            });
    }

    private Tool<Speaker> goTo() {
        return Tool.of("go_to", "Walks to within some blocks of a spot.", """
            {"type": "object", "properties": {
              %s,
              "within": {"type": "integer", "minimum": 1, "maximum": 16, "description": "How close, %d if left out"}
            }, "required": ["at"]}""".formatted(AT, (int) Handiwork.NEAR), (args, speaker) -> {
                Pos at = args.pos("at");
                int within = args.number("within", 1, 16, (int) Handiwork.NEAR);
                return Receipt.confirmed("go_to", "Now at " + hands.goTo(at, within) + ".");
            });
    }

    private Tool<Speaker> open() {
        return Tool.of("open", """
            Walks up to a chest, barrel, shulker box, hopper or the like, opens it, and says what is inside. \
            Remembered for survey.""", atOnly(), (args, speaker) -> Receipt.confirmed("open", hands.open(args.pos("at"))));
    }

    private Tool<Speaker> put() {
        return Tool.of("put", "Puts some or all of an item the helper holds into a container.", """
            {"type": "object", "properties": {
              %s,
              "item": {"type": "string", "description": "A Minecraft item id"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d, "description": "All of them if left out"}
            }, "required": ["at", "item"]}""".formatted(AT, MOST), (args, speaker) -> {
                int count = args.number("count", 1, MOST, MOST);
                Pos at = args.pos("at");
                return Receipt.confirmed("put", hands.put(at, args.item("item"), count));
            });
    }

    private Tool<Speaker> take() {
        return Tool.of("take", "Takes an item out of a container, or everything in it when no item is named.", """
            {"type": "object", "properties": {
              %s,
              "item": {"type": "string", "description": "A Minecraft item id; leave out for everything"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d, "description": "All of them if left out"}
            }, "required": ["at"]}""".formatted(AT, MOST), (args, speaker) -> {
                int count = args.number("count", 1, MOST, MOST);
                Pos at = args.pos("at");
                Material item = args.has("item") ? args.item("item") : null;
                return Receipt.confirmed("take", hands.take(at, item, count));
            });
    }

    private Tool<Speaker> useBlock() {
        return Tool.of("use_block", """
            Walks up to a block and right-clicks it, with an empty hand or holding an item: flips a lever, \
            presses a button, opens a door or gate, sets a repeater's delay, toggles a comparator, fills a \
            cauldron with a bucket, lights something with flint and steel. Says the block's state before and \
            after.""", """
            {"type": "object", "properties": {
              %s,
              "holding": {"type": "string", "description": "An item id to use on the block; leave out for an empty hand"}
            }, "required": ["at"]}""".formatted(AT), (args, speaker) -> {
                Pos at = args.pos("at");
                Material holding = args.has("holding") ? args.item("holding") : null;
                return Receipt.confirmed("use_block", hands.use(at, holding));
            });
    }

    private Tool<Speaker> placeBlock() {
        return Tool.of("place_block", """
            Places a block the helper holds into a free spot, against a solid block beside it, and says the \
            state it ended up in. With facing, it makes sure the block faces that way; the facing guide says \
            what facing means for each block.""", """
            {"type": "object", "properties": {
              "item": {"type": "string", "description": "The item to place, such as stone, torch, redstone or repeater"},
              %s,
              "facing": {"type": "string", "enum": ["north", "south", "east", "west", "up", "down"],
                         "description": "The block's facing in the game; leave out when it does not matter"}
            }, "required": ["item", "at"]}""".formatted(AT), (args, speaker) -> {
                Pos at = args.pos("at");
                BlockFace facing = args.face("facing");
                return Receipt.confirmed("place_block", hands.place(args.item("item"), at, facing));
            });
    }

    private Tool<Speaker> breakBlock() {
        return Tool.of("break_block", "Walks up to one block, breaks it with the best tool held, and picks up the drop.",
            atOnly(), (args, speaker) -> Receipt.confirmed("break_block", hands.breakAt(args.pos("at"))));
    }

    private Tool<Speaker> watch() {
        return Tool.of("watch", """
            Watches the blocks in a box tick by tick and says what changed on which tick: how a circuit \
            behaves, how long a pulse lasts, how fast a clock runs, whether a piston fires. With use, it \
            first right-clicks that block, such as a lever or button, so the watch starts from the click. \
            The helper stays where it is. At most %d blocks in the box and %d ticks (20 ticks to a second).\
            """.formatted(MOST_WATCHED, MOST_TICKS), """
            {"type": "object", "properties": {
              "from": {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3,
                       "description": "One corner's x, y and z"},
              "to": {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3,
                     "description": "The opposite corner's x, y and z"},
              "ticks": {"type": "integer", "minimum": 1, "maximum": %d, "description": "How long, 40 if left out"},
              "use": {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3,
                      "description": "A block to right-click as the watch starts"}
            }, "required": ["from", "to"]}""".formatted(MOST_TICKS), (args, speaker) -> {
                Pos from = args.pos("from");
                Pos to = args.pos("to");
                int cells = (Math.abs(from.x() - to.x()) + 1) * (Math.abs(from.y() - to.y()) + 1)
                    * (Math.abs(from.z() - to.z()) + 1);
                if (cells > MOST_WATCHED) {
                    throw new Args.Refused("that box has " + cells + " blocks; watch at most " + MOST_WATCHED);
                }
                int ticks = args.number("ticks", 1, MOST_TICKS, 40);
                Pos use = args.has("use") ? args.pos("use") : null;
                return Receipt.confirmed("watch", hands.watch(from, to, ticks, use));
            });
    }

    private Tool<Speaker> guide() {
        String topics = guides.all().stream().map(guide -> guide.topic() + " (" + guide.about() + ")")
            .collect(Collectors.joining(", "));
        String names = guides.all().stream().map(guide -> "\"" + guide.topic() + "\"")
            .collect(Collectors.joining(", "));
        return Tool.of("guide", "Reads how something is done in Minecraft. Topics: " + topics + ".", """
            {"type": "object", "properties": {
              "topic": {"type": "string", "enum": [%s]}
            }, "required": ["topic"]}""".formatted(names), (args, speaker) -> {
                String topic = args.text("topic");
                Guide guide = guides.get(topic).orElseThrow(() -> new Args.Refused("there is no guide on " + topic));
                return Receipt.confirmed("guide", guide.text());
            });
    }

    private static String atOnly() {
        return """
            {"type": "object", "properties": {
              %s
            }, "required": ["at"]}""".formatted(AT);
    }
}
