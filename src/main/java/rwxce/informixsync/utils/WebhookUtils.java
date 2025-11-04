package rwxce.informixsync.utils;

import java.net.URL;
import java.net.URI;
import java.util.Base64;
import java.io.OutputStream;
import java.net.HttpURLConnection;

/**
 * Utility class to send a webhook trigger to an N8N instance.
 * <p>
 * This class performs a simple HTTP POST request to trigger a predefined N8N workflow.
 * It supports optional Basic Authentication using environment variables.
 * </p>
 */
public class WebhookUtils {

    /**
     * Sends a POST request to the configured N8N webhook endpoint.
     * Uses Basic Authentication if {@code N8N_USER} and {@code N8N_PASSWORD} are defined.
     *
     * @param args command-line arguments (not used)
     */
    public static void main(String[] args) {
        try {
            String webhookUrl = System.getenv("N8N_WEBHOOK_URL");
            if (webhookUrl == null || webhookUrl.isEmpty()) {
                throw new IllegalStateException("Environment variable N8N_WEBHOOK_URL is not defined.");
            }

            URI uri = new URI(webhookUrl);
            URL url = uri.toURL();

            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");

            String user = System.getenv("N8N_USER");
            String pass = System.getenv("N8N_PASSWORD");
            if (user != null && pass != null) {
                String encoded = Base64.getEncoder()
                        .encodeToString((user + ":" + pass).getBytes());
                conn.setRequestProperty("Authorization", "Basic " + encoded);
            }

            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            String payload = "{\"trigger\": \"informix_docs_sync\"}";

            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload.getBytes());
            }

            int code = conn.getResponseCode();
            String msg = conn.getResponseMessage();
            System.out.printf("Webhook trigger sent to N8N (HTTP %d %s)%n", code, msg);

            conn.disconnect();
        } catch (Exception e) {
            System.err.println("Error sending webhook trigger to N8N:");
            e.printStackTrace();
        }
    }
}