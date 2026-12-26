package dev.minegoon.jobs;

import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.minegoon.ItemSet;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;

class ForemanFetchTest {

    @Test
    void fetchWhenReadyDoesNotHoldForemanMonitorAcrossFetch() throws Exception {
        Method fetchWhenReady = Foreman.class.getMethod("fetchWhenReady", long.class, ItemSet.class, int.class);
        assertFalse(Modifier.isSynchronized(fetchWhenReady.getModifiers()),
            "fetchWhenReady must not be synchronized: it calls fetch() which blocks on the server thread");
    }
}