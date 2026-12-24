package com.iridium.iridiumskyblock.listeners;

import com.cryptomorin.xseries.reflection.XReflection;
import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.database.Island;
import com.iridium.iridiumskyblock.managers.IslandManager;
import com.iridium.iridiumskyblock.utils.LocationUtils;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;

import java.util.Optional;

public class EntityPortalListener implements Listener {

    @EventHandler(ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {

        Entity entity = event.getEntity();

        Optional<Island> islandCheck = IridiumSkyblock.getInstance().getTeamManager().getTeamViaLocation(entity.getLocation());

        // We want to allow teleportation from a non-skyblock world into a skyblock world, or from no island to an island.
        // We don't care if the entity is not within an island.
        if(!islandCheck.isPresent()) {
            return;
        }

        World worldFrom = event.getFrom().getWorld();
        World worldTo = event.getTo().getWorld();

        IslandManager islandManager = IridiumSkyblock.getInstance().getIslandManager();

        // We don't care if the entity travels within the same world or dimension.
        if((worldTo != null) && (worldFrom == worldTo || worldFrom.getEnvironment() == worldTo.getEnvironment())) {
            return;
        }

        Island island = islandCheck.get();
        int level = island.getLevel();
        Location entityLocation = entity.getLocation();
        World.Environment destinationEnvironment;

        // ==================
        // |  NETHER CHECK  |
        // ==================

        if (entityLocation.getBlock().getType() != Material.END_PORTAL) {
            // We don't teleport if the Nether is disabled.
            if(worldTo == null && !islandManager.hasWorld(World.Environment.NETHER)) {
                event.setCancelled(true);
                return;
            }

            // We only teleport if the island's level allows it.
            if(level < IridiumSkyblock.getInstance().getConfiguration().netherUnlockLevel) {
                event.setCancelled(true);
                return;
            }

            // Set teleport location
            destinationEnvironment = worldFrom.getEnvironment() == World.Environment.NETHER ? World.Environment.NORMAL : World.Environment.NETHER;
        }

        // ===============
        // |  END CHECK  |
        // ===============

        else {
            // We don't teleport if the End is disabled.
            if(worldTo == null && !islandManager.hasWorld(World.Environment.THE_END)) {
                event.setCancelled(true);
                return;
            }

            // We only teleport if the island's level allows it.
            if(level < IridiumSkyblock.getInstance().getConfiguration().endUnlockLevel) {
                event.setCancelled(true);
                return;
            }

            // Set teleport location
            destinationEnvironment = worldFrom.getEnvironment() == World.Environment.THE_END ? World.Environment.NORMAL : World.Environment.THE_END;
        }

        World destination = islandManager.getWorld(island, destinationEnvironment);
        if (destination == null && islandManager.usesSlimeWorlds()) {
            event.setCancelled(true);
            // The entity is still in the portal and goes through once the world is loaded
            islandManager.loadWorld(island, destinationEnvironment).exceptionally(throwable -> {
                throwable.printStackTrace();
                return null;
            });
            return;
        }

        event.setTo(island.getCenter(destination));

        // Finalize the teleport
        Location location = LocationUtils.getSafeLocation(island.getCenter(destination), island);

        if (location == null) {
            event.setCancelled(true);
            return;
        }

        location.setY(location.getY() + 1);

        if (XReflection.supports(1,15)) {
            event.setCanCreatePortal(false);
        }
        event.setTo(location);
    }
}
