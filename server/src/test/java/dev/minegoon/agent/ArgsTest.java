package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class ArgsTest {

    @Test
    void readsBooleanArguments() {
        JsonObject json = JsonParser.parseString("{\"pour\": true, \"hollow\": false, \"flag\": \"true\"}").getAsJsonObject();
        Args args = new Args(json);
        assertTrue(args.bool("pour", false));
        assertFalse(args.bool("hollow", true));
        assertTrue(args.bool("flag", false));
        assertTrue(args.bool("missing", true));
    }
}