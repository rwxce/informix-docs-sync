package rwxce.informixsync.services;

import rwxce.informixsync.models.TableInfo;
import rwxce.informixsync.models.ColumnInfo;
import rwxce.informixsync.utils.DatabaseUtils;

import java.sql.*;
import java.util.*;

/**
 * Service responsible for extracting database schema information from an Informix database.
 * <p>
 * This class retrieves all user-owned tables and views and their corresponding columns,
 * filtering out system schemas and system tables. The resulting structure is used to synchronize
 * with a PostgreSQL mirror database.
 * </p>
 *
 * Additionally (custom extension):
 * - Includes both tables and views (tabtype IN ('T','V'))
 * - Excludes specific Informix-owned PowerBuilder catalog tables:
 *   pbcatcol, pbcatedt, pbcatfmt, pbcattbl, pbcatvld
 * - Preserves view information in {@link TableInfo} (isView flag) when available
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
     * Retrieves all tables and views and their columns from the Informix database.
     * <p>
     * The method identifies valid user-owned objects by filtering out
     * system-related schemas and tables. It then collects the table/view
     * and column metadata, storing the results in a structured list.
     * </p>
     *
     * Detection / filtering rules:
     * - Owners are taken from systables where tabtype IN ('T','V')
     * - Excludes system schemas (sys*, sysadmin, sysmaster, sysuser, sysutils)
     * - Excludes system tables (tabname LIKE 'sys%')
     * - Excludes Informix PowerBuilder catalog tables (pbcat*)
     *
     * @return a {@link List} of {@link TableInfo} objects, each representing a table/view and its columns.
     * @throws SQLException if a database access error occurs or no valid tables are found.
     */
    public List<TableInfo> getTablesAndColumns() throws SQLException {
        List<TableInfo> tables = new ArrayList<>();
        Map<String, TableInfo> tableMap = new HashMap<>();

        // Identify valid owners (non-system schemas)
        Set<String> owners = new HashSet<>();
        String ownerQuery = """
            SELECT DISTINCT owner
            FROM systables
            WHERE tabtype IN ('T','V')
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

        if (owners.isEmpty()) {
            throw new SQLException("No valid users (owners) were found in the database.");
        }

        System.out.println("Detected owners: " + owners);

        // Query for all tables/views and columns owned by each user
        String tableQuery = """
            SELECT t.owner,
                   t.tabname,
                   t.tabtype,
                   c.colname,
                   c.coltype,
                   c.collength
            FROM systables t
            JOIN syscolumns c ON t.tabid = c.tabid
            WHERE t.tabtype IN ('T','V')
              AND t.owner = ?
              AND t.tabname NOT LIKE 'sys%%'
              AND NOT (
                  LOWER(t.owner) = 'informix'
                  AND LOWER(t.tabname) IN ('pbcatcol','pbcatedt','pbcatfmt','pbcattbl','pbcatvld')
              )
            ORDER BY t.tabname, c.colno
        """;

        try (PreparedStatement ps = db.getInformixConn().prepareStatement(tableQuery)) {
            for (String owner : owners) {
                ps.setString(1, owner);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String tabname = rs.getString("tabname").trim();
                        String fullName = owner + "." + tabname;

                        boolean isView = "V".equalsIgnoreCase(rs.getString("tabtype"));

                        String colname = rs.getString("colname").trim();
                        String coltype = resolveInformixType(
                                rs.getInt("coltype"),
                                rs.getInt("collength")
                        );

                        // Create or update the TableInfo object for each table/view
                        tableMap.putIfAbsent(fullName, new TableInfo(fullName, new ArrayList<>(), isView));
                        tableMap.get(fullName).getColumns().add(new ColumnInfo(fullName, colname, coltype));
                    }
                }
            }
        }

        tables.addAll(tableMap.values());
        System.out.printf(
                "Extracted %d tables (including views) from %d owners in Informix DB '%s'%n",
                tables.size(), owners.size(), System.getenv("DB_NAME")
        );
        return tables;
    }

    /**
     * Converts Informix internal numeric coltype and length into human-readable SQL types.
     *
     * @param coltype Informix internal column type code.
     * @param collength Column length in bytes.
     * @return A string representing the SQL data type (e.g., VARCHAR(50)).
     */
    private String resolveInformixType(int coltype, int collength) {
        int baseType = coltype % 256; // remove nullable flag
        String typeName;
        String size = "";

        switch (baseType) {
            case 0 -> typeName = "CHAR";
            case 1 -> typeName = "SMALLINT";
            case 2 -> typeName = "INTEGER";
            case 3 -> typeName = "FLOAT";
            case 4 -> typeName = "SMALLFLOAT";
            case 5 -> typeName = "DECIMAL";
            case 6 -> typeName = "SERIAL";
            case 7 -> typeName = "DATE";
            case 8 -> typeName = "MONEY";
            case 10 -> typeName = "DATETIME";
            case 11 -> typeName = "BYTE";
            case 12 -> typeName = "TEXT";
            case 13 -> typeName = "VARCHAR";
            case 14 -> typeName = "INTERVAL";
            case 15 -> typeName = "NCHAR";
            case 16 -> typeName = "NVARCHAR";
            case 17 -> typeName = "INT8";
            case 18 -> typeName = "SERIAL8";
            case 40 -> typeName = "LVARCHAR";
            default -> typeName = "UNKNOWN(" + coltype + ")";
        }

        if (baseType == 0 || baseType == 13 || baseType == 15 || baseType == 16 || baseType == 40) {
            size = "(" + collength + ")";
        }

        return typeName + size;
    }
}