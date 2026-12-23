package com.iridium.iridiumskyblock.managers.tablemanagers;

import com.iridium.iridiumskyblock.managers.DatabaseKey;
import com.iridium.iridiumteams.database.TeamMission;
import com.j256.ormlite.dao.BaseDaoImpl;
import com.j256.ormlite.dao.Dao;
import com.j256.ormlite.dao.DaoManager;
import com.j256.ormlite.field.DatabaseFieldConfig;
import com.j256.ormlite.field.FieldType;
import com.j256.ormlite.support.ConnectionSource;
import com.j256.ormlite.table.DatabaseTableConfig;

import java.lang.reflect.Field;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Assigns mission ids itself, so new missions are usable before their insert has finished.
 */
public class TeamMissionTableManager extends ForeignIslandTableManager<String, TeamMission> {
    private final ConnectionSource connectionSource;
    private final FieldType idField;
    private final AtomicInteger lastId;

    public TeamMissionTableManager(DatabaseKey<String, TeamMission> databaseKey, ConnectionSource connectionSource) throws SQLException {
        this(databaseKey, connectionSource, createDao(connectionSource));
    }

    private TeamMissionTableManager(DatabaseKey<String, TeamMission> databaseKey, ConnectionSource connectionSource, BaseDaoImpl<TeamMission, Integer> dao) throws SQLException {
        super(databaseKey, connectionSource, dao);
        this.connectionSource = connectionSource;
        this.idField = dao.getTableInfo().getIdField();
        // Progress can outlive its mission, so those ids can't be reused either
        long lastMission = dao.queryRawValue("SELECT MAX(id) FROM team_mission");
        long lastMissionData = dao.queryRawValue("SELECT MAX(mission_id) FROM team_mission_data");
        this.lastId = new AtomicInteger((int) Math.max(lastMission, lastMissionData));
    }

    public void create(TeamMission teamMission) {
        try {
            idField.assignField(connectionSource, teamMission, lastId.incrementAndGet(), false, null);
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to assign a mission id", e);
        }
        addAndSaveAsync(teamMission);
    }

    private static BaseDaoImpl<TeamMission, Integer> createDao(ConnectionSource connectionSource) throws SQLException {
        String tableName = DatabaseTableConfig.extractTableName(connectionSource.getDatabaseType(), TeamMission.class);
        List<DatabaseFieldConfig> fields = new ArrayList<>();
        for (Class<?> clazz = TeamMission.class; clazz != null; clazz = clazz.getSuperclass()) {
            for (Field field : clazz.getDeclaredFields()) {
                DatabaseFieldConfig config = DatabaseFieldConfig.fromField(connectionSource.getDatabaseType(), tableName, field);
                if (config == null) continue;
                if (config.isGeneratedId()) config.setAllowGeneratedIdInsert(true);
                fields.add(config);
            }
        }
        Dao<TeamMission, Integer> dao = DaoManager.createDao(connectionSource, new DatabaseTableConfig<>(TeamMission.class, tableName, fields));
        return (BaseDaoImpl<TeamMission, Integer>) dao;
    }
}
