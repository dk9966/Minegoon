package dev.minegoon.trips;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minegoon.world.Pos;
import org.junit.jupiter.api.Test;

/** One failed shallow-stone walk should count as one failure, not two. */
class GatherShallowWalkFailureTest {

    @Test
    void walkFailureCountsOnce() {
        GatherProgressWatch watch = new GatherProgressWatch("test", 0);
        Pos stone = new Pos(1, 65, 1);
        int once = watch.recordTargetFailure(stone);
        assertEquals(1, once);
        assertEquals(2, watch.recordTargetFailure(stone));
    }
}