package rwxce.informixsync.models;

import java.util.List;

/**
 * Represents a table structure extracted from the Informix database.
 * <p>
 * This model contains the table name and its associated list of columns.
 * It serves as a lightweight data transfer object (DTO) between
 * the extraction, comparison, and synchronization services.
 * </p>
 */
public class TableInfo {
    private String name;
    private List<ColumnInfo> columns;

    /**
     * Constructs a new {@code TableInfo} instance.
     *
     * @param name     the fully qualified table name, typically in the format {@code owner.table_name}.
     * @param columns  the list of {@link ColumnInfo} objects representing the table's columns.
     * @param isView   indicates whether this table is a view.
     */
    public TableInfo(String name, List<ColumnInfo> columns, boolean isView) {
        this.name = name;
        this.columns = columns;
    }

    /**
     * Returns the fully qualified table name.
     *
     * @return the table name including its owner (e.g., {@code "user1.customer"}).
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the list of columns that belong to this table.
     *
     * @return a list of {@link ColumnInfo} objects.
     */
    public List<ColumnInfo> getColumns() {
        return columns;
    }
}