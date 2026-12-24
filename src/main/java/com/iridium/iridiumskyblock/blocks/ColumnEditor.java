package com.iridium.iridiumskyblock.blocks;

import org.bukkit.Location;

import java.util.concurrent.CompletableFuture;

public interface ColumnEditor {

    CompletableFuture<Boolean> loadChunk(int chunkX, int chunkZ);

    default void beforeChunk(Location minimum, Location maximum) {
    }

    void editColumn(int x, int z);
}
