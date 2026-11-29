package genesys.anvil_logic.agent.mcp_and_skills;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import genesys.anvil_logic.agent.owlcat_logger;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Minimal Model Context Protocol client (stdio transport).
 *
 * <p>Starts the installed server process, performs the JSON-RPC handshake,
 * lists tools and calls tools. Every call owns its own short-lived process and is
 * killed on timeout, so one server cannot block the chat.</p>
 */
public final class mcp_client {

    private static final String PROTOCOL_VERSION = "2024-11-05";
    private static final int HANDSHAKE_TIMEOUT_S = 25;
    private static final int CALL_TIMEOUT_S = 120;

    private mcp_client() { throw new AssertionError("no instances"); }

    /** Result of a tool call: text payload plus success flag. */
    public static final class CallResult {
        public final boolean ok;
        public final String text;
        public CallResult(boolean ok, String text) { this.ok = ok; this.text = text == null ? "" : text; }
    }

    private static final class Session implements AutoCloseable {
        final Process process;
        final BufferedWriter in;
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        final Thread reader;
        final Thread errReader;
        int nextId = 1;

        Session(Process process) {
            this.process = process;
            this.in = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            this.reader = new Thread(this::pumpStdout, "mcp-stdout");
            this.reader.setDaemon(true);
            this.reader.start();
            this.errReader = new Thread(this::pumpStderr, "mcp-stderr");
            this.errReader.setDaemon(true);
            this.errReader.start();
        }

        private void pumpStdout() {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) lines.add(line);
            } catch (Exception e) {
                owlcat_logger.debug("mcp: stdout reader ended - " + e.getMessage());
            }
        }

        private void pumpStderr() {
            try (BufferedReader err = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = err.readLine()) != null) owlcat_logger.debug("mcp[stderr]: " + line);
            } catch (Exception ignored) {
            }
        }

        JsonObject request(String method, JsonObject params, int timeoutSeconds) throws Exception {
            int id = nextId++;
            JsonObject msg = new JsonObject();
            msg.addProperty("jsonrpc", "2.0");
            msg.addProperty("id", id);
            msg.addProperty("method", method);
            if (params != null) msg.add("params", params);
            write(msg);
            long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
            while (System.currentTimeMillis() < deadline) {
                String line = lines.poll(250, TimeUnit.MILLISECONDS);
                if (line == null) {
                    if (!process.isAlive()) throw new IllegalStateException("server exited (code " + process.exitValue() + ")");
                    continue;
                }
                JsonObject obj = parse(line);
                if (obj == null) continue;
                if (obj.has("id") && obj.get("id").isJsonPrimitive()
                        && obj.get("id").getAsString().equals(String.valueOf(id))) {
                    if (obj.has("error")) throw new IllegalStateException(errorText(obj.get("error")));
                    JsonElement result = obj.get("result");
                    return result != null && result.isJsonObject() ? result.getAsJsonObject() : new JsonObject();
                }
            }
            throw new IllegalStateException("no response to " + method + " within " + timeoutSeconds + "s");
        }

        void notify(String method, JsonObject params) throws Exception {
            JsonObject msg = new JsonObject();
            msg.addProperty("jsonrpc", "2.0");
            msg.addProperty("method", method);
            if (params != null) msg.add("params", params);
            write(msg);
        }

        private void write(JsonObject msg) throws Exception {
            in.write(msg.toString());
            in.write("\n");
            in.flush();
        }

        @Override public void close() {
            try { in.close(); } catch (Exception ignored) { }
            try { process.destroy(); if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly(); } catch (Exception ignored) { }
            reader.interrupt();
            errReader.interrupt();
        }
    }

    /** Handshake + tool discovery. Updates the spec cache and returns the tools. */
    public static List<mcp_server_spec.McpTool> listTools(mcp_server_spec spec) throws Exception {
        try (Session s = open(spec)) {
            JsonObject params = new JsonObject();
            JsonObject result = s.request("tools/list", params, HANDSHAKE_TIMEOUT_S);
            List<mcp_server_spec.McpTool> tools = new ArrayList<>();
            JsonElement arr = result.get("tools");
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement e : arr.getAsJsonArray()) {
                    if (!e.isJsonObject()) continue;
                    JsonObject t = e.getAsJsonObject();
                    String name = t.has("name") && t.get("name").isJsonPrimitive() ? t.get("name").getAsString() : "";
                    if (name.isEmpty()) continue;
                    String desc = t.has("description") && t.get("description").isJsonPrimitive() ? t.get("description").getAsString() : "";
                    String schema = t.has("inputSchema") ? t.get("inputSchema").toString() : "";
                    tools.add(new mcp_server_spec.McpTool(name, desc, schema));
                }
            }
            spec.tools = tools;
            spec.last_error = null;
            spec.last_connected_ms = System.currentTimeMillis();
            owlcat_logger.result("mcp: " + spec.name + " exposes " + tools.size() + " tool(s)");
            return tools;
        } catch (Exception e) {
            spec.last_error = e.getMessage();
            owlcat_logger.warn("mcp: probe failed for " + spec.name + " - " + e.getMessage());
            throw e;
        }
    }

    /** Calls one tool; {@code arguments} is the raw JSON argument object. */
    public static CallResult callTool(mcp_server_spec spec, String toolName, JsonObject arguments) {
        try (Session s = open(spec)) {
            JsonObject params = new JsonObject();
            params.addProperty("name", toolName);
            params.add("arguments", arguments == null ? new JsonObject() : arguments);
            JsonObject result = s.request("tools/call", params, CALL_TIMEOUT_S);
            boolean isError = result.has("isError") && result.get("isError").isJsonPrimitive() && result.get("isError").getAsBoolean();
            String text = flattenContent(result.get("content"));
            if (text.isEmpty()) text = result.toString();
            owlcat_logger.info("mcp: " + spec.name + "/" + toolName + " -> " + (isError ? "error" : "ok") + " (" + text.length() + " chars)");
            return new CallResult(!isError, text);
        } catch (Exception e) {
            owlcat_logger.warn("mcp: call failed " + spec.name + "/" + toolName + " - " + e.getMessage());
            return new CallResult(false, "MCP call failed: " + e.getMessage());
        }
    }

    private static Session open(mcp_server_spec spec) throws Exception {
        if (spec == null) throw new IllegalArgumentException("no server");
        if (spec.command == null || spec.command.trim().isEmpty()) throw new IllegalArgumentException("server has no command");
        List<String> cmd = new ArrayList<>();
        String command = spec.command.trim();
        // npx/npm/yarn/pnpm are .cmd shims on Windows and cannot be exec'd directly.
        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String lower = command.toLowerCase(Locale.ROOT);
        boolean needsShell = isWindows && (lower.endsWith(".cmd") || lower.endsWith(".bat")
                || lower.equals("npx") || lower.equals("npm") || lower.equals("yarn") || lower.equals("pnpm"));
        if (needsShell) {
            cmd.add("cmd.exe");
            cmd.add("/c");
        }
        cmd.add(command);
        if (spec.args != null) for (String a : spec.args) if (a != null && !a.isEmpty()) cmd.add(a);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(false);
        File workDir = mcp_registry.serverDir(spec);
        if (workDir.isDirectory()) pb.directory(workDir);
        Map<String, String> env = pb.environment();
        if (spec.env != null) for (Map.Entry<String, String> e : spec.env.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) env.put(e.getKey(), e.getValue());
        }
        owlcat_logger.info("mcp: starting " + spec.name + " [" + String.join(" ", cmd) + "]");
        Process proc = pb.start();
        Session session = new Session(proc);
        try {
            JsonObject init = new JsonObject();
            init.addProperty("protocolVersion", PROTOCOL_VERSION);
            init.add("capabilities", new JsonObject());
            JsonObject client = new JsonObject();
            client.addProperty("name", "OwlCat");
            client.addProperty("version", "1.0");
            init.add("clientInfo", client);
            session.request("initialize", init, HANDSHAKE_TIMEOUT_S);
            session.notify("notifications/initialized", new JsonObject());
            return session;
        } catch (Exception e) {
            session.close();
            throw e;
        }
    }

    /** Text tool diagnostics for the settings dialog. */
    public static String diagnose(mcp_server_spec spec) {
        try {
            List<mcp_server_spec.McpTool> tools = listTools(spec);
            StringBuilder sb = new StringBuilder("Connected. " + tools.size() + " tool(s):\n");
            for (mcp_server_spec.McpTool t : tools) sb.append("  - ").append(t.summary()).append('\n');
            return sb.toString().trim();
        } catch (Exception e) {
            return "Connection failed: " + e.getMessage();
        }
    }

    private static JsonObject parse(String line) {
        try {
            String t = line == null ? "" : line.trim();
            if (t.isEmpty() || !t.startsWith("{")) return null;
            JsonElement el = JsonParser.parseString(t);
            return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String errorText(JsonElement error) {
        if (error == null) return "unknown error";
        if (error.isJsonObject()) {
            JsonObject o = error.getAsJsonObject();
            if (o.has("message") && o.get("message").isJsonPrimitive()) return o.get("message").getAsString();
            return o.toString();
        }
        return error.toString();
    }

    private static String flattenContent(JsonElement content) {
        if (content == null || content.isJsonNull()) return "";
        if (content.isJsonPrimitive()) return content.getAsString();
        if (content.isJsonArray()) {
            JsonArray arr = content.getAsJsonArray();
            StringBuilder sb = new StringBuilder();
            for (JsonElement e : arr) {
                if (e.isJsonObject() && e.getAsJsonObject().has("text")) {
                    JsonElement t = e.getAsJsonObject().get("text");
                    if (t.isJsonPrimitive()) { sb.append(t.getAsString()).append('\n'); continue; }
                }
                sb.append(e.toString()).append('\n');
            }
            return sb.toString().trim();
        }
        return content.toString();
    }
}
