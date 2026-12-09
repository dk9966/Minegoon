package dev.minegoon.models;

import dev.minegoon.models.ModelClient.Usage;
import java.util.function.Consumer;

/**
 * One record each time a model answers. The planner is the big model. The
 * desk, during chat and during a mission that is going to plan, and the
 * advisor are the small one. The record goes to results.jsonl, not the server
 * console, which players read alongside chat.
 */
public final class ModelFires {

    /** Swallows the record. Tests that do not score model calls use this. */
    public static final ModelFires NONE = new ModelFires(fire -> { });

    public record Fire(boolean big, String role, String asked, String answered, String what,
                       int promptTokens, int completionTokens, double cost, long at) {
    }

    private final Consumer<Fire> sink;

    public ModelFires(Consumer<Fire> sink) {
        this.sink = sink;
    }

    /** {@code asked} is the model we called. {@code usage} is who actually answered, when the call says. */
    public void fired(boolean big, String role, String asked, Usage usage, String what) {
        String answered = usage == null || usage.model() == null || usage.model().isBlank() ? asked : usage.model();
        int prompt = usage == null ? 0 : usage.promptTokens();
        int completion = usage == null ? 0 : usage.completionTokens();
        double cost = usage == null ? 0 : usage.cost();
        sink.accept(new Fire(big, role, asked, answered, what, prompt, completion, cost, System.currentTimeMillis()));
    }
}
