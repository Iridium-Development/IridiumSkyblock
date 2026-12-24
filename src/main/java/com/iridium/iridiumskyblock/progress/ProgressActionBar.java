package com.iridium.iridiumskyblock.progress;

import com.cryptomorin.xseries.messages.ActionBar;
import com.iridium.iridiumcore.utils.StringUtils;
import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.configs.Messages;
import com.iridium.iridiumskyblock.database.User;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public class ProgressActionBar {

    private static final int SEGMENTS = 30;
    private static final long UPDATE_INTERVAL_TICKS = 4;

    private final List<User> viewers;
    private final BukkitTask task;
    private volatile Stage stage;

    public ProgressActionBar(List<User> viewers) {
        this.viewers = viewers;
        this.task = Bukkit.getScheduler().runTaskTimer(IridiumSkyblock.getInstance(), this::update, 0, UPDATE_INTERVAL_TICKS);
    }

    public Progress startStage(String message) {
        Progress progress = new Progress();
        stage = new Stage(message, progress);
        return progress;
    }

    public void stop() {
        task.cancel();
        Bukkit.getScheduler().runTask(IridiumSkyblock.getInstance(), () -> forEachViewer(ActionBar::clearActionBar));
    }

    private void update() {
        Stage currentStage = stage;
        if (currentStage == null) return;

        String text = StringUtils.color(currentStage.format());
        forEachViewer(player -> ActionBar.sendActionBar(player, text));
    }

    private void forEachViewer(Consumer<Player> consumer) {
        viewers.stream().map(User::getPlayer).filter(Objects::nonNull).forEach(consumer);
    }

    private static class Stage {

        private final String message;
        private final Progress progress;

        private Stage(String message, Progress progress) {
            this.message = message;
            this.progress = progress;
        }

        private String format() {
            Messages messages = IridiumSkyblock.getInstance().getMessages();
            double fraction = progress.getFraction();
            int filledSegments = (int) (fraction * SEGMENTS);
            String bar = messages.progressBarFilledColor + segments(filledSegments)
                    + messages.progressBarEmptyColor + segments(SEGMENTS - filledSegments);
            return message
                    .replace("%progress_bar%", bar)
                    .replace("%progress%", String.valueOf((int) (fraction * 100)));
        }

        private static String segments(int amount) {
            return String.join("", Collections.nCopies(amount, "|"));
        }
    }
}
