package dev.minegoon.knowledge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.minegoon.world.Blueprint;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.yaml.snakeyaml.Yaml;

/**
 * Builds the helper knows by name: the ones shipped in blueprints.yml, tried
 * on a test server, and the ones saved from what players built, kept across
 * restarts. Each is a layout in the format scan gives.
 */
public final class Blueprints {

    static final int CAP = 64;

    public record Entry(String name, String about, String layout) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Map<String, Entry> shipped = new LinkedHashMap<>();
    private final Map<String, Entry> saved = new LinkedHashMap<>();
    private final Path file;

    /** Reads the shipped blueprints and any saved in {@code file}. Every layout must parse. */
    public Blueprints(Reader yaml, Path file) {
        this.file = file;
        Map<?, ?> root = new Yaml().load(yaml);
        root.forEach((name, fields) -> {
            Map<?, ?> entry = (Map<?, ?>) fields;
            add(shipped, new Entry(name.toString(), entry.get("about").toString().strip(),
                entry.get("layout").toString().strip()));
        });
        if (Files.isRegularFile(file)) {
            try {
                List<Entry> entries = GSON.fromJson(Files.readString(file), new TypeToken<List<Entry>>() { }.getType());
                if (entries != null) {
                    entries.forEach(entry -> add(saved, entry));
                }
            } catch (IOException | RuntimeException e) {
                throw new IllegalStateException("Could not read " + file + ": " + e.getMessage(), e);
            }
        }
    }

    public synchronized List<Entry> all() {
        List<Entry> all = new ArrayList<>(shipped.values());
        all.addAll(saved.values());
        return all;
    }

    public synchronized Optional<Entry> get(String name) {
        return Optional.ofNullable(saved.getOrDefault(name, shipped.get(name)));
    }

    /** Saves a layout under {@code name}, in place of an older saved one. A shipped name is kept as it is. */
    public synchronized void save(Entry entry) {
        if (shipped.containsKey(entry.name())) {
            throw new IllegalArgumentException("\"" + entry.name() + "\" is a shipped blueprint; pick another name");
        }
        saved.remove(entry.name());
        if (saved.size() >= CAP) {
            saved.remove(saved.keySet().iterator().next());
        }
        add(saved, entry);
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, GSON.toJson(List.copyOf(saved.values())));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void add(Map<String, Entry> entries, Entry entry) {
        try {
            Blueprint.parse(entry.layout());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("the blueprint \"" + entry.name() + "\" does not read: " + e.getMessage(), e);
        }
        entries.put(entry.name(), entry);
    }
}
