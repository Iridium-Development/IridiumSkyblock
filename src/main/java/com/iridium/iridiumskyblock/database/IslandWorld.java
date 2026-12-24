package com.iridium.iridiumskyblock.database;

import com.j256.ormlite.field.DataType;
import com.j256.ormlite.field.DatabaseField;
import com.j256.ormlite.table.DatabaseTable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@DatabaseTable(tableName = "island_worlds")
public class IslandWorld {

    @DatabaseField(columnName = "world_name", id = true, canBeNull = false)
    private String worldName;

    @DatabaseField(columnName = "world_data", dataType = DataType.BYTE_ARRAY, columnDefinition = "LONGBLOB NOT NULL")
    private byte[] worldData;
}
