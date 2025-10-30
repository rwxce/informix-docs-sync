package rwxce.informixsync.services;

import rwxce.informixsync.models.SyncLog;
import rwxce.informixsync.models.ColumnInfo;
import rwxce.informixsync.utils.DatabaseUtils;

import java.sql.*;
import java.util.List;
import java.util.ArrayList;

/**
 * Service class responsible for synchronizing the changes between Informix and PostgreSQL.
 * It applies the detected changes, including table and column modifications, additions, and deletions.
 */
public class SyncService {
    private final DatabaseUtils db;

    /**
     * Constructor for the SyncService class.
     *
     * @param db DatabaseUtils object for handling database connections.
     */
    public SyncService(DatabaseUtils db) {
        this.db = db;
    }

    /**
     * Applies the changes detected in the columns and synchronizes them in the PostgreSQL database.
     * It handles inserts, updates, and deletions (both tables and columns).
     *
     * @param changes A list of ColumnInfo objects representing the changes to apply.
     * @param dbName The name of the PostgreSQL database to sync the changes into.
     * @return A list of SyncLog objects representing the actions taken during synchronization.
     * @throws SQLException If any SQL error occurs during the sync operation.
     */
    public List<SyncLog> applyChanges(List<ColumnInfo> changes, String dbName) throws SQLException {
        Connection conn = db.getPostgresConn();
        conn.setAutoCommit(false);

        List<SyncLog> logs = new ArrayList<>();
        int dbId = ensureDatabaseExists(conn, dbName);

        String lastTable = null;
        int tableId = -1;

        for (ColumnInfo c : changes) {
            boolean updated;

            // Handle DELETE_TABLE type: Remove the table and all its columns
            if ("DELETE_TABLE".equalsIgnoreCase(c.getType())) {
                updated = deleteTable(conn, dbId, c.getTable());
                if (updated)
                    logs.add(new SyncLog(dbName, "DELETE_TABLE",
                            String.format("Removed table %s", c.getTable())));
                continue; // Skip further processing for this change
            }

            // Handle columns: Insert or update
            if (!c.getTable().equals(lastTable)) {
                String[] parts = c.getTable().split("\\.", 2);
                String owner = parts.length > 1 ? parts[0] : null;
                String tableName = parts.length > 1 ? parts[1] : parts[0];
                tableId = ensureTableExists(conn, dbId, owner, tableName);
                lastTable = c.getTable();
            }

            // Handle column deletion
            if ("DELETE".equalsIgnoreCase(c.getType())) {
                updated = deleteColumn(conn, tableId, c);
                if (updated)
                    logs.add(new SyncLog(dbName, "DELETE",
                            String.format("Removed column %s.%s", c.getTable(), c.getName())));
            } else {
                updated = insertOrUpdateColumn(conn, tableId, c);
                if (updated)
                    logs.add(new SyncLog(dbName, "SYNC",
                            String.format("Updated column %s.%s (%s)", c.getTable(), c.getName(), c.getType())));
            }
        }
        conn.commit();
        System.out.printf("Synced %d changes into PostgreSQL for DB: %s%n", logs.size(), dbName);
        return logs;
    }

    /**
     * Ensures the specified database exists in PostgreSQL, creating it if necessary.
     * If the database already exists, it updates the last sync timestamp.
     *
     * @param conn The connection to PostgreSQL.
     * @param dbName The name of the database to check or create.
     * @return The database ID of the PostgreSQL database.
     * @throws SQLException If any SQL error occurs during the operation.
     */
    private int ensureDatabaseExists(Connection conn, String dbName) throws SQLException {
        String sql = """
            INSERT INTO databases (name)
            VALUES (?)
            ON CONFLICT (name)
            DO UPDATE SET last_sync = NOW()
            RETURNING id
        """;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, dbName);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getInt("id");
        }
        throw new SQLException("Failed to ensure database exists for " + dbName);
    }

    /**
     * Ensures the specified table exists in PostgreSQL, creating it if necessary.
     * If the table already exists, it updates the last sync timestamp.
     *
     * @param conn The connection to PostgreSQL.
     * @param dbId The database ID in PostgreSQL.
     * @param owner The owner of the table.
     * @param tableName The name of the table.
     * @return The table ID in PostgreSQL.
     * @throws SQLException If any SQL error occurs during the operation.
     */
    private int ensureTableExists(Connection conn, int dbId, String owner, String tableName) throws SQLException {
        String sql = """
            INSERT INTO tables (db_id, owner, table_name)
            VALUES (?, ?, ?)
            ON CONFLICT (db_id, owner, table_name)
            DO UPDATE SET last_sync = NOW()
            RETURNING id
        """;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, dbId);
            ps.setString(2, owner);
            ps.setString(3, tableName);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getInt("id");
        }
        throw new SQLException("Failed to ensure table exists for " + tableName);
    }

    /**
     * Inserts or updates a column in the PostgreSQL database.
     * If the column already exists, its data type is updated.
     *
     * @param conn The connection to PostgreSQL.
     * @param tableId The table ID in PostgreSQL.
     * @param c The ColumnInfo object representing the column to insert or update.
     * @return True if the column was inserted or updated, false otherwise.
     * @throws SQLException If any SQL error occurs during the operation.
     */
    private boolean insertOrUpdateColumn(Connection conn, int tableId, ColumnInfo c) throws SQLException {
        String sql = """
            INSERT INTO columns (table_id, column_name, data_type, last_sync)
            VALUES (?, ?, ?, NOW())
            ON CONFLICT (table_id, column_name)
            DO UPDATE SET
                data_type = EXCLUDED.data_type,
                last_sync = NOW()
        """;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tableId);
            ps.setString(2, c.getName());
            ps.setString(3, c.getType());
            int affected = ps.executeUpdate();
            return affected > 0;
        }
    }

    /**
     * Deletes a table and its associated columns from the PostgreSQL database.
     *
     * @param conn The connection to PostgreSQL.
     * @param dbId The database ID in PostgreSQL.
     * @param fullName The full name of the table (owner.table_name).
     * @return True if the table and its columns were successfully deleted, false otherwise.
     * @throws SQLException If any SQL error occurs during the operation.
     */
    private boolean deleteTable(Connection conn, int dbId, String fullName) throws SQLException {
        String[] parts = fullName.split("\\.", 2);
        String owner = parts.length > 1 ? parts[0] : null;
        String tableName = parts.length > 1 ? parts[1] : parts[0];

        // Delete associated columns
        String deleteColumns = """
            DELETE FROM columns
            WHERE table_id IN (
                SELECT id FROM tables WHERE db_id = ? AND owner = ? AND table_name = ?
            )
        """;

        try (PreparedStatement ps = conn.prepareStatement(deleteColumns)) {
            ps.setInt(1, dbId);
            ps.setString(2, owner);
            ps.setString(3, tableName);
            ps.executeUpdate();
        }

        // Delete the table itself
        String deleteTable = """
            DELETE FROM tables
            WHERE db_id = ? AND owner = ? AND table_name = ?
        """;

        try (PreparedStatement ps = conn.prepareStatement(deleteTable)) {
            ps.setInt(1, dbId);
            ps.setString(2, owner);
            ps.setString(3, tableName);
            int affected = ps.executeUpdate();

            if (affected > 0) {
                conn.commit();
                System.out.printf("Removed table %s.%s from PostgreSQL mirror%n", owner, tableName);
                return true;
            }
            return false;
        }
    }

    /**
     * Deletes a column from the PostgreSQL database.
     *
     * @param conn The connection to PostgreSQL.
     * @param tableId The table ID in PostgreSQL.
     * @param c The ColumnInfo object representing the column to delete.
     * @return True if the column was successfully deleted, false otherwise.
     * @throws SQLException If any SQL error occurs during the operation.
     */
    private boolean deleteColumn(Connection conn, int tableId, ColumnInfo c) throws SQLException {
        String sql = "DELETE FROM columns WHERE table_id = ? AND column_name = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tableId);
            ps.setString(2, c.getName());
            int affected = ps.executeUpdate();
            return affected > 0;
        }
    }
}