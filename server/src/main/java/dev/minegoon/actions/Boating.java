package dev.minegoon.actions;

import static dev.minegoon.world.Traits.WATER;
import static dev.minegoon.world.Traits.has;

import dev.minegoon.ItemSet;
import dev.minegoon.spawn.FakePlayer;
import dev.minegoon.spawn.FakePlayer.Controls;
import dev.minegoon.world.Pos;
import dev.minegoon.world.Traits;
import java.util.Comparator;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Crossing water by boat: putting one on the water, getting in, steering it,
 * and getting out with the boat back in the pack. The keys work the oars, as
 * {@link FakePlayer#tick} sets up: forward pushes, strafe turns, sneak gets out.
 */
public final class Boating {

    private static final ItemSet BOATS = ItemSet.of(Tag.ITEMS_BOATS.getValues());
    private static final ItemSet AXES = ItemSet.of(Tag.ITEMS_AXES.getValues());
    /** Aimed just under the top of the water, so the line of sight meets the water before the floor. */
    private static final double SURFACE = 0.8;
    /**
     * A boat cannot be put down overlapping a body, the helper's own included:
     * this far from it clears half the body's width and half the boat's.
     */
    private static final double CLEAR = 1.1;
    /** The new boat is looked for this far round where it was put. */
    private static final double PLACED = 2;
    /** A boat further off than this cannot be hit, as a player's arm does not reach it. */
    private static final double ARM = 3;
    private static final int GET_OUT_TICKS = 10;
    /** A bare hand breaks a boat in eight full-strength hits, about forty ticks. */
    private static final int BREAK_TICKS = 100;
    private static final int PICK_UP_TICKS = 60;
    /** Swung sooner than this, a hit barely dents the boat. */
    private static final float CHARGED = 0.9f;
    /**
     * A boat let go glides on: water takes a tenth of its speed and of its turn
     * every tick, so it goes nine more times its last tick's way and its last tick's turn.
     */
    private static final double COAST = 9;
    /** A boat pointing further off its heading than this, in degrees, turns before it pushes on. */
    private static final double PUSH_CONE = 45;
    private static final double AIM = 3;

    private final Body body;
    /** The boat's heading a tick ago. Main thread. */
    private float lastYaw = Float.NaN;

    public Boating(Body body) {
        this.body = body;
    }

    public static boolean carried(Player player) {
        return Hands.count(player, BOATS) > 0;
    }

    /** The boat the helper sits in, or null. */
    public static Boat ridden(Player player) {
        return player.getVehicle() instanceof Boat boat ? boat : null;
    }

    /** The water cell the boat floats in. */
    public static Pos cell(Boat boat) {
        Pos at = Pos.of(boat.getLocation());
        return has(Traits.of(at.block(boat.getWorld()).getType()), WATER) ? at : at.offset(0, -1, 0);
    }

    /** Puts a carried boat on the water at {@code cell} and gets in. False when either fails. Worker thread. */
    public boolean board(Pos cell) {
        return body.main().call(() -> {
            Player player = body.player();
            Material boat = Hands.mostOf(player, BOATS);
            if (boat == null || !Hands.hold(player, boat)) {
                return false;
            }
            Location water = launch(player.getLocation(), cell);
            Look.at(player, water);
            if (!FakePlayer.use(player)) {
                return false;
            }
            lastYaw = Float.NaN;
            World world = player.getWorld();
            return world.getNearbyEntitiesByType(Boat.class, water, PLACED).stream()
                .filter(placed -> placed.getPassengers().isEmpty())
                .min(Comparator.comparingDouble(placed -> placed.getLocation().distanceSquared(water)))
                .map(placed -> FakePlayer.useOn(player, placed))
                .orElse(false);
        });
    }

    /**
     * Where on the water to put the boat: the centre of {@code cell}, or further
     * along the line there when the body is too close for the boat to clear it.
     */
    private static Location launch(Location feet, Pos cell) {
        double x = cell.x() + 0.5 - feet.getX();
        double z = cell.z() + 0.5 - feet.getZ();
        double off = Math.hypot(x, z);
        if (off < 1e-3) {
            Vector ahead = feet.getDirection().setY(0).normalize();
            x = ahead.getX();
            z = ahead.getZ();
            off = 1;
        }
        double scale = Math.max(off, CLEAR) / off;
        return new Location(feet.getWorld(), feet.getX() + x * scale, cell.y() + SURFACE, feet.getZ() + z * scale);
    }

    /**
     * Gets out on the side facing {@code toward}, or wherever with null, then
     * breaks the boat and picks it up. Worker thread.
     */
    public void land(Pos toward) {
        Boat left = null;
        for (int tick = 0; tick < GET_OUT_TICKS; tick++) {
            Boat boat = body.main().tick(() -> {
                Player player = body.player();
                Boat riding = ridden(player);
                if (riding != null) {
                    if (toward != null) {
                        Look.toward(player, toward.x() + 0.5, toward.z() + 0.5);
                    }
                    body.helper().drive(new Controls(0, 0, false, false, true));
                }
                return riding;
            });
            if (boat == null) {
                break;
            }
            left = boat;
        }
        if (left != null) {
            retrieve(left);
        }
    }

    private void retrieve(Boat boat) {
        body.main().run(() -> {
            Material axe = Hands.mostOf(body.player(), AXES);
            if (axe != null) {
                Hands.hold(body.player(), axe);
            }
        });
        Location wreck = boat.getLocation();
        during(BREAK_TICKS, () -> hit(body.player(), boat));
        Item dropped = body.main().call(() -> boat.isValid() ? null
            : wreck.getWorld().getNearbyEntitiesByType(Item.class, wreck, ARM).stream()
                .filter(item -> BOATS.contains(item.getItemStack().getType()))
                .min(Comparator.comparingDouble(item -> item.getLocation().distanceSquared(wreck)))
                .orElse(null));
        if (dropped != null) {
            during(PICK_UP_TICKS, () -> reach(body.player(), dropped));
        }
    }

    /** Runs {@code tick} once a tick while it returns true, for at most {@code ticks}. Worker thread. */
    private void during(int ticks, Supplier<Boolean> tick) {
        for (int i = 0; i < ticks; i++) {
            if (!body.main().tick(tick)) {
                return;
            }
        }
    }

    /** Hits the boat while it is still there and in reach. False once there is nothing more to hit. Main thread. */
    private static boolean hit(Player player, Boat boat) {
        Location centre = boat.getBoundingBox().getCenter().toLocation(boat.getWorld());
        if (!boat.isValid() || player.getEyeLocation().distance(centre) > ARM) {
            return false;
        }
        Look.at(player, centre);
        if (player.getAttackCooldown() >= CHARGED) {
            player.attack(boat);
            player.swingMainHand();
        }
        return true;
    }

    /** Heads for the item while it lies there to be picked up. Main thread. */
    private boolean reach(Player player, Item item) {
        if (!item.isValid()) {
            return false;
        }
        Location at = item.getLocation();
        Look.toward(player, at.getX(), at.getZ());
        body.helper().drive(new Controls(1, 0, player.isInWater(), false));
        return true;
    }

    /**
     * The keys that turn the boat toward {@code toward} and push it on while it
     * points roughly there. A turn is let go early enough to glide onto the
     * heading, and with {@code stop} the push is too, to glide to a rest on the cell. Main thread.
     */
    public Controls steer(Player player, Pos toward, boolean stop) {
        Boat boat = ridden(player);
        if (boat == null) {
            return Controls.STILL;
        }
        Location at = boat.getLocation();
        float yaw = at.getYaw();
        float turned = Float.isNaN(lastYaw) ? 0 : Location.normalizeYaw(yaw - lastYaw);
        lastYaw = yaw;
        double x = toward.x() + 0.5 - at.getX();
        double z = toward.z() + 0.5 - at.getZ();
        float off = Location.normalizeYaw((float) Math.toDegrees(Math.atan2(-x, z)) - yaw);
        double settles = off - COAST * turned;
        float strafe = settles < -AIM ? 1 : settles > AIM ? -1 : 0;
        Vector velocity = boat.getVelocity();
        boolean glide = stop && Math.hypot(x, z) <= COAST * Math.hypot(velocity.getX(), velocity.getZ());
        return new Controls(Math.abs(off) < PUSH_CONE && !glide ? 1 : 0, strafe, false, false);
    }
}
