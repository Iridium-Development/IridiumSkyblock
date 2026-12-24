package com.iridium.iridiumskyblock.blocks;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;

public class AreaEdit {

    private static final int MAX_WAITING_CHUNKS = 16;

    private final World world;
    private final int minX;
    private final int minZ;
    private final int maxX;
    private final int maxZ;
    private final ColumnEditor columnEditor;
    private final CompletableFuture<Void> completableFuture = new CompletableFuture<>();

    private final Queue<int[]> unloadedChunks = new ArrayDeque<>();
    private final Queue<int[]> loadedChunks = new ArrayDeque<>();
    private final Queue<int[]> columns = new ArrayDeque<>();
    private final int totalChunks;
    private final DoubleConsumer progress;
    private int loadingChunks = 0;

    AreaEdit(Location pos1, Location pos2, ColumnEditor columnEditor, DoubleConsumer progress) {
        this.world = pos1.getWorld();
        this.minX = pos1.getBlockX();
        this.minZ = pos1.getBlockZ();
        this.maxX = pos2.getBlockX();
        this.maxZ = pos2.getBlockZ();
        this.columnEditor = columnEditor;
        this.progress = progress;

        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
                unloadedChunks.add(new int[]{chunkX, chunkZ});
            }
        }
        this.totalChunks = unloadedChunks.size();
    }

    CompletableFuture<Void> getCompletableFuture() {
        return completableFuture;
    }

    // Without Paper chunks load synchronously, so loading has to respect the deadline too
    void loadChunks(long deadline) {
        while (!unloadedChunks.isEmpty() && loadingChunks + loadedChunks.size() < MAX_WAITING_CHUNKS && System.nanoTime() - deadline < 0) {
            int[] chunk = unloadedChunks.poll();
            loadingChunks++;
            columnEditor.loadChunk(chunk[0], chunk[1]).whenComplete((loaded, throwable) -> {
                loadingChunks--;
                if (throwable != null) {
                    completableFuture.completeExceptionally(throwable);
                } else if (loaded) {
                    loadedChunks.add(chunk);
                }
            });
        }
    }

    boolean editNextColumn() {
        if (columns.isEmpty() && !startNextChunk()) return false;

        int[] column = columns.poll();
        columnEditor.editColumn(column[0], column[1]);
        return true;
    }

    private boolean startNextChunk() {
        int[] chunk = loadedChunks.poll();
        if (chunk == null) return false;

        int startX = Math.max(minX, chunk[0] << 4);
        int startZ = Math.max(minZ, chunk[1] << 4);
        int endX = Math.min(maxX, (chunk[0] << 4) + 15);
        int endZ = Math.min(maxZ, (chunk[1] << 4) + 15);

        columnEditor.beforeChunk(new Location(world, startX, 0, startZ), new Location(world, endX, 0, endZ));
        for (int x = startX; x <= endX; x++) {
            for (int z = startZ; z <= endZ; z++) {
                columns.add(new int[]{x, z});
            }
        }
        return true;
    }

    void reportProgress() {
        int remainingChunks = unloadedChunks.size() + loadingChunks + loadedChunks.size() + (columns.isEmpty() ? 0 : 1);
        progress.accept(1 - (double) remainingChunks / totalChunks);
    }

    boolean isFinished() {
        return completableFuture.isDone()
                || unloadedChunks.isEmpty() && loadingChunks == 0 && loadedChunks.isEmpty() && columns.isEmpty();
    }
}
