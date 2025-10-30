package rwxce.informixsync.models;

/**
 * Represents metadata for a single column in a database table.
 * <p>
 * This class is used to describe columns extracted from the Informix database,
 * including their name, type, and the table they belong to.
 * It acts as a simple data carrier between extraction, comparison, and synchronization processes.
 * </p>
 */
public class ColumnInfo {
    private String table;
    private String name;
    private String type;

    /**
     * Constructs a new {@code ColumnInfo} instance.
     *
     * @param table the fully qualified table name (e.g., {@code "owner.table_name"}).
     * @param name  the column name.
     * @param type  the column data type or operation indicator (e.g., {@code "DELETE"} or {@code "DELETE_TABLE"} during comparison).
     */
    public ColumnInfo(String table, String name, String type) {
        this.table = table;
        this.name = name;
        this.type = type;
    }

    /**
     * Returns the fully qualified table name this column belongs to.
     *
     * @return the table name including its owner.
     */
    public String getTable() {
        return table;
    }

    /**
     * Returns the column name.
     *
     * @return the column name as a {@link String}.
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the column data type.
     * <p>
     * In some cases, this value may represent a synchronization action
     * such as {@code DELETE} or {@code DELETE_TABLE}.
     * </p>
     *
     * @return the column data type or action keyword.
     */
    public String getType() {
        return type;
    }
}