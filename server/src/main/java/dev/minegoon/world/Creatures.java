package dev.minegoon.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Villager;

/** A creature in words: what it is and what a player would notice about it. Main thread. */
public final class Creatures {

    private static final List<String> LEVELS = List.of("novice", "apprentice", "journeyman", "expert", "master");

    private Creatures() {
    }

    /** Animals, villagers and monsters; not players or armor stands. */
    public static boolean creature(Entity entity) {
        return entity instanceof LivingEntity && !(entity instanceof Player) && !(entity instanceof ArmorStand)
            && !entity.isDead();
    }

    /** Its id, such as "sheep" or "wandering_trader". */
    public static String kind(Entity creature) {
        return creature.getType().getKey().getKey();
    }

    /** Such as "white, has wool" or "farmer, novice, named \"Bob\"", or empty. */
    public static String details(LivingEntity creature) {
        List<String> facts = new ArrayList<>();
        if (creature instanceof Ageable ageable && !ageable.isAdult()) {
            facts.add("baby");
        }
        if (creature instanceof Sheep sheep) {
            if (sheep.getColor() != null) {
                facts.add(sheep.getColor().name().toLowerCase(Locale.ROOT));
            }
            facts.add(sheep.isSheared() ? "sheared" : "has wool");
        }
        if (creature instanceof Animals animal) {
            if (animal.isLoveMode()) {
                facts.add("in love");
            } else if (animal.isAdult() && animal.getAge() > 0) {
                facts.add("bred recently");
            }
        }
        if (creature instanceof Tameable tameable && tameable.isTamed()) {
            facts.add("tame");
        }
        if (creature instanceof Villager villager) {
            String job = villager.getProfession().getKey().getKey();
            facts.add(job.equals("none") ? "no job" : job);
            facts.add(LEVELS.get(Math.clamp(villager.getVillagerLevel() - 1, 0, LEVELS.size() - 1)));
        }
        if (creature instanceof Enemy) {
            facts.add("hostile");
        }
        if (creature.isLeashed()) {
            facts.add("on a lead");
        }
        if (creature.customName() != null) {
            facts.add("named \"" + PlainTextComponentSerializer.plainText().serialize(creature.customName()) + "\"");
        }
        return String.join(", ", facts);
    }
}
