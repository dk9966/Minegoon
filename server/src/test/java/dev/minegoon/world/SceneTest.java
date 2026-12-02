package dev.minegoon.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minegoon.world.Scene.Creature;
import dev.minegoon.world.Scene.Kind;
import dev.minegoon.world.Scene.Label;
import dev.minegoon.world.Scene.Part;
import dev.minegoon.world.Scene.Tally;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class SceneTest {

    private static final Pos LEFT = new Pos(0, 64, 0);
    private static final Pos RIGHT = new Pos(1, 64, 0);
    private static final Pos BARREL = new Pos(4, 64, 0);

    @Test
    void blocksAreSortedIntoKinds() {
        assertEquals(Kind.STORAGE, Scene.kind(Material.RED_SHULKER_BOX));
        assertEquals(Kind.REDSTONE, Scene.kind(Material.STONE_BUTTON));
        assertEquals(Kind.REDSTONE, Scene.kind(Material.REPEATER));
        assertEquals(Kind.ENTRANCE, Scene.kind(Material.OAK_TRAPDOOR));
        assertEquals(Kind.SIGN, Scene.kind(Material.OAK_WALL_SIGN));
        assertEquals(Kind.CROP, Scene.kind(Material.WHEAT));
        assertEquals(Kind.OTHER, Scene.kind(Material.STONE));
    }

    @Test
    void aDoubleChestIsOneThingWithItsLabels() {
        Scene scene = new Scene(
            List.of(new Part(LEFT, Material.CHEST, "", RIGHT), new Part(RIGHT, Material.CHEST, "", LEFT),
                new Part(BARREL, Material.BARREL, "")),
            List.of(new Label(LEFT.offset(0, 1, 0), LEFT.offset(0, 1, 1), "item frame showing diamond"),
                new Label(BARREL.offset(0, 0, -1), BARREL, "sign saying \"Misc\"")),
            Map.of(RIGHT, "Ores"),
            Map.of());
        String said = scene.describe(pos -> pos.equals(RIGHT) ? "holds 12 diamond" : null);
        assertTrue(said.contains("- double chest at 0 64 0 and 1 64 0, named \"Ores\", "
            + "item frame showing diamond above it; holds 12 diamond"), said);
        assertTrue(said.contains("- barrel at 4 64 0, sign saying \"Misc\" on it; not opened yet"), said);
        assertFalse(said.contains("Signs and frames"), said);
    }

    @Test
    void aLabelGoesToTheContainerItHangsOnBeforeOneItIsBeside() {
        Pos east = new Pos(1, 64, 0);
        Scene scene = new Scene(
            List.of(new Part(LEFT, Material.BARREL, ""), new Part(east, Material.BARREL, "")),
            List.of(new Label(new Pos(0, 64, -1), LEFT, "item frame showing coal")),
            Map.of(), Map.of());
        String said = scene.describe(pos -> null);
        assertTrue(said.contains("- barrel at 0 64 0, item frame showing coal on it;"), said);
        assertTrue(said.contains("- barrel at 1 64 0; not opened yet"), said);
    }

    @Test
    void labelsOnNothingAreListedAlone() {
        Scene scene = new Scene(List.of(), List.of(new Label(new Pos(9, 70, 9), new Pos(9, 69, 9), "sign saying \"Home\"")),
            Map.of(), Map.of());
        assertEquals("Signs and frames: sign saying \"Home\" at 9 70 9.", scene.describe(pos -> null));
    }

    @Test
    void nearbyRedstoneIsOneCircuitAndFarRedstoneIsAnother() {
        Scene scene = new Scene(List.of(
            new Part(new Pos(0, 64, 0), Material.LEVER, "off"),
            new Part(new Pos(1, 64, 0), Material.REDSTONE_WIRE, "power 0"),
            new Part(new Pos(3, 64, 0), Material.REPEATER, "off, facing east, delay 1"),
            new Part(new Pos(20, 64, 0), Material.STONE_BUTTON, "off")), List.of(), Map.of(), Map.of());
        String said = scene.describe(pos -> null);
        assertTrue(said.contains("- 3 parts spanning 0 64 0 to 3 64 0: lever at 0 64 0 (off); "
            + "redstone_wire at 1 64 0 (power 0); repeater at 3 64 0 (off, facing east, delay 1)"), said);
        assertTrue(said.contains("- 1 part spanning 20 64 0 to 20 64 0: stone_button at 20 64 0 (off)"), said);
    }

    @Test
    void cropsNextToEachOtherAreOneFieldWithRipeCounts() {
        Scene scene = new Scene(List.of(
            new Part(new Pos(0, 64, 0), Material.WHEAT, "ripe"),
            new Part(new Pos(1, 64, 0), Material.WHEAT, "growing"),
            new Part(new Pos(2, 64, 0), Material.CARROTS, "ripe")), List.of(), Map.of(), Map.of());
        assertEquals("Crops:\n- 1 carrots (1 ripe), 2 wheat (1 ripe) spanning 0 64 0 to 2 64 0",
            scene.describe(pos -> null));
    }

    @Test
    void halvesOfBedsAndDoorsAreListedOnce() {
        Scene scene = new Scene(List.of(
            new Part(new Pos(0, 64, 0), Material.RED_BED, "head"),
            new Part(new Pos(0, 64, 1), Material.RED_BED, "foot"),
            new Part(new Pos(5, 64, 0), Material.OAK_DOOR, "closed, lower"),
            new Part(new Pos(5, 65, 0), Material.OAK_DOOR, "closed, upper")), List.of(), Map.of(), Map.of());
        assertEquals("Beds: red_bed at 0 64 0 (head).\nDoors and gates: oak_door at 5 64 0 (closed, lower).",
            scene.describe(pos -> null));
    }

    @Test
    void otherBlocksAreCountedMostFirst() {
        Scene scene = new Scene(List.of(), List.of(), Map.of(), Map.of(
            Material.DIRT, new Tally(5, new Pos(1, 63, 0)),
            Material.STONE, new Tally(40, new Pos(0, 60, 0))));
        assertEquals("Other blocks in sight: 40 stone (nearest 0 60 0), 5 dirt (nearest 1 63 0).",
            scene.describe(pos -> null));
    }

    @Test
    void creaturesAlikeAreHerdedTogetherNearestFirst() {
        List<Creature> creatures = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            creatures.add(new Creature("sheep", "white, has wool", new Pos(i, 64, 0)));
        }
        creatures.add(1, new Creature("villager", "farmer, novice", new Pos(0, 64, 5)));
        creatures.add(new Creature("sheep", "white, sheared", new Pos(9, 64, 9)));
        Scene scene = new Scene(List.of(), List.of(), Map.of(), Map.of(), creatures);
        assertEquals("""
            Creatures:
            - 6 sheep (white, has wool) at 0 64 0, 1 64 0, 2 64 0, 3 64 0 and 2 more
            - 1 villager (farmer, novice) at 0 64 5
            - 1 sheep (white, sheared) at 9 64 9""", scene.describe(pos -> null));
    }

    @Test
    void anEmptySceneSaysSo() {
        assertEquals("Nothing but open air in sight.", new Scene(List.of(), List.of(), Map.of(), Map.of())
            .describe(pos -> null));
    }
}
