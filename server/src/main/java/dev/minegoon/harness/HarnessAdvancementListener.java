package dev.minegoon.harness;

import dev.minegoon.Session;
import dev.minegoon.spawn.Helper;
import java.util.List;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;

/** Emits harness milestone chat when the helper earns key advancements. */
public final class HarnessAdvancementListener implements Listener {

    private final List<Session> sessions;

    public HarnessAdvancementListener(List<Session> sessions) {
        this.sessions = List.copyOf(sessions);
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (event.getAdvancement().getKey().getNamespace().equals("minecraft")
            && event.getAdvancement().getKey().getKey().equals("end/kill_dragon")) {
            helper(event).ifPresent(h -> HarnessMarks.advancement(h, "end/kill_dragon"));
        }
    }

    private java.util.Optional<Helper> helper(PlayerAdvancementDoneEvent event) {
        for (Session session : sessions) {
            Helper helper = session.helper();
            if (helper.online() && helper.player().getUniqueId().equals(event.getPlayer().getUniqueId())) {
                return java.util.Optional.of(helper);
            }
        }
        return java.util.Optional.empty();
    }
}