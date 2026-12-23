package dev.minegoon.agent;

import dev.minegoon.agent.Conversation.Line;
import dev.minegoon.models.ModelClient;
import dev.minegoon.models.ModelFires;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * A few casual words, such as "Oak wood? Gotcha.", the moment a player says
 * something to the helper, written by a fast model while a slower one works
 * out the real answer. They are said at once and handed back, so the slower
 * one carries on from them instead of saying them again.
 */
public final class Reactions {

    private static final String SYSTEM = """
        You are %s, a helper player in a Minecraft survival game, chatting in game. Players may call you %s.
        In the chat below your own lines start with You:, and the last line is the newest.
        %sWhen it is said to you, you will work out a proper answer in a moment. For now, react at once the way a
        friend would on hearing it: a few casual words that show you heard and what it is about, such as
        "Oak wood? Sure." or "Hey Steve!" or "Hmm, let me look." Never answer it, never say what you have, will do,
        or how, and never ask anything: that comes next. Under 8 words, no emojis.
        """;
    private static final String SILENT = "-";
    private static final String MAYBE = """
        If that line is not said to you, such as players talking to each other, write only: %s
        A request for a helper, and an aside to a request they gave you, are said to you.
        """.formatted(SILENT);

    private final ModelClient model;
    private final String reactModel;
    private final Supplier<List<String>> names;
    private final ModelFires fires;
    private final Consumer<String> say;
    private final Logger log;

    /** A blank {@code reactModel} never reacts. {@code names} are every name the helper answers to, its own first. */
    public Reactions(ModelClient model, String reactModel, Supplier<List<String>> names, ModelFires fires,
                     Consumer<String> say, Logger log) {
        this.model = model;
        this.reactModel = reactModel;
        this.names = names;
        this.fires = fires;
        this.say = say;
        this.log = log;
    }

    /**
     * Reacts to the last line of {@code chat}. {@code sure}: it was said to the helper; otherwise the fast model
     * judges, and says nothing to a line meant for someone else. Returns what was said, empty for nothing.
     */
    public String react(List<Line> chat, boolean sure) {
        if (reactModel.isBlank() || !model.enabled()) {
            return "";
        }
        if (!chat.isEmpty() && chat.getLast().text() != null
            && PlayerMessages.skipInstantReaction(chat.getLast().text())) {
            return "";
        }
        List<String> called = names.get();
        ModelClient.Line reaction;
        try {
            reaction = model.line(reactModel,
                SYSTEM.formatted(called.getFirst(), FrontDesk.nicknames(called), sure ? "" : MAYBE),
                chat.stream().map(line -> line.helper() ? "You: " + line.text() : line.toString())
                    .collect(Collectors.joining("\n")));
        } catch (IOException e) {
            log.warning("Could not react to chat: " + e.getMessage());
            return "";
        }
        fires.fired(false, "react", reactModel, reaction.usage(), "line");
        String text = reaction.text();
        if (text.isEmpty() || text.equals(SILENT)) {
            return "";
        }
        say.accept(text);
        return text;
    }

    /** Reacts to {@code speaker}'s answer to what the helper {@code asked}. Returns what was said, empty for nothing. */
    public String answered(String asked, String speaker, String answer) {
        return react(List.of(new Line(names.get().getFirst(), asked, true), new Line(speaker, answer, false)), true);
    }
}
