package rwxce.informixsync.services;

import rwxce.informixsync.models.TableInfo;
import rwxce.informixsync.models.ColumnInfo;
import rwxce.informixsync.utils.DatabaseUtils;

import java.sql.*;
import java.util.*;

/**
 * Service responsible for comparing the structure of an Informix database
 * with its synchronized PostgreSQL mirror.
 * <p>
 * This class detects schema differences such as:
 * <ul>
 *   <li>New tables or columns added in Informix</li>
 *   <li>Modified column data types</li>
 *   <li>Deleted tables or columns</li>
 * </ul>
 * The result is a list of {@link ColumnInfo} objects describing
 * the changes that must be applied to synchronize both systems.
 * </p>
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
     * Detects schema changes between Informix and PostgreSQL.
     * <p>
     * This method compares the Informix table and column metadata with
     * the existing structure in PostgreSQL. It identifies missing or
     * outdated elements and generates a list of corresponding changes.
     * </p>
     *
     * <h3>Detection logic:</h3>
     * <ul>
     *   <li>If a column exists in Informix but not in PostgreSQL → mark as <b>insert/update</b>.</li>
     *   <li>If a column type differs → mark as <b>update</b>.</li>
     *   <li>If a column exists in PostgreSQL but not in Informix → mark as <b>DELETE</b>.</li>
     *   <li>If a table exists in PostgreSQL but not in Informix → mark as <b>DELETE_TABLE</b>.</li>
     * </ul>
     *
     * @param informixData a list of {@link TableInfo} objects containing the current Informix schema.
     * @param dbName the name of the PostgreSQL database to compare against.
     * @return a list of {@link ColumnInfo} objects representing detected schema changes.
     * @throws SQLException if a database access error occurs during comparison.
     */
    public List<ColumnInfo> detectChanges(List<TableInfo> informixData, String dbName) throws SQLException {
        List<ColumnInfo> changes = new ArrayList<>();

        // Retrieve the current PostgreSQL structure
        String query = """
            SELECT t.owner, t.table_name, c.column_name, c.data_type
            FROM columns c
            JOIN tables t ON c.table_id = t.id
            JOIN databases d ON t.db_id = d.id
            WHERE d.name = ?
        """;

        Map<String, String> existing = new HashMap<>();
        try (PreparedStatement ps = db.getPostgresConn().prepareStatement(query)) {
            ps.setString(1, dbName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String key = rs.getString("owner") + "." +
                            rs.getString("table_name") + "." +
                            rs.getString("column_name");
                    existing.put(key, rs.getString("data_type"));
                }
            }
        }

        // Compare Informix structure with existing PostgreSQL schema
        Set<String> currentKeys = new HashSet<>();
        for (TableInfo t : informixData) {
            for (ColumnInfo c : t.getColumns()) {
                String key = t.getName() + "." + c.getName();
                currentKeys.add(key);

                String currentType = existing.get(key);
                if (currentType == null || !currentType.equals(c.getType())) {
                    changes.add(c);
                }
            }
        }

        // Detect deleted columns
        for (String oldKey : existing.keySet()) {
            if (!currentKeys.contains(oldKey)) {
                String[] parts = oldKey.split("\\.");
                if (parts.length == 3) {
                    String owner = parts[0];
                    String table = parts[1];
                    String column = parts[2];
                    changes.add(new ColumnInfo(owner + "." + table, column, "DELETE"));
                }
            }
        }

        // Detect deleted tables
        Set<String> existingTables = new HashSet<>();
        try (PreparedStatement ps = db.getPostgresConn().prepareStatement("""
            SELECT DISTINCT t.owner || '.' || t.table_name AS full_name
            FROM tables t
            JOIN databases d ON t.db_id = d.id
            WHERE d.name = ?
        """)) {
            ps.setString(1, dbName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) existingTables.add(rs.getString("full_name"));
            }
        }

        Set<String> currentTables = new HashSet<>();
        for (TableInfo t : informixData) {
            currentTables.add(t.getName());
        }

        for (String oldTable : existingTables) {
            if (!currentTables.contains(oldTable)) {
                changes.add(new ColumnInfo(oldTable, "", "DELETE_TABLE"));
            }
        }

        // Remove redundant column deletions if entire table is deleted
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