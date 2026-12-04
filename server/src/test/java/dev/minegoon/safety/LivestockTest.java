package dev.minegoon.safety;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Map;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.junit.jupiter.api.Test;

class LivestockTest {

    @Test
    void aNamedAnimalIsKept() {
        assertTrue(Livestock.kept(creature(Cow.class, Map.of("customName", Component.text("Bessie")))));
    }

    @Test
    void anAnimalOnALeadIsKept() {
        assertTrue(Livestock.kept(creature(Cow.class, Map.of("isLeashed", true))));
    }

    @Test
    void aBredAnimalIsKept() {
        assertTrue(Livestock.kept(creature(Cow.class, Map.of("getEntitySpawnReason", SpawnReason.BREEDING))));
    }

    @Test
    void aChickenHatchedFromAnEggIsKept() {
        assertTrue(Livestock.kept(creature(Chicken.class, Map.of("getEntitySpawnReason", SpawnReason.EGG))));
        assertTrue(Livestock.kept(creature(Chicken.class, Map.of("getEntitySpawnReason", SpawnReason.DISPENSE_EGG))));
    }

    @Test
    void aWildAnimalIsNotKept() {
        assertFalse(Livestock.kept(creature(Cow.class, Map.of("getEntitySpawnReason", SpawnReason.NATURAL))));
        assertFalse(Livestock.kept(creature(Cow.class, Map.of("getEntitySpawnReason", SpawnReason.DEFAULT))));
    }

    @Test
    void aMonsterIsNeverLivestock() {
        assertFalse(Livestock.kept(creature(Zombie.class, Map.of("customName", Component.text("Bob")))));
    }

    /** Answers the named methods, false for the other yes-or-no questions, and null for the rest. */
    private static <T extends Entity> T creature(Class<T> kind, Map<String, Object> answers) {
        return kind.cast(Proxy.newProxyInstance(kind.getClassLoader(), new Class<?>[] {kind},
            (proxy, method, args) -> answers.containsKey(method.getName()) ? answers.get(method.getName())
                : method.getReturnType() == boolean.class ? false : null));
    }
}
