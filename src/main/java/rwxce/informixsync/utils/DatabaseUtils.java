package rwxce.informixsync.utils;

import java.sql.Statement;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Utility class to manage database connections for both Informix and PostgreSQL.
 * This class handles the initialization of database connections, schema setup,
 * and provides methods to retrieve the active connections for Informix and PostgreSQL.
 */
public class DatabaseUtils {
    private Connection informixConn;
    private Connection postgresConn;

    /**
     * Constructor that initializes the connections to both Informix and PostgreSQL databases.
     * It retrieves the database connection details from environment variables and sets up the connections.
     * It also initializes the required schemas in PostgreSQL.
     *
     * @throws Exception if there is an error during connection or schema initialization
     */
    public DatabaseUtils() throws Exception {
        String informixUrl = System.getenv("INFORMIX_URL");
        String informixUser = System.getenv("INFORMIX_USER");
        String informixPwd  = System.getenv("INFORMIX_PASSWORD");
        informixConn = java.sql.DriverManager.getConnection(informixUrl, informixUser, informixPwd);

        String pgUrl  = "jdbc:postgresql://" + System.getenv("POSTGRES_HOST") + ":" +
                System.getenv("POSTGRES_PORT") + "/" + System.getenv("POSTGRES_DB");
        String pgUser = System.getenv("POSTGRES_USER");
        String pgPwd  = System.getenv("POSTGRES_PASSWORD");
        postgresConn = java.sql.DriverManager.getConnection(pgUrl, pgUser, pgPwd);

        initSchema();
    }

    /**
     * Initializes the required tables in PostgreSQL if they do not already exist.
     * This method creates the following tables:
     * <ul>
     * <li><b>databases</b> - stores database metadata</li>
     * <li><b>tables</b> - stores metadata for individual tables in each database</li>
     * <li><b>columns</b> - stores metadata for individual columns in each table</li>
     * <li><b>sync_log</b> - logs synchronization operations performed on the databases</li>
     * </ul>
     *
     * @throws SQLException if there is an error during schema initialization or table creation
     */
    private void initSchema() throws SQLException {
        try (Statement stmt = postgresConn.createStatement()) {
            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS databases (
                    id SERIAL PRIMARY KEY,
                    name TEXT UNIQUE NOT NULL,
                    last_sync TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    comment TEXT
                );
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS tables (
                    id SERIAL PRIMARY KEY,
                    db_id INTEGER REFERENCES databases(id) ON DELETE CASCADE,
                    owner TEXT,
                    table_name TEXT,
                    last_sync TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    comment TEXT,
                    UNIQUE (db_id, owner, table_name)
                );
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS columns (
                    id SERIAL PRIMARY KEY,
                    table_id INTEGER REFERENCES tables(id) ON DELETE CASCADE,
                    column_name TEXT,
                    data_type TEXT,
                    last_sync TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    comment TEXT,
                    UNIQUE (table_id, column_name)
                );
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS sync_log (
                    id SERIAL PRIMARY KEY,
                    db_name TEXT,
                    action TEXT,
                    details TEXT,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                );
            """);
        }
    }

    /**
     * Closes the connections to both Informix and PostgreSQL databases.
     *
     * @throws SQLException if there is an error while closing the connections
     */
    public void closeAll() throws SQLException {
        if (informixConn != null) informixConn.close();
        if (postgresConn != null) postgresConn.close();
    }

    /**
     * Gets the active connection to the Informix database.
     *
     * @return the connection to the Informix database
     */
    public Connection getInformixConn() {
        return informixConn;
    }

    /**
     * Gets the active connection to the PostgreSQL database.
     *
     * @return the connection to the PostgreSQL database
     */
    public Connection getPostgresConn() {
        return postgresConn;
    }
}