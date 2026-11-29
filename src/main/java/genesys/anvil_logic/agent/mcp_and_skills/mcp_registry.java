package genesys.anvil_logic.agent.mcp_and_skills;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import genesys.anvil_logic.agent.owlcat_logger;
import genesys.memory.local_storage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Installed MCP servers, persisted in {@code ApkBox_Environment/OwlCat/mcp/servers.json}.
 * Every server also gets a folder {@code mcp/<slug>/} for its own files.
 */
public final class mcp_registry {

    private static final String FILE_NAME = "servers.json";
    private static final int MAX_SERVERS = 32;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<mcp_server_spec> servers = new CopyOnWriteArrayList<>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static volatile boolean loaded;

    private mcp_registry() { throw new AssertionError("no instances"); }

    public static File dir() { return local_storage.get_owlcat_mcp_dir(); }

    public static File file() { return new File(dir(), FILE_NAME); }

    /** Per-server folder so an installed server can ship files next to its definition. */
    public static File serverDir(mcp_server_spec spec) {
        File f = new File(dir(), spec == null ? "server" : spec.slug());
        if (!f.isDirectory()) f.mkdirs();
        return f;
    }

    public static synchronized void load() {
        servers.clear();
        File f = file();
        if (f.isFile()) {
            try {
                String json = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                List<mcp_server_spec> loadedList = GSON.fromJson(json, new TypeToken<List<mcp_server_spec>>() {}.getType());
                if (loadedList != null) {
                    for (mcp_server_spec s : loadedList) {
                        if (s == null) continue;
                        s.normalize();
                        servers.add(s);
                        if (servers.size() >= MAX_SERVERS) break;
                    }
                }
                owlcat_logger.info("mcp: loaded " + servers.size() + " server(s) from " + f.getAbsolutePath());
            } catch (Exception e) {
                owlcat_logger.error("mcp: load failed", e);
            }
        } else {
            owlcat_logger.debug("mcp: no servers.json yet at " + f.getAbsolutePath());
        }
        loaded = true;
    }

    private static void ensureLoaded() { if (!loaded) load(); }

    public static synchronized boolean save() {
        try {
            File f = file();
            File tmp = new File(f.getParentFile(), FILE_NAME + ".tmp");
            Files.writeString(tmp.toPath(), GSON.toJson(servers), StandardCharsets.UTF_8);
            try {
                Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ae) {
                Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            owlcat_logger.debug("mcp: saved " + servers.size() + " server(s)");
            return true;
        } catch (Exception e) {
            owlcat_logger.error("mcp: save failed", e);
            return false;
        }
    }

    public static List<mcp_server_spec> all() {
        ensureLoaded();
        return new ArrayList<>(servers);
    }

    public static List<mcp_server_spec> enabled() {
        List<mcp_server_spec> out = new ArrayList<>();
        for (mcp_server_spec s : all()) if (s.enabled) out.add(s);
        return out;
    }

    public static mcp_server_spec byId(String id) {
        if (id == null) return null;
        for (mcp_server_spec s : all()) if (id.equals(s.id)) return s;
        return null;
    }

    public static mcp_server_spec byName(String nameOrId) {
        if (nameOrId == null) return null;
        for (mcp_server_spec s : all()) {
            if (nameOrId.equalsIgnoreCase(s.name) || nameOrId.equalsIgnoreCase(s.slug()) || nameOrId.equals(s.id)) return s;
        }
        return null;
    }

    public static synchronized mcp_server_spec add(mcp_server_spec spec) {
        ensureLoaded();
        if (spec == null) return null;
        spec.normalize();
        for (mcp_server_spec existing : servers) {
            if (existing.name.equalsIgnoreCase(spec.name)) {
                owlcat_logger.warn("mcp: refusing duplicate server name " + spec.name);
                return null;
            }
        }
        if (servers.size() >= MAX_SERVERS) {
            owlcat_logger.warn("mcp: server limit reached (" + MAX_SERVERS + ")");
            return null;
        }
        servers.add(spec);
        serverDir(spec);
        save();
        notifyChanged();
        owlcat_logger.result("mcp: installed " + spec.name + " -> " + spec.commandLine());
        return spec;
    }

    public static synchronized void update(mcp_server_spec spec) {
        if (spec == null) return;
        for (int i = 0; i < servers.size(); i++) {
            if (servers.get(i).id.equals(spec.id)) {
                servers.set(i, spec);
                save();
                notifyChanged();
                return;
            }
        }
    }

    public static synchronized void setEnabled(mcp_server_spec spec, boolean enabled) {
        if (spec == null) return;
        spec.enabled = enabled;
        update(spec);
        owlcat_logger.info("mcp: " + spec.name + (enabled ? " enabled" : " disabled"));
    }

    public static synchronized void delete(mcp_server_spec spec) {
        if (spec == null) return;
        servers.remove(spec);
        File folder = new File(dir(), spec.slug());
        deleteRecursively(folder);
        save();
        notifyChanged();
        owlcat_logger.warn("mcp: removed " + spec.name);
    }

    // ---- install formats ----

    /**
     * Installs from an MCP JSON file. Accepts the shapes used by Claude Desktop,
     * Cursor and plain "one server" files:
     * {@code {"mcpServers":{"name":{"command":"...","args":[...],"env":{...}}}}}
     * or a bare {@code {"command":"...","args":[...]}} (name taken from
     * {@code name} or the file name).
     */
    public static synchronized String installFromJson(String json, String fallbackName) {
        if (json == null || json.trim().isEmpty()) return "Empty definition";
        try {
            JsonElement el = JsonParser.parseString(json);
            if (el == null || !el.isJsonObject()) return "Definition must be a JSON object";
            JsonObject root = el.getAsJsonObject();
            if (root.has("mcpServers") && root.get("mcpServers").isJsonObject()) {
                int added = 0;
                for (java.util.Map.Entry<String, JsonElement> e : root.getAsJsonObject("mcpServers").entrySet()) {
                    if (!e.getValue().isJsonObject()) continue;
                    if (installOne(e.getKey(), e.getValue().getAsJsonObject()) != null) added++;
                }
                return added == 0 ? "No new servers installed" : "Installed " + added + " server(s)";
            }
            mcp_server_spec spec = installOne(fallbackName, root);
            return spec == null ? "Could not install (duplicate name or invalid command)" : "Installed " + spec.name;
        } catch (Exception e) {
            owlcat_logger.error("mcp: install from json failed", e);
            return "Invalid JSON: " + e.getMessage();
        }
    }

    private static mcp_server_spec installOne(String name, JsonObject obj) {
        if (obj == null) return null;
        String command = str(obj, "command", "cmd");
        if (command.isEmpty()) {
            // Some clients nest the launch line in "transport"/"stdio".
            if (obj.has("stdio") && obj.get("stdio").isJsonObject()) {
                return installOne(name, obj.getAsJsonObject("stdio"));
            }
            return null;
        }
        mcp_server_spec spec = new mcp_server_spec();
        spec.name = (name == null || name.trim().isEmpty()) ? command : name.trim();
        spec.description = str(obj, "description", "note");
        spec.command = command;
        spec.args = strList(obj, "args", "arguments");
        spec.env = strMap(obj, "env", "environment");
        spec.enabled = !obj.has("disabled") || !obj.get("disabled").getAsBoolean();
        spec.normalize();
        return add(spec);
    }

    private static String str(JsonObject o, String... keys) {
        for (String k : keys) {
            if (o.has(k) && o.get(k).isJsonPrimitive()) return o.get(k).getAsString();
        }
        return "";
    }

    private static List<String> strList(JsonObject o, String... keys) {
        List<String> out = new ArrayList<>();
        for (String k : keys) {
            if (!o.has(k) || !o.get(k).isJsonArray()) continue;
            JsonArray arr = o.getAsJsonArray(k);
            for (JsonElement e : arr) if (e.isJsonPrimitive()) out.add(e.getAsString());
        }
        return out;
    }

    private static java.util.Map<String, String> strMap(JsonObject o, String... keys) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String k : keys) {
            if (!o.has(k) || !o.get(k).isJsonObject()) continue;
            for (java.util.Map.Entry<String, JsonElement> e : o.getAsJsonObject(k).entrySet()) {
                if (e.getValue().isJsonPrimitive()) out.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return out;
    }

    /** Ready-to-install suggestions shown in the settings dialog. */
    public static List<String[]> suggestions() {
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"Filesystem", "npx", "-y @modelcontextprotocol/server-filesystem .", "Read/write access to the workspace"});
        out.add(new String[]{"Git", "npx", "-y @modelcontextprotocol/server-git --repository .", "Git history, diffs, commits"});
        out.add(new String[]{"Memory", "npx", "-y @modelcontextprotocol/server-memory", "Knowledge graph memory"});
        out.add(new String[]{"Fetch", "npx", "-y @modelcontextprotocol/server-fetch", "Fetch URLs and convert to markdown"});
        out.add(new String[]{"Sequential Thinking", "npx", "-y @modelcontextprotocol/server-sequential-thinking", "Structured reasoning helper"});
        return out;
    }

    // ---- listeners ----

    public static void addListener(Runnable r) {
        if (r != null && !listeners.contains(r)) listeners.add(r);
    }

    public static void removeListener(Runnable r) { listeners.remove(r); }

    private static void notifyChanged() {
        for (Runnable r : new ArrayList<>(listeners)) {
            try { r.run(); } catch (Exception e) { owlcat_logger.warn("mcp: listener threw " + e.getMessage()); }
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursively(k);
        if (!f.delete()) owlcat_logger.debug("mcp: could not delete " + f.getAbsolutePath());
    }

    public static String summaryLine() {
        ensureLoaded();
        return servers.size() + (servers.size() == 1 ? " server" : " servers") + " in " + dir().getAbsolutePath();
    }

    public static String promptBlock() {
        StringBuilder sb = new StringBuilder();
        for (mcp_server_spec s : enabled()) {
            if (s.tools.isEmpty()) {
                sb.append("- ").append(s.name).append(": installed, tools not listed yet (run mcp_list)\n");
                continue;
            }
            sb.append("- ").append(s.name).append(": ");
            for (int i = 0; i < s.tools.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(s.tools.get(i).name);
            }
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    /** Lowercased search helper used by the dialog filter. */
    public static boolean matches(mcp_server_spec s, String query) {
        if (query == null || query.trim().isEmpty()) return true;
        String q = query.trim().toLowerCase(Locale.ROOT);
        return s.name.toLowerCase(Locale.ROOT).contains(q)
                || (s.description != null && s.description.toLowerCase(Locale.ROOT).contains(q))
                || s.commandLine().toLowerCase(Locale.ROOT).contains(q);
    }
}
