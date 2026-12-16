package dev.minegoon.harness;

import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.Mission.Check;
import dev.minegoon.jobs.MissionBoard;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Pre-seeds lab mission plans so console requests do not depend on the desk mistaking them for a plain get. */
public final class HarnessMissions {

    private HarnessMissions() {
    }

    public static void seed(MissionBoard missions, long id, String request) {
        bootstrap(request).ifPresent(plan -> missions.setPlan(id, plan));
    }

    private static Optional<Mission.Plan> bootstrap(String request) {
        String low = request.toLowerCase(Locale.ROOT);
        if (low.contains("mining depth") || low.contains("reach mining depth") || low.contains("feet at y")) {
            return Optional.of(new Mission.Plan(List.of(
                "Walk toward mountains and enter large cave mouths on their sides.",
                "Follow caves and ravines down toward about y -59. Never strip or branch mine.",
                "Call get_items only for food or tools if health or hunger demands it."),
                List.of(Check.yAtMost(-54))));
        }
        if (low.contains("light portal") || low.contains("nether portal") || low.contains("obsidian frame")) {
            return Optional.of(new Mission.Plan(List.of(
                "On open ground, build a 4x5 obsidian nether portal and light it with flint and steel.",
                "Walk through the purple portal and stand in the Nether."),
                List.of(Check.inDimension("nether"))));
        }
        if (low.contains("stronghold") || low.contains("eyes of ender") || low.contains("eye of ender")) {
            return Optional.of(new Mission.Plan(List.of(
                "Use follow_ender_eye repeatedly: throw, walk hundreds of blocks toward the eye, pick up drops.",
                "When a stronghold is recognised, stop and report it."),
                List.of(Check.milestone("stronghold"))));
        }
        if (low.contains("end portal") || low.contains("activate portal") || low.contains("enter the end")
                || low.contains("enter end")) {
            return Optional.of(new Mission.Plan(List.of(
                "Find the end portal room, place eyes of ender in every empty frame, and step into the portal."),
                List.of(Check.inDimension("the_end"))));
        }
        if (low.contains("craft bread") || (low.contains("bread") && low.contains("wheat"))) {
            return Optional.of(new Mission.Plan(List.of(
                "Place a crafting table if needed and craft bread from the wheat you already hold."),
                List.of(Check.have("bread", 3))));
        }
        if (low.contains("stone_pickaxe") && low.contains("furnace")) {
            return Optional.of(new Mission.Plan(List.of(
                "Gather cobblestone, craft a stone pickaxe, stone axe, and a furnace."),
                List.of(Check.have("stone_pickaxe", 1), Check.have("stone_axe", 1), Check.have("furnace", 1))));
        }
        if (low.contains("ender_eye") || low.contains("craft") && low.contains("eye")) {
            return Optional.of(new Mission.Plan(List.of(
                "Craft ender eyes from ender pearls and blaze powder you already hold."),
                List.of(Check.have("ender_eye", 12))));
        }
        return Optional.empty();
    }
}