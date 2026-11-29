package genesys.anvil_logic.agent;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * API connections for OwlCat: model listing, streaming chat, SSE handling,
 * and Gemini/OpenAI-compatible provider support.
 */
public final class owlcat_api_connections {

    private static final int CONNECT_TIMEOUT_MS = owlcat_constants.CONNECT_TIMEOUT_MS;
    private static final int READ_TIMEOUT_MS = owlcat_constants.READ_TIMEOUT_MS;
    private static final int RETRY_MAX = owlcat_constants.RETRY_MAX;

    /**
     * Connections currently streaming, keyed by the thread running them. A Stop
     * aborts the matching socket so the run ends immediately instead of waiting
     * for the read timeout.
     */
    private static final java.util.Map<Thread, HttpURLConnection> ACTIVE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static void register(HttpURLConnection c) {
        if (c != null) ACTIVE.put(Thread.currentThread(), c);
    }

    private static void unregister() {
        ACTIVE.remove(Thread.currentThread());
    }

    /** Aborts the stream owned by {@code thread} (no-op when it already finished). */
    public static void abort(Thread thread) {
        if (thread == null) return;
        HttpURLConnection c = ACTIVE.remove(thread);
        if (c == null) return;
        try { c.disconnect(); } catch (Exception ignored) { }
        owlcat_logger.info("api: stream aborted for " + thread.getName());
    }

    /** Aborts every live stream (used when the UI shuts down or a chat is discarded). */
    public static void abortAll() {
        for (HttpURLConnection c : new java.util.ArrayList<>(ACTIVE.values())) {
            try { c.disconnect(); } catch (Exception ignored) { }
        }
        ACTIVE.clear();
    }

    public static final class Msg {
        public final String role;
        public final String content;
        public Msg(String role, String content) { this.role = role; this.content = content == null ? "" : content; }
    }

    public interface StreamListener { void onDelta(String text); void onDone(String full); }

    public static final class ApiException extends Exception {
        public final int httpCode;
        public final String rawBody;
        ApiException(int code, String body) { super(describe(code, body)); this.httpCode = code; this.rawBody = body == null ? "" : body; }
        private static String describe(int code, String body) {
            String s = body != null ? body : "";
            String truncated = s.length() > 600 ? s.substring(0, 600) + "..." : s;
            String detail = extractErrorMessage(s);
            if (detail != null && !detail.isEmpty()) truncated = detail + (truncated.isEmpty() ? "" : " | raw: " + truncated);
            switch (code) {
                case 401: return "Unauthorized (401) - API key rejected" + (truncated.isEmpty() ? "" : " - " + truncated);
                case 402: return "Payment required (402) - out of credit" + (truncated.isEmpty() ? "" : " - " + truncated);
                case 403: return "Forbidden (403)" + (truncated.isEmpty() ? "" : " - " + truncated);
                case 404: return "Not found (404) - wrong base URL or model" + (truncated.isEmpty() ? "" : " - " + truncated);
                case 429: return "Rate limited (429)" + (truncated.isEmpty() ? "" : " - " + truncated);
                default: return "HTTP " + code + (truncated.isEmpty() ? "" : " - " + truncated);
            }
        }
        private static String extractErrorMessage(String body) {
            if (body == null || body.isEmpty()) return null;
            try {
                com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(body);
                if (el != null && el.isJsonObject()) {
                    com.google.gson.JsonObject o = el.getAsJsonObject();
                    com.google.gson.JsonElement err = o.get("error");
                    if (err != null) {
                        if (err.isJsonPrimitive()) return err.getAsString();
                        if (err.isJsonObject()) {
                            com.google.gson.JsonElement msg = err.getAsJsonObject().get("message");
                            if (msg != null && msg.isJsonPrimitive()) return msg.getAsString();
                            com.google.gson.JsonElement m2 = err.getAsJsonObject().get("error");
                            if (m2 != null && m2.isJsonPrimitive()) return m2.getAsString();
                            return err.toString();
                        }
                    }
                    com.google.gson.JsonElement msg = o.get("message");
                    if (msg != null && msg.isJsonPrimitive()) return msg.getAsString();
                }
            } catch (Exception ignored) {}
            return null;
        }
    }

    private owlcat_api_connections() { throw new AssertionError("no instances"); }

    public static List<String> listModels(owlcat_provider_config p) throws IOException, ApiException {
        owlcat_logger.debug("api: listModels start provider=" + p.label + " base=" + safeBaseLog(p.base_url));
        String base = p.base_url == null ? "" : p.base_url.replaceAll("/+$", "");
        boolean isGemini = base.contains("generativelanguage.googleapis.com");
        if (isGemini) {
            return listGeminiModelsWithRetry(p);
        }
        IOException lastIo = null;
        ApiException lastApi = null;
        for (int attempt = 0; attempt <= RETRY_MAX; attempt++) {
            HttpURLConnection conn = null;
            try {
                conn = open(base, "/models", "GET", p.get_api_key());
                int code = conn.getResponseCode();
                owlcat_logger.debug("api: listModels attempt " + attempt + " code=" + code);
                if (code == 429 && attempt < RETRY_MAX) {
                    String err = readAll(conn.getErrorStream());
                    owlcat_logger.warn("api: listModels rate limited, retry " + (attempt+1) + "/" + RETRY_MAX);
                    conn.disconnect();
                    sleepBackoff(attempt);
                    lastApi = new ApiException(code, err);
                    continue;
                }
                if (code != 200) {
                    String err = readAll(conn.getErrorStream());
                    owlcat_logger.warn("api: listModels non-200 " + code + " body=" + truncateLog(err));
                    throw new ApiException(code, err);
                }
                String body = readAll(conn.getInputStream());
                List<String> ids = parseOpenAIModels(body, p.label);
                owlcat_logger.result("api: listModels ok provider=" + p.label + " models=" + ids.size());
                return ids;
            } catch (IOException e) {
                lastIo = e;
                owlcat_logger.warn("api: listModels IOException attempt " + attempt + ": " + e.getMessage());
                if (attempt < RETRY_MAX) { sleepBackoff(attempt); continue; }
                throw e;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        if (lastApi != null) throw lastApi;
        if (lastIo != null) throw lastIo;
        throw new IOException("listModels failed after retries");
    }

    private static List<String> listGeminiModelsWithRetry(owlcat_provider_config p) throws IOException, ApiException {
        IOException lastIo = null;
        ApiException lastApi = null;
        for (int attempt = 0; attempt <= RETRY_MAX; attempt++) {
            try {
                List<String> res = listGeminiModels(p);
                owlcat_logger.result("api: listGeminiModels ok provider=" + p.label + " models=" + res.size());
                return res;
            } catch (ApiException ae) {
                if (ae.httpCode == 429 && attempt < RETRY_MAX) {
                    owlcat_logger.warn("api: listGemini rate limited, retry " + (attempt+1));
                    sleepBackoff(attempt);
                    lastApi = ae;
                    continue;
                }
                throw ae;
            } catch (IOException ioe) {
                lastIo = ioe;
                if (attempt < RETRY_MAX) { sleepBackoff(attempt); continue; }
                throw ioe;
            }
        }
        if (lastApi != null) throw lastApi;
        if (lastIo != null) throw lastIo;
        throw new IOException("listGemini failed");
    }

    private static List<String> parseOpenAIModels(String body, String label) throws IOException {
        List<String> ids = new ArrayList<>();
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(body);
            if (el != null && el.isJsonObject()) {
                com.google.gson.JsonElement data = el.getAsJsonObject().get("data");
                if (data != null && data.isJsonArray()) {
                    for (com.google.gson.JsonElement m : data.getAsJsonArray()) {
                        if (m.isJsonObject()) {
                            com.google.gson.JsonElement idEl = m.getAsJsonObject().get("id");
                            if (idEl != null && idEl.isJsonPrimitive()) ids.add(idEl.getAsString());
                        } else if (m.isJsonPrimitive()) ids.add(m.getAsString());
                    }
                }
            } else if (el != null && el.isJsonArray()) {
                for (com.google.gson.JsonElement m : el.getAsJsonArray()) if (m.isJsonPrimitive()) ids.add(m.getAsString());
            }
        } catch (Exception e) { throw new IOException("Unparseable /models from " + label, e); }
        Collections.sort(ids);
        return ids;
    }

    private static List<String> listGeminiModels(owlcat_provider_config p) throws IOException, ApiException {
        String base = p.base_url.replaceAll("/+$", "");
        String urlStr = base + "/models?key=" + encodeQuery(p.get_api_key());
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            owlcat_logger.debug("api: listGemini GET " + safeBaseLog(base) + "/models");
            int code = conn.getResponseCode();
            if (code != 200) {
                String err = readAll(conn.getErrorStream());
                owlcat_logger.warn("api: listGemini non-200 " + code + " " + truncateLog(err));
                throw new ApiException(code, err);
            }
            String body = readAll(conn.getInputStream());
            List<String> ids = new ArrayList<>();
            try {
                com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(body);
                if (el != null && el.isJsonObject()) {
                    com.google.gson.JsonElement models = el.getAsJsonObject().get("models");
                    if (models != null && models.isJsonArray()) {
                        for (com.google.gson.JsonElement m : models.getAsJsonArray()) {
                            if (m.isJsonObject()) {
                                com.google.gson.JsonElement name = m.getAsJsonObject().get("name");
                                if (name != null && name.isJsonPrimitive()) {
                                    String n = name.getAsString();
                                    if (n.startsWith("models/")) n = n.substring(7);
                                    ids.add(n);
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) { throw new IOException("Unparseable Gemini models", e); }
            Collections.sort(ids);
            return ids;
        } finally { if (conn != null) conn.disconnect(); }
    }

    public static String streamChat(owlcat_provider_config provider, String modelId, List<Msg> messages, double temperature, int maxTokens, AtomicBoolean cancel, StreamListener listener) throws IOException, ApiException {
        if (modelId == null || modelId.isEmpty()) throw new ApiException(404, "No model selected");
        if (messages == null || messages.isEmpty()) owlcat_logger.warn("api: streamChat empty messages list");
        String base = provider.base_url == null ? "" : provider.base_url.replaceAll("/+$", "");
        boolean isGemini = base.contains("generativelanguage.googleapis.com");
        owlcat_logger.info("api: streamChat start provider=" + provider.label + " model=" + modelId + " msgs=" + (messages==null?0:messages.size()) + " temp=" + temperature);
        if (isGemini) {
            return streamGemini(provider, modelId, messages, temperature, maxTokens, cancel, listener);
        }
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("model", modelId);
        payload.addProperty("stream", true);
        payload.addProperty("temperature", temperature);
        payload.addProperty("max_tokens", Math.max(64, maxTokens));
        com.google.gson.JsonArray msgs = new com.google.gson.JsonArray();
        if (messages != null) {
            for (Msg m : messages) {
                com.google.gson.JsonObject o = new com.google.gson.JsonObject();
                o.addProperty("role", m.role);
                o.addProperty("content", m.content);
                msgs.add(o);
            }
        }
        payload.add("messages", msgs);
        String jsonPayload = payload.toString();

        HttpURLConnection conn = null;
        try {
            conn = open(base, "/chat/completions", "POST", provider.get_api_key());
            register(conn);
            byte[] bytes = jsonPayload.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            conn.connect();
            try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
            int code = conn.getResponseCode();
            owlcat_logger.debug("api: streamChat response code=" + code);
            if (code != 200) {
                String err = readAll(conn.getErrorStream());
                owlcat_logger.error("api: streamChat non-200 " + code + " " + truncateLog(err));
                throw new ApiException(code, err);
            }
            String result = readStreamSse(conn, cancel, listener, false);
            if (cancel.get()) throw new IOException("Cancelled");
            owlcat_logger.info("api: streamChat done chars=" + result.length());
            return result;
        } finally {
            unregister();
            if (conn != null) conn.disconnect();
        }
    }

    private static String streamGemini(owlcat_provider_config provider, String modelId, List<Msg> messages, double temperature, int maxTokens, AtomicBoolean cancel, StreamListener listener) throws IOException, ApiException {
        String base = provider.base_url.replaceAll("/+$", "");
        String urlStr = base + "/models/" + encodeQuery(modelId) + ":streamGenerateContent?key=" + encodeQuery(provider.get_api_key()) + "&alt=sse";
        owlcat_logger.debug("api: streamGemini start " + safeBaseLog(base) + " model=" + modelId);
        StringBuilder prompt = new StringBuilder();
        String system = "";
        if (messages != null) {
            for (Msg m : messages) {
                if ("system".equals(m.role)) system = m.content;
                else if ("user".equals(m.role)) prompt.append("\n\nUSER:\n").append(m.content);
                else if ("assistant".equals(m.role)) prompt.append("\n\nASSISTANT:\n").append(m.content);
            }
        }
        com.google.gson.JsonObject body = new com.google.gson.JsonObject();
        com.google.gson.JsonArray contents = new com.google.gson.JsonArray();
        com.google.gson.JsonObject content = new com.google.gson.JsonObject();
        com.google.gson.JsonArray parts = new com.google.gson.JsonArray();
        com.google.gson.JsonObject part = new com.google.gson.JsonObject();
        part.addProperty("text", system.isEmpty() ? prompt.toString() : system + "\n\n" + prompt.toString());
        parts.add(part);
        content.add("parts", parts);
        contents.add(content);
        body.add("contents", contents);
        com.google.gson.JsonObject gen = new com.google.gson.JsonObject();
        gen.addProperty("temperature", temperature);
        gen.addProperty("maxOutputTokens", Math.max(64, maxTokens));
        body.add("generationConfig", gen);
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            register(conn);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(bytes.length);
            conn.connect();
            try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
            int code = conn.getResponseCode();
            owlcat_logger.debug("api: streamGemini code=" + code);
            if (code != 200) {
                String err = readAll(conn.getErrorStream());
                owlcat_logger.error("api: streamGemini non-200 " + code + " " + truncateLog(err));
                throw new ApiException(code, err);
            }
            String result = readStreamSse(conn, cancel, listener, true);
            if (cancel.get()) throw new IOException("Cancelled");
            owlcat_logger.info("api: streamGemini done chars=" + result.length());
            return result;
        } finally {
            unregister();
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStreamSse(HttpURLConnection conn, AtomicBoolean cancel, StreamListener listener, boolean isGemini) throws IOException {
        InputStream in = conn.getInputStream();
        StringBuilder full = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while (!cancel.get() && (line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith(":")) continue;
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if ("[DONE]".equals(data)) break;
                String delta = isGemini ? extractGeminiDelta(data) : extractDelta(data);
                if (isGemini && delta == null) {
                    String err = extractGeminiError(data);
                    if (err != null) owlcat_logger.warn("api: sse error chunk: " + truncateLog(err));
                }
                if (delta != null && !delta.isEmpty()) {
                    full.append(delta);
                    if (listener != null) {
                        try { listener.onDelta(delta); } catch (Exception e) { owlcat_logger.warn("api: listener onDelta threw " + e.getMessage()); }
                    }
                }
            }
        } finally { try { in.close(); } catch (IOException ignored) {} }
        String result = full.toString();
        if (listener != null) {
            try { listener.onDone(result); } catch (Exception e) { owlcat_logger.warn("api: listener onDone threw " + e.getMessage()); }
        }
        return result;
    }

    private static HttpURLConnection open(String base, String path, String method, String key) throws IOException {
        if (base == null || base.isEmpty()) throw new IOException("Base URL empty");
        URL url = new URL(base + path);
        owlcat_logger.debug("api: open " + method + " " + safeBaseLog(base) + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Accept", method.equals("GET") ? "application/json" : "text/event-stream");
        conn.setRequestProperty("Content-Type", "application/json");
        if (key != null && !key.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + key);
        boolean isOpenRouter = base.contains("openrouter.ai");
        if (isOpenRouter) {
            conn.setRequestProperty("HTTP-Referer", "https://anvilbox.local");
            conn.setRequestProperty("X-Title", "OwlCat");
        }
        if ("POST".equals(method)) conn.setDoOutput(true);
        return conn;
    }

    private static String extractDelta(String json) {
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(json);
            if (el == null || !el.isJsonObject()) return null;
            com.google.gson.JsonObject obj = el.getAsJsonObject();
            com.google.gson.JsonElement err = obj.get("error");
            if (err != null && !err.isJsonNull()) {
                owlcat_logger.warn("api: sse error object: " + truncateLog(err.toString()));
                return null;
            }
            com.google.gson.JsonElement choices = obj.get("choices");
            if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().size() == 0) return null;
            com.google.gson.JsonObject c0 = choices.getAsJsonArray().get(0).getAsJsonObject();
            com.google.gson.JsonElement delta = c0.get("delta");
            if (delta == null || delta.isJsonNull()) delta = c0.get("message");
            if (delta == null || !delta.isJsonObject()) return null;
            com.google.gson.JsonElement content = delta.getAsJsonObject().get("content");
            if (content == null || !content.isJsonPrimitive()) return null;
            return content.getAsString();
        } catch (Exception e) { owlcat_logger.debug("api: extractDelta parse fail " + truncateLog(json)); return null; }
    }

    private static String extractGeminiDelta(String json) {
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(json);
            if (el == null || !el.isJsonObject()) return null;
            com.google.gson.JsonArray candidates = el.getAsJsonObject().getAsJsonArray("candidates");
            if (candidates == null || candidates.size() == 0) return null;
            com.google.gson.JsonObject c0 = candidates.get(0).getAsJsonObject();
            com.google.gson.JsonObject content = c0.getAsJsonObject("content");
            if (content == null) return null;
            com.google.gson.JsonArray parts = content.getAsJsonArray("parts");
            if (parts == null || parts.size() == 0) return null;
            com.google.gson.JsonElement txt = parts.get(0).getAsJsonObject().get("text");
            if (txt == null || !txt.isJsonPrimitive()) return null;
            return txt.getAsString();
        } catch (Exception e) { return null; }
    }

    private static String extractGeminiError(String json) {
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(json);
            if (el != null && el.isJsonObject() && el.getAsJsonObject().has("error")) return el.getAsJsonObject().get("error").toString();
        } catch (Exception ignored) {}
        return null;
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
            return sb.toString();
        }
    }

    private static void sleepBackoff(int attempt) {
        long ms = 500L * (1L << Math.min(attempt, 3));
        try { Thread.sleep(ms); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
    }

    private static String safeBaseLog(String base) {
        if (base == null) return "(null)";
        int q = base.indexOf('?');
        return q >= 0 ? base.substring(0, q) + "?<redacted>" : base;
    }

    private static String truncateLog(String s) {
        if (s == null) return "";
        return s.length() > 400 ? s.substring(0, 400) + "...[" + s.length() + "]" : s;
    }

    private static String encodeQuery(String s) {
        if (s == null) return "";
        try { return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8.name()); } catch (Exception e) { return s; }
    }
}
