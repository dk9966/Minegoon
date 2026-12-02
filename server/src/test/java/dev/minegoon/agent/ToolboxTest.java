package dev.minegoon.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.minegoon.actions.ActionFailed;
import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.knowledge.BlueprintsTest;
import dev.minegoon.knowledge.Guides;
import dev.minegoon.knowledge.GuidesTest;
import dev.minegoon.knowledge.Knowledge;
import dev.minegoon.knowledge.Knowledge.Way;
import dev.minegoon.models.ModelClient.ToolCall;
import dev.minegoon.models.ModelClient.Usage;
import dev.minegoon.trips.Retreat;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ToolboxTest {

    private static final Set<String> TYPES = Set.of("object", "array", "string", "integer", "number", "boolean");

    private static final Knowledge KNOWLEDGE = Knowledge.read(new StringReader("""
        structures:
          village: {need: 1, marks: {bell: 1}}
        """));
    /** Building the tools touches none of what they act on. */
    private static final List<Tool<Speaker>> HELPER = new HelperTools(null, null, null, KNOWLEDGE, null, null,
        new Senses(null, null, null, null, null), null, Set.of("plains")::contains).all();
    private static final List<Tool<Speaker>> DESK = new DeskTools(null, null, null,
        new Senses(null, null, null, null, null)).all();
    private static final Guides GUIDES = GuidesTest.shipped();
    private static final List<Tool<Speaker>> WORLD = new WorldTools(null, null, null, GUIDES,
        BlueprintsTest.shipped(Path.of("unused.json"))).all();

    @Test
    void everySchemaIsAnObjectSchemaWhoseRequiredFieldsExist() {
        List<Tool<?>> all = new ArrayList<>(HELPER);
        all.addAll(DESK);
        all.addAll(WORLD);
        for (Tool<?> tool : all) {
            assertTrue(tool.name().matches("[a-z_]+"), tool.name());
            assertFalse(tool.description().isBlank(), tool.name());
            check(tool.parameters(), tool.name());
            assertEquals("function", tool.spec().get("type").getAsString());
        }
    }

    @Test
    void everySkillIsATool() {
        assertEquals(List.of("inventory", "look_around", "plan_preview", "explore", "mine", "hunt", "farm", "fill",
            "make", "eat", "sleep", "dig_in", "fight", "drop", "recover_items", "come_to", "bring_back", "give", "say",
            "learn"), HELPER.stream().map(Tool::name).toList());
    }

    @Test
    void theWorldVerbsAreTools() {
        assertEquals(List.of("survey", "scan", "go_to", "open", "put", "take", "use_block", "place_block",
            "break_block", "watch", "build", "blueprints", "save_blueprint", "use_creature", "trade", "guide"), WORLD.stream().map(Tool::name).toList());
    }

    @Test
    void theGuideToolOffersEveryTopic() {
        List<String> found = new ArrayList<>();
        GUIDES.all().forEach(guide -> WORLD.forEach(tool -> offers(tool.parameters(), guide.topic(), tool.name(), found)));
        assertEquals(GUIDES.all().size(), found.stream().filter("guide.topic"::equals).count());
    }

    @Test
    void badPositionsBoxesAndFacingsAreRefusedReceipts() {
        Toolbox<Speaker> toolbox = new Toolbox<>(WORLD, () -> "");
        assertRefused(toolbox, "open", "{}", "at is missing");
        assertRefused(toolbox, "open", "{\"at\": [1, 64]}", "at must be [x, y, z]");
        assertRefused(toolbox, "open", "{\"at\": [1.5, 64, 2]}", "whole numbers");
        assertRefused(toolbox, "scan", "{\"from\": [0, 0, 0], \"to\": [40, 0, 0]}", "scan at most 32");
        assertRefused(toolbox, "place_block", "{\"item\": \"stone\", \"at\": [0, 64, 0], \"facing\": \"left\"}",
            "facing must be north, south, east, west, up or down");
        assertRefused(toolbox, "go_to", "{\"at\": [0, 64, 0], \"within\": 40}", "within must be between 1 and 16");
        assertRefused(toolbox, "guide", "{\"topic\": \"rocket science\"}", "no guide on rocket science");
        assertTrue(toolbox.run(call("guide", "{\"topic\": \"facing\"}"), null).observed().contains("Repeater"));
    }

    @Test
    void exploreOffersEveryMove() {
        List<String> found = new ArrayList<>();
        for (Way way : Way.values()) {
            HELPER.forEach(tool -> offers(tool.parameters(), way.key(), tool.name(), found));
        }
        assertEquals(Way.values().length, found.stream().filter("explore.way"::equals).count());
        assertTrue(found.contains("explore.way") && found.contains("learn.ways"), found.toString());
    }

    @Test
    void badCountsItemsAndBlocksAreRefusedReceipts() {
        Toolbox<Speaker> toolbox = new Toolbox<>(HELPER, () -> "");
        assertRefused(toolbox, "make", "{\"item\": \"diamond\", \"count\": 0}", "count must be between 1 and 576");
        assertRefused(toolbox, "make", "{\"item\": \"diamond\", \"count\": 9999}", "count must be between");
        assertRefused(toolbox, "make", "{\"item\": \"diamond\"}", "count is missing");
        assertRefused(toolbox, "make", "{\"item\": \"diamond\", \"count\": \"lots\"}", "whole number");
        assertRefused(toolbox, "make", "{\"item\": \"not_a_thing\", \"count\": 2}", "no item called not_a_thing");
        assertRefused(toolbox, "bring_back", "{\"count\": 2}", "item is missing");
        assertRefused(toolbox, "mine", "{\"item\": \"diamond\", \"count\": 1, \"blocks\": [\"moon_rock\"]}",
            "no block called moon_rock");
        assertRefused(toolbox, "mine", "{\"item\": \"diamond\", \"count\": 1, \"blocks\": [\"stone\"], "
            + "\"wear_out\": \"yes\"}", "wear_out must be true or false");
    }

    @Test
    void anUnknownToolOrAFailedActionIsARefusedReceiptWithTheState() {
        Tool<String> breaks = Tool.of("break", "always fails", (args, context) -> {
            throw new ActionFailed("the pick broke");
        });
        Tool<String> works = Tool.of("work", "always works", (args, context) -> Receipt.confirmed("work", "Done."));
        Toolbox<String> toolbox = new Toolbox<>(List.of(breaks, works), () -> "at 1 2 3");

        Receipt failed = toolbox.run(call("break", "{}"), "context");
        assertEquals(new Receipt("break", false, "the pick broke Now at 1 2 3."), failed);
        assertEquals(new Receipt("fly", false, "there is no such tool Now at 1 2 3."), toolbox.run(call("fly", "{}"), ""));
        assertEquals(new Receipt("work", true, "Done. Now at 1 2 3."), toolbox.run(call("work", "{}"), ""));
        assertEquals(1, toolbox.specs(Set.of("work")).size());
    }

    @Test
    void aCallCutShortOnPurposeIsNotAFailure() {
        Tool<String> hungry = Tool.of("walk", "stops for trouble", (args, context) -> {
            throw new Retreat.Stopped("I'm hungry");
        });
        Tool<String> slow = Tool.of("dig", "runs out of time", (args, context) -> {
            throw new Retreat.Stopped("still going after a minute", true).adding("; it dug 3 blocks first");
        });
        Toolbox<String> toolbox = new Toolbox<>(List.of(hungry, slow), () -> "at 1 2 3");

        assertEquals(new Receipt("walk", false, "I'm hungry Now at 1 2 3."), toolbox.run(call("walk", "{}"), ""));
        assertEquals(new Receipt("dig", true, "still going after a minute; it dug 3 blocks first Now at 1 2 3."),
            toolbox.run(call("dig", "{}"), ""));
    }

    private static <C> void assertRefused(Toolbox<C> toolbox, String tool, String arguments, String because) {
        Receipt receipt = toolbox.run(call(tool, arguments), null);
        assertFalse(receipt.confirmed(), receipt.toString());
        assertTrue(receipt.observed().contains(because), receipt.toString());
    }

    private static ToolCall call(String tool, String arguments) {
        return new ToolCall(tool, JsonParser.parseString(arguments).getAsJsonObject(), new Usage("", 0, 0, 0));
    }

    /** A small JSON schema check: known types, arrays with items, required fields that exist. */
    private static void check(JsonObject schema, String where) {
        String type = schema.get("type").getAsString();
        if (!TYPES.contains(type)) {
            fail(where + " has an unknown type " + type);
        }
        if (schema.has("enum")) {
            schema.getAsJsonArray("enum").forEach(value -> assertTrue(value.getAsJsonPrimitive().isString(), where));
        }
        switch (type) {
            case "object" -> {
                JsonObject properties = schema.getAsJsonObject("properties");
                if (properties == null) {
                    fail(where + " has no properties");
                }
                if (schema.has("required")) {
                    schema.getAsJsonArray("required").forEach(name ->
                        assertTrue(properties.has(name.getAsString()), where + " requires " + name));
                }
                for (Map.Entry<String, JsonElement> property : properties.entrySet()) {
                    check(property.getValue().getAsJsonObject(), where + "." + property.getKey());
                }
            }
            case "array" -> check(schema.getAsJsonObject("items"), where);
            default -> {
            }
        }
    }

    private static void offers(JsonObject schema, String value, String where, List<String> found) {
        if (schema.has("enum")) {
            schema.getAsJsonArray("enum").forEach(option -> {
                if (option.getAsString().equals(value)) {
                    found.add(where);
                }
            });
        }
        if (schema.has("properties")) {
            schema.getAsJsonObject("properties").entrySet().forEach(property ->
                offers(property.getValue().getAsJsonObject(), value, where + "." + property.getKey(), found));
        }
        if (schema.has("items")) {
            offers(schema.getAsJsonObject("items"), value, where, found);
        }
    }
}
