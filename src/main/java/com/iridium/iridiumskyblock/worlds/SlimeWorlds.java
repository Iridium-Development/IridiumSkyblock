package com.iridium.iridiumskyblock.worlds;

import com.infernalsuite.asp.api.AdvancedSlimePaperAPI;
import com.infernalsuite.asp.api.exceptions.UnknownWorldException;
import com.infernalsuite.asp.api.loaders.SlimeLoader;
import com.infernalsuite.asp.api.world.SlimeWorld;
import com.infernalsuite.asp.api.world.SlimeWorldInstance;
import com.infernalsuite.asp.api.world.properties.SlimeProperties;
import com.infernalsuite.asp.api.world.properties.SlimePropertyMap;
import com.iridium.iridiumcore.utils.TeleportUtils;
import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.configs.Generators;
import com.iridium.iridiumskyblock.managers.IslandManager;
import com.iridium.iridiumskyblock.utils.PlayerUtils;
import com.iridium.iridiumteams.database.NamedWorldLocation;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Creates, loads, saves and deletes the slime worlds of islands.
 * Only touch this class on Advanced Slime Paper, its API doesn't exist on other servers.
 */
public class SlimeWorlds implements Listener {

    private static final long UNLOAD_CHECK_TICKS = 200;
    private static final long UNLOAD_AFTER_MILLIS = TimeUnit.MINUTES.toMillis(1);

    private final IridiumSkyblock plugin;
    private final SlimeLoader loader;
    private final AdvancedSlimePaperAPI api = AdvancedSlimePaperAPI.instance();
    private final NamespacedKey quitLocationKey;
    private final Executor mainThread;

    private final Map<String, CompletableFuture<?>> pendingOperations = new ConcurrentHashMap<>();
    private final Map<String, Long> lastUsed = new ConcurrentHashMap<>();
    private final Set<String> keptLoaded = ConcurrentHashMap.newKeySet();
    private final Set<CompletableFuture<Void>> runningSaves = ConcurrentHashMap.newKeySet();

    public SlimeWorlds(IridiumSkyblock plugin) throws SQLException {
        this.plugin = plugin;
        this.loader = new DatabaseSlimeLoader(plugin.getDatabaseManager().createIslandWorldsDao());
        this.quitLocationKey = new NamespacedKey(plugin, "quit_location");
        this.mainThread = task -> Bukkit.getScheduler().runTask(plugin, task);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::unloadUnusedWorlds, UNLOAD_CHECK_TICKS, UNLOAD_CHECK_TICKS);
    }

    public CompletableFuture<World> load(String worldName, World.Environment environment) {
        return queue(worldName, () -> {
            World loadedWorld = Bukkit.getWorld(worldName);
            if (loadedWorld != null) {
                lastUsed.put(worldName, System.currentTimeMillis());
                return CompletableFuture.completedFuture(loadedWorld);
            }
            SlimePropertyMap properties = createProperties(environment);
            return supplyAsync(() -> read(worldName, properties)).thenApplyAsync(this::addToServer, mainThread);
        });
    }

    /**
     * Replaces the world with an empty one, which stays loaded until {@link #finishCreating(String)} is called.
     * What was stored before is only overwritten by the next save.
     */
    public CompletableFuture<World> create(String worldName, World.Environment environment) {
        return queue(worldName, () -> CompletableFuture.supplyAsync(() -> {
            keptLoaded.add(worldName);
            discard(worldName);
            return addToServer(api.createEmptyWorld(worldName, false, createProperties(environment), loader));
        }, mainThread));
    }

    public CompletableFuture<Void> finishCreating(String worldName) {
        keptLoaded.remove(worldName);
        SlimeWorldInstance world = api.getLoadedWorld(worldName);
        if (world == null) return CompletableFuture.completedFuture(null);
        return supplyAsync(() -> {
            api.saveWorld(world);
            return null;
        });
    }

    public CompletableFuture<Void> delete(String worldName) {
        return queue(worldName, () -> CompletableFuture.runAsync(() -> discard(worldName), mainThread)
                .thenCompose(unused -> supplyAsync(() -> {
                    try {
                        loader.deleteWorld(worldName);
                    } catch (UnknownWorldException ignored) {
                        // Worlds are only stored once they have been used
                    }
                    return null;
                })));
    }

    public void shutdown() {
        for (SlimeWorldInstance world : getIslandWorlds()) {
            for (Player player : new ArrayList<>(world.getBukkitWorld().getPlayers())) {
                rememberQuitLocation(player);
                player.teleport(PlayerUtils.getServerSpawn(player));
            }
            if (!unloadAndSave(world)) saveOnMainThread(world);
        }
        new ArrayList<>(runningSaves).forEach(save -> save.exceptionally(throwable -> null).join());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (plugin.getIslandManager().isInSkyblockWorld(event.getPlayer().getWorld())) rememberQuitLocation(event.getPlayer());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String quitLocation = player.getPersistentDataContainer().get(quitLocationKey, PersistentDataType.STRING);
        if (quitLocation == null) return;
        player.getPersistentDataContainer().remove(quitLocationKey);

        IslandManager islandManager = plugin.getIslandManager();
        Location location = NamedWorldLocation.deserialize(quitLocation);
        if (islandManager.getTeamViaLocation(location).filter(island -> islandManager.canVisit(player, island)).isPresent()) {
            islandManager.whenWorldReady(location, () -> TeleportUtils.teleportAsync(player, location));
        } else {
            player.teleport(PlayerUtils.getServerSpawn(player));
        }
    }

    // Slime worlds get a new id every time they load, so the server can't put players back in them by itself
    private void rememberQuitLocation(Player player) {
        player.getPersistentDataContainer().set(quitLocationKey, PersistentDataType.STRING, NamedWorldLocation.serialize(player.getLocation()));
    }

    private void unloadUnusedWorlds() {
        long now = System.currentTimeMillis();
        for (SlimeWorldInstance world : getIslandWorlds()) {
            String worldName = world.getName();
            if (keptLoaded.contains(worldName) || pendingOperations.containsKey(worldName) || !world.getBukkitWorld().getPlayers().isEmpty()) {
                lastUsed.put(worldName, now);
            } else if (now - lastUsed.computeIfAbsent(worldName, unused -> now) >= UNLOAD_AFTER_MILLIS) {
                unloadAndSave(world);
            }
        }
    }

    private boolean unloadAndSave(SlimeWorldInstance world) {
        String worldName = world.getName();
        // Saving a copy after unloading reports errors, Advanced Slime Paper only logs them for loaded worlds
        SlimeWorld copy = world.getSerializableCopy();
        if (!Bukkit.unloadWorld(world.getBukkitWorld(), false)) return false;
        lastUsed.remove(worldName);

        CompletableFuture<Void> save = supplyAsync(() -> {
            api.saveWorld(copy);
            return null;
        });
        runningSaves.add(save);
        save.whenComplete((unused, throwable) -> runningSaves.remove(save));
        queue(worldName, () -> save.handle((unused, throwable) -> throwable).thenCompose(throwable -> {
            if (throwable == null) return CompletableFuture.completedFuture(null);
            plugin.getLogger().log(Level.SEVERE, "Could not save " + worldName + ", it stays loaded so nothing is lost. Trying again soon.", throwable);
            return CompletableFuture.supplyAsync(() -> addToServer(copy), mainThread);
        }));
        return true;
    }

    private void saveOnMainThread(SlimeWorldInstance world) {
        try {
            api.saveWorld(world);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not save " + world.getName(), exception);
        }
    }

    private void discard(String worldName) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) return;
        new ArrayList<>(world.getPlayers()).forEach(player -> player.teleport(PlayerUtils.getServerSpawn(player)));
        if (!Bukkit.unloadWorld(world, false)) throw new IllegalStateException("Could not unload " + worldName);
        lastUsed.remove(worldName);
    }

    private SlimeWorld read(String worldName, SlimePropertyMap properties) throws Exception {
        try {
            return api.readWorld(loader, worldName, false, properties);
        } catch (UnknownWorldException exception) {
            return api.createEmptyWorld(worldName, false, properties, loader);
        }
    }

    private World addToServer(SlimeWorld slimeWorld) {
        World world = api.loadWorld(slimeWorld, true).getBukkitWorld();
        copyMainWorldSettings(world);
        lastUsed.put(slimeWorld.getName(), System.currentTimeMillis());
        return world;
    }

    private void copyMainWorldSettings(World world) {
        World mainWorld = Bukkit.getWorlds().get(0);
        for (String gameRule : mainWorld.getGameRules()) {
            copyGameRule(findGameRule(gameRule), mainWorld, world);
        }
        if (world.getEnvironment() == World.Environment.NORMAL) world.setFullTime(mainWorld.getFullTime());
    }

    private <T> void copyGameRule(GameRule<T> gameRule, World from, World to) {
        T value = from.getGameRuleValue(gameRule);
        if (value != null) to.setGameRule(gameRule, value);
    }

    // GameRule is an interface on Spigot and a class on Paper, so calling its methods directly fails on one of them
    private GameRule<?> findGameRule(String name) {
        try {
            return (GameRule<?>) GameRule.class.getMethod("getByName", String.class).invoke(null, name);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private SlimePropertyMap createProperties(World.Environment environment) {
        SlimePropertyMap properties = new SlimePropertyMap();
        properties.setValue(SlimeProperties.ENVIRONMENT, environment.name().toLowerCase(Locale.ROOT));
        properties.setValue(SlimeProperties.DEFAULT_BIOME, "minecraft:" + getGeneratorWorld(environment).biome.name().toLowerCase(Locale.ROOT));
        properties.setValue(SlimeProperties.DIFFICULTY, Bukkit.getWorlds().get(0).getDifficulty().name().toLowerCase(Locale.ROOT));
        properties.setValue(SlimeProperties.SEA_LEVEL, 63);
        properties.setValue(SlimeProperties.SAVE_POI, true);
        properties.setValue(SlimeProperties.SAVE_BLOCK_TICKS, true);
        properties.setValue(SlimeProperties.SAVE_FLUID_TICKS, true);

        // Empty chunks are dropped by default and would lose the biome of the island
        properties.setValue(SlimeProperties.CHUNK_PRUNING, "never");
        int radius = (plugin.getConfiguration().distance >> 5) + 1;
        properties.setValue(SlimeProperties.SHOULD_LIMIT_SAVE, true);
        properties.setValue(SlimeProperties.SAVE_MIN_X, -radius);
        properties.setValue(SlimeProperties.SAVE_MIN_Z, -radius);
        properties.setValue(SlimeProperties.SAVE_MAX_X, radius);
        properties.setValue(SlimeProperties.SAVE_MAX_Z, radius);
        return properties;
    }

    private Generators.SkyblockGeneratorWorld getGeneratorWorld(World.Environment environment) {
        Generators.SkyblockGeneratorConfig generator = plugin.getGenerators().skyblockGenerator;
        switch (environment) {
            case NETHER:
                return generator.nether;
            case THE_END:
                return generator.end;
            default:
                return generator.overworld;
        }
    }

    private List<SlimeWorldInstance> getIslandWorlds() {
        List<SlimeWorldInstance> worlds = new ArrayList<>(api.getLoadedWorlds());
        worlds.removeIf(world -> !plugin.getIslandManager().isInSkyblockWorld(world.getBukkitWorld()));
        return worlds;
    }

    private synchronized <T> CompletableFuture<T> queue(String worldName, Supplier<CompletableFuture<T>> operation) {
        CompletableFuture<?> previous = pendingOperations.getOrDefault(worldName, CompletableFuture.completedFuture(null));
        CompletableFuture<T> result = previous.handle((unused, throwable) -> null).thenCompose(unused -> operation.get());
        pendingOperations.put(worldName, result);
        result.whenComplete((unused, throwable) -> pendingOperations.remove(worldName, result));
        return result;
    }

    private static <T> CompletableFuture<T> supplyAsync(Callable<T> callable) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return callable.call();
            } catch (Exception exception) {
                throw new CompletionException(exception);
            }
        });
    }
}
