package dev.minegoon.agent;

import dev.minegoon.ItemSet;
import dev.minegoon.actions.Receipt;
import dev.minegoon.chat.Commands;
import dev.minegoon.chat.Commands.Speaker;
import dev.minegoon.chat.Effects;
import dev.minegoon.jobs.Foreman;
import dev.minegoon.jobs.Mission;
import dev.minegoon.jobs.MissionBoard;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The tools of the front desk: one cheap turn per chat line. They ignore a
 * line meant for someone else, answer, act at once, or hand the request to a
 * mission. None of
 * them moves the helper themselves, so they run on the chat thread. What a
 * tool observed is what the helper says back.
 */
public final class DeskTools {

    static final List<String> COMMANDS = List.of("come", "farm", "feed", "stop", "pause", "resume", "protect",
        "allow", "watch", "chase", "free", "back");

    private final Commands commands;
    private final Foreman foreman;
    private final MissionBoard missions;
    private final Senses senses;
    private final Asking asking;
    private final Effects effects;

    public DeskTools(Commands commands, Foreman foreman, MissionBoard missions, Senses senses, Asking asking,
            Effects effects) {
        this.commands = commands;
        this.foreman = foreman;
        this.missions = missions;
        this.senses = senses;
        this.asking = asking;
        this.effects = effects;
    }

    public List<Tool<Speaker>> all() {
        return List.of(ignore(), answer(), ask(), status(), effects(), senses.inventoryTool(), senses.lookAroundTool(),
            command(), get(), give(), rename(), startMission(), amendMission());
    }

    private Tool<Speaker> ignore() {
        return Tool.of("ignore", """
            Says nothing, because the line was not meant for the helper, such as players talking to each other. \
            When it may have been, ask with answer instead.""",
            (args, speaker) -> Receipt.confirmed("ignore", ""));
    }

    private Tool<Speaker> answer() {
        return Tool.of("answer", """
            Answers in chat: a question, a greeting, or why a request cannot be done in survival Minecraft.""", """
            {"type": "object", "properties": {"text": {"type": "string"}}, "required": ["text"]}""",
            (args, speaker) -> Receipt.confirmed("answer", args.text("text")));
    }

    private Tool<Speaker> ask() {
        return Tool.of("ask", """
            Asks the speaker one short question and starts nothing until they answer. Only when what they want \
            is unclear and no guess is safe, such as which item "oak wood" means: logs, bark blocks, or planks. \
            At most %d questions per request.""".formatted(Asking.MOST), """
            {"type": "object", "properties": {"question": {"type": "string"}}, "required": ["question"]}""",
            (args, speaker) -> {
                String question = args.text("question");
                if (!asking.ask(speaker.id(), question)) {
                    throw new Args.Refused("%d questions are asked already, so go with the likeliest meaning"
                        .formatted(Asking.MOST));
                }
                return Receipt.confirmed("ask", question);
            });
    }

    private Tool<Speaker> status() {
        return Tool.of("status", "Says what the helper is working on and how far it has got.",
            (args, speaker) -> Receipt.confirmed("status", String.join(" ", foreman.status())));
    }

    private Tool<Speaker> effects() {
        return Tool.of("effects",
            "Says the potion effects on the helper right now, such as poison or regeneration, and how long each has left.",
            (args, speaker) -> Receipt.confirmed("effects", effects.report()));
    }

    private Tool<Speaker> command() {
        String names = COMMANDS.stream().map(name -> "\"" + name + "\"").collect(Collectors.joining(", "));
        return Tool.of("command", """
            Does one of the instant commands. come: walk to the speaker. \
            farm: pick the ripe crops within radius of the speaker and plant them again, breaking nothing else. \
            feed: feed the grown animals within radius of the speaker in pairs so they breed. \
            stop: drop all work. pause and resume. protect: never dig within radius blocks of the speaker. \
            allow: may dig player-made blocks within radius for the current task. watch: let the speaker see \
            through the helper's eyes. chase: carry the speaker's camera behind and above the helper, in third \
            person. free: stop following but stay in spectator where the camera is. back: end watching and \
            return the speaker to where they started.""", """
            {"type": "object", "properties": {
              "name": {"type": "string", "enum": [%s]},
              "radius": {"type": "integer", "minimum": 1, "maximum": 128, "description": "For protect, allow, farm, and feed"}
            }, "required": ["name"]}""".formatted(names), (args, speaker) -> {
                String name = args.text("name");
                if (!COMMANDS.contains(name)) {
                    throw new Args.Refused("there is no command called " + name);
                }
                int radius = args.number("radius", 1, 128, 0);
                commands.handle(speaker, "!" + name + (radius == 0 ? "" : " " + radius));
                return Receipt.confirmed("command", "");
            });
    }

    private Tool<Speaker> get() {
        return Tool.of("get", """
            Fetches a number of one item from wherever it is nearest and brings it to the speaker. Only for a \
            request that is just an item and a number, with nothing said about how or where to look and nothing \
            else to do.""", """
            {"type": "object", "properties": {
              "item": {"type": "string", "description": "A Minecraft item id, such as oak_log"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d,
                        "description": "a few is 3, some is 8, a stack is 64"},
              "question": {"type": "string",
                           "description": "For a big job: what you assumed about where to look and where to \
            bring it, asked while the work starts, such as \\"From the nearest trees, brought to you. Somewhere \
            else?\\""}
            }, "required": ["item", "count"]}""".formatted(Commands.MAX_COUNT), (args, speaker) -> {
                int count = args.count("count");
                String item = args.text("item");
                String question = args.text("question", "");
                commands.handle(speaker, "!get " + count + " " + item);
                boolean asked = !question.isBlank() && asking.ask(speaker.id(), question);
                return Receipt.confirmed("get", asked ? question : "");
            });
    }

    private Tool<Speaker> give() {
        return Tool.of("give", """
            Walks to the speaker and hands over items the helper already holds, such as "give me your carrots" \
            or "give me 5 torches". With no item, what the last task got. With no count, all it holds.""", """
            {"type": "object", "properties": {
              "item": {"type": "string", "description": "A Minecraft item id, such as carrot"},
              "count": {"type": "integer", "minimum": 1, "maximum": %d}
            }}""".formatted(Commands.MAX_COUNT), (args, speaker) -> {
                String item = args.text("item", "").isEmpty() ? "" : ItemSet.key(args.item("item"));
                int count = args.number("count", 1, Commands.MAX_COUNT, 0);
                commands.handle(speaker, "!give" + (count == 0 ? "" : " " + count) + " " + item);
                return Receipt.confirmed("give", "");
            });
    }

    private Tool<Speaker> rename() {
        return Tool.of("rename", "Gives the helper the name the speaker wants it to go by.", """
            {"type": "object", "properties": {
              "name": {"type": "string", "pattern": "^[A-Za-z0-9_]{3,16}$", "description": "Spelled as the speaker wrote it"}
            }, "required": ["name"]}""", (args, speaker) -> {
                commands.handle(speaker, "!rename " + args.text("name"));
                return Receipt.confirmed("rename", "");
            });
    }

    private Tool<Speaker> startMission() {
        return Tool.of("start_mission", """
            Starts work on anything that needs the helper to act and is more than a plain get: several items, \
            a way or place to search, or something to do after, such as coming back. Restate the request in \
            full, with every detail the speaker gave.""", """
            {"type": "object", "properties": {"request": {"type": "string"}}, "required": ["request"]}""",
            (args, speaker) -> {
                foreman.undertake(speaker.id(), speaker.name(), speaker.location(), args.text("request"));
                return Receipt.confirmed("start_mission", "On it.");
            });
    }

    private Tool<Speaker> amendMission() {
        return Tool.of("amend_mission", """
            Adds what the speaker just said to the mission that is running, such as "and bring a bucket too". \
            It is read before the mission's next step. To drop the work now, use the stop command instead.""", """
            {"type": "object", "properties": {"change": {"type": "string"}}, "required": ["change"]}""",
            (args, speaker) -> {
                Mission mission = missions.current().orElseThrow(() -> new Args.Refused("there is no mission to change"));
                missions.append(mission.id(), Mission.Line.note(speaker.name() + " added: " + args.text("change")));
                return Receipt.confirmed("amend_mission", "Got it.");
            });
    }
}
