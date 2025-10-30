package rwxce.informixsync.services;

import rwxce.informixsync.models.TableInfo;
import rwxce.informixsync.models.ColumnInfo;
import rwxce.informixsync.utils.DatabaseUtils;

import java.sql.*;
import java.util.*;

/**
 * Service responsible for extracting database schema information from an Informix database.
 * <p>
 * This class retrieves all user-owned tables and their corresponding columns,
 * filtering out system schemas. The resulting structure is used to synchronize
 * with a PostgreSQL mirror database.
 * </p>
 */
public class ExtractService {
    private final DatabaseUtils db;

    /**
     * Constructs a new {@code ExtractService} with the given database utility.
     *
     * @param db the {@link DatabaseUtils} instance providing access to Informix and PostgreSQL connections.
     */
    public ExtractService(DatabaseUtils db) {
        this.db = db;
    }

    /**
     * Retrieves all tables and their columns from the Informix database.
     * <p>
     * The method identifies valid user-owned tables by filtering out
     * system-related schemas and tables. It then collects the table
     * and column metadata, storing the results in a structured list.
     * </p>
     *
     * @return a {@link List} of {@link TableInfo} objects, each representing a table and its columns.
     * @throws SQLException if a database access error occurs or no valid tables are found.
     */
    public List<TableInfo> getTablesAndColumns() throws SQLException {
        List<TableInfo> tables = new ArrayList<>();
        Map<String, TableInfo> tableMap = new HashMap<>();

        // Identify valid table owners (non-system schemas)
        Set<String> owners = new HashSet<>();
        String ownerQuery = """
            SELECT DISTINCT owner
            FROM systables
            WHERE tabtype = 'T'
            ORDER BY owner
        """;

        try (Statement st = db.getInformixConn().createStatement();
             ResultSet rs = st.executeQuery(ownerQuery)) {
            while (rs.next()) {
                String owner = rs.getString("owner").trim();
                if (!owner.toLowerCase().startsWith("sys")
                        && !owner.equalsIgnoreCase("sysadmin")
                        && !owner.equalsIgnoreCase("sysmaster")
                        && !owner.equalsIgnoreCase("sysuser")
                        && !owner.equalsIgnoreCase("sysutils")) {
                    owners.add(owner);
                }
            }
        }

        // If no owners found, the database might be empty or restricted
        if (owners.isEmpty())
            throw new SQLException("No valid users (owners) were found in the database.");

        System.out.println("Detected owners: " + owners);

        // Query for all tables and columns owned by each user
        String tableQuery = """
            SELECT t.owner, t.tabname, c.colname, c.coltype
            FROM systables t
            JOIN syscolumns c ON t.tabid = c.tabid
            WHERE t.tabtype = 'T'
              AND t.owner = ?
              AND t.tabname NOT LIKE 'sys%%'
            ORDER BY t.tabname, c.colno
        """;

        try (PreparedStatement ps = db.getInformixConn().prepareStatement(tableQuery)) {
            for (String owner : owners) {
                ps.setString(1, owner);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String tabname = rs.getString("tabname").trim();
                        String colname = rs.getString("colname").trim();
                        String coltype = String.valueOf(rs.getInt("coltype"));
                        String fullName = owner + "." + tabname;

                        // Create or update the TableInfo object for each table
                        tableMap.putIfAbsent(fullName, new TableInfo(fullName, new ArrayList<>()));
                        tableMap.get(fullName).getColumns().add(new ColumnInfo(fullName, colname, coltype));
                    }
                }
            }
        }

        tables.addAll(tableMap.values());
        System.out.printf(
                "Extracted %d tables from %d owners in Informix DB '%s'%n",
                tables.size(), owners.size(), System.getenv("DB_NAME")
        );
        return tables;
    }
}