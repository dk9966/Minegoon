package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.Body;
import dev.minegoon.actions.Checkpoint;
import dev.minegoon.actions.Pickup;
import dev.minegoon.actions.Receipt;
import dev.minegoon.agent.Steward.Decision;
import dev.minegoon.trips.Chests;
import dev.minegoon.trips.Homecoming;
import dev.minegoon.trips.Lender;
import dev.minegoon.world.Pos;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * What a decision about missing gear may do besides ask: read what the player
 * could spare, wait for them to drop something, and find, look in, and take
 * from their chests. Taking needs an answer from the player in the same
 * decision, and the model is told to take only what they agreed to.
 */
public final class GearTools {

    private static final int WORLD_EDGE = 30_000_000;
    private static final int FIND_RADIUS = 16;
    private static final int CHESTS_LISTED = 8;
    private static final int WAIT_SECONDS = 30;
    private static final double DROP_RADIUS = 6;
    private static final String SPOT = """
        "x": {"type": "integer"}, "y": {"type": "integer"}, "z": {"type": "integer"}""";

    private final Body body;
    private final Homecoming homecoming;
    private final Pickup pickup;
    private final Chests chests;
    private final Checkpoint checkpoint;

    /** {@code checkpoint} runs between moves on every walk, as on the way home: it fights and heals. */
    public GearTools(Body body, Homecoming homecoming, Pickup pickup, Chests chests, Checkpoint checkpoint) {
        this.body = body;
        this.homecoming = homecoming;
        this.pickup = pickup;
        this.chests = chests;
        this.checkpoint = checkpoint;
    }

    public List<Tool<Decision>> all() {
        return List.of(playerGear(), waitForDrop(), findChests(), lookInChest(), takeFromChest());
    }

    private Tool<Decision> playerGear() {
        return Tool.of("player_gear", """
            Says what the player carries of the gear this is about: the best of each kind, which they keep, what \
            else they carry of it, and what they likely keep in a chest.""", (args, decision) -> {
                Map<Material, Integer> theirs = body.main().call(() -> counts(owner(decision).getInventory()
                    .getContents()));
                return Receipt.confirmed("player_gear", Lender.gear(theirs, decision.proposal().gear()).stream()
                    .map(Lender.Holding::describe).collect(Collectors.joining(". ")) + ".");
            });
    }

    private Tool<Decision> waitForDrop() {
        return Tool.of("wait_for_drop", """
            Walks over to the player and picks up what they drop, until some of the gear this is about is picked \
            up or the time is over.""", """
            {"type": "object", "properties": {
              "seconds": {"type": "integer", "minimum": 5, "maximum": 60}
            }}""", (args, decision) -> {
                int seconds = args.number("seconds", 5, 60, WAIT_SECONDS);
                UUID owner = body.main().call(() -> owner(decision).getUniqueId());
                homecoming.comeTo(owner);
                Set<Lender.Kind> wanted = decision.proposal().gear();
                Map<Material, Integer> before = held();
                for (int second = 0; second < seconds && !gained(before, wanted); second++) {
                    Pos near = body.main().call(() -> Pos.of(owner(decision).getLocation()));
                    pickup.collect(near, DROP_RADIUS, checkpoint);
                    body.main().sleep(20);
                }
                String picked = gainedItems(before);
                return Receipt.confirmed("wait_for_drop", picked.isEmpty()
                    ? "Nothing was dropped in " + seconds + " seconds." : "Picked up " + picked + ".");
            });
    }

    private Tool<Decision> findChests() {
        return Tool.of("find_chests", "Lists the chests and barrels near the player, their home, the helper, or a "
            + "spot, nearest first, with where each one is.", """
            {"type": "object", "properties": {
              "near": {"type": "string", "enum": ["player", "home", "here", "spot"]},
              %s,
              "radius": {"type": "integer", "minimum": 1, "maximum": 24}
            }, "required": ["near"]}""".formatted(SPOT), (args, decision) -> {
                int radius = args.number("radius", 1, 24, FIND_RADIUS);
                Location around = body.main().call(() -> switch (args.text("near")) {
                    case "player" -> owner(decision).getLocation();
                    case "home" -> decision.proposal().task().home();
                    case "here" -> body.player().getLocation();
                    case "spot" -> spot(args).feet(body.world());
                    default -> throw new Args.Refused("near is player, home, here, or spot");
                });
                List<Pos> found = chests.find(around, radius);
                Pos center = Pos.of(around);
                return Receipt.confirmed("find_chests", found.isEmpty()
                    ? "No chests within " + radius + " blocks."
                    : "Chests at " + found.stream().limit(CHESTS_LISTED)
                        .map(chest -> chest + " (" + Math.round(Math.sqrt(center.distanceSquared(chest))) + " away)")
                        .collect(Collectors.joining(", ")) + ".");
            });
    }

    private Tool<Decision> lookInChest() {
        return Tool.of("look_in_chest", "Walks to a chest and says what is in it. Takes nothing.", """
            {"type": "object", "properties": {%s}, "required": ["x", "y", "z"]}""".formatted(SPOT),
            (args, decision) -> {
                Pos chest = spot(args);
                Map<Material, Integer> contents = chests.look(chest, checkpoint);
                return Receipt.confirmed("look_in_chest", contents.isEmpty() ? "The chest at " + chest + " is empty."
                    : "In the chest at " + chest + ": " + list(contents) + ".");
            });
    }

    private Tool<Decision> takeFromChest() {
        return Tool.of("take_from_chest", """
            Walks to a chest and takes count of one item from it. Only for what the player agreed to in their \
            answer; it is refused before they answer.""", """
            {"type": "object", "properties": {
              %s,
              "item": {"type": "string", "description": "A Minecraft item id"},
              "count": {"type": "integer", "minimum": 1, "maximum": 64}
            }, "required": ["x", "y", "z", "item", "count"]}""".formatted(SPOT), (args, decision) -> {
                if (!decision.answered()) {
                    throw new Args.Refused("ask the player first, and take only what they agree to");
                }
                Pos chest = spot(args);
                Material item = args.item("item");
                int taken = chests.take(chest, ItemSet.of(item), args.number("count", 1, 64), checkpoint);
                return taken == 0
                    ? Receipt.refused("take_from_chest", "There is no " + ItemSet.key(item) + " in that chest.")
                    : Receipt.confirmed("take_from_chest", "Took " + taken + " " + ItemSet.key(item) + ".");
            });
    }

    /** The player the work is for, in the helper's world. Main thread. */
    private Player owner(Decision decision) {
        UUID owner = decision.proposal().task().owner();
        if (owner == null) {
            throw new Args.Refused("the work is not for a player; it was asked from the console");
        }
        Player player = Bukkit.getPlayer(owner);
        if (player == null || !player.getWorld().equals(body.world())) {
            throw new Args.Refused("the player is not in this world");
        }
        return player;
    }

    private static Pos spot(Args args) {
        return new Pos(args.number("x", -WORLD_EDGE, WORLD_EDGE), args.number("y", -64, 320),
            args.number("z", -WORLD_EDGE, WORLD_EDGE));
    }

    private Map<Material, Integer> held() {
        return body.main().call(() -> counts(body.player().getInventory().getContents()));
    }

    private boolean gained(Map<Material, Integer> before, Set<Lender.Kind> wanted) {
        return held().entrySet().stream().anyMatch(item -> item.getValue() > before.getOrDefault(item.getKey(), 0)
            && Lender.kindOf(item.getKey()).filter(wanted::contains).isPresent());
    }

    private String gainedItems(Map<Material, Integer> before) {
        Map<Material, Integer> gained = new EnumMap<>(Material.class);
        held().forEach((item, count) -> {
            int more = count - before.getOrDefault(item, 0);
            if (more > 0) {
                gained.put(item, more);
            }
        });
        return list(gained);
    }

    private static Map<Material, Integer> counts(ItemStack[] stacks) {
        Map<Material, Integer> counts = new EnumMap<>(Material.class);
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.getType().isAir()) {
                counts.merge(stack.getType(), stack.getAmount(), Integer::sum);
            }
        }
        return counts;
    }

    private static String list(Map<Material, Integer> items) {
        return items.entrySet().stream().map(item -> item.getValue() + " " + ItemSet.key(item.getKey()))
            .collect(Collectors.joining(", "));
    }
}
