package dev.minegoon.chat;

import dev.minegoon.ItemSet;
import dev.minegoon.MainThread;
import dev.minegoon.jobs.Foreman;
import dev.minegoon.jobs.Request;
import dev.minegoon.safety.Zones;
import dev.minegoon.spawn.Helper;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Location;
import org.bukkit.Material;

/**
 * Commands from chat, from a plain sentence, from the model, or from the
 * console. Answers come back as the helper's chat.
 */
public final class Commands {

    private static final int DEFAULT_RADIUS = 16;
    private static final int MAX_RADIUS = 128;
    /** Chores look at every block of their circle, so it stays the size of a farm. */
    private static final int MAX_CHORE_RADIUS = 32;
    public static final int MAX_COUNT = 64 * 9;
    private static final String HELP = "Say get 5 diamond, come, give 5 carrot, farm, feed, mobfarm, status, plan, "
        + "inventory, effects, stop, pause, resume, protect 20, allow 10, watch, chase, free, back, or rename Bob.";

    /** Who asked, and where they were standing. Console requests have no id. */
    public record Speaker(UUID id, String name, Location location) {
    }

    private final MainThread main;
    private final Helper helper;
    private final Foreman foreman;
    private final Zones zones;
    private final Watch watch;
    private final Peek peek;
    private final Effects effects;

    public Commands(MainThread main, Helper helper, Foreman foreman, Zones zones, Watch watch, Peek peek,
            Effects effects) {
        this.main = main;
        this.helper = helper;
        this.foreman = foreman;
        this.zones = zones;
        this.watch = watch;
        this.peek = peek;
        this.effects = effects;
    }

    /** A plain sentence such as "get me 5 diamonds", with no ! and no model. */
    public boolean understands(String line) {
        return Plain.read(line, helper.names(), false).isPresent();
    }

    /** A plain stop, pause, resume or come. */
    public boolean controls(String line) {
        return Plain.isControl(line, helper.names());
    }

    public void handle(Speaker speaker, String line) {
        boolean bang = line.trim().startsWith("!");
        Plain.read(line, helper.names(), bang).ifPresentOrElse(
            order -> dispatch(speaker, order),
            () -> {
                if (bang) {
                    helper.say(HELP);
                }
            });
    }

    private void dispatch(Speaker speaker, Plain.Order order) {
        switch (order.verb()) {
            case "get" -> get(speaker, order.number(), order.what());
            case "come" -> foreman.come(speaker.id());
            case "give" -> give(speaker, order.number(), order.what());
            case "farm" -> chore(speaker, order.number(), foreman::harvest);
            case "feed" -> chore(speaker, order.number(), foreman::feed);
            case "mobfarm" -> foreman.buildFarm();
            case "status" -> foreman.status().forEach(helper::say);
            case "plan" -> foreman.plan().forEach(helper::say);
            case "inventory" -> peek.open(speaker.id());
            case "effects" -> helper.say(effects.report());
            case "stop" -> foreman.stop();
            case "pause" -> foreman.pause();
            case "resume" -> foreman.resume();
            case "protect" -> protect(speaker, order.number());
            case "allow" -> allow(speaker, order.number());
            case "watch" -> watch.start(speaker.id());
            case "chase" -> watch.chase(speaker.id());
            case "free" -> watch.free(speaker.id());
            case "back" -> watch.stop(speaker.id());
            case "rename" -> rename(order.what());
            case "help" -> helper.say(HELP);
            default -> helper.say(HELP);
        }
    }

    private void get(Speaker speaker, int count, String item) {
        if (item.isBlank()) {
            helper.say("Get what? Try get 5 diamond.");
            return;
        }
        if (ItemSet.resolve(item).isEmpty()) {
            helper.say("I don't know an item called " + item + ".");
            return;
        }
        if (count < 1 || count > MAX_COUNT) {
            helper.say("I can fetch between 1 and " + MAX_COUNT + " at a time.");
            return;
        }
        foreman.get(Request.of(speaker.id(), speaker.name(), speaker.location(), item, count));
    }

    /** A chore is done around where the speaker stands, so the helper has to be in the same world. */
    private void chore(Speaker speaker, int given, BiConsumer<Location, Integer> work) {
        Location at = speaker.location();
        if (!helper.online() || !helper.player().getWorld().equals(at.getWorld())) {
            helper.say("I'm not in your world, so I can't reach that.");
            return;
        }
        work.accept(at, Math.min(radius(given), MAX_CHORE_RADIUS));
    }

    private void give(Speaker speaker, int count, String item) {
        int most = count == Plain.ALL ? Integer.MAX_VALUE : count;
        if (item.isBlank()) {
            foreman.give(speaker.id(), most);
            return;
        }
        ItemSet goals = ItemSet.resolve(item).orElse(null);
        if (goals == null) {
            helper.say("I don't know an item called " + item + ".");
            return;
        }
        foreman.give(speaker.id(), goals, most);
    }

    private void rename(String name) {
        if (name.isBlank()) {
            helper.say("Rename me to what? Try rename Bob.");
            return;
        }
        if (!Helper.NAME.matcher(name).matches()) {
            helper.say("A name has to be 3 to 16 letters, digits or underscores.");
            return;
        }
        if (!main.call(() -> helper.rename(name))) {
            helper.say("Someone here is already called " + name + ".");
            return;
        }
        helper.say("Call me " + name + " from now on.");
    }

    private void protect(Speaker speaker, int given) {
        int radius = radius(given);
        Location at = speaker.location();
        zones.add(Zones.Kind.PROTECT, at.getWorld().getName(), at.getBlockX(), at.getBlockZ(), radius, null);
        helper.say("Got it. I won't break or hunt anything within " + radius + " blocks of " + coordinates(at) + ".");
    }

    private void allow(Speaker speaker, int given) {
        foreman.current().ifPresentOrElse(task -> {
            int radius = radius(given);
            Location at = speaker.location();
            zones.add(Zones.Kind.ALLOW, at.getWorld().getName(), at.getBlockX(), at.getBlockZ(), radius, task.id());
            helper.say("Okay, for this task I may dig and hunt in the base within " + radius + " blocks of "
                + coordinates(at) + ", player-made blocks too. Protected areas still stay untouched.");
        }, () -> helper.say("Give me a task first, then allow applies to it."));
    }

    /** Zero means the speaker left the radius off, so use the default. */
    private static int radius(int given) {
        return given == 0 ? DEFAULT_RADIUS : Math.clamp(given, 1, MAX_RADIUS);
    }

    private static String coordinates(Location at) {
        return at.getBlockX() + " " + at.getBlockZ();
    }
}
