package dev.minegoon.safety;

import java.util.HashSet;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.plugin.Plugin;

/**
 * Keeps the map of bases in one world up to date: every chunk is surveyed as
 * it loads, and again on the tick after anyone builds or breaks in it.
 */
public final class BaseWatch implements Listener {

    private final Plugin plugin;
    private final BreakPolicy policy;
    private final String world;
    /** Chunks waiting for the next tick, so a burst of building surveys each once. Main thread. */
    private final Set<Chunk> pending = new HashSet<>();

    /** Surveys the chunks of the world that are already loaded. Main thread. */
    public BaseWatch(Plugin plugin, BreakPolicy policy, String world) {
        this.plugin = plugin;
        this.policy = policy;
        this.world = world;
        World loaded = Bukkit.getWorld(world);
        if (loaded != null) {
            for (Chunk chunk : loaded.getLoadedChunks()) {
                policy.survey(chunk);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLoad(ChunkLoadEvent event) {
        if (event.getWorld().getName().equals(world)) {
            policy.survey(event.getChunk());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        changed(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        changed(event.getBlock());
    }

    private void changed(Block block) {
        if (!block.getWorld().getName().equals(world) || !pending.add(block.getChunk())) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            pending.remove(block.getChunk());
            if (block.getChunk().isLoaded()) {
                policy.survey(block.getChunk());
            }
        });
    }
}
