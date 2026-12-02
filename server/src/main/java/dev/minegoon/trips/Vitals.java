package dev.minegoon.trips;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

/**
 * How the helper's body is doing, judged one way for the reflexes, the trips,
 * the foreman and the model. Health only comes back while the food bar is at
 * {@link #REGENERATES_AT} or more, and fastest on a full bar, so food is what
 * health runs on: the helper eats whenever it is hurt and is never without
 * something to eat.
 *
 * @param carried food bar points in the food the helper carries and is willing to eat
 */
public record Vitals(double health, double maxHealth, int food, int carried) {

    public static final int FULL = 20;
    public static final int REGENERATES_AT = 18;
    /**
     * A full bar's worth carried. Each point of health that comes back costs
     * about one and a half food points, so this mends half a health bar once.
     */
    public static final int STOCKED = 20;
    /** Under this, one bad fall or a creeper going off can end it. */
    private static final double LOW_HEALTH = 14;

    /** Main thread. */
    public static Vitals of(Player player) {
        AttributeInstance max = player.getAttribute(Attribute.MAX_HEALTH);
        return new Vitals(player.getHealth(), max == null ? FULL : max.getValue(), player.getFoodLevel(),
            Food.carried(player));
    }

    public boolean hurt() {
        return health < maxHealth;
    }

    public boolean lowHealth() {
        return health < LOW_HEALTH;
    }

    /** Animals close by are worth a few steps aside until this holds. */
    public boolean stocked() {
        return carried >= STOCKED;
    }

    public boolean runningLow() {
        return carried < STOCKED / 2;
    }

    public boolean outOfFood() {
        return carried == 0;
    }

    /** Nothing to eat, and a bar too low for health to come back. */
    public boolean starving() {
        return outOfFood() && food < REGENERATES_AT;
    }

    /**
     * Health can come back, and half a stock is carried. A hunt stops here:
     * where animals are few, the rest of a stock is a long way off, and it fills
     * up from animals passed on the way to work.
     */
    public boolean fed() {
        return food >= REGENERATES_AT && !runningLow();
    }

    public String describe() {
        return "health %.0f/%.0f, food %d/%d, carrying %d food points".formatted(health, maxHealth, food, FULL,
            carried);
    }

    /** What needs doing about the body, most urgent first. Empty when nothing does. */
    public List<String> needs() {
        List<String> needs = new ArrayList<>();
        if (lowHealth()) {
            needs.add("health is low, so recover before anything risky");
        }
        if (starving()) {
            needs.add("out of food and health cannot come back, so get food now");
        } else if (outOfFood()) {
            needs.add("no food carried, so get some before health dips");
        } else if (runningLow()) {
            needs.add("food is running low, so get more before a long trip");
        }
        return needs;
    }
}
