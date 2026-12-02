package dev.minegoon.chat;

import dev.minegoon.agent.Questions;
import dev.minegoon.agent.Questions.Asked;
import dev.minegoon.agent.Questions.Question;
import dev.minegoon.spawn.Helper;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/**
 * Shows the helper's questions to the player they are for: each question on
 * its own line with its options as buttons. Only that player's click counts.
 */
public final class Choices {

    private static final ClickCallback.Options OPEN_WHILE_ASKING = ClickCallback.Options.builder()
        .uses(ClickCallback.UNLIMITED_USES).lifetime(Questions.WAIT).build();

    private final Helper helper;

    public Choices(Helper helper) {
        this.helper = helper;
    }

    public void show(UUID player, Asked asked) {
        List<Question> questions = asked.questions();
        helper.tell(player, Component.text(questions.size() == 1 ? "Before I start:" : "A few things before I start:"));
        for (int i = 0; i < questions.size(); i++) {
            Question question = questions.get(i);
            Component line = Component.text((i + 1) + ". " + question.text());
            for (int j = 0; j < question.options().size(); j++) {
                line = line.append(Component.text(" ")).append(button(player, asked, i, j));
            }
            helper.tell(player, line);
        }
        helper.tell(player, Component.text("Click an option, or type your answer.", NamedTextColor.GRAY));
    }

    private Component button(UUID player, Asked asked, int question, int option) {
        String label = asked.questions().get(question).options().get(option);
        return Component.text("[" + label + "]", NamedTextColor.AQUA)
            .hoverEvent(HoverEvent.showText(Component.text("Click to choose")))
            .clickEvent(ClickEvent.callback(clicker -> {
                if (clicker instanceof Player clicked && clicked.getUniqueId().equals(player)) {
                    helper.tell(player, Component.text("Picked: " + label + ".", NamedTextColor.GRAY));
                    asked.pick(question, option);
                }
            }, OPEN_WHILE_ASKING));
    }
}
