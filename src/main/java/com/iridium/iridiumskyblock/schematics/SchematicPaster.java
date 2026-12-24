package com.iridium.iridiumskyblock.schematics;

import org.bukkit.Location;

import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;

public interface SchematicPaster {
    void paste(File file, Location location, Boolean ignoreAirBlock, CompletableFuture<Void> completableFuture);

    default void paste(File file, Location location, Boolean ignoreAirBlock, CompletableFuture<Void> completableFuture, DoubleConsumer progress) {
        paste(file, location, ignoreAirBlock, completableFuture);
    }

    void clearCache();

}
