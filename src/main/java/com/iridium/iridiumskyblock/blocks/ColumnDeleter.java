package com.iridium.iridiumskyblock.blocks;

import com.iridium.iridiumcore.utils.ChunkUtils;
import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.database.Island;
import com.iridium.iridiumskyblock.database.User;
import com.iridium.iridiumskyblock.utils.LocationUtils;
import com.iridium.iridiumteams.managers.SupportManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.InventoryHolder;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public class ColumnDeleter implements ColumnEditor {

    private final World world;

    public ColumnDeleter(World world) {
        this.world = world;
    }

    @Override
    public CompletableFuture<Boolean> loadChunk(int chunkX, int chunkZ) {
        return ChunkUtils.getChunkAtAsync(world, chunkX, chunkZ, false).thenApply(Objects::nonNull);
    }

    @Override
    public void beforeChunk(Location minimum, Location maximum) {
        SupportManager<Island, User> supportManager = IridiumSkyblock.getInstance().getSupportManager();
        supportManager.getStackerSupport().forEach(stackerSupport -> stackerSupport.deleteStackedBlocks(minimum, maximum));
        supportManager.getSpawnerSupport().forEach(spawnerSupport -> spawnerSupport.deleteStackedSpawners(minimum, maximum));
    }

    @Override
    public void editColumn(int x, int z) {
        int minHeight = LocationUtils.getMinHeight(world);
        for (int y = LocationUtils.getHighestBlockY(world, x, z); y >= minHeight; y--) {
            Block block = world.getBlockAt(x, y, z);
            if (block.getType() == Material.AIR) continue;

            BlockState blockState = block.getState();
            if (blockState instanceof InventoryHolder) {
                ((InventoryHolder) blockState).getInventory().clear();
            }
            block.setType(Material.AIR, false);
        }
    }
}
