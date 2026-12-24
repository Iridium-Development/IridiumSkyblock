package com.iridium.iridiumskyblock.listeners;

import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.database.Island;
import com.iridium.iridiumskyblock.utils.PlayerUtils;
import lombok.AllArgsConstructor;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.Optional;

@AllArgsConstructor
public class PlayerRespawnEventListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerRespawnEvent(PlayerRespawnEvent event) {

        if (!IridiumSkyblock.getInstance().getConfiguration().spawnOnIsland) return;
        if (!event.isBedSpawn() && !event.isAnchorSpawn()) {
            Location spawn = PlayerUtils.getSpawn(event.getPlayer());
            if (spawn.getWorld() == null) {
                event.setRespawnLocation(PlayerUtils.getServerSpawn(event.getPlayer()));
                PlayerUtils.teleportSpawn(event.getPlayer());
                return;
            }
            event.setRespawnLocation(spawn);
        }

        Optional<Island> island = IridiumSkyblock.getInstance().getTeamManager().getTeamViaPlayerLocation(event.getPlayer(), event.getRespawnLocation());
        if (!island.isPresent()) return;

        if (!IridiumSkyblock.getInstance().getIslandManager().canVisit(event.getPlayer(), island.get())) event.setRespawnLocation(PlayerUtils.getSpawn(event.getPlayer()));
    }
}
