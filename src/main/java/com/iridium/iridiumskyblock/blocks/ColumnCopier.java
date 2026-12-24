package com.iridium.iridiumskyblock.blocks;

import com.iridium.iridiumcore.utils.ChunkUtils;
import com.iridium.iridiumskyblock.utils.LocationUtils;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public class ColumnCopier implements ColumnEditor {

    private final World source;
    private final World target;

    public ColumnCopier(World source, World target) {
        this.source = Objects.requireNonNull(source, "The regen world is not loaded");
        this.target = target;
    }

    @Override
    public CompletableFuture<Boolean> loadChunk(int chunkX, int chunkZ) {
        // An ungenerated chunk will get the same terrain from the world generator
        return ChunkUtils.getChunkAtAsync(target, chunkX, chunkZ, false).thenCompose(chunk -> {
            if (chunk == null) return CompletableFuture.completedFuture(false);
            return ChunkUtils.getChunkAtAsync(source, chunkX, chunkZ, true).thenApply(Objects::nonNull);
        });
    }

    @Override
    public void editColumn(int x, int z) {
        int minHeight = LocationUtils.getMinHeight(target);
        int maxHeight = Math.max(LocationUtils.getHighestBlockY(source, x, z), LocationUtils.getHighestBlockY(target, x, z));
        for (int y = maxHeight; y >= minHeight; y--) {
            BlockData blockData = source.getBlockAt(x, y, z).getBlockData();
            Block block = target.getBlockAt(x, y, z);
            if (!blockData.equals(block.getBlockData())) {
                block.setBlockData(blockData, false);
            }
        }
    }
}
