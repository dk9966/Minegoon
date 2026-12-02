package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread.Cancelled;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Hands;
import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.knowledge.Knowledge;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.knowledge.Lessons;
import dev.minegoon.planner.Cookbook;
import dev.minegoon.planner.Planner;
import dev.minegoon.planner.Step;
import dev.minegoon.trips.Crew;
import dev.minegoon.trips.Fighter;
import dev.minegoon.trips.Prospector;
import dev.minegoon.trips.Retreat;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;

/**
 * Everything the helper can do, as tools for the model. Each does one thing
 * and stops at the first thing it should not decide alone, saying why: none
 * left in sight, a tool about to break, hunger with nothing to eat, night in
 * the open, a full inventory. What comes next is the model's choice. Only
 * what cannot wait for a model is handled on the spot: fighting off whatever
 * attacks, healing, lava and falls.
 */
public final class HelperTools {

    /** How long dropped items stay out of the helper's reach, so it does not pick them straight back up. */
    private static final int LEFT_BEHIND_TICKS = 20 * 120;
    private static final int SIGHTED = 16;

    private static final String ITEM_AND_COUNT = """
        {"type": "object", "properties": {
          "item": {"type": "string", "description": "A Minecraft item id"},
          "count": {"type": "integer", "minimum": 1, "maximum": %d, "description": "How many more to get"}
        }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT);

    private static final String PLAYER = """
        {"type": "object", "properties": {
          "player": {"type": "string", "description": "Leave empty for the player who asked"}
        }}""";

    private final Crew crew;
    private final Planner planner;
    private final Cookbook cookbook;
    private final Knowledge knowledge;
    private final Lessons lessons;
    private final Vision vision;
    private final Senses senses;
    private final Body body;
    private final Predicate<String> knownBiome;

    public HelperTools(Crew crew, Planner planner, Cookbook cookbook, Knowledge knowledge, Lessons lessons,
                       Vision vision, Senses senses, Body body, Predicate<String> knownBiome) {
        this.crew = crew;
        this.planner = planner;
        this.cookbook = cookbook;
        this.knowledge = knowledge;
        this.lessons = lessons;
        this.vision = vision;
        this.senses = senses;
        this.body = body;
        this.knownBiome = knownBiome;
    }

    public List<Tool<Speaker>> all() {
        return List.of(senses.inventoryTool(), senses.lookAroundTool(), planPreview(),
            explore(), mine(), hunt(), farm(), fill(), make(),
            eat(), sleep(), digIn(), fight(), drop(), recoverItems(),
            comeTo(), bringBack(), give(), say(), learn());
    }

    private Tool<Speaker> planPreview() {
        return Tool.of("plan_preview", """
            Lists every step to get count more of an item from what the helper holds now, and for each thing \
            to find in the world: its height, biomes and structures, the explore moves that suit it, what was \
            learned about it, and what to carry for that trip. Mine, harvest, hunt, farm and fill steps are \
            those tools; craft and smelt steps are what make does. Does none of them.""", ITEM_AND_COUNT,
            (args, speaker) -> {
                int count = args.count("count");
                List<Step> steps = plan(args.item("item"), count);
                return Receipt.confirmed("plan_preview", IntStream.range(0, steps.size())
                    .mapToObj(i -> {
                        String where = crew.prospector().where(steps.get(i));
                        return (i + 1) + ". " + steps.get(i).describe() + (where == null ? "" : " [" + where + "]");
                    })
                    .collect(Collectors.joining("; ")) + ".");
            });
    }

    private Tool<Speaker> explore() {
        String ways = Arrays.stream(Way.values()).map(way -> "\"" + way.key() + "\"")
            .collect(Collectors.joining(", "));
        return Tool.of("explore", """
            Makes one move to a better place to look for something, then stops; mine, hunt, farm and fill work \
            on what is then in sight. cliff: to the foot of a bare rock face. peak: up high ground for a wide \
            view. cave: down a cave mouth, ravine or pit toward the thing's height, without digging. cavern: on \
            through the cave the helper is in. dig: stairs down to the thing's height, then a tunnel there; slow \
            strip mining, for when the player asked for it or open ways keep failing. roam: to a biome where the \
            thing lives. visit: to a structure that has it. new_ground: toward land not yet seen, for when \
            nothing in sight helps. plan_preview says which moves suit a thing.""", """
            {"type": "object", "properties": {
              "for": {"type": "string",
                      "description": "A block, creature or item id, such as iron_ore, cow or diamond; soil to farm"},
              "way": {"type": "string", "enum": [%s]},
              "biomes": {"type": "array", "items": {"type": "string"},
                         "description": "Biome ids for roam, in place of the known ones"}
            }, "required": ["for", "way"]}""".formatted(ways), (args, speaker) -> {
                List<String> names = subjects(args.text("for"));
                String move = args.text("way");
                Way way = Way.parse(move).orElseThrow(() -> new Args.Refused("there is no move called " + move));
                Pos at = crew.prospector().explore(way, names, biomes(args.texts("biomes")), crew.retreat());
                return Receipt.confirmed("explore", "Went by " + way.key() + " to " + at + ". " + inSight(names));
            });
    }

    private Tool<Speaker> mine() {
        return Tool.of("mine", """
            Mines blocks in sight that drop an item, and picks the drops up, until count more are held. Also \
            harvests ripe crops. It does not go looking: it stops when none are left in sight, when the tool it \
            needs is about to break (unless wear_out), when hungry with nothing to eat, when night falls on it in \
            the open without armor, or when the inventory is full.""", """
            {"type": "object", "properties": {
              "item": {"type": "string", "description": "What to end up with, such as oak_log, raw_iron or diamond"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d, "description": "How many more to get"},
              "blocks": {"type": "array", "items": {"type": "string"},
                         "description": "Only for an item no block is known to drop: the block ids that drop it"},
              "wear_out": {"type": "boolean", "description": "Keep using a tool that is about to break"}
            }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT), (args, speaker) -> {
                int count = args.count("count");
                boolean wearOut = args.flag("wear_out");
                Set<Material> named = blocks(args.texts("blocks"));
                Material item = args.item("item");
                Step.Gather step;
                if (named.isEmpty()) {
                    Cookbook.Mine way = way(item, Cookbook.Mine.class);
                    step = new Step.Gather(ItemSet.of(item), way.blocks(), count, way.ripe());
                } else {
                    step = new Step.Gather(ItemSet.of(item), named, count, false);
                }
                return collected("mine", item, count, target -> crew.gatherer().gather(step, target, wearOut));
            });
    }

    private Tool<Speaker> hunt() {
        return Tool.of("hunt", """
            Hunts creatures in sight that drop an item, such as beef or leather, and picks the drops up, until \
            count more are held. Stops when none are left in sight or they keep getting away.""", ITEM_AND_COUNT,
            (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                Step.Hunt step = new Step.Hunt(ItemSet.of(item), way(item, Cookbook.Hunt.class).mobs(), count);
                return collected("hunt", item, count, target -> crew.gatherer().hunt(step, target));
            });
    }

    private Tool<Speaker> farm() {
        return Tool.of("farm", """
            Hoes soil in sight, plants a seed the helper holds, and bone-meals it until it can be harvested, \
            until count more of the crop are held. Needs a hoe, the seed and bone meal.""", ITEM_AND_COUNT,
            (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                Cookbook.Grow way = way(item, Cookbook.Grow.class);
                Step.Grow step = new Step.Grow(ItemSet.of(item), way.seed(), way.crop(), count);
                return collected("farm", item, count, target -> crew.farmer().grow(step, target));
            });
    }

    private Tool<Speaker> fill() {
        return Tool.of("fill", """
            Fills containers the helper holds, such as buckets or glass bottles, from water or lava in sight, \
            until count more are held.""", ITEM_AND_COUNT, (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                Cookbook.Fill way = way(item, Cookbook.Fill.class);
                Step.Fill step = new Step.Fill(ItemSet.of(item), way.container(), way.fluid(), count);
                return collected("fill", item, count, target -> crew.filler().fill(step, target));
            });
    }

    private Tool<Speaker> make() {
        return Tool.of("make", """
            Crafts and smelts count more of an item from what the helper holds, making the crafting table, \
            furnace and parts on the way. When something must first be got from the world, it makes nothing and \
            says what.""", ITEM_AND_COUNT, (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                List<Step> steps = plan(item, count);
                List<String> first = steps.stream().filter(Step::inTheWorld).map(Step::describe).toList();
                if (!first.isEmpty()) {
                    return Receipt.refused("make", "Can't make " + count + " " + ItemSet.key(item)
                        + " from what I hold. First " + String.join(", ", first) + ".");
                }
                return collected("make", item, count, target -> steps.forEach(this::makeStep));
            });
    }

    private Tool<Speaker> eat() {
        return Tool.of("eat", "Eats what the helper holds until its food bar is full enough for health to come back.",
            (args, speaker) -> {
                int bites = crew.retreat().eat();
                return Receipt.confirmed("eat", bites == 0 ? "Not hungry enough to eat." : "Ate " + bites + " times.");
            });
    }

    private Tool<Speaker> sleep() {
        return Tool.of("sleep", "Places a bed the helper holds, sleeps until morning, and picks the bed back up.",
            (args, speaker) -> {
                if (!crew.sleeper().night()) {
                    return Receipt.refused("sleep", "It is day; beds only work at night.");
                }
                if (!crew.sleeper().hasBed()) {
                    return Receipt.refused("sleep", "I have no bed.");
                }
                crew.sleeper().sleep();
                return Receipt.confirmed("sleep", "Slept until morning.");
            });
    }

    private Tool<Speaker> digIn() {
        return Tool.of("dig_in", """
            Digs two blocks down, closes the hole over its head, and waits there until morning, fighting \
            whatever gets in. For a night with no bed. Only at night.""", (args, speaker) -> {
                if (!crew.sleeper().night()) {
                    return Receipt.refused("dig_in", "It is day.");
                }
                crew.sleeper().shelter(crew.retreat().ignoringHunger());
                return Receipt.confirmed("dig_in", "Waited out the night dug in.");
            });
    }

    private Tool<Speaker> fight() {
        return Tool.of("fight", """
            Fights the nearest creature of a kind in sight until it is dead. Monsters that attack are fought or \
            run from without this; use it to clear the way or when the player asked.""", """
            {"type": "object", "properties": {
              "creature": {"type": "string", "description": "An entity id, such as zombie or cow"}
            }, "required": ["creature"]}""", (args, speaker) -> {
                String name = args.text("creature");
                EntityType kind = creature(name).orElseThrow(() -> new Args.Refused("there is no creature called "
                    + name));
                List<UUID> seen = vision.creatures(Set.of(kind), creature -> true, 1);
                if (seen.isEmpty()) {
                    return Receipt.refused("fight", "No " + name + " in sight.");
                }
                Fighter.Tally tally = crew.fighter().fight(seen.getFirst());
                if (tally.won()) {
                    return Receipt.confirmed("fight", "Killed the " + name + ".");
                }
                return Receipt.refused("fight", tally.died() ? "Died fighting the " + name + "."
                    : tally.fled() ? "Backed off from the " + name + " to stay alive." : "The " + name + " got away.");
            });
    }

    private Tool<Speaker> drop() {
        return Tool.of("drop", "Throws items away to make room in a full inventory.", """
            {"type": "object", "properties": {
              "item": {"type": "string", "description": "A Minecraft item id, such as dirt or cobblestone"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d}
            }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT), (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                int dropped = body.main().call(() -> {
                    Player player = body.player();
                    int thrown = 0;
                    for (ItemStack stack : Hands.take(player, ItemSet.of(item), count)) {
                        Item left = player.getWorld().dropItem(player.getEyeLocation(), stack);
                        left.setVelocity(player.getLocation().getDirection().multiply(0.4));
                        left.setPickupDelay(LEFT_BEHIND_TICKS);
                        thrown += stack.getAmount();
                    }
                    return thrown;
                });
                return dropped == 0 ? Receipt.refused("drop", "Had no " + ItemSet.key(item) + ".")
                    : Receipt.confirmed("drop", "Dropped " + dropped + " " + ItemSet.key(item) + ".");
            });
    }

    private Tool<Speaker> recoverItems() {
        return Tool.of("recover_items", """
            Walks back to where the helper died and picks up what still lies there. Items vanish five minutes \
            after a death, and whatever killed it may still be there.""", """
            {"type": "object", "properties": {
              "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"}
            }, "required": ["x", "y", "z"]}""", (args, speaker) -> {
                Pos where = new Pos(args.number("x", -30_000_000, 30_000_000), args.number("y", -64, 320),
                    args.number("z", -30_000_000, 30_000_000));
                crew.homecoming().recover(where, crew.retreat().homeward());
                return Receipt.confirmed("recover_items", "Went back to " + where + " and picked up what was there.");
            });
    }

    private Tool<Speaker> comeTo() {
        return Tool.of("come_to", """
            Walks to a player, following them if they move. With no player, walks to the player who asked, or to \
            where they asked if they are not around.""", PLAYER, (args, speaker) -> {
                String name = args.text("player", "");
                if (name.isEmpty()) {
                    crew.homecoming().goBack(speaker.id(), speaker.location());
                } else {
                    crew.homecoming().comeTo(player(args, speaker));
                }
                return Receipt.confirmed("come_to", "Reached " + (name.isEmpty() ? speaker.name() : name) + ".");
            });
    }

    private Tool<Speaker> bringBack() {
        return Tool.of("bring_back", """
            Walks back and hands items to the player who asked, or drops them where they asked if they are not \
            around.""", ITEM_AND_COUNT, (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                int handed = crew.homecoming().deliver(speaker.id(), speaker.location(), ItemSet.of(item), count);
                return handed(handed, item, speaker.name());
            });
    }

    private Tool<Speaker> give() {
        return Tool.of("give", "Walks to a player and hands them items.", """
            {"type": "object", "properties": {
              "player": {"type": "string", "description": "Leave empty for the player who asked"},
              "item": {"type": "string", "description": "A Minecraft item id"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d}
            }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT), (args, speaker) -> {
                int count = args.count("count");
                Material item = args.item("item");
                int handed = crew.homecoming().deliver(player(args, speaker), null, ItemSet.of(item), count);
                String name = args.text("player", "");
                return handed(handed, item, name.isEmpty() ? speaker.name() : name);
            });
    }

    private Tool<Speaker> say() {
        return Tool.of("say", "Says something in chat.", """
            {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}""",
            (args, speaker) -> {
                body.helper().say(args.text("text"));
                return Receipt.confirmed("say", "Said it.");
            });
    }

    private Tool<Speaker> learn() {
        String ways = Arrays.stream(Way.values()).map(way -> "\"" + way.key() + "\"")
            .collect(Collectors.joining(", "));
        return Tool.of("learn", """
            Saves a lesson about where or how to find something. It is kept across restarts, and plan_preview \
            shows it from then on. Use it when something turned up where the plan did not expect, or a way of \
            looking kept failing. A newer lesson about the same thing replaces the old one.""", """
            {"type": "object", "properties": {
              "thing": {"type": "string", "description": "A block, creature or item id, such as iron_ore or cow"},
              "ways": {"type": "array", "items": {"type": "string", "enum": [%s]},
                       "description": "Explore moves to try first"},
              "biomes": {"type": "array", "items": {"type": "string"}, "description": "Biome ids where it is"},
              "visit": {"type": "array", "items": {"type": "string"}, "description": "Structures that have it: %s"},
              "note": {"type": "string", "description": "The lesson in one sentence"}
            }, "required": ["thing", "note"]}""".formatted(ways, String.join(", ", knowledge.structureNames())),
            (args, speaker) -> {
                String thing = knowledge.canonical(subjects(args.text("thing")).getFirst());
                List<Way> moves = new ArrayList<>();
                for (String name : args.texts("ways")) {
                    moves.add(Way.parse(name).orElseThrow(() -> new Args.Refused("there is no move called " + name)));
                }
                List<String> visit = args.texts("visit");
                visit.stream().filter(name -> !knowledge.structureNames().contains(name)).findFirst()
                    .ifPresent(name -> {
                        throw new Args.Refused("there is no structure called " + name);
                    });
                Lessons.Lesson lesson = new Lessons.Lesson(moves, biomes(args.texts("biomes")), visit,
                    args.text("note"));
                lessons.learn(thing, lesson);
                return Receipt.confirmed("learn", "Learned about " + thing.replace('_', ' ') + ".");
            });
    }

    /**
     * Runs work that gets an item until {@code count} more are held, and says
     * how many it got. Work that stopped short is a refused receipt with the
     * reason and the tally, unless it was cut short on purpose.
     */
    private Receipt collected(String tool, Material item, int count, IntConsumer work) {
        ItemSet items = ItemSet.of(item);
        int before = senses.have(items);
        RuntimeException stopped = null;
        try {
            work.accept(before + count);
        } catch (ActionFailed | Retreat.Stopped stop) {
            if (Thread.currentThread().isInterrupted()) {
                throw new Cancelled();
            }
            stopped = stop;
        }
        int after = senses.have(items);
        String tally = "Got " + Math.max(0, after - before) + " " + ItemSet.key(item) + ", holding " + after + ".";
        if (stopped == null) {
            return Receipt.confirmed(tool, tally);
        }
        boolean cutShort = stopped instanceof Retreat.Stopped stop && stop.cutShort();
        return new Receipt(tool, cutShort, "Stopped: " + stopped.getMessage() + ". " + tally);
    }

    /** The steps to {@code count} more of an item than the helper holds. */
    private List<Step> plan(Material item, int count) {
        try {
            return planner.plan(ItemSet.of(item), senses.have(ItemSet.of(item)) + count, senses.counts());
        } catch (Planner.Unplannable none) {
            throw new Args.Refused("no plan: " + none.getMessage());
        }
    }

    private void makeStep(Step step) {
        switch (step) {
            case Step.Craft craft -> crew.crafter().craft(recipes(craft), craft.output(), craft.times()).orFail();
            case Step.Smelt smelt -> crew.crafter().smelt(smelt.input(), smelt.output(), smelt.count()).orFail();
            default -> throw new ActionFailed("I can't " + step.describe() + " from what I hold");
        }
    }

    private List<Recipe> recipes(Step.Craft craft) {
        return body.main().call(() -> craft.recipes().stream()
            .map(NamespacedKey::fromString)
            .filter(Objects::nonNull)
            .map(Bukkit::getRecipe)
            .filter(Objects::nonNull)
            .toList());
    }

    /** The cheapest way of one kind to get an item, or a refusal that names the tools that do get it. */
    private <W extends Cookbook.Way> W way(Material item, Class<W> kind) {
        List<Cookbook.Way> ways = cookbook.ways(ItemSet.of(item));
        return ways.stream().filter(kind::isInstance).map(kind::cast).findFirst().orElseThrow(() -> {
            String others = ways.stream().map(HelperTools::tool).distinct().collect(Collectors.joining(" or "));
            return new Args.Refused(ways.isEmpty() ? "I know no survival way to get " + ItemSet.key(item)
                : ItemSet.key(item) + " is got with " + others);
        });
    }

    private static String tool(Cookbook.Way way) {
        return switch (way) {
            case Cookbook.Mine mine -> "mine";
            case Cookbook.Hunt hunt -> "hunt";
            case Cookbook.Grow grow -> "farm";
            case Cookbook.Fill fill -> "fill";
            case Cookbook.Craft craft -> "make";
            case Cookbook.Smelt smelt -> "make";
        };
    }

    /**
     * The game's names for what to look for to get a thing: the thing itself
     * when it is a known block or creature, otherwise what drops it, such as
     * diamond_ore and deepslate_diamond_ore for diamond.
     */
    private List<String> subjects(String name) {
        String key = name.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (key.equals(Prospector.SOIL) || knowledge.knows(key) || creature(key).isPresent()) {
            return List.of(key);
        }
        Material item = ItemSet.parse(name);
        if (item == null) {
            throw new Args.Refused("I don't know " + name + "; use a block, creature or item id");
        }
        for (Cookbook.Way way : cookbook.ways(ItemSet.of(item))) {
            Optional<Step> step = switch (way) {
                case Cookbook.Mine mine -> Optional.of(new Step.Gather(mine.output(), mine.blocks(), 1, mine.ripe()));
                case Cookbook.Hunt hunt -> Optional.of(new Step.Hunt(hunt.output(), hunt.mobs(), 1));
                case Cookbook.Fill fill -> Optional.of(new Step.Fill(fill.output(), fill.container(), fill.fluid(), 1));
                case Cookbook.Grow grow -> Optional.of(new Step.Grow(grow.output(), grow.seed(), grow.crop(), 1));
                default -> Optional.empty();
            };
            if (step.isPresent()) {
                return Prospector.subjects(step.get());
            }
        }
        if (item.isBlock()) {
            return List.of(ItemSet.key(item));
        }
        throw new Args.Refused(ItemSet.key(item) + " is not found in the world; plan_preview shows what it is made from");
    }

    /** How many of the thing are in sight now. */
    private String inSight(List<String> names) {
        Set<EntityType> creatures = names.stream().map(HelperTools::creature).flatMap(Optional::stream)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(EntityType.class)));
        Set<Material> blocks = names.stream().map(Material::matchMaterial).filter(Objects::nonNull)
            .filter(Material::isBlock).collect(Collectors.toCollection(() -> EnumSet.noneOf(Material.class)));
        int seen;
        if (!creatures.isEmpty()) {
            seen = vision.creatures(creatures, creature -> true, SIGHTED).size();
        } else if (!blocks.isEmpty()) {
            seen = vision.blocks(blocks, SIGHTED, candidate -> true).size();
        } else {
            return "";
        }
        String what = knowledge.canonical(names.getFirst()).replace('_', ' ');
        return seen == 0 ? "No " + what + " in sight." : (seen == SIGHTED ? "At least " : "") + seen + " " + what
            + " in sight.";
    }

    private static Optional<EntityType> creature(String name) {
        NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
        EntityType kind = key == null ? null : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENTITY_TYPE).get(key);
        return kind != null && kind.isAlive() ? Optional.of(kind) : Optional.empty();
    }

    private static Set<Material> blocks(List<String> names) {
        Set<Material> blocks = EnumSet.noneOf(Material.class);
        for (String name : names) {
            Material block = Material.matchMaterial(name);
            if (block == null || !block.isBlock()) {
                throw new Args.Refused("there is no block called " + name);
            }
            blocks.add(block);
        }
        return blocks;
    }

    private List<String> biomes(List<String> names) {
        names.stream().filter(knownBiome.negate()).findFirst().ifPresent(name -> {
            throw new Args.Refused("there is no biome called " + name);
        });
        return names;
    }

    private UUID player(Args args, Speaker speaker) {
        String name = args.text("player", "");
        if (!name.isEmpty()) {
            return senses.player(name).orElseThrow(() -> new Args.Refused("no player called " + name
                + " is in this world"));
        }
        if (speaker.id() == null) {
            throw new Args.Refused("the request came from the console, so name a player");
        }
        return speaker.id();
    }

    private static Receipt handed(int handed, Material item, String to) {
        return handed == 0
            ? Receipt.refused("hand over", "Had no " + ItemSet.key(item) + " to hand over.")
            : Receipt.confirmed("hand over", "Handed " + handed + " " + ItemSet.key(item) + " to " + to + ".");
    }
}
