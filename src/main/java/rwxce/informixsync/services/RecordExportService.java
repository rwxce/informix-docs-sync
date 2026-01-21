package rwxce.informixsync.services;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import rwxce.informixsync.utils.DatabaseUtils;

import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.*;
import java.util.*;

/**
 * Service responsible for exporting Informix metadata and sample records to JSON files.
 * <p>
 * This class produces deterministic JSON artifacts per table/view, intended for:
 * <ul>
 *   <li>Change tracking between executions (only writes when content changes)</li>
 *   <li>Supporting audits/debugging by persisting a small data snapshot</li>
 *   <li>Providing a lightweight input for external comparison tooling</li>
 * </ul>
 * </p>
 *
 * Exported outputs (per table/view):
 * <ul>
 *   <li><b>&lt;DB&gt;_&lt;TABLE&gt;-sample.json</b>: first 10 rows (normalized values)</li>
 *   <li><b>&lt;DB&gt;_&lt;TABLE&gt;-schema.json</b>: ordered syscolumns metadata</li>
 * </ul>
 *
 * Notes:
 * <ul>
 *   <li>Objects are identified as {@code owner.tabname}.</li>
 *   <li>Only {@code tabtype IN ('T','V')} with {@code tabid >= 100} are exported.</li>
 *   <li>JSON is normalized (sorted keys/arrays) before comparison to avoid false positives.</li>
 * </ul>
 */
public class RecordExportService {

    private final DatabaseUtils db;
    private final String outputDir;
    private final String databaseName;      // <-- file name prefix
    private final Gson gson = new Gson();

    /**
     * Constructs a new {@code RecordExportService}.
     *
     * @param db           the {@link DatabaseUtils} instance providing access to Informix connections
     * @param outputDir    output directory where JSON files will be written
     * @param databaseName prefix used for generated file names
     */
    public RecordExportService(DatabaseUtils db, String outputDir, String databaseName) {
        this.db = db;
        this.outputDir = outputDir;
        this.databaseName = databaseName;

        File folder = new File(outputDir);
        if (!folder.exists()) {
            //noinspection ResultOfMethodCallIgnored
            folder.mkdirs();
        }
    }

    /**
     * Exports sample data and schema metadata for all detected tables and views.
     * <p>
     * For each {@code owner.tabname} returned by {@link #getTableNames()}, this method:
     * - exports the first 10 rows to a sample JSON file
     * - exports the column metadata to a schema JSON file
     * - prints a status message when any of the two files changes
     * </p>
     *
     * @throws Exception if an unrecoverable error occurs while listing objects or writing files
     */
    public void exportAllTables() throws Exception {
        List<String> tables = getTableNames();
        System.out.println("  -> Exporting Informix JSON (" + tables.size() + " tables)");

        for (String table : tables) {
            try {
                boolean sampleChanged = exportSample(table);
                boolean schemaChanged = exportSchema(table);

                if (sampleChanged || schemaChanged) {
                    System.out.println("     [UPDATED] " + table);
                }

            } catch (Exception ex) {
                System.err.println("     [ERROR] to export '" + table + "': " + ex.getMessage());
            }
        }
    }

    // ---------------------- VALUE NORMALIZATION ----------------------

    /**
     * Normalizes a value read from {@link ResultSet#getObject(int)} to a stable string representation.
     * - {@code null} is kept as {@code null}
     * - non-null values are converted via {@code toString()} and trimmed
     *
     * @param value raw column value
     * @return normalized string value or {@code null}
     */
    private String normalizeValue(Object value) {
        if (value == null) return null;
        try {
            return value.toString().trim();
        } catch (Exception e) {
            return String.valueOf(value).trim();
        }
    }

    // ---------------------- TABLE LIST ----------------------

    /**
     * Retrieves the list of exportable Informix objects as {@code owner.tabname}.
     * <p>
     * Only tables and views are included ({@code tabtype IN ('T','V')}) and only user-range objects
     * are considered ({@code tabid >= 100}).
     * </p>
     *
     * @return list of fully-qualified object names in {@code owner.tabname} format
     * @throws Exception if the query cannot be executed
     */
    private List<String> getTableNames() throws Exception {
        List<String> list = new ArrayList<>();

        String sql = """
            SELECT owner, tabname
            FROM systables
            WHERE tabtype IN ('T','V') AND tabid >= 100
            ORDER BY owner, tabname
        """;

        try (Statement st = db.getInformixConn().createStatement();
             ResultSet rs = st.executeQuery(sql)) {

            while (rs.next()) {
                String owner = rs.getString("owner").trim();
                String table = rs.getString("tabname").trim();
                list.add(owner + "." + table);
            }
        }
        return list;
    }

    // ---------------------- SAMPLE (FIRST 10 ROWS) ----------------------

    /**
     * Exports the first 10 rows of the given {@code owner.tabname} into a deterministic JSON file.
     * <p>
     * Output file name:
     * - {@code <DB>_<TABLE>-sample.json}
     * </p>
     *
     * Determinism rules:
     * - values are normalized with {@link #normalizeValue(Object)}
     * - resulting row list is sorted by {@code Object::toString} before serialization
     * - JSON is normalized via {@link #normalizeJson(JsonElement)} before comparison
     * </p>
     *
     * @param table fully-qualified name in {@code owner.tabname} format
     * @return {@code true} if the file was added/updated; {@code false} if no changes were detected
     * @throws Exception if the query fails or writing fails
     */
    private boolean exportSample(String table) throws Exception {
        String[] parts = table.split("\\.");
        String owner = parts[0];
        String tableName = parts[1];

        String sql = "SELECT FIRST 10 * FROM " + owner + "." + tableName;
        List<Map<String, Object>> rows = new ArrayList<>();

        try (Statement st = db.getInformixConn().createStatement();
             ResultSet rs = st.executeQuery(sql)) {

            ResultSetMetaData meta = rs.getMetaData();
            int cols = meta.getColumnCount();

            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= cols; i++) {
                    row.put(meta.getColumnName(i), normalizeValue(rs.getObject(i)));
                }
                rows.add(row);
            }
        }

        rows.sort(Comparator.comparing(Object::toString));

        String safeFile = (databaseName + "_" + tableName).trim().replaceAll("\\s+", "");
        return writeJsonIfChanged(safeFile + "-sample.json", rows);
    }

    // ---------------------- SCHEMA ----------------------

    /**
     * Exports schema metadata for the given {@code owner.tabname} into a deterministic JSON file.
     * <p>
     * Output file name:
     * - {@code <DB>_<TABLE>-schema.json}
     * </p>
     *
     * Schema content is retrieved from {@code syscolumns} and includes:
     * - column_name (trimmed)
     * - coltype (Informix internal type code)
     * - collength (Informix internal length)
     *
     * The resulting list is sorted by {@code column_name} before serialization.
     *
     * @param table fully-qualified name in {@code owner.tabname} format
     * @return {@code true} if the file was added/updated; {@code false} if no changes were detected
     * @throws Exception if the query fails or writing fails
     */
    private boolean exportSchema(String table) throws Exception {
        String[] parts = table.split("\\.");
        String owner = parts[0];
        String tableName = parts[1];

        String sql = """
            SELECT c.colname, c.coltype, c.collength
            FROM syscolumns c
            JOIN systables t ON c.tabid = t.tabid
            WHERE t.tabname = ? AND t.owner = ?
            ORDER BY c.colno
        """;

        List<Map<String, Object>> cols = new ArrayList<>();

        try (PreparedStatement ps = db.getInformixConn().prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setString(2, owner);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> col = new LinkedHashMap<>();
                    col.put("column_name", rs.getString("colname").trim());
                    col.put("coltype", rs.getInt("coltype"));
                    col.put("collength", rs.getInt("collength"));
                    cols.add(col);
                }
            }
        }

        cols.sort(Comparator.comparing(m -> m.get("column_name").toString()));

        String safeFile = (databaseName + "_" + tableName).trim().replaceAll("\\s+", "");
        return writeJsonIfChanged(safeFile + "-schema.json", cols);
    }

    // ---------------------- JSON + CHANGE DETECTION ----------------------

    /**
     * Writes the provided data as normalized JSON only if it differs from the existing file contents.
     * <p>
     * Normalization rules:
     * - JSON objects: keys sorted lexicographically
     * - JSON arrays: elements sorted by {@code JsonElement::toString}
     * </p>
     *
     * @param fileName output file name (relative to {@code outputDir})
     * @param data     object to serialize
     * @return {@code true} if the file was created or updated; {@code false} if no changes were detected
     * @throws Exception if reading or writing fails
     */
    private boolean writeJsonIfChanged(String fileName, Object data) throws Exception {
        String fullPath = outputDir + "/" + fileName;

        JsonElement newElem = gson.toJsonTree(data);
        normalizeJson(newElem);
        String newJson = gson.toJson(newElem);

        File file = new File(fullPath);

        if (!file.exists()) {
            try (FileWriter fw = new FileWriter(file, StandardCharsets.UTF_8)) {
                fw.write(newJson);
            }
            System.out.println("     [ADDED] " + fileName);
            return true;
        }

        String existing = Files.readString(file.toPath(), StandardCharsets.UTF_8);

        JsonElement exElem = gson.fromJson(existing, JsonElement.class);
        normalizeJson(exElem);
        String existingNormalized = gson.toJson(exElem);

        if (existingNormalized.equals(newJson)) {
            return false;
        }

        try (FileWriter fw = new FileWriter(file, StandardCharsets.UTF_8)) {
            fw.write(newJson);
        }

        System.out.println("     [UPDATED] " + fileName);
        return true;
    }

    // ---------------------- JSON NORMALIZATION ----------------------

    /**
     * Normalizes a JSON element in-place to make serialization deterministic.
     * - For objects: sorts keys and recursively normalizes values
     * - For arrays: recursively normalizes elements and sorts them by {@code toString()}
     *
     * @param elem JSON element to normalize
     */
    private void normalizeJson(JsonElement elem) {
        if (elem.isJsonObject()) {
            var obj = elem.getAsJsonObject();
            var keys = new TreeSet<>(obj.keySet());
            var copy = new LinkedHashMap<String, JsonElement>();

            for (String k : keys) {
                JsonElement v = obj.get(k);
                normalizeJson(v);
                copy.put(k, v);
            }

            obj.entrySet().clear();
            copy.forEach(obj::add);

        } else if (elem.isJsonArray()) {
            var arr = elem.getAsJsonArray();
            List<JsonElement> normalized = new ArrayList<>();

            for (JsonElement item : arr) {
                normalizeJson(item);
                normalized.add(item.deepCopy());
            }

            normalized.sort(Comparator.comparing(JsonElement::toString));

            while (arr.size() > 0) {
                arr.remove(0);
            }
            for (JsonElement item : normalized) {
                arr.add(item);
            }
        }
    }
}