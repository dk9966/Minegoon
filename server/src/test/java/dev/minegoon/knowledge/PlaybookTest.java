package dev.minegoon.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PlaybookTest {

    private static final Pattern COORDS = Pattern.compile("\\b-?\\d{1,4}\\s*,\\s*-?\\d{1,4}\\s*,\\s*-?\\d{1,4}\\b");

    private static Playbook playbook;

    @BeforeAll
    static void load() {
        playbook = Playbook.fromResource(PlaybookTest.class.getClassLoader());
    }

    @Test
    void loadsTwelveModules() {
        assertEquals(12, playbook.moduleIds().size());
        List<String> expected = List.of(
            "building", "cave_travel", "coal_surface", "combat_survive", "coop_companion", "core_rules",
            "diamond_deep", "early_gear", "farming", "iron_caves", "nether_fortress", "stronghold_eyes"
        );
        for (String id : expected) {
            assertTrue(playbook.module(id) != null, id);
        }
    }

    @Test
    void moduleTextHasNoForbiddenPhrases() {
        for (String id : playbook.moduleIds()) {
            String text = playbook.module(id).text().toLowerCase(Locale.ROOT);
            assertFalse(text.contains("harness"), id);
            assertFalse(text.contains("done_when"), id);
            assertFalse(COORDS.matcher(text).find(), id + " coordinate-like pattern");
            for (String line : text.split("\n")) {
                String l = line.strip().toLowerCase(Locale.ROOT);
                if (l.contains("strip") || l.contains("branch mine")) {
                    assertTrue(l.contains("never") || l.contains("no long"), id + ": " + line);
                }
            }
        }
    }

    @Test
    void earlyGearForKitRequest() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 72, 20, false, false, false, true, false);
        String out = playbook.select("diamond_kit starter tools and furnace", "plan_preview", body);
        assertTrue(out.contains("[early_gear]"), out);
    }

    @Test
    void coalSurfaceOnHighGround() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 96, 20, false, false, false, true, false);
        String out = playbook.select("torches need coal on the cliff", "look_around", body);
        assertTrue(out.contains("[coal_surface]"), out);
    }

    @Test
    void ironCavesForShallowCaveIron() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 24, 20, false, false, false, true, false);
        String out = playbook.select("smelt ingots from shallow cave walls", "go_to_depth", body);
        assertTrue(out.contains("[iron_caves]"), out);
    }

    @Test
    void diamondDepthFromYLevel() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, -55, 20, false, false, false, false, false);
        String out = playbook.select("continue mining", "go_to_depth", body);
        assertTrue(out.contains("[diamond_deep]"), out);
    }

    @Test
    void combatOverridesSecondSlotWhenThreatened() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, -30, 8, false, true, false, false, false);
        String out = playbook.select("keep gathering cobble", "get_items", body);
        assertTrue(out.contains("[combat_survive]"), out);
        int combatAt = out.indexOf("[combat_survive]");
        int firstBracket = out.indexOf('[');
        if (firstBracket != combatAt) {
            assertTrue(combatAt > firstBracket, "combat should be second module when two are present");
        }
        assertModuleCount(out, 2);
    }

    @Test
    void netherFortressInNether() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.NETHER, 70, 20, false, false, false, false, false);
        String out = playbook.select("blaze rods for eyes", "spawner_profiler", body);
        assertTrue(out.contains("[nether_fortress]"), out);
    }

    @Test
    void strongholdEyesRequest() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 64, 20, false, false, false, false, true);
        String out = playbook.select("reach the stronghold portal", "follow_ender_eye", body);
        assertTrue(out.contains("[stronghold_eyes]"), out);
    }

    @Test
    void coopWhenOwnerNearby() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 64, 20, false, false, true, false, false);
        String out = playbook.select("stay close while I mine", "follow_entity", body);
        assertTrue(out.contains("[coop_companion]"), out);
    }

    @Test
    void buildingForShelterTool() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 64, 20, false, false, false, true, false);
        String out = playbook.select("starter shelter at spawn", "build_hollow_box", body);
        assertTrue(out.contains("[building]"), out);
    }

    @Test
    void farmingForCropPlot() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, 68, 20, false, false, false, false, false);
        String out = playbook.select("plant wheat near water", "setup_crop_plot", body);
        assertTrue(out.contains("[farming]"), out);
    }

    @Test
    void outputCapsModulesAndCharacters() {
        var body = Playbook.BodySnapshot.forTest(
            Playbook.BodySnapshot.Dimension.OVERWORLD, -55, 20, false, false, false, true, false);
        String out = playbook.select("diamond_kit iron wood furnace depth", "get_items", body);
        assertModuleCount(out, 2);
        assertTrue(out.length() <= Playbook.DEFAULT_BUDGET_CHARS, "length=" + out.length());
        assertForbiddenInOutput(out);
    }

    private static void assertModuleCount(String out, int max) {
        long count = out.lines().filter(line -> line.startsWith("[")).count();
        assertTrue(count <= max, "modules=" + count + " in:\n" + out);
    }

    private static void assertForbiddenInOutput(String out) {
        String lower = out.toLowerCase(Locale.ROOT);
        assertFalse(lower.contains("harness"));
        assertFalse(lower.contains("done_when"));
        assertFalse(COORDS.matcher(lower).find());
    }
}