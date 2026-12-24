package com.iridium.iridiumskyblock.blocks;

import com.iridium.iridiumskyblock.IridiumSkyblock;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

public class AreaEditQueue {

    private final List<AreaEdit> areaEdits = new ArrayList<>();
    private BukkitTask task;

    public CompletableFuture<Void> submit(Location pos1, Location pos2, ColumnEditor columnEditor, DoubleConsumer progress) {
        AreaEdit areaEdit = new AreaEdit(pos1, pos2, columnEditor, progress);
        Bukkit.getScheduler().runTask(IridiumSkyblock.getInstance(), () -> {
            areaEdits.add(areaEdit);
            if (task == null) {
                task = Bukkit.getScheduler().runTaskTimer(IridiumSkyblock.getInstance(), this::tick, 0, 1);
            }
        });
        return areaEdit.getCompletableFuture();
    }

    private void tick() {
        int maxMillis = Math.max(1, IridiumSkyblock.getInstance().getConfiguration().islandBlocksMaxMillisPerTick);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxMillis);

        for (AreaEdit areaEdit : areaEdits) {
            runOrFail(areaEdit, () -> {
                areaEdit.loadChunks(deadline);
                return true;
            });
        }
        editColumns(deadline);
        areaEdits.forEach(AreaEdit::reportProgress);
        completeFinishedEdits();

        if (areaEdits.isEmpty()) {
            task.cancel();
            task = null;
        }
    }

    private void editColumns(long deadline) {
        boolean edited = true;
        while (edited) {
            edited = false;
            for (AreaEdit areaEdit : areaEdits) {
                if (areaEdit.isFinished()) continue;
                edited |= runOrFail(areaEdit, areaEdit::editNextColumn);
                if (System.nanoTime() - deadline >= 0) return;
            }
        }
    }

    private void completeFinishedEdits() {
        List<AreaEdit> finishedEdits = new ArrayList<>();
        areaEdits.removeIf(areaEdit -> areaEdit.isFinished() && finishedEdits.add(areaEdit));
        finishedEdits.forEach(areaEdit -> areaEdit.getCompletableFuture().complete(null));
    }

    private boolean runOrFail(AreaEdit areaEdit, BooleanSupplier supplier) {
        try {
            return supplier.getAsBoolean();
        } catch (Throwable throwable) {
            areaEdit.getCompletableFuture().completeExceptionally(throwable);
            return false;
        }
    }
}
