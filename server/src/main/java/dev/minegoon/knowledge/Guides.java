package dev.minegoon.knowledge;

import java.io.Reader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.yaml.snakeyaml.Yaml;

/**
 * How things are done in Minecraft, in words, from guides.yml: one guide per
 * topic, read by the model when it needs one. Know-how lives here as data, so
 * a new skill is mostly a new guide and not new code.
 */
public final class Guides {

    public record Guide(String topic, String about, String text) {
    }

    private final Map<String, Guide> guides;

    private Guides(Map<String, Guide> guides) {
        this.guides = guides;
    }

    public static Guides read(Reader yaml) {
        Map<String, Guide> guides = new LinkedHashMap<>();
        Map<?, ?> root = new Yaml().load(yaml);
        root.forEach((topic, entry) -> {
            Map<?, ?> fields = (Map<?, ?>) entry;
            guides.put(topic.toString(), new Guide(topic.toString(), fields.get("about").toString().strip(),
                fields.get("text").toString().strip()));
        });
        return new Guides(guides);
    }

    public List<Guide> all() {
        return List.copyOf(guides.values());
    }

    public Optional<Guide> get(String topic) {
        return Optional.ofNullable(guides.get(topic));
    }
}
