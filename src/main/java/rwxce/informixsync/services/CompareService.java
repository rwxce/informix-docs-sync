package rwxce.informixsync.services;

import rwxce.informixsync.models.TableInfo;
import rwxce.informixsync.models.ColumnInfo;
import rwxce.informixsync.utils.DatabaseUtils;

import java.sql.*;
import java.util.*;

/**
 * Service responsible for comparing the structure of an Informix database
 * with its synchronized PostgreSQL mirror.
 *
 * This class detects schema differences such as:
 * - New tables or columns added in Informix
 * - Modified column data types
 * - Deleted tables or columns
 *
 * Additionally (custom extension):
 * - New tables detected in Informix but missing in PostgreSQL are marked as NEW_TABLE,
 *   and all their columns are added as changes.
 */
public class CompareService {
    private final DatabaseUtils db;

    /**
     * Constructs a new {@code CompareService} instance.
     *
     * @param db the {@link DatabaseUtils} instance providing database connections.
     */
    public CompareService(DatabaseUtils db) {
        this.db = db;
    }

        /**
     * Compares the structure of an Informix database with its synchronized
     * PostgreSQL mirror and detects all relevant schema differences.
     *
     * This method detects the following changes:
     * - New columns added in Informix that do not exist in PostgreSQL
     * - Existing columns whose data type has been modified
     * - Columns that exist in PostgreSQL but no longer exist in Informix
     * - Tables that exist in PostgreSQL but no longer exist in Informix
     * - Tables that exist in Informix but are missing in PostgreSQL
     *
     * Detected changes are returned as {@link ColumnInfo} objects.
     * Special marker types are used to represent non-column operations:
     * - DELETE: column removed from Informix
     * - DELETE_TABLE: table removed from Informix
     * - NEW_TABLE: table newly detected in Informix
     *
     * @param informixData list of {@link TableInfo} objects representing
     *                     the current Informix schema
     * @param dbName name of the PostgreSQL database to compare against
     * @return list of {@link ColumnInfo} describing all detected schema changes
     * @throws SQLException if a database access error occurs during comparison
     */
    public List<ColumnInfo> detectChanges(List<TableInfo> informixData, String dbName) throws SQLException {
        List<ColumnInfo> changes = new ArrayList<>();

        // 1) Retrieve current PostgreSQL structure (owner.table.column -> data_type)
        String query = """
            SELECT t.owner, t.table_name, c.column_name, c.data_type
            FROM columns c
            JOIN tables t ON c.table_id = t.id
            JOIN databases d ON t.db_id = d.id
            WHERE d.name = ?
        """;

        Map<String, String> existingColumns = new HashMap<>();
        try (PreparedStatement ps = db.getPostgresConn().prepareStatement(query)) {
            ps.setString(1, dbName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String key = rs.getString("owner") + "." +
                                 rs.getString("table_name") + "." +
                                 rs.getString("column_name");
                    existingColumns.put(key, rs.getString("data_type"));
                }
            }
        }

        // 2) Informix tables map (assumes TableInfo#getName() returns "owner.table")
        Map<String, TableInfo> informixTableMap = new HashMap<>();
        for (TableInfo t : informixData) {
            informixTableMap.put(t.getName(), t);
        }

        // 3) Compare Informix columns vs PostgreSQL columns
        Set<String> currentColumnKeys = new HashSet<>();
        for (TableInfo t : informixData) {
            for (ColumnInfo c : t.getColumns()) {
                String key = t.getName() + "." + c.getName(); // owner.table.column
                currentColumnKeys.add(key);

                String existingType = existingColumns.get(key);
                if (existingType == null || !existingType.equals(c.getType())) {
                    // Create a new ColumnInfo to ensure the table/name/type are consistent
                    changes.add(new ColumnInfo(t.getName(), c.getName(), c.getType()));
                }
            }
        }

        // 4) Detect deleted columns (present in PostgreSQL, missing in Informix)
        for (String oldKey : existingColumns.keySet()) {
            if (!currentColumnKeys.contains(oldKey)) {
                String[] parts = oldKey.split("\\.");
                if (parts.length == 3) {
                    String owner = parts[0];
                    String table = parts[1];
                    String column = parts[2];
                    changes.add(new ColumnInfo(owner + "." + table, column, "DELETE"));
                }
            }
        }

        // 5) Retrieve existing PostgreSQL tables (owner.table)
        Set<String> existingTables = new HashSet<>();
        try (PreparedStatement ps = db.getPostgresConn().prepareStatement("""
            SELECT DISTINCT t.owner || '.' || t.table_name AS full_name
            FROM tables t
            JOIN databases d ON t.db_id = d.id
            WHERE d.name = ?
        """)) {
            ps.setString(1, dbName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    existingTables.add(rs.getString("full_name"));
                }
            }
        }

        // 6) Current Informix tables
        Set<String> currentTables = informixTableMap.keySet();

        // 7) Detect deleted tables (present in PostgreSQL, missing in Informix)
        for (String oldTable : existingTables) {
            if (!currentTables.contains(oldTable)) {
                changes.add(new ColumnInfo(oldTable, "", "DELETE_TABLE"));
            }
        }

        // 8) Detect new tables (present in Informix, missing in PostgreSQL)
        for (String table : currentTables) {
            if (!existingTables.contains(table)) {
                // 8.1 Mark new table
                changes.add(new ColumnInfo(table, "", "NEW_TABLE"));

                // 8.2 Add all columns for that new table
                TableInfo t = informixTableMap.get(table);
                if (t != null) {
                    for (ColumnInfo c : t.getColumns()) {
                        changes.add(new ColumnInfo(table, c.getName(), c.getType()));
                    }
                }
            }
        }

        // 9) Remove redundant column deletions if entire table is deleted
        Set<String> deletedTables = new HashSet<>();
        for (ColumnInfo c : changes) {
            if ("DELETE_TABLE".equalsIgnoreCase(c.getType())) {
                deletedTables.add(c.getTable());
            }
        }
        changes.removeIf(c ->
            "DELETE".equalsIgnoreCase(c.getType()) &&
            deletedTables.contains(c.getTable())
        );

        System.out.printf(
            "Detected %d total changes for database '%s'%n",
            changes.size(), dbName
            );

        return changes;
    }
}