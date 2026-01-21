package rwxce.informixsync;

import rwxce.informixsync.services.*;
import rwxce.informixsync.models.SyncLog;
import rwxce.informixsync.utils.DatabaseUtils;

import java.util.List;

/**
 * The main class to run the Informix sync process.
 * This class is responsible for extracting data from the Informix database, comparing it with PostgreSQL,
 * applying the changes to PostgreSQL, and logging the operations.
 */
public class Main {
    public static void main(String[] args) {
        System.out.println("=== informix-docs-sync started ===");

        try {
            // Initialize the database utility and services
            DatabaseUtils db = new DatabaseUtils();
            ExtractService extract = new ExtractService(db);
            CompareService compare = new CompareService(db);
            SyncService sync = new SyncService(db);
            LogService log = new LogService(db);

            // Get the database name from environment variables
            String dbName = System.getenv("DB_NAME");

            // Generate JSON records for all tables in the Informix database to aid AI processing (other project)
            String outputDir = "/ai/src/res/json/records";
            RecordExportService exporter = new RecordExportService(db, outputDir, dbName);
            exporter.exportAllTables();

            // Extract tables and columns from the Informix database
            var informixData = extract.getTablesAndColumns();

            // Compare the extracted data with PostgreSQL to detect changes
            var changes = compare.detectChanges(informixData, dbName);

            // Apply the detected changes to PostgreSQL and generate logs
            List<SyncLog> logs = sync.applyChanges(changes, dbName);
            log.writeLog(logs);

            db.closeAll(); // Close the database connections

            System.out.printf("=== Sync for DB '%s' completed successfully ===%n%n", dbName);
        } catch (Exception e) {
            System.err.println("=== Sync failed ===%n%n");
            e.printStackTrace();
        }
    }
}