package dev.minegoon.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

public class GuidesTest {

    @Test
    void theShippedGuidesReadCleanly() {
        Guides guides = shipped();
        assertEquals(List.of("storage", "facing", "redstone", "building", "farms", "creatures"),
            guides.all().stream().map(Guides.Guide::topic).toList());
        for (Guides.Guide guide : guides.all()) {
            assertFalse(guide.about().isBlank(), guide.topic());
            assertTrue(guide.text().length() > 200, guide.topic());
        }
    }

    @Test
    void theStorageGuideSaysHowLabelsWork() {
        String storage = shipped().get("storage").orElseThrow().text();
        assertTrue(storage.contains("item frame"), storage);
        assertTrue(storage.contains("miscellaneous"), storage);
        assertTrue(shipped().get("rocket science").isEmpty());
    }

    public static Guides shipped() {
        try (Reader yaml = new InputStreamReader(
                Objects.requireNonNull(GuidesTest.class.getResourceAsStream("/guides.yml")), StandardCharsets.UTF_8)) {
            return Guides.read(yaml);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
