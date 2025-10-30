package rwxce.informixsync.models;

/**
 * Represents a single synchronization log entry.
 * <p>
 * Each instance records a specific action performed during the synchronization
 * between the Informix and PostgreSQL databases.
 * It captures the database name, the type of action (such as insert, update, or delete),
 * and a human-readable description of the change.
 * </p>
 */
public class SyncLog {
    private String dbName;
    private String action;
    private String details;

    /**
     * Constructs a new {@code SyncLog} entry.
     *
     * @param dbName  the name of the database where the change occurred.
     * @param action  the action type (e.g., {@code "SYNC"}, {@code "DELETE"}, or {@code "DELETE_TABLE"}).
     * @param details a descriptive message detailing what was modified or synchronized.
     */
    public SyncLog(String dbName, String action, String details) {
        this.dbName = dbName;
        this.action = action;
        this.details = details;
    }

    /**
     * Returns the name of the database where the log event occurred.
     *
     * @return the database name.
     */
    public String getDbName() {
        return dbName;
    }

    /**
     * Returns the type of synchronization action performed.
     *
     * @return the action string (for example, {@code "SYNC"} or {@code "DELETE"}).
     */
    public String getAction() {
        return action;
    }

    /**
     * Returns a descriptive message with details about the logged action.
     *
     * @return a human-readable description of the event.
     */
    public String getDetails() {
        return details;
    }
}