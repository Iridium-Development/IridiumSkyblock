package com.iridium.iridiumskyblock.worlds;

import com.infernalsuite.asp.api.exceptions.UnknownWorldException;
import com.infernalsuite.asp.api.loaders.SlimeLoader;
import com.iridium.iridiumskyblock.database.IslandWorld;
import com.j256.ormlite.dao.Dao;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Collectors;

public class DatabaseSlimeLoader implements SlimeLoader {

    private final Dao<IslandWorld, String> dao;

    public DatabaseSlimeLoader(Dao<IslandWorld, String> dao) {
        this.dao = dao;
    }

    @Override
    public byte[] readWorld(String worldName) throws UnknownWorldException, IOException {
        try {
            IslandWorld islandWorld = dao.queryForId(worldName);
            if (islandWorld == null) throw new UnknownWorldException(worldName);
            return islandWorld.getWorldData();
        } catch (SQLException exception) {
            throw new IOException("Could not read " + worldName + " from the database", exception);
        }
    }

    @Override
    public boolean worldExists(String worldName) throws IOException {
        try {
            return dao.idExists(worldName);
        } catch (SQLException exception) {
            throw new IOException("Could not look up " + worldName + " in the database", exception);
        }
    }

    @Override
    public List<String> listWorlds() throws IOException {
        try {
            return dao.queryBuilder().selectColumns("world_name").query().stream()
                    .map(IslandWorld::getWorldName)
                    .collect(Collectors.toList());
        } catch (SQLException exception) {
            throw new IOException("Could not list the worlds in the database", exception);
        }
    }

    @Override
    public synchronized void saveWorld(String worldName, byte[] data) throws IOException {
        try {
            dao.createOrUpdate(new IslandWorld(worldName, data));
            commit();
        } catch (SQLException exception) {
            throw new IOException("Could not save " + worldName + " (" + data.length + " bytes) to the database. "
                    + "On MySQL, max_allowed_packet must be larger than that", exception);
        }
    }

    @Override
    public synchronized void deleteWorld(String worldName) throws UnknownWorldException, IOException {
        try {
            int deleted = dao.deleteById(worldName);
            commit();
            if (deleted == 0) throw new UnknownWorldException(worldName);
        } catch (SQLException exception) {
            throw new IOException("Could not delete " + worldName + " from the database", exception);
        }
    }

    // The other tables turn auto commit off on the connection they all share
    private void commit() throws SQLException {
        dao.commit(dao.getConnectionSource().getReadWriteConnection(dao.getTableName()));
    }
}
