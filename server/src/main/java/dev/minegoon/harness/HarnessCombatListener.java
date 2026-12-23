package dev.minegoon.harness;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;

/** Counts harness-tagged mob kills by the helper for defend benchmark checks. */
public final class HarnessCombatListener implements Listener {

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (!HarnessLab.isHarnessMob(event.getEntity())) {
            return;
        }
        Player killer = event.getEntity().getKiller();
        if (killer != null && killer.getName().toLowerCase().contains("helper")) {
            HarnessLab.recordHarnessKill();
        }
    }
}