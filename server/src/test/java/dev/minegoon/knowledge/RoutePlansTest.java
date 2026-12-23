package dev.minegoon.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class RoutePlansTest {

    @Test
    void shippedRoutesParseAndHaveStates() throws IOException {
        RoutePlans plans = shipped();
        assertFalse(plans.all().isEmpty());
        for (RoutePlans.Route route : plans.all()) {
            assertFalse(route.summary().isBlank());
            assertFalse(route.steps().isEmpty());
            assertTrue(route.estimateSeconds() > 0);
            assertTrue(route.timeoutSeconds() >= route.estimateSeconds());
            for (RoutePlans.Step step : route.steps()) {
                assertFalse(step.title().isBlank());
                assertFalse(step.done().isBlank());
                assertTrue(step.estimateSeconds() > 0);
                assertTrue(step.timeoutSeconds() >= step.estimateSeconds());
                RoutePlans.WorldState state = step.state();
                assertNotNull(state);
                assertFalse(state.at().isBlank());
                assertNotNull(state.health());
                assertNotNull(state.food());
            }
        }
    }

    @Test
    void longSuiteGoalsMatch() throws IOException {
        RoutePlans plans = shipped();
        assertTrue(plans.forGoal(Material.STONE_PICKAXE, 1).isPresent());
        assertTrue(plans.forGoal(Material.IRON_INGOT, 3).isPresent());
        assertTrue(plans.forGoal(Material.DIAMOND, 3).isPresent());
        assertTrue(plans.byId("ender_piglin_pearls").isPresent());
        RoutePlans.Route pearls = plans.byId("ender_piglin_pearls").orElseThrow();
        assertEquals(Material.ENDER_PEARL, pearls.item());
        assertEquals(12, pearls.count());
        RoutePlans.Step barter = pearls.steps().getFirst();
        assertTrue(barter.state().items().stream().anyMatch(stack -> stack.id().equals("golden_helmet")));
    }

    private static RoutePlans shipped() throws IOException {
        try (Reader yaml = new InputStreamReader(
                Objects.requireNonNull(RoutePlansTest.class.getResourceAsStream("/route-plans.yml")),
                StandardCharsets.UTF_8)) {
            return RoutePlans.read(yaml);
        }
    }
}