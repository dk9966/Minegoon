package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class VitalsTest {

    @Test
    void fullHealthAndAFullStockNeedNothing() {
        Vitals vitals = new Vitals(20, 20, 20, 24);
        assertTrue(vitals.fed());
        assertEquals(List.of(), vitals.needs());
    }

    @Test
    void anyScratchCountsAsHurtSoTheReflexesEat() {
        assertTrue(new Vitals(19, 20, 20, 24).hurt());
        assertFalse(new Vitals(19, 20, 20, 24).lowHealth());
    }

    @Test
    void lowHealthComesFirst() {
        List<String> needs = new Vitals(9, 20, 12, 6).needs();
        assertEquals(2, needs.size());
        assertTrue(needs.getFirst().startsWith("health is low"));
        assertTrue(needs.get(1).startsWith("food is running low"));
    }

    @Test
    void foodIsToppedUpBeforeItIsGone() {
        assertTrue(new Vitals(20, 20, 20, 9).runningLow());
        assertFalse(new Vitals(20, 20, 20, 10).runningLow());
        assertFalse(new Vitals(20, 20, 20, 10).starving());
    }

    @Test
    void outOfFoodIsStarvingOnceHealthCannotComeBack() {
        assertFalse(new Vitals(20, 20, 18, 0).starving());
        assertTrue(new Vitals(20, 20, 17, 0).starving());
        assertTrue(new Vitals(20, 20, 17, 0).needs().getFirst().startsWith("out of food"));
    }

    @Test
    void aHuntEndsOnceHealthCanComeBackWithHalfAStock() {
        assertFalse(new Vitals(20, 20, 20, 9).fed());
        assertFalse(new Vitals(20, 20, 17, 20).fed());
        assertTrue(new Vitals(20, 20, 18, 10).fed());
        assertFalse(new Vitals(20, 20, 18, 10).stocked());
        assertTrue(new Vitals(20, 20, 18, 20).stocked());
    }
}
