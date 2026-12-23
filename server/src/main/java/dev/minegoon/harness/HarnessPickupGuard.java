package dev.minegoon.harness;

import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;

/** Stops the helper from passively vacuuming its own harness-tagged delivery drops. */
public final class HarnessPickupGuard implements Listener {

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        Item item = event.getItem();
        if (!HarnessLab.isHarnessDrop(item)) {
            return;
        }
        if (item.getThrower() != null && item.getThrower().equals(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }
}