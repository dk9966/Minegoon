package dev.minegoon.world;

import dev.minegoon.MainThread;
import dev.minegoon.world.Scene.Creature;
import dev.minegoon.world.Scene.Kind;
import dev.minegoon.world.Scene.Label;
import dev.minegoon.world.Scene.Part;
import dev.minegoon.world.Scene.Tally;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Nameable;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Comparator.Mode;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Hopper;
import org.bukkit.block.data.type.Piston;
import org.bukkit.block.data.type.Repeater;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Reads what the helper sees into a {@link Scene}, and a box into a
 * {@link Layout}. Blocks come from the copy of the world on the worker thread;
 * sign text, frames and container names, which the copy does not hold, are
 * read on the server thread in one go.
 */
public final class Surveyor {

    /** Blocks this far from the eyes are surveyed: a room, a farm, a base's storage wall. */
    public static final int RADIUS = 12;
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final MainThread main;
    private final Supplier<Player> player;
    private final Vision vision;
    private final ContainerMemory memory;

    public Surveyor(MainThread main, Supplier<Player> player, Vision vision, ContainerMemory memory) {
        this.main = main;
        this.player = player;
        this.vision = vision;
        this.memory = memory;
    }

    /** Everything in sight nearby, grouped into things. Worker thread. */
    public String survey() {
        WorldView view = vision.around();
        Location eyes = main.call(() -> player.get().getEyeLocation());
        Sight.Eye eye = Sight.Eye.of(eyes);
        Pos center = Pos.of(eyes);
        List<Part> parts = new ArrayList<>();
        Map<Pos, Pos> signs = new HashMap<>();
        Map<Material, Tally> others = new EnumMap<>(Material.class);
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    Pos pos = center.offset(dx, dy, dz);
                    if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS || !seen(view, eye, pos)) {
                        continue;
                    }
                    Material type = view.type(pos.x(), pos.y(), pos.z());
                    BlockData data = view.data(pos.x(), pos.y(), pos.z());
                    switch (Scene.kind(type)) {
                        case OTHER -> others.merge(type, new Tally(1, pos), (old, one) -> new Tally(old.count() + 1,
                            nearer(center, old.nearest(), pos)));
                        case SIGN -> signs.put(pos, signedOn(pos, type, data));
                        default -> parts.add(new Part(pos, type, state(view, pos, type, data), partner(pos, data)));
                    }
                }
            }
        }
        parts.sort(Comparator.comparingDouble(part -> part.pos().distanceSquared(center)));
        List<Label> labels = new ArrayList<>();
        Map<Pos, String> names = new HashMap<>();
        List<Creature> creatures = new ArrayList<>();
        main.call(() -> {
            Player self = player.get();
            World world = self.getWorld();
            signs.forEach((pos, on) -> {
                if (pos.block(world).getState() instanceof Sign sign) {
                    String text = signText(sign);
                    labels.add(new Label(pos, on, text.isEmpty() ? "blank sign" : "sign saying \"" + text + "\""));
                }
            });
            for (Part part : parts) {
                if (Scene.kind(part.type()) == Kind.STORAGE
                        && part.pos().block(world).getState() instanceof Nameable named
                        && named.customName() != null) {
                    names.put(part.pos(), PLAIN.serialize(named.customName()));
                }
            }
            for (ItemFrame frame : world.getNearbyEntitiesByType(ItemFrame.class, eyes, RADIUS)) {
                if (self.hasLineOfSight(frame)) {
                    Pos at = Pos.of(frame.getLocation());
                    BlockFace back = frame.getAttachedFace();
                    labels.add(new Label(at, at.offset(back.getModX(), back.getModY(), back.getModZ()), frameText(frame)));
                }
            }
            world.getNearbyEntitiesByType(LivingEntity.class, eyes, RADIUS).stream()
                .filter(creature -> Creatures.creature(creature) && self.hasLineOfSight(creature))
                .sorted(Comparator.comparingDouble(creature -> creature.getLocation().distanceSquared(eyes)))
                .forEach(creature -> creatures.add(new Creature(Creatures.kind(creature), Creatures.details(creature),
                    Pos.of(creature.getLocation()))));
            return null;
        });
        String world = view.world();
        return new Scene(parts, labels, names, others, creatures).describe(pos -> memory.recall(world, pos));
    }

    /** The exact blocks in the box, with what the helper cannot see from here marked hidden. Worker thread. */
    public String scan(Pos a, Pos b) {
        WorldView view = vision.around();
        Sight.Eye eye = main.call(() -> Sight.Eye.of(player.get().getEyeLocation()));
        return Layout.describe(a, b, pos -> {
            if (!view.covers(pos.x(), pos.z())) {
                return null;
            }
            Material type = view.type(pos.x(), pos.y(), pos.z());
            if (type.isAir()) {
                return Sight.seesInto(view, eye, pos.x(), pos.y(), pos.z()) ? "air" : null;
            }
            return Sight.visible(view, eye, pos.x(), pos.y(), pos.z())
                ? view.data(pos.x(), pos.y(), pos.z()).getAsString().replace("minecraft:", "") : null;
        });
    }

    /**
     * The other half of a double chest, or null. The game joins the half
     * called left to the block clockwise of where it faces, seen from above.
     */
    public static Pos partner(Pos pos, BlockData data) {
        if (!(data instanceof Chest chest) || chest.getType() == Chest.Type.SINGLE) {
            return null;
        }
        int fx = chest.getFacing().getModX();
        int fz = chest.getFacing().getModZ();
        return chest.getType() == Chest.Type.LEFT ? pos.offset(-fz, 0, fx) : pos.offset(fz, 0, -fx);
    }

    private static boolean seen(WorldView view, Sight.Eye eye, Pos pos) {
        return view.covers(pos.x(), pos.z()) && !view.type(pos.x(), pos.y(), pos.z()).isAir()
            && Sight.open(view, pos.x(), pos.y(), pos.z()) && Sight.visible(view, eye, pos.x(), pos.y(), pos.z());
    }

    /** A block's state in words: what a player would notice and might change. */
    private static String state(WorldView view, Pos pos, Material type, BlockData data) {
        Kind kind = Scene.kind(type);
        List<String> words = new ArrayList<>();
        if (data instanceof Lightable lit) {
            words.add(lit.isLit() ? "lit" : "not lit");
        }
        if (data instanceof Powerable powered) {
            words.add(powered.isPowered() ? "on" : "off");
        }
        if (data instanceof AnaloguePowerable power) {
            words.add("power " + power.getPower());
        }
        if (data instanceof Openable door) {
            words.add(door.isOpen() ? "open" : "closed");
        }
        if (data instanceof Piston piston) {
            words.add(piston.isExtended() ? "extended" : "retracted");
        }
        if (data instanceof Repeater repeater) {
            words.add("delay " + repeater.getDelay() + (repeater.isLocked() ? ", locked" : ""));
        }
        if (data instanceof org.bukkit.block.data.type.Comparator comparator) {
            words.add(comparator.getMode() == Mode.SUBTRACT ? "subtracting" : "comparing");
        }
        if (data instanceof Hopper hopper && !hopper.isEnabled()) {
            words.add("locked");
        }
        if (data instanceof Levelled level && kind == Kind.WORKSTATION) {
            words.add("level " + level.getLevel());
        }
        if (kind == Kind.REDSTONE) {
            if (data instanceof FaceAttachable attached && attached.getAttachedFace() != FaceAttachable.AttachedFace.WALL) {
                words.add("on the " + attached.getAttachedFace().name().toLowerCase(Locale.ROOT));
            }
            if (data instanceof Directional directional) {
                words.add("facing " + directional.getFacing().name().toLowerCase(Locale.ROOT));
            }
        }
        if (data instanceof Bed bed) {
            words.add(bed.getPart() == Bed.Part.HEAD ? "head" : "foot");
        }
        if (data instanceof Door door) {
            words.add(door.getHalf() == Door.Half.TOP ? "upper" : "lower");
        }
        if (kind == Kind.CROP) {
            words.add(ripe(view, pos, type, data) ? "ripe" : "growing");
        }
        return String.join(", ", words);
    }

    /** Ready to harvest. Sugar cane is, above its bottom block, which is left to grow again. */
    private static boolean ripe(WorldView view, Pos pos, Material type, BlockData data) {
        if (type == Material.SUGAR_CANE) {
            return view.type(pos.x(), pos.y() - 1, pos.z()) == Material.SUGAR_CANE;
        }
        return !(data instanceof Ageable plant) || plant.getAge() == plant.getMaximumAge();
    }

    /** The block a sign hangs on: behind a wall sign, above a hanging one, under a standing one. */
    private static Pos signedOn(Pos pos, Material type, BlockData data) {
        if (data instanceof WallSign wall) {
            BlockFace facing = wall.getFacing();
            return pos.offset(-facing.getModX(), 0, -facing.getModZ());
        }
        return type.name().contains("HANGING") ? pos.offset(0, 1, 0) : pos.offset(0, -1, 0);
    }

    private static String signText(Sign sign) {
        return Stream.of(Side.FRONT, Side.BACK)
            .flatMap(side -> sign.getSide(side).lines().stream())
            .map(PLAIN::serialize)
            .map(String::strip)
            .filter(line -> !line.isEmpty())
            .collect(Collectors.joining(" / "));
    }

    private static String frameText(ItemFrame frame) {
        String kind = frame.getType() == EntityType.GLOW_ITEM_FRAME ? "glow item frame" : "item frame";
        ItemStack item = frame.getItem();
        if (item.getType().isAir()) {
            return "empty " + kind;
        }
        Component name = item.hasItemMeta() && item.getItemMeta().hasDisplayName() ? item.getItemMeta().displayName() : null;
        return kind + " showing " + Scene.name(item.getType()) + (name == null ? "" : " named \"" + PLAIN.serialize(name) + "\"");
    }

    private static Pos nearer(Pos center, Pos a, Pos b) {
        return a.distanceSquared(center) <= b.distanceSquared(center) ? a : b;
    }
}
