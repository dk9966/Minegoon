package dev.minegoon.lab;

import dev.minegoon.MainThread;
import dev.minegoon.world.WorldView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Chunks held loaded while a survey reads them, generated first where the world
 * has none yet. Closing lets the server unload them again. Worker thread.
 */
final class Loaded implements AutoCloseable {

    private static final int BATCH = 32;

    private final MainThread main;
    private final Plugin plugin;
    private final World world;
    private final List<Long> keys;

    private Loaded(MainThread main, Plugin plugin, World world, List<Long> keys) {
        this.main = main;
        this.plugin = plugin;
        this.world = world;
        this.keys = keys;
    }

    static Loaded chunks(MainThread main, Plugin plugin, World world, List<Long> keys) {
        for (int from = 0; from < keys.size(); from += BATCH) {
            List<Long> batch = keys.subList(from, Math.min(keys.size(), from + BATCH));
            List<CompletableFuture<Chunk>> loading = main.call(() -> {
                List<CompletableFuture<Chunk>> futures = new ArrayList<>();
                for (long key : batch) {
                    futures.add(world.getChunkAtAsync(WorldView.chunkX(key), WorldView.chunkZ(key), true));
                }
                return futures;
            });
            CompletableFuture.allOf(loading.toArray(CompletableFuture[]::new)).join();
            main.run(() -> batch.forEach(key ->
                world.addPluginChunkTicket(WorldView.chunkX(key), WorldView.chunkZ(key), plugin)));
        }
        return new Loaded(main, plugin, world, keys);
    }

    /** Every chunk touching the block rectangle. */
    static List<Long> around(int minX, int minZ, int maxX, int maxZ) {
        List<Long> keys = new ArrayList<>();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                keys.add(WorldView.key(cx, cz));
            }
        }
        return keys;
    }

    @Override
    public void close() {
        main.run(() -> keys.forEach(key ->
            world.removePluginChunkTicket(WorldView.chunkX(key), WorldView.chunkZ(key), plugin)));
    }
}
