package dev.minegoon;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.bukkit.configuration.file.FileConfiguration;

/**
 * The plugin's config.yml. The API key lives only on the server, never in git:
 * in config.yml, or else in the server's OPENROUTER_API_KEY environment variable.
 */
public record Settings(String helperName, List<String> nicknames, String apiKey, URI apiUrl, Duration requestTimeout,
                       Agent agent, String adviceModel, String reactModel, String fallbackModel, boolean lab,
                       List<String> lanes) {

    /**
     * The two models a spoken request uses, and how much one mission may use.
     * The planner writes plans and handles surprises; the desk model reads chat
     * and takes the mission turns that go to plan.
     */
    public record Agent(String plannerModel, String deskModel, int maxTurns, int maxStrongCalls, int maxMinutes) {
    }

    public static Settings from(FileConfiguration config) {
        return new Settings(
            config.getString("helper.name", "Builder"),
            List.copyOf(config.getStringList("helper.nicknames")),
            apiKey(config),
            URI.create(config.getString("openrouter.url")),
            Duration.ofSeconds(Math.max(5, config.getInt("openrouter.timeout-seconds", 90))),
            new Agent(
                config.getString("openrouter.planner-model", "google/gemini-4-hydrogen"),
                config.getString("openrouter.desk-model", "google/gemini-4-hydrogen"),
                config.getInt("agent.max-turns"),
                config.getInt("agent.max-strong-calls"),
                config.getInt("agent.max-minutes")),
            config.getString("openrouter.advice-model", "google/gemini-4-hydrogen"),
            config.getString("openrouter.react-model", "google/gemini-3.1-flash-lite"),
            config.getString("openrouter.fallback-model", "google/gemini-4-hydrogen"),
            config.getBoolean("lab", false),
            List.copyOf(config.getStringList("lanes")));
    }

    /** config.yml wins, so a stand-in key there can point the lab at a local script. */
    private static String apiKey(FileConfiguration config) {
        String key = config.getString("openrouter.api-key", "");
        return key.isBlank() ? System.getenv().getOrDefault("OPENROUTER_API_KEY", "") : key;
    }
}
