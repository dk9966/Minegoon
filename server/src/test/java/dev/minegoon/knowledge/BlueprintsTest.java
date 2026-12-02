package dev.minegoon.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class BlueprintsTest {

    private static final String LAMP = "Key: a redstone_lamp\ny 0:\na";

    @TempDir
    Path folder;

    @Test
    void theShippedBlueprintsAllRead() {
        assertEquals(List.of("lever_lamp", "observer_clock", "hopper_chest"),
            shipped(folder.resolve("saved.json")).all().stream().map(Blueprints.Entry::name).toList());
    }

    @Test
    void aSavedBlueprintIsKeptAcrossRestartsAndCannotTakeAShippedName() {
        Path file = folder.resolve("saved.json");
        Blueprints blueprints = new Blueprints(new StringReader("lamp: {about: a lamp, layout: \"" + LAMP.replace("\n", "\\n")
            + "\"}"), file);
        blueprints.save(new Blueprints.Entry("tower", "a stone pillar", "Key: a stone\ny 0:\na\ny 1:\na"));

        Blueprints reopened = new Blueprints(new StringReader("{}"), file);
        assertEquals("a stone pillar", reopened.get("tower").orElseThrow().about());
        assertThrows(IllegalArgumentException.class, () -> blueprints.save(new Blueprints.Entry("lamp", "x", LAMP)));
    }

    @Test
    void aShippedBlueprintThatDoesNotReadIsNamed() {
        IllegalArgumentException wrong = assertThrows(IllegalArgumentException.class,
            () -> new Blueprints(new StringReader("broken: {about: x, layout: \"y 0:\\nq\"}"), folder.resolve("s.json")));
        assertEquals("the blueprint \"broken\" does not read: \"q\" in layer 1, row 1 is not in the key", wrong.getMessage());
    }

    public static Blueprints shipped(Path saved) {
        try (Reader yaml = new InputStreamReader(
                Objects.requireNonNull(BlueprintsTest.class.getResourceAsStream("/blueprints.yml")),
                StandardCharsets.UTF_8)) {
            return new Blueprints(yaml, saved);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
