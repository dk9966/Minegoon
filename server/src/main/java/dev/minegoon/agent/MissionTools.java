package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread.Cancelled;
import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands;
import dev.minegoon.jobs.Foreman;
import dev.minegoon.jobs.Inspector;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionDepthRules;
import dev.minegoon.memory.Landmark;
import dev.minegoon.memory.Notebook;
import dev.minegoon.jobs.MissionBoard;
import dev.minegoon.jobs.Request;
import dev.minegoon.jobs.Step;
import dev.minegoon.jobs.Task;
import dev.minegoon.knowledge.Knowledge.SearchOrders;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.knowledge.RoutePlans;
import dev.minegoon.planner.Cookbook;
import dev.minegoon.planner.Planner;
import dev.minegoon.harness.HarnessMarks;
import dev.minegoon.spawn.Helper;
import dev.minegoon.trips.Builder;
import dev.minegoon.trips.CropPlot;
import dev.minegoon.trips.EntitySight;
import dev.minegoon.trips.FarmBuilder;
import dev.minegoon.trips.Fighter;
import dev.minegoon.trips.Interactor;
import dev.minegoon.trips.MobFarm;
import dev.minegoon.trips.WorldTravel;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Vision;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.EntityType;

/**
 * The tools a mission's model works with. Each wraps something the helper can
 * already do, runs it to its end on the worker thread, and reports what the
 * game shows happened.
 */
public final class MissionTools {

    static final String ASK_PLAYER = "ask_player";

    /** The moves a player can order. Visiting needs a structure, which orders do not name. */
    static final List<Way> ORDERABLE = Arrays.stream(Way.values())
        .filter(way -> way != Way.VISIT && way != Way.DIG).toList();

    private static final String ITEM_AND_COUNT = """
        {"type": "object", "properties": {
          "item": {"type": "string", "description": "A Minecraft item id"},
          "count": {"type": "integer", "minimum": 1, "maximum": %d}
        }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT);

    private static final String PLAYER = """
        {"type": "object", "properties": {
          "player": {"type": "string", "description": "Leave empty for the player who started the mission"}
        }}""";

    private static final String BLOCK_SPOT = """
        {"type": "object", "properties": {
          "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"},
          "block": {"type": "string", "description": "Block id to place, such as oak_planks or cobblestone"}
        }, "required": ["x", "y", "z", "block"]}""";

    private final Foreman foreman;
    private final RoutePlans routePlans;
    private final Foreman.Crew crew;
    private final MissionBoard missions;
    private final Inspector inspector;
    private final Vision vision;
    private final Senses senses;
    private final Helper helper;
    private final Questions questions;
    private final Reactions reactions;
    private final Predicate<String> knownBiome;
    private final Notebook notebook;
    private final WorldTravel worldTravel;
    private final Builder builder;
    private final Interactor interactor;
    private final EntitySight entities;
    private final CropPlot cropPlot;
    private final SkillProgress skillProgress;

    public MissionTools(Foreman foreman, RoutePlans routePlans, Foreman.Crew crew, MissionBoard missions,
                        Inspector inspector, Vision vision, Senses senses, Helper helper, Questions questions,
                        Reactions reactions, Predicate<String> knownBiome, Notebook notebook,
                        WorldTravel worldTravel, Builder builder, Interactor interactor, EntitySight entities,
                        CropPlot cropPlot, SkillProgress skillProgress) {
        this.foreman = foreman;
        this.routePlans = routePlans;
        this.crew = crew;
        this.missions = missions;
        this.inspector = inspector;
        this.vision = vision;
        this.senses = senses;
        this.helper = helper;
        this.questions = questions;
        this.reactions = reactions;
        this.knownBiome = knownBiome;
        this.notebook = notebook;
        this.worldTravel = worldTravel;
        this.builder = builder;
        this.interactor = interactor;
        this.entities = entities;
        this.cropPlot = cropPlot;
        this.skillProgress = skillProgress == null ? new SkillProgress() : skillProgress;
    }

    public List<Tool<Mission>> all() {
        List<Tool<Mission>> tools = new ArrayList<>(List.of(getItems(), goToDepth(), bringBack(), give(), comeTo(), recover(), sleep(),
            fight(), defendZone(), buildMobFarm(), planPreview(), buildNetherPortal(), followEnderEye(), activateEndPortal(),
            placeBlock(), bridgeGap(), fillBox(), buildHollowBox(), setupCropPlot(), useItemOnBlock(), tillSoil(),
            plantCrop(), useBucket(),
            nearbyEntities(), followEntity(), senses.lookAroundTool(), senses.inventoryTool(), senses.spawnerProfilerTool(),
            say(), askPlayer(questions, reactions, Questions.WAIT)));
        if (notebook != null) {
            tools.add(markPlace());
            tools.add(pinNote());
        }
        return tools;
    }

    private Tool<Mission> getItems() {
        String ways = ORDERABLE.stream().map(way -> "\"" + way.key() + "\"").collect(Collectors.joining(", "));
        return Tool.of("get_items", """
            Gets an item into the helper's hands: mines, crafts, smelts, farms, or hunts for it and everything it \
            needs, eating, sleeping, and fighting on the way, until it holds at least count, counting what it \
            already holds. Takes minutes. Ends done, or blocked with the reason. Does not hand anything over.""", """
            {"type": "object", "properties": {
              "item": {"type": "string", "description": "A Minecraft item id, such as oak_log or iron_ingot"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d},
              "search": {"type": "object", "description": "Only when the player said how or where to look.",
                "properties": {
                  "ways": {"type": "array", "items": {"type": "string", "enum": [%s]},
                    "description": "Moves to try first. cliff: a bare rock face. peak: high ground (toward mountains for deep trips). cave: down a cave opening. cavern: through a cave underground. roam: to the biomes. Strip or branch mining is never used for ores."},
                  "biomes": {"type": "array", "items": {"type": "string"}, "description": "Biome ids, such as plains"}
                }}
            }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT, ways), this::getItems);
    }

    private Receipt getItems(Args args, Mission mission) {
        int count = args.count("count");
        SearchOrders orders = orders(args.object("search"));
        String itemWords = args.text("item", "");
        ItemSet goals = ItemSet.resolve(itemWords)
            .orElseThrow(() -> new Args.Refused("there is no item called " + itemWords));
        int holding = inspector.have(goals);
        if (holding >= count) {
            return Receipt.confirmed("get_items", "Already holding " + holding + " " + goals.name() + ".");
        }
        if (mission.plan() != null) {
            List<ItemSet> primary = mission.plan().doneWhen().stream()
                .filter(check -> check.kind() == Mission.Check.Kind.HAVE)
                .map(check -> ItemSet.resolve(check.item()).orElse(null))
                .filter(Objects::nonNull)
                .toList();
            if (!primary.isEmpty() && primary.stream().noneMatch(goals::intersects) && !buildingSupplyAllowed(mission, goals)
                && !MissionRecipeIngredients.allowed(goals, primary, foreman.cookbook())) {
                throw new Args.Refused("the mission is for "
                    + primary.stream().map(ItemSet::name).collect(Collectors.joining(", "))
                    + ", not " + goals.name() + "; finish or amend the mission instead");
            }
        }
        String request = mission.request().toLowerCase(Locale.ROOT);
        if ((request.contains("back to spawn") || request.contains("return home"))
            && goals.members().contains(Material.DIAMOND) && holding >= count) {
            throw new Args.Refused("already holding the diamonds; use come_to to walk back to spawn, not get_items");
        }
        boolean depthMission = mission.plan() != null && mission.plan().doneWhen().stream()
            .anyMatch(check -> check.kind() == Mission.Check.Kind.Y_AT_MOST);
        if (depthOnlyMission(mission) && !travelSupply(goals)) {
            throw new Args.Refused("use go_to_depth to reach mining depth — not get_items for " + goals.name());
        }
        if (depthMission && orders.none()) {
            orders = new SearchOrders(List.of(Way.CAVE, Way.PEAK), List.of());
        }
        if (mission.plan() != null && mission.plan().doneWhen().stream()
                .anyMatch(check -> check.kind() == Mission.Check.Kind.MILESTONE
                    && check.item() != null && check.item().contains("fortress"))
            && orders.none() && !goals.members().contains(Material.BLAZE_ROD)) {
            throw new Args.Refused("finding a fortress uses spawner_profiler and walking the nether — not get_items for "
                + goals.name());
        }
        if (request.contains("stronghold") && inspector.have(ItemSet.of(Material.ENDER_EYE)) >= 4 && orders.none()
            && !goals.members().contains(Material.ENDER_EYE)) {
            throw new Args.Refused("with eyes of ender held, use follow_ender_eye — not get_items for " + goals.name());
        }
        if (inspector.have(ItemSet.of(Material.ENDER_EYE)) >= 4 && orders.none()
            && goals.members().stream().noneMatch(m -> m == Material.ENDER_EYE || m == Material.BLAZE_POWDER)
            && (request.contains("portal") || request.contains("stronghold") || request.contains("end"))) {
            throw new Args.Refused("with eyes of ender ready, use follow_ender_eye or activate_end_portal — not get_items "
                + "for " + goals.name());
        }
        if (mission.plan() != null && mission.plan().doneWhen().stream()
                .anyMatch(check -> check.kind() == Mission.Check.Kind.MILESTONE
                    && "nether_fortress".equals(check.item()))
            && !goals.members().contains(Material.BLAZE_ROD) && orders.none()) {
            throw new Args.Refused("fortress step needs spawner_profiler and walking the Nether — not get_items for "
                + goals.name());
        }
        if (depthMission && goals.members().contains(Material.DIAMOND) && orders.none()) {
            throw new Args.Refused("diamond at depth needs get_items with search cave and peak after you are deep "
                + "enough — not " + goals.name() + " from the surface");
        }
        Long carrying = mission.pending().map(Mission.Line::task).orElse(null);
        long taskId = carrying != null ? carrying : foreman.post(new Request(mission.owner(), mission.ownerName(),
            mission.home(), goals.storageKey(), count, orders, mission.id()));
        if (carrying == null) {
            missions.fetching(mission.id(), taskId);
        }
        Task task = foreman.fetchWhenReady(taskId, goals, count);
        String status = task.status().name().toLowerCase(Locale.ROOT);
        String observed = (task.reason() == null ? status : status + ": " + task.reason()) + ". Holding "
            + inspector.have(goals) + " " + goals.name() + "."
            + (task.deaths() == 0 ? "" : " Died " + task.deaths() + " times on the way.");
        return new Receipt("get_items", task.status() == Task.Status.DONE, observed);
    }

    private SearchOrders orders(Args search) {
        List<Way> ways = new ArrayList<>();
        for (String name : search.texts("ways")) {
            ways.add(Way.parse(name).filter(ORDERABLE::contains)
                .orElseThrow(() -> new Args.Refused("there is no search move called " + name)));
        }
        List<String> biomes = search.texts("biomes");
        for (String biome : biomes) {
            if (!knownBiome.test(biome)) {
                throw new Args.Refused("there is no biome called " + biome);
            }
        }
        return new SearchOrders(ways, biomes);
    }

    private Tool<Mission> goToDepth() {
        return Tool.of("go_to_depth", """
            Descends until the helper's feet are at or below a target y. Uses open cave passages downward first; \
            when a cave ends or plateaus, mines short stair legs (about 10 blocks), never long blind drops. Takes \
            minutes underground. Does not gather ore — use get_items diamond after depth is reached.""", """
            {"type": "object", "properties": {
              "y": {"type": "integer", "minimum": -64, "maximum": 320, "description": "Target maximum feet y, such as -54"}
            }, "required": ["y"]}""", (args, mission) -> {
            int targetY = args.number("y", -64, 320, -54);
            int feetY = bodyFeetY();
            if (feetY <= targetY) {
                return Receipt.confirmed("go_to_depth", "Already at feet y=" + feetY + " (target y<=" + targetY + ").");
            }
            crew.prospector().reachDepth(targetY, crew.retreat());
            feetY = bodyFeetY();
            boolean ok = feetY <= targetY;
            return new Receipt("go_to_depth", ok, ok ? "Feet now at y=" + feetY + "."
                : "Stopped at feet y=" + feetY + ", still above target y<=" + targetY + ".");
        });
    }

    private int bodyFeetY() {
        return helper.online() ? helper.player().getLocation().getBlockY() : 0;
    }

    private static boolean depthOnlyMission(Mission mission) {
        return MissionDepthRules.depthOnly(mission.plan());
    }

    /** Supplies that are fine to fetch during a depth-only mission (not ore decoys). */
    private static boolean travelSupply(ItemSet goals) {
        Set<Material> allowed = Set.of(Material.TORCH, Material.COBBLESTONE, Material.COBBLED_DEEPSLATE,
            Material.OAK_PLANKS, Material.LADDER, Material.COOKED_BEEF, Material.BREAD, Material.WATER_BUCKET);
        return goals.members().stream().allMatch(allowed::contains);
    }

    private Tool<Mission> bringBack() {
        return Tool.of("bring_back", """
            Walks back and hands items to the player who asked, or drops them where they asked if they \
            are not around.""", ITEM_AND_COUNT, (args, mission) -> {
                int count = args.count("count");
                Material item = args.item("item");
                int handed = crew.homecoming().deliver(mission.owner(), mission.home(), ItemSet.of(item), count);
                return handed(handed, item, mission.ownerName());
            });
    }

    private Tool<Mission> give() {
        return Tool.of("give", "Walks to a player and hands them items.", """
            {"type": "object", "properties": {
              "player": {"type": "string", "description": "Leave empty for the player who asked"},
              "item": {"type": "string", "description": "A Minecraft item id"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d}
            }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT), (args, mission) -> {
                int count = args.count("count");
                Material item = args.item("item");
                UUID player = player(args, mission);
                int handed = crew.homecoming().deliver(player, null, ItemSet.of(item), count);
                String name = args.text("player", "");
                return handed(handed, item, name.isEmpty() ? mission.ownerName() : name);
            });
    }

    private Tool<Mission> comeTo() {
        return Tool.of("come_to", """
            Walks to a player, following them if they move. When someone else asked, such as in a line they \
            added, name them. With no player, walks to the player who started the mission, or to where they \
            asked if they are not around.""", PLAYER, (args, mission) -> {
                String name = args.text("player", "");
                if (name.isEmpty()) {
                    crew.homecoming().goBack(mission.owner(), mission.home());
                } else {
                    crew.homecoming().comeTo(player(args, mission));
                }
                return Receipt.confirmed("come_to", "Reached " + (name.isEmpty() ? mission.ownerName() : name) + ".");
            });
    }

    private Tool<Mission> recover() {
        return Tool.of("recover", """
            Gets the body back in shape: eats, hunts wild cows, pigs, sheep or chickens first when there is \
            nothing to eat, never ones in a base, named or bred, then stays put until health is full, running from anything that comes. Takes a minute or \
            two, longer where animals are few.""", (args, mission) -> {
                crew.gatherer().forage();
                if (crew.gatherer().recoverSatisfied()) {
                    return Receipt.confirmed("recover", "Well fed enough to continue.");
                }
                return crew.retreat().mend() ? Receipt.confirmed("recover", "Fed and healed.")
                    : Receipt.refused("recover", "Health is not full yet.");
            });
    }

    private Tool<Mission> sleep() {
        return Tool.of("sleep", """
            Places a bed the helper holds and sleeps until morning. Only at night, and only with a bed; \
            get_items white_bed first if it has none.""", (args, mission) -> {
                if (!crew.sleeper().night()) {
                    return Receipt.refused("sleep", "It is day; beds only work at night.");
                }
                crew.sleeper().sleep();
                return Receipt.confirmed("sleep", "Slept until morning.");
            });
    }

    private Tool<Mission> fight() {
        return Tool.of("fight", """
            Fights the nearest creature of a kind in sight until one of them is dead. Only when the player asked \
            for it or a hunt needs it: on its own the helper runs from monsters, which keeps it alive. For hostiles \
            near the trip start use defend_zone or fight with leash_radius; never follow_entity on monsters.""", """
            {"type": "object", "properties": {
              "creature": {"type": "string", "description": "An entity id, such as zombie or cow"},
              "leash_radius": {"type": "integer", "minimum": 4, "maximum": 48,
                "description": "Stay within this many blocks of trip start while fighting (defend-zone style)"},
              "max_distance": {"type": "integer", "minimum": 4, "maximum": 48, "description": "Alias for leash_radius"}
            }, "required": ["creature"]}""", (args, mission) -> {
                String name = args.text("creature");
                NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
                EntityType kind = key == null ? null
                    : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENTITY_TYPE).get(key);
                if (kind == null || !kind.isAlive()) {
                    throw new Args.Refused("there is no creature called " + name);
                }
                if (kind == EntityType.ENDER_DRAGON && HarnessMarks.emitted("ender_dragon")) {
                    return Receipt.confirmed("fight", "The ender dragon is already dead.");
                }
                int leashRadius = args.number("leash_radius", 0, 48, 0);
                if (leashRadius == 0) {
                    leashRadius = args.number("max_distance", 0, 48, 0);
                }
                final int leash = leashRadius;
                var anchor = helper.spawnPoint();
                Predicate<org.bukkit.entity.Entity> inLeash = creature -> leash <= 0 || anchor == null
                    || anchor.getWorld() == null || !(creature instanceof org.bukkit.entity.LivingEntity living)
                    || !anchor.getWorld().equals(living.getWorld())
                    || living.getLocation().distance(anchor) <= leash;
                List<UUID> seen = kind == EntityType.ENDER_DRAGON
                    ? vision.creaturesWithin(kind, 128, inLeash, 1)
                    : vision.creatures(Set.of(kind), inLeash, 1);
                if (seen.isEmpty()) {
                    return Receipt.refused("fight", leash > 0
                        ? "No " + name + " in sight within " + leash + " blocks of trip start."
                        : "No " + name + " in sight.");
                }
                Fighter fighter = crew.fighter();
                if (leash > 0) {
                    fighter.setZoneLeash(leash);
                }
                Fighter.Tally tally;
                try {
                    tally = fighter.fight(seen.getFirst());
                    if (leash > 0) {
                        fighter.returnNearDefendAnchor(8, checkpoint());
                    }
                } finally {
                    if (leash > 0) {
                        fighter.clearZoneLeash();
                    }
                }
                if (tally.won()) {
                    return Receipt.confirmed("fight", "Killed the " + name + ".");
                }
                if (leash > 0 && fighter.zoneHostilesClear()) {
                    return Receipt.confirmed("fight", "No " + name + " left in the defended area.");
                }
                if (vision.creatures(Set.of(kind), inLeash, 1).isEmpty()) {
                    return Receipt.confirmed("fight", "The " + name + " is gone.");
                }
                return Receipt.refused("fight", tally.died() ? "Died fighting the " + name + "."
                    : tally.fled() ? "Backed off from the " + name + " to stay in the defend zone."
                        : "The " + name + " got away.");
            });
    }

    private Tool<Mission> defendZone() {
        return Tool.of("defend_zone", """
            Clears nearby hostiles while staying within a radius of where the trip started. Prefer this over \
            follow_entity on monsters or repeated fight calls when the player asked to defend an area.""", """
            {"type": "object", "properties": {
              "radius": {"type": "integer", "minimum": 6, "maximum": 32,
                "description": "Stay within this many blocks of trip start (default 16)"}
            }}""", (args, mission) -> {
                int radius = args.number("radius", 6, 32, 16);
                Fighter fighter = crew.fighter();
                fighter.setZoneLeash(radius);
                try {
                    fighter.defend();
                    fighter.returnNearDefendAnchor(Math.min(8, radius / 2 + 4), checkpoint());
                } catch (ActionFailed failed) {
                    return Receipt.refused("defend_zone", ToolFailures.message(failed));
                } finally {
                    fighter.clearZoneLeash();
                }
                return Receipt.confirmed("defend_zone", "Defended within " + radius + " blocks of trip start.");
            });
    }

    private Tool<Mission> placeBlock() {
        return Tool.of("place_block", """
            Walks into survival reach and places one block from the inventory at a spot, using normal placement \
            (not build_mob_farm or nether portal builders). Use for walls, floors, roofs, and pillars.""",
            BLOCK_SPOT, (args, mission) -> {
                Pos cell = spot(args);
                Material block = blockMaterial(args.text("block"));
                try {
                    builder.placeBlock(cell, block, checkpoint());
                    return Receipt.confirmed("place_block", "Placed " + ItemSet.key(block) + " at " + cell + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("place_block", failed.getMessage());
                }
            });
    }

    private Tool<Mission> bridgeGap() {
        return Tool.of("bridge_gap", """
            Sneak-bridges across air along one horizontal axis from where the helper stands, placing blocks on the \
            floor level ahead (east/west/north/south). Use to cross gaps when the course or terrain needs a span.""", """
            {"type": "object", "properties": {
              "axis": {"type": "string", "enum": ["east", "west", "north", "south"]},
              "length": {"type": "integer", "minimum": 1, "maximum": 16},
              "block": {"type": "string", "description": "Block id to bridge with, such as cobblestone"}
            }, "required": ["length", "block"]}""", (args, mission) -> {
                Material block = blockMaterial(args.text("block"));
                String axis = args.text("axis", "");
                int length = args.number("length", 1, 16);
                try {
                    Builder.BridgeResult result = builder.bridgeGap(axis, length, block, checkpoint());
                    skillProgress.recordBridge(result.spansOverAir());
                    return Receipt.confirmed("bridge_gap", "Bridged " + result.spansOverAir() + " blocks along "
                        + result.direction() + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("bridge_gap", ToolFailures.message(failed));
                }
            });
    }

    private Tool<Mission> fillBox() {
        return Tool.of("fill_box", """
            Fills an axis-aligned box with one block type, optional hollow shell only, placing each cell with \
            place_block rules. Use for enclosed shelters (hollow true) or solid floors.""", """
            {"type": "object", "properties": {
              "x1": {"type": "integer"}, "y1": {"type": "integer"}, "z1": {"type": "integer"},
              "x2": {"type": "integer"}, "y2": {"type": "integer"}, "z2": {"type": "integer"},
              "block": {"type": "string"},
              "hollow": {"type": "boolean"}
            }, "required": ["x1", "y1", "z1", "x2", "y2", "z2", "block"]}""", (args, mission) -> {
                Pos from = new Pos(args.number("x1", -30_000_000, 30_000_000),
                    args.number("y1", -64, 320), args.number("z1", -30_000_000, 30_000_000));
                Pos to = new Pos(args.number("x2", -30_000_000, 30_000_000),
                    args.number("y2", -64, 320), args.number("z2", -30_000_000, 30_000_000));
                boolean hollow = args.bool("hollow", false);
                Material block = blockMaterial(args.text("block"));
                try {
                    int placed = builder.fillBox(from, to, block, hollow, checkpoint());
                    if (placed == 0) {
                        return Receipt.refused("fill_box", "Placed no " + ItemSet.key(block)
                            + "; cells may be unreachable or lack a face to place against.");
                    }
                    return Receipt.confirmed("fill_box", "Placed " + placed + " " + ItemSet.key(block)
                        + (hollow ? " (hollow shell)." : "."));
                } catch (ActionFailed failed) {
                    return Receipt.refused("fill_box", failed.getMessage());
                }
            });
    }

    private Tool<Mission> useItemOnBlock() {
        return Tool.of("use_item_on_block", """
            Walks to a block and right-clicks it with an item from the inventory (hoe till, seeds on farmland, \
            flint and steel, buckets, and similar).""", """
            {"type": "object", "properties": {
              "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"},
              "item": {"type": "string"},
              "face": {"type": "string", "enum": ["up", "down", "north", "south", "east", "west"]}
            }, "required": ["x", "y", "z", "item"]}""", (args, mission) -> {
                Pos cell = spot(args);
                Material item = args.item("item");
                BlockFace face = face(args.text("face", "up"));
                try {
                    interactor.useItemOnBlock(cell, item, face, checkpoint());
                    return Receipt.confirmed("use_item_on_block", "Used " + ItemSet.key(item) + " on " + cell + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("use_item_on_block", failed.getMessage());
                }
            });
    }

    private Tool<Mission> buildHollowBox() {
        return Tool.of("build_hollow_box", """
            Builds a hollow shelter with walls, south doorway gap, and roof around where the trip started — faster and \
            more reliable than fill_box for starter shelters. Places blocks bottom-up with verified coverage.""", """
            {"type": "object", "properties": {
              "block": {"type": "string"},
              "radius": {"type": "integer", "minimum": 2, "maximum": 5},
              "height": {"type": "integer", "minimum": 2, "maximum": 5}
            }, "required": ["block"]}""", (args, mission) -> {
                Material block = blockMaterial(args.text("block"));
                int radius = args.number("radius", 2, 5, 3);
                int height = args.number("height", 2, 5, 3);
                Pos center = homeFeet(mission);
                try {
                    int placed = builder.buildHollowBox(center, radius, height, block, checkpoint());
                    skillProgress.recordHollowShelterBuilt();
                    return Receipt.confirmed("build_hollow_box", "Built hollow shelter with " + placed + " "
                        + ItemSet.key(block) + " blocks around " + center + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("build_hollow_box", ToolFailures.message(failed));
                }
            });
    }

    private Tool<Mission> setupCropPlot() {
        return Tool.of("setup_crop_plot", """
            Within a few blocks of where the trip started: place or use water, till farmland, and plant crops on each \
            plot. Prefer this over roaming for distant natural water. Refuses until every plot is moist farmland — \
            never call finish after setup_crop_plot is refused; retry until it confirms success.""", """
            {"type": "object", "properties": {
              "seed": {"type": "string", "description": "Such as wheat_seeds"},
              "plots": {"type": "integer", "minimum": 1, "maximum": 9},
              "radius": {"type": "integer", "minimum": 1, "maximum": 3}
            }, "required": ["seed"]}""", (args, mission) -> {
                Material seed = args.item("seed");
                int plots = args.number("plots", 1, 9, 4);
                int radius = args.number("radius", 1, 3, 3);
                Pos anchor = homeFeet(mission);
                try {
                    int planted = cropPlot.setup(anchor, plots, radius, seed, checkpoint());
                    skillProgress.recordCropPlot(planted);
                    return Receipt.confirmed("setup_crop_plot", "Planted " + planted + " " + ItemSet.key(seed)
                        + " within " + radius + " blocks of " + anchor + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("setup_crop_plot", ToolFailures.message(failed));
                }
            });
    }

    private Tool<Mission> tillSoil() {
        return Tool.of("till_soil", "Tills one dirt or grass block into farmland with a hoe in the inventory.", """
            {"type": "object", "properties": {
              "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"}
            }, "required": ["x", "y", "z"]}""", (args, mission) -> {
                Pos cell = spot(args);
                try {
                    interactor.tillSoil(cell, checkpoint());
                    return Receipt.confirmed("till_soil", "Tilled " + cell + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("till_soil", failed.getMessage());
                }
            });
    }

    private Tool<Mission> plantCrop() {
        return Tool.of("plant_crop", """
            Plants seeds or crop items on farmland at the block below the crop (the soil block, not the air above).""",
            """
            {"type": "object", "properties": {
              "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"},
              "seed": {"type": "string", "description": "Such as wheat_seeds, carrot, potato, beetroot_seeds"}
            }, "required": ["x", "y", "z", "seed"]}""", (args, mission) -> {
                Pos cell = spot(args);
                Material seed = args.item("seed");
                try {
                    interactor.plantCrop(cell, seed, checkpoint());
                    return Receipt.confirmed("plant_crop", "Planted " + ItemSet.key(seed) + " at " + cell + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("plant_crop", failed.getMessage());
                }
            });
    }

    private Tool<Mission> useBucket() {
        return Tool.of("use_bucket", """
            Pours a filled bucket (water_bucket or lava_bucket) onto a block, or scoops a source block with an empty \
            bucket (empty bucket becomes water_bucket). Use pour false and aim at the water source to scoop.""", """
            {"type": "object", "properties": {
              "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"},
              "pour": {"type": "boolean", "description": "True to pour, false to scoop; default true"}
            }, "required": ["x", "y", "z"]}""", (args, mission) -> {
                Pos cell = spot(args);
                boolean pour = args.bool("pour", true);
                try {
                    interactor.useBucket(cell, pour, checkpoint());
                    return Receipt.confirmed("use_bucket", pour ? "Poured at " + cell + "." : "Scooped at " + cell + ".");
                } catch (ActionFailed failed) {
                    return Receipt.refused("use_bucket", failed.getMessage());
                }
            });
    }

    private Tool<Mission> nearbyEntities() {
        return Tool.of("nearby_entities", """
            Lists entities near the helper: kind, custom name if any, short id handle, distance, and coordinates. \
            Use before follow_entity to find armor stands, players, and mobs.""", """
            {"type": "object", "properties": {
              "radius": {"type": "integer", "minimum": 4, "maximum": 48}
            }}""", (args, mission) -> {
                int radius = args.number("radius", 4, 48, 24);
                List<EntitySight.Sight> seen = entities.nearby(radius);
                String text = seen.isEmpty() ? "No entities within " + (int) radius + " blocks."
                    : seen.stream().map(EntitySight.Sight::line).collect(Collectors.joining("; ")) + ".";
                return Receipt.confirmed("nearby_entities", text);
            });
    }

    private Tool<Mission> followEntity() {
        return Tool.of("follow_entity", """
            Follows any entity (player, armor stand, …) matched by short id, custom name, or type, staying \
            within range while it moves. For escorts and moving markers, omit seconds so the follow runs continuously \
            until the mission ends — do not pass a time limit. Use nearby_entities first when unsure of the target. \
            Not for hostiles: use fight or defend_zone on monsters. Not for players you can name in come_to.""", """
            {"type": "object", "properties": {
              "entity": {"type": "string", "description": "Name, type id, or uuid prefix from nearby_entities"},
              "within": {"type": "integer", "minimum": 2, "maximum": 16},
              "seconds": {"type": "integer", "minimum": 0, "maximum": 600,
                "description": "Leave out for continuous follow; only use a positive cap when the player asked for one"}
            }, "required": ["entity"]}""", (args, mission) -> {
                String token = args.text("entity");
                int within = args.number("within", 2, 16, 8);
                int seconds = args.number("seconds", 0, 600, 0);
                UUID id = entities.resolve(token).orElseThrow(() -> new Args.Refused("no entity matches " + token));
                if (entities.isHostile(id)) {
                    throw new Args.Refused("use fight or defend_zone on hostiles, not follow_entity");
                }
                try {
                    crew.homecoming().followEntity(id, within, seconds, () -> mission.status() == Task.Status.ACTIVE,
                        checkpoint());
                    return Receipt.confirmed("follow_entity", "Followed " + token + " within " + within
                        + " blocks while the mission stayed active.");
                } catch (ActionFailed failed) {
                    return Receipt.refused("follow_entity", ToolFailures.message(failed));
                }
            });
    }

    private Tool<Mission> buildMobFarm() {
        String bill = MobFarm.bill().entrySet().stream()
            .map(entry -> entry.getValue() + " " + ItemSet.key(FarmBuilder.fetched(entry.getKey())))
            .collect(Collectors.joining(", "));
        return Tool.of("build_mob_farm", """
            Builds a mob farm on the nearest open, level ground near the helper: a cobblestone tower %d blocks \
            tall with a dark corridor on top, where monsters spawn and drop down a shaft to their death, and \
            their drops go into a chest at the foot. It only runs while a player waits by the chest. Needs %s \
            (any wooden trapdoor will do); without them it refuses with what is missing, so get_items those \
            first. Building uses them up, so no done_when should count them.""".formatted(MobFarm.HEIGHT + 4, bill),
            (args, mission) -> {
                List<String> missing = crew.farmBuilder().missing();
                if (!missing.isEmpty()) {
                    return Receipt.refused("build_mob_farm", "Missing " + String.join(", ", missing) + ".");
                }
                Pos wait = crew.farmBuilder().build();
                return Receipt.confirmed("build_mob_farm", "Built the mob farm. It runs while a player waits at "
                    + wait + ", by its chest.");
            });
    }

    private Tool<Mission> buildNetherPortal() {
        return Tool.of("build_nether_portal", """
            Builds a nether portal from obsidian in the inventory, lights it with flint and steel, and walks through \
            until the helper stands in the Nether.""", (args, mission) -> {
                try {
                    worldTravel.buildNetherPortal();
                    return Receipt.confirmed("build_nether_portal", "Standing in the Nether.");
                } catch (RuntimeException failed) {
                    return Receipt.refused("build_nether_portal", failed.getMessage());
                }
            });
    }

    private Tool<Mission> followEnderEye() {
        return Tool.of("follow_ender_eye", """
            Throws eyes of ender, walks toward where they point, picks up dropped eyes, and repeats until a stronghold \
            is recognised or the budget of eyes runs out.""", """
            {"type": "object", "properties": {
              "eyes": {"type": "integer", "minimum": 1, "maximum": 64,
                       "description": "How many throws to budget; default 12"}
            }}""", (args, mission) -> {
                int eyes = args.number("eyes", 1, 64, 12);
                try {
                    worldTravel.locateStronghold(eyes);
                    return Receipt.confirmed("follow_ender_eye", "Stronghold located.");
                } catch (RuntimeException failed) {
                    return Receipt.refused("follow_ender_eye", failed.getMessage());
                }
            });
    }

    private Tool<Mission> activateEndPortal() {
        return Tool.of("activate_end_portal", """
            Walks to the stronghold portal room, places eyes of ender in empty end portal frames, and steps into the \
            portal to reach the End.""", """
            {"type": "object", "properties": {
              "eyes": {"type": "integer", "minimum": 1, "maximum": 64, "description": "Max eyes to place; default 12"}
            }}""", (args, mission) -> {
                int eyes = args.number("eyes", 1, 64, 12);
                try {
                    worldTravel.enterEnd(eyes);
                    return Receipt.confirmed("activate_end_portal", "Standing in the End.");
                } catch (RuntimeException failed) {
                    return Receipt.refused("activate_end_portal", failed.getMessage());
                }
            });
    }

    private Tool<Mission> planPreview() {
        return Tool.of("plan_preview", """
            Shows every step get_items would take for an item from what the helper holds now, and for each \
            thing it has to find, where that is and how it is looked for. Does none of them.""", ITEM_AND_COUNT,
            (args, mission) -> {
                int count = args.count("count");
                String itemWords = args.text("item", "");
                if (ItemSet.resolve(itemWords).isEmpty()) {
                    throw new Args.Refused("unknown item " + itemWords);
                }
                try {
                    List<Step> steps = foreman.preview(itemWords, count);
                    String preview = IntStream.range(0, steps.size())
                        .mapToObj(i -> {
                            String where = crew.prospector().where(steps.get(i));
                            return (i + 1) + ". " + steps.get(i).describe() + (where == null ? "" : " [" + where + "]");
                        })
                        .collect(Collectors.joining("; ")) + ".";
                    ItemSet goals = ItemSet.resolve(itemWords).orElseThrow();
                    String request = mission.request().toLowerCase(Locale.ROOT);
                    Optional<RoutePlans.Route> route = request.contains("back to spawn") || request.contains("return home")
                        ? routePlans.byId("diamond_return") : routePlans.forGoal(goals, count);
                    return Receipt.confirmed("plan_preview", preview + route.map(RoutePlans.Route::previewSuffix)
                        .orElse(""));
                } catch (Planner.Unplannable none) {
                    return Receipt.refused("plan_preview", "No plan: " + none.getMessage() + ".");
                }
            });
    }

    private Tool<Mission> markPlace() {
        return Tool.of("mark_place", """
            Saves the helper's current spot under a name, so it can be found later from anywhere in this world.""",
            """
            {"type": "object", "properties": {
              "name": {"type": "string", "description": "A short name, such as camp, iron_cave, or home_portal"},
              "kind": {"type": "string", "enum": ["base", "camp", "portal", "village", "resource", "structure", "other"],
                       "description": "What kind of place this is"},
              "note": {"type": "string", "description": "Optional detail, such as iron on the east wall"}
            }, "required": ["name"]}""", (args, mission) -> {
                if (!helper.online()) {
                    throw new Args.Refused("not in the world");
                }
                var player = helper.player();
                var world = player.getWorld();
                Landmark.Kind kind = Landmark.Kind.parse(args.text("kind", "other"));
                String name = args.text("name");
                notebook.remember(new Landmark(name, kind, world.getName(), player.getX(), player.getY(),
                    player.getZ(), args.text("note", ""), "agent", System.currentTimeMillis()));
                return Receipt.confirmed("mark_place", "Saved " + name + ".");
            });
    }

    private Tool<Mission> pinNote() {
        return Tool.of("pin_note", """
            Adds a short note that stays in every briefing until the mission ends, for facts the helper must not forget.""",
            """
            {"type": "object", "properties": {
              "text": {"type": "string", "description": "One or two sentences"}
            }, "required": ["text"]}""", (args, mission) -> {
                notebook.pin(args.text("text"));
                return Receipt.confirmed("pin_note", "Pinned.");
            });
    }

    private Tool<Mission> say() {
        return Tool.of("say", "Says something in chat. Keep it short; the helper reports most things itself.", """
            {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}""",
            (args, mission) -> {
                String text = args.text("text");
                if (text.contains(HarnessMarks.CHECK_PREFIX)) {
                    throw new Args.Refused("harness checks are emitted by the server, not the say tool");
                }
                helper.say(text);
                return Receipt.confirmed("say", "Said it.");
            });
    }

    /** Waits on the worker thread, so the helper stands still until the answer, the wait running out, or a stop. */
    static Tool<Mission> askPlayer(Questions questions, Reactions reactions, Duration wait) {
        return Tool.of(ASK_PLAYER, """
            Asks the player who gave the request a few questions with options each, and waits for the answer, \
            standing still. Only for a choice that changes the plan, that the request does not settle, and that \
            a wrong guess would waste a long trip on.""", Questions.SCHEMA, (args, mission) -> {
                List<Questions.Question> asked = Questions.read(args);
                if (mission.owner() == null) {
                    throw new Args.Refused("the request came from the console, so nobody can answer; decide yourself");
                }
                CompletableFuture<String> answer = questions.ask(mission.owner(), asked);
                try {
                    String said = answer.get(wait.toMillis(), TimeUnit.MILLISECONDS);
                    String reacted = reactions.answered(Questions.list(asked), mission.ownerName(), said);
                    return Receipt.confirmed(ASK_PLAYER, mission.ownerName() + " answered: " + said
                        + (reacted.isEmpty() ? "" : "\nYou said back: " + reacted));
                } catch (TimeoutException silent) {
                    return Receipt.confirmed(ASK_PLAYER, "No answer in time; go with your best judgment.");
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new Cancelled();
                } catch (CancellationException | ExecutionException dropped) {
                    return Receipt.refused(ASK_PLAYER, "The questions were dropped before an answer came.");
                } finally {
                    answer.cancel(false);
                }
            });
    }

    private static Pos homeFeet(Mission mission) {
        return new Pos((int) Math.floor(mission.homeX()), (int) Math.floor(mission.homeY()),
            (int) Math.floor(mission.homeZ()));
    }

    private static Pos spot(Args args) {
        return new Pos(args.number("x", -30_000_000, 30_000_000), args.number("y", -64, 320),
            args.number("z", -30_000_000, 30_000_000));
    }

    private static Material blockMaterial(String id) {
        Material block = Material.matchMaterial(id);
        if (block == null || !block.isBlock()) {
            throw new Args.Refused("there is no placeable block called " + id);
        }
        return block;
    }

    private static BlockFace face(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "down" -> BlockFace.DOWN;
            case "north" -> BlockFace.NORTH;
            case "south" -> BlockFace.SOUTH;
            case "east" -> BlockFace.EAST;
            case "west" -> BlockFace.WEST;
            default -> BlockFace.UP;
        };
    }

    private dev.minegoon.actions.Checkpoint checkpoint() {
        return crew.retreat()::check;
    }

    private UUID player(Args args, Mission mission) {
        String name = args.text("player", "");
        if (!name.isEmpty()) {
            return senses.player(name).orElseThrow(() -> new Args.Refused("no player called " + name
                + " is in this world"));
        }
        if (mission.owner() == null) {
            throw new Args.Refused("the request came from the console, so name a player");
        }
        return mission.owner();
    }

    private static boolean buildingSupplyAllowed(Mission mission, ItemSet goals) {
        if (goals.members().stream().noneMatch(org.bukkit.Tag.PLANKS::isTagged)
            && !goals.members().contains(Material.OAK_LOG)) {
            return false;
        }
        String request = mission.request() == null ? "" : mission.request().toLowerCase(Locale.ROOT);
        return request.contains("shelter") || request.contains("plank") || request.contains("build")
            || request.contains("enclosed") || request.contains("hollow") || request.contains("bridge")
            || request.contains("crop") || request.contains("farmland");
    }

    private static Receipt handed(int handed, Material item, String to) {
        String dest = recipientLabel(to);
        return handed == 0
            ? Receipt.refused("hand over", "Had no " + ItemSet.key(item) + " to hand over.")
            : Receipt.confirmed("hand over", "Handed " + handed + " " + ItemSet.key(item) + " to " + dest + ".");
    }

    private static String recipientLabel(String to) {
        if (to == null || to.isBlank()) {
            return "you";
        }
        String lower = to.toLowerCase(Locale.ROOT);
        if (lower.equals("rcon") || lower.equals("console") || lower.startsWith("rcon@")) {
            return "you";
        }
        return to;
    }
}
