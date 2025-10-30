package rwxce.informixsync.services;

import rwxce.informixsync.models.SyncLog;
import rwxce.informixsync.utils.DatabaseUtils;

import java.sql.*;
import java.util.List;

/**
 * Service responsible for recording synchronization operations into the PostgreSQL log table.
 * <p>
 * This class writes entries to the {@code sync_log} table after synchronization events occur,
 * allowing a detailed audit of insertions, updates, and deletions.
 * </p>
 */
public class LogService {
    private final DatabaseUtils db;

    /**
     * Constructs a new {@code LogService} with the given database utility.
     *
     * @param db the {@link DatabaseUtils} instance used to manage database connections.
     */
    public LogService(DatabaseUtils db) {
        this.db = db;
    }

    /**
     * Writes a batch of synchronization logs into the {@code sync_log} table.
     * <p>
     * Each log entry includes the database name, action performed, and additional details.
     * This method performs batch insertion for efficiency and wraps all operations
     * within a single transaction to ensure consistency.
     * </p>
     *
     * @param logs the list of {@link SyncLog} objects to insert into the log table.
     *             If the list is {@code null} or empty, the method exits immediately.
     * @throws SQLException if a database access error occurs or the transaction fails.
     */
    public void writeLog(List<SyncLog> logs) throws SQLException {
        if (logs == null || logs.isEmpty()) return;

        Connection conn = db.getPostgresConn();
        boolean prevAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);

        String sql = "INSERT INTO sync_log (db_name, action, details, created_at) VALUES (?, ?, ?, NOW())";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (SyncLog log : logs) {
                ps.setString(1, log.getDbName());
                ps.setString(2, log.getAction());
                ps.setString(3, log.getDetails());
                ps.addBatch();
            }
            // Execute all batched log insertions
            ps.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(prevAutoCommit);
        }
        System.out.printf("Logged %d sync operations%n", logs.size());
    }
}