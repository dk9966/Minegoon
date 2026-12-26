package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldType;
import org.junit.jupiter.api.Test;

class WorldLocationsTest {

    @Test
    void sameWorldRejectsNullOrDifferentWorlds() {
        World a = stubWorld();
        World b = stubWorld();
        Location here = new Location(a, 0, 64, 0);
        Location there = new Location(b, 0, 64, 0);
        assertTrue(WorldLocations.sameWorld(here, new Location(a, 10, 64, 10)));
        assertFalse(WorldLocations.sameWorld(here, there));
        assertFalse(WorldLocations.sameWorld(here, null));
        assertFalse(WorldLocations.sameWorld(null, here));
        assertFalse(WorldLocations.sameWorld(new Location(null, 0, 64, 0), here));
    }

    @Test
    void distanceOrNullSkipsCrossWorld() {
        World a = stubWorld();
        World b = stubWorld();
        Location one = new Location(a, 0, 64, 0);
        Location two = new Location(a, 3, 64, 4);
        Location other = new Location(b, 3, 64, 4);
        assertEquals(5.0, WorldLocations.distanceOrNull(one, two));
        assertNull(WorldLocations.distanceOrNull(one, other));
        assertEquals(Double.POSITIVE_INFINITY, WorldLocations.distanceOrInfinite(one, other));
    }

    private static World stubWorld() {
        return (World) Proxy.newProxyInstance(
            World.class.getClassLoader(),
            new Class<?>[] {World.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> "StubWorld@" + System.identityHashCode(proxy);
                case "getName" -> "stub";
                case "getUID" -> UUID.randomUUID();
                default -> defaultReturn(method.getReturnType());
            });
    }

    private static Object defaultReturn(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0.0;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type.isPrimitive()) {
            return 0;
        }
        if (type == String.class) {
            return "";
        }
        if (Collection.class.isAssignableFrom(type)) {
            return List.of();
        }
        if (type == UUID.class) {
            return UUID.randomUUID();
        }
        if (type == Difficulty.class) {
            return Difficulty.NORMAL;
        }
        if (type == World.Environment.class) {
            return World.Environment.NORMAL;
        }
        if (type == WorldType.class) {
            return WorldType.NORMAL;
        }
        return null;
    }
}