package dev.minegoon.jobs;

import dev.minegoon.ItemSet;
import dev.minegoon.knowledge.Knowledge.SearchOrders;
import java.util.UUID;
import org.bukkit.Location;

/**
 * What a new task is for: so many of an item, for whom, where they stood, how
 * they said to search, and the mission it is a step of, if any.
 */
public record Request(UUID owner, String ownerName, Location home, String goalKey, int count, SearchOrders search,
                      Long missionId) {

    /** A plain request, searched the way the helper knows best. */
    public static Request of(UUID owner, String ownerName, Location home, String itemWords, int count) {
        ItemSet goals = ItemSet.resolve(itemWords).orElseThrow();
        return new Request(owner, ownerName, home, goals.storageKey(), count, SearchOrders.NONE, null);
    }

    public ItemSet goals() {
        return ItemSet.fromStorage(goalKey);
    }
}
