package genesys.networking.discord;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.*;

import static genesys.networking.networking_constants.*;
import static genesys.tools.utility_tools.logExecutionTime;
import static spawner.main_frame.appendToLog;

public class discord_rest_api {

    private static discord_rest_api instance;

    private final OkHttpClient http_client;

    ///

    private static final MediaType JSON_MEDIA = MediaType.parse("application/json; charset=utf-8");

    ///

    private discord_rest_api() {
        this.http_client = new OkHttpClient();
    }

    ///

    public static discord_rest_api init() {
        instance = new discord_rest_api();
        return instance;
    }

    ///

    public static discord_rest_api get() {
        return instance;
    }

    ///

    public void send_message_to_host_server(String text,String discord_chan,String discord_key) {

        if (text == null || text.trim().isEmpty()) return;

        String url = DISCORD_API_URL + discord_chan + "/messages";

        String json_payload = "{\"content\":\"" + escape_for_json(text) + "\"}";

        RequestBody body = RequestBody.create(JSON_MEDIA, json_payload);

        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("Authorization", "Bot " + discord_key)
                .addHeader("Content-Type", "application/json")
                .build();

        try (Response response = http_client.newCall(request).execute()) {

            if (!response.isSuccessful()) {
                //System.err.println("Log Failed: " + response.code());
                appendToLog("Failed : "+response.toString().trim(), "error");
            } else {
                //System.out.println("Log Delivered");
                appendToLog("Sent", "result");
            }

        } catch (IOException e) {
            System.err.println("Error sending message: " + e.getMessage());
        }


    }

    public void send_message(String text) {

        if (text == null || text.trim().isEmpty()) return;

        String discord_chan = "";
        String discord_key  = "";

        String url = DISCORD_API_URL + discord_chan + "/messages";

        String json_payload = "{\"content\":\"" + escape_for_json(text) + "\"}";

        RequestBody body = RequestBody.create(JSON_MEDIA, json_payload);

        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("Authorization", "Bot " + discord_key)
                .addHeader("Content-Type", "application/json")
                .build();

        try (Response response = http_client.newCall(request).execute()) {

            if (!response.isSuccessful()) {
                //System.err.println("Log Failed: " + response.code());
            } else {
                //System.out.println("Log Delivered");
            }

        } catch (IOException e) {
            System.err.println("Error sending message: " + e.getMessage());
        }


    }

    public void send_code_block(String message) {
        if (message == null || message.trim().isEmpty()) return;

        // Wrap the message in triple backticks for a Discord code block
        // Using "text" as the language hint, but you can change this to "java" if preferred
        String formattedMessage = "```text\n" + message + "\n```";

        send_message(formattedMessage);
    }

    ///

    public void delete_messages_and_media_anything(String token, String channel) {
        new Thread(() -> {
            appendToLog("Starting auto-purge sequence ...", "debug");
            String before = null;
            boolean useBulkDelete = true;
            Random random = new Random();
            int totalDeleted = 0;
            long startTime = System.currentTimeMillis();

            while (true) {
                try {
                    List<String> message_ids = fetch_last_100_message_ids(token, channel, before);
                    if (message_ids == null || message_ids.isEmpty()) {
                        long duration = (System.currentTimeMillis() - startTime) / 1000 / 60;
                        appendToLog("Purge complete: " + totalDeleted + " messages deleted in " + duration + " minutes", "info");
                        break;
                    }

                    before = message_ids.get(message_ids.size() - 1);

                    List<String> to_delete = message_ids.size() > 100
                            ? message_ids.subList(0, 100)
                            : message_ids;

                    appendToLog("Deleting " + to_delete.size() + " messages" +
                            (useBulkDelete ? " (bulk)" : " (single)"), "debug");

                    boolean success;
                    if (useBulkDelete) {
                        success = execute_bulk_delete(to_delete, token, channel);
                        if (!success) {
                            appendToLog("Switching to single message deletion (messages > 14 days old)", "info");
                            useBulkDelete = false;
                            success = execute_single_deletes(to_delete, token, channel, random);
                        }
                    } else {
                        success = execute_single_deletes(to_delete, token, channel, random);
                    }

                    if (!success) {
                        appendToLog("Purge stopped: delete failed", "error");
                        break;
                    }

                    totalDeleted += to_delete.size();

                    // Randomized delay to avoid pattern detection
                    int baseDelay = useBulkDelete ? 10000 : 2000;
                    int randomDelay = random.nextInt(useBulkDelete ? 5000 : 2000); // +0-5s for bulk, +0-2s for single
                    int totalDelay = baseDelay + randomDelay;

                    appendToLog("Waiting " + (totalDelay / 1000.0) + "s before next batch...", "debug");
                    Thread.sleep(totalDelay);

                } catch (InterruptedException e) {
                    appendToLog("Purge interrupted", "error");
                    break;
                } catch (Exception e) {
                    appendToLog("Crash: " + e.getMessage(), "error");
                    // Random backoff on error
                    try {
                        int backoff = 30000 + random.nextInt(30000); // 30-60s
                        appendToLog("Error encountered, backing off for " + (backoff / 1000) + "s", "info");
                        Thread.sleep(backoff);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }
        }).start();
    }

    public void wipe_messages(String token, String channel, int count) {
        new Thread(() -> {
            if (count <= 0) {
                appendToLog("Nothing to wipe : count must be greater than 0", "error");
                return;
            }

            long start = System.nanoTime();
            String before = null;
            boolean useBulkDelete = true;
            Random random = new Random();
            int totalDeleted = 0;
            int target = count;

            appendToLog("Starting channel wipe : " + target + " messages from latest to oldest", "important");

            while (totalDeleted < target) {
                try {
                    List<String> message_ids = fetch_last_100_message_ids(token, channel, before);
                    if (message_ids == null || message_ids.isEmpty()) {
                        appendToLog("No more messages to delete (" + totalDeleted + "/" + target + ")", "info");
                        break;
                    }

                    before = message_ids.get(message_ids.size() - 1);

                    int remaining = target - totalDeleted;
                    List<String> to_delete = message_ids.size() > remaining
                            ? message_ids.subList(0, remaining)
                            : message_ids;

                    appendToLog("Deleting " + to_delete.size() + " messages (" + totalDeleted + "/" + target + " so far)", "debug");

                    boolean success;
                    if (useBulkDelete) {
                        success = execute_bulk_delete(to_delete, token, channel);
                        if (!success) {
                            appendToLog("Switching to single message deletion (messages > 14 days old)", "info");
                            useBulkDelete = false;
                            success = execute_single_deletes(to_delete, token, channel, random);
                        }
                    } else {
                        success = execute_single_deletes(to_delete, token, channel, random);
                    }

                    if (!success) {
                        appendToLog("Wipe stopped: delete failed", "error");
                        break;
                    }

                    totalDeleted += to_delete.size();

                    if (totalDeleted < target) {
                        int baseDelay = useBulkDelete ? 10000 : 2000;
                        int randomDelay = random.nextInt(useBulkDelete ? 5000 : 2000);
                        int totalDelay = baseDelay + randomDelay;
                        appendToLog("Waiting " + (totalDelay / 1000.0) + "s before next batch...", "debug");
                        Thread.sleep(totalDelay);
                    }

                } catch (InterruptedException e) {
                    appendToLog("Wipe interrupted", "error");
                    break;
                } catch (Exception e) {
                    appendToLog("Wipe crash: " + e.getMessage(), "error");
                    try {
                        int backoff = 30000 + random.nextInt(30000);
                        appendToLog("Error encountered, backing off for " + (backoff / 1000) + "s", "info");
                        Thread.sleep(backoff);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
            }

            appendToLog("Channel wipe complete : " + totalDeleted + "/" + target + " messages deleted", "result");
            logExecutionTime(start);
        }).start();
    }

    private List<String> fetch_last_100_message_ids(String token, String channel, String before) {
        String url = DISCORD_API_URL + channel + "/messages?limit=100";
        if (before != null) {
            url += "&before=" + before;
        }

        Request request = new Request.Builder()
                .url(url)
                .get()
                .addHeader("Authorization", "Bot " + token)
                .build();

        int retries = 0;
        int maxRetries = 3;

        while (retries < maxRetries) {
            try (Response response = http_client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    // Handle rate limits
                    if (response.code() == 429) {
                        String retryAfter = response.header("Retry-After");
                        int waitTime = retryAfter != null ? Integer.parseInt(retryAfter) * 1000 : 5000;
                        appendToLog("Rate limited on fetch, waiting " + (waitTime / 1000) + "s", "warning");
                        Thread.sleep(waitTime + new Random().nextInt(2000)); // Add jitter
                        retries++;
                        continue;
                    }

                    appendToLog("Fetch failed - HTTP " + response.code(), "error");
                    return null;
                }

                String body = response.body().string();
                JSONArray messages = new JSONArray(body);

                List<String> ids = new ArrayList<>();
                for (int i = 0; i < messages.length(); i++) {
                    JSONObject msg = messages.getJSONObject(i);
                    ids.add(msg.getString("id"));
                }

                return ids;

            } catch (InterruptedException e) {
                appendToLog("Fetch interrupted", "error");
                return null;
            } catch (Exception e) {
                appendToLog("Fetch error: " + e.getMessage(), "error");
                retries++;
                if (retries < maxRetries) {
                    try {
                        Thread.sleep(2000 * retries); // Exponential backoff
                    } catch (InterruptedException ie) {
                        return null;
                    }
                }
            }
        }

        return null;
    }

    private boolean execute_bulk_delete(List<String> ids, String token, String channel) {
        if (ids.size() < 2) {
            return execute_single_deletes(ids, token, channel, new Random());
        }

        String url = DISCORD_API_URL + channel + "/messages/bulk-delete";

        JSONObject payload = new JSONObject();
        JSONArray messages_array = new JSONArray(ids);
        payload.put("messages", messages_array);

        RequestBody body = RequestBody.create(payload.toString(), JSON_MEDIA);

        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("Authorization", "Bot " + token)
                .addHeader("Content-Type", "application/json")
                .build();

        int retries = 0;
        int maxRetries = 3;

        while (retries < maxRetries) {
            try (Response response = http_client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String err = response.body() != null ? response.body().string() : "";

                    // Handle rate limits
                    if (response.code() == 429) {
                        String retryAfter = response.header("Retry-After");
                        int waitTime = retryAfter != null ? Integer.parseInt(retryAfter) * 1000 : 5000;
                        appendToLog("Rate limited on bulk delete, waiting " + (waitTime / 1000) + "s", "warning");
                        Thread.sleep(waitTime + new Random().nextInt(2000));
                        retries++;
                        continue;
                    }

                    // Check if it's the 14-day error
                    if (response.code() == 400 && err.contains("50034")) {
                        appendToLog("Messages too old for bulk delete", "info");
                        return false;
                    }

                    appendToLog("Bulk delete failed - " + response.code() + " " + err, "error");
                    return false;
                }
                return true;

            } catch (InterruptedException e) {
                appendToLog("Bulk delete interrupted", "error");
                return false;
            } catch (Exception e) {
                appendToLog("Bulk delete network error: " + e.getMessage(), "error");
                retries++;
                if (retries < maxRetries) {
                    try {
                        Thread.sleep(3000 * retries);
                    } catch (InterruptedException ie) {
                        return false;
                    }
                }
            }
        }

        return false;
    }

    private boolean execute_single_deletes(List<String> ids, String token, String channel, Random random) {
        int deleted = 0;
        int failed = 0;

        for (String messageId : ids) {
            String url = DISCORD_API_URL + channel + "/messages/" + messageId;

            Request request = new Request.Builder()
                    .url(url)
                    .delete()
                    .addHeader("Authorization", "Bot " + token)
                    .build();

            int retries = 0;
            int maxRetries = 2;
            boolean messageDeleted = false;

            while (retries < maxRetries && !messageDeleted) {
                try (Response response = http_client.newCall(request).execute()) {
                    if (response.isSuccessful()) {
                        deleted++;
                        messageDeleted = true;
                    } else if (response.code() == 429) {
                        // Rate limited
                        String retryAfter = response.header("Retry-After");
                        int waitTime = retryAfter != null ? Integer.parseInt(retryAfter) * 1000 : 3000;
                        appendToLog("Rate limited, waiting " + (waitTime / 1000) + "s", "warning");
                        Thread.sleep(waitTime + random.nextInt(2000));
                        retries++;
                    } else if (response.code() == 404) {
                        // Message already deleted or doesn't exist
                        appendToLog("Message " + messageId + " not found (already deleted?)", "debug");
                        messageDeleted = true;
                    } else {
                        String err = response.body() != null ? response.body().string() : "";
                        appendToLog("Single delete failed for " + messageId + " - " +
                                response.code() + " " + err, "error");
                        failed++;
                        break;
                    }

                } catch (InterruptedException e) {
                    appendToLog("Single delete interrupted", "error");
                    return false;
                } catch (Exception e) {
                    appendToLog("Single delete error: " + e.getMessage(), "error");
                    failed++;
                    break;
                }
            }

            // Randomized delay between deletes (300-800ms)
            try {
                int delay = 300 + random.nextInt(500);
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                return false;
            }

            // Extra safety: if too many consecutive failures, slow down
            if (failed > 5) {
                try {
                    appendToLog("Multiple failures detected, adding extra delay", "warning");
                    Thread.sleep(5000 + random.nextInt(5000)); // 5-10s extra delay
                    failed = 0; // Reset counter
                } catch (InterruptedException e) {
                    return false;
                }
            }
        }

        appendToLog("Deleted " + deleted + "/" + ids.size() + " messages individually", "debug");
        return deleted > 0;
    }

    ///

    private String escape_for_json(String text) {
        if (text == null) return "";

        return text.replace("\\", "\\\\") // Escape backslashes first
                .replace("\"", "\\\"") // Escape quotes
                .replace("\b", "\\b")
                .replace("\f", "\\f")
                .replace("\n", "\\n") // Convert actual line breaks to literal \n
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}


