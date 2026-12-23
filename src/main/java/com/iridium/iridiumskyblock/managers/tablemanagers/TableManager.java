package com.iridium.iridiumskyblock.managers.tablemanagers;

import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.managers.DatabaseKey;
import com.iridium.iridiumteams.database.DatabaseObject;
import com.j256.ormlite.dao.Dao;
import com.j256.ormlite.dao.DaoManager;
import com.j256.ormlite.support.ConnectionSource;
import com.j256.ormlite.support.DatabaseConnection;
import com.j256.ormlite.table.TableUtils;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;

public class TableManager<Key, Value extends DatabaseObject, ID> {
    private final ConcurrentHashMap<Key, Value> entries = new ConcurrentHashMap<>();
    private final Dao<Value, ID> dao;
    private final DatabaseKey<Key, Value> databaseKey;
    private final static Lock lock = new ReentrantLock();

    private final ConnectionSource connectionSource;
    private CompletableFuture<Void> pendingWrites = CompletableFuture.completedFuture(null);

    public TableManager(DatabaseKey<Key, Value> databaseKey, ConnectionSource connectionSource, Class<Value> clazz) throws SQLException {
        this(databaseKey, connectionSource, DaoManager.<Dao<Value, ID>, Value>createDao(connectionSource, clazz));
    }

    protected TableManager(DatabaseKey<Key, Value> databaseKey, ConnectionSource connectionSource, Dao<Value, ID> dao) throws SQLException {
        this.connectionSource = connectionSource;
        this.databaseKey = databaseKey;
        this.dao = dao;
        this.dao.setAutoCommit(getDatabaseConnection(), false);

        // createTableIfNotExists also issues CREATE INDEX without IF NOT EXISTS on MySQL,
        // which fails with "Duplicate key name" once the table exists (#1151).
        if (!dao.isTableExists()) {
            TableUtils.createTable(dao);
        }
        dao.queryForAll().forEach(this::addEntry);
        getEntries().forEach(value -> value.setChanged(false));
    }

    public void save() {
        queueSave().join();
    }

    private synchronized CompletableFuture<Void> queueSave() {
        List<Value> entryList = getEntries();
        return queueWrite(() -> {
            for (Value t : entryList) {
                if (!t.isChanged()) continue;
                dao.createOrUpdate(t);
                t.setChanged(false);
            }
            return null;
        });
    }

    public void save(Value value) {
        try {
            // Queued writes must finish first, or re-created rows hit unique constraint errors
            getPendingWrites().join();
            if (!lock.tryLock(5, TimeUnit.SECONDS)) {
                IridiumSkyblock.getInstance().getLogger().warning("Warning: Lock acquisition took more than 5 second in save(value) method.");
            }
            try {
                if (!value.isChanged()) return;
                dao.createOrUpdate(value);
                dao.commit(getDatabaseConnection());
                value.setChanged(false);
            } finally {
                lock.unlock();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    protected synchronized CompletableFuture<Void> addAndSaveAsync(Value value) {
        addEntry(value);
        return queueWrite(() -> {
            value.setChanged(false);
            try {
                return dao.createOrUpdate(value);
            } catch (SQLException e) {
                value.setChanged(true);
                throw e;
            }
        });
    }

    public synchronized CompletableFuture<Void> delete(Value value) {
        entries.remove(databaseKey.getKey(value), value);
        return queueWrite(() -> dao.delete(value));
    }

    public synchronized CompletableFuture<Void> delete(Collection<Value> values) {
        values.forEach(value -> entries.remove(databaseKey.getKey(value), value));
        return queueWrite(() -> dao.delete(values));
    }

    private CompletableFuture<Void> queueWrite(Callable<?> write) {
        pendingWrites = pendingWrites.thenRunAsync(() -> {
            try {
                if (!lock.tryLock(5, TimeUnit.SECONDS)) {
                    IridiumSkyblock.getInstance().getLogger().warning("Warning: Lock acquisition took more than 5 second in queued write.");
                }
                try {
                    write.call();
                    dao.commit(getDatabaseConnection());
                } finally {
                    lock.unlock();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).exceptionally(throwable -> {
            throwable.printStackTrace();
            return null;
        });
        return pendingWrites;
    }

    private synchronized CompletableFuture<Void> getPendingWrites() {
        return pendingWrites;
    }

    public void addEntry(Value value) {
        try {
            entries.put(databaseKey.getKey(value), value);
        }catch (Exception e) {
            IridiumSkyblock.getInstance().getLogger().warning("Warning: Deleting "+value.getClass().getName()+" record because "+e.getMessage());
            CompletableFuture.runAsync(() -> {
                try {
                    if (!lock.tryLock(5, TimeUnit.SECONDS)) {
                        IridiumSkyblock.getInstance().getLogger().warning("Warning: Lock acquisition took more than 5 second in delete(value) method.");
                    }
                    try {
                        dao.delete(value);
                        dao.commit(getDatabaseConnection());
                    } finally {
                        lock.unlock();
                    }
                } catch (Exception ex1) {
                    ex1.printStackTrace();
                }
            });
        }
    }

    public List<Value> getEntries(Function<? super Value, Boolean> searchFunction) {
        return entries.values().stream().filter(searchFunction::apply).collect(Collectors.toList());
    }

    public List<Value> getEntries() {
        return new ArrayList<>(entries.values());
    }

    public Optional<Value> getEntry(Key key) {
        if(key == null) return Optional.empty();
        return Optional.ofNullable(entries.get(key));
    }

    public Optional<Value> getEntry(Value value) {
        return getEntry(databaseKey.getKey(value));
    }

    public Optional<Value> getEntry(Function<? super Value, Boolean> searchFunction) {
        return entries.values().stream().filter(searchFunction::apply).findFirst();
    }

    private DatabaseConnection getDatabaseConnection() throws SQLException {
        return connectionSource.getReadWriteConnection(null);
    }
}
