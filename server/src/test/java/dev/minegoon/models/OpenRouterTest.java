package dev.minegoon.models;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import org.junit.jupiter.api.Test;

class OpenRouterTest {

    @Test
    void chatBodySetsMaxTokensCap() {
        OpenRouter router = new OpenRouter("test-key", URI.create("https://example.com/v1/chat/completions"),
            "google/gemini-4-hydrogen");
        var body = router.body("google/gemini-4-hydrogen", "system", "user", OpenRouter.MAX_TOKENS_TOOLS);
        assertEquals(OpenRouter.MAX_TOKENS_TOOLS, body.get("max_tokens").getAsInt());
    }
}