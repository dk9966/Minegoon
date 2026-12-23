package dev.minegoon.harness;

import dev.minegoon.Session;
import dev.minegoon.spawn.Helper;
import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;

/** Counts harness-tagged mob kills by the lane helper for defend benchmark checks. */
public final class HarnessCombatListener implements Listener {

    private final List<Session> sessions;

    public HarnessCombatListener(List<Session> sessions) {
        this.sessions = List.copyOf(sessions);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (!HarnessLab.isHarnessMob(event.getEntity())) {
            return;
        }
        Player killer = event.getEntity().getKiller();
        if (killer != null && isLaneHelper(killer.getUniqueId())) {
            HarnessLab.recordHarnessKill();
        }
    }

    private boolean isLaneHelper(UUID killerId) {
        for (Session session : sessions) {
            Helper helper = session.helper();
            if (helper.online() && helper.player().getUniqueId().equals(killerId)) {
                return true;
            }
        }
        return false;
    }
}