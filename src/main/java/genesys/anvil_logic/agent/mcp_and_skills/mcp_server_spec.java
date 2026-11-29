package genesys.anvil_logic.agent.mcp_and_skills;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One MCP server definition.
 *
 * <p>OwlCat speaks the Model Context Protocol over stdio: it starts the server
 * process, sends {@code initialize}, reads the tool list and calls tools. The
 * definition is what the user installs; the tool list is a cache of what the
 * server last reported.</p>
 */
public class mcp_server_spec {

    public String id = UUID.randomUUID().toString();
    public String name = "";
    public String description = "";
    /** Transport name; stdio is the implemented one, the field keeps the format extensible. */
    public String transport = "stdio";
    public String command = "";
    public List<String> args = new ArrayList<>();
    public Map<String, String> env = new LinkedHashMap<>();
    public boolean enabled = true;
    public long installed_at_ms = System.currentTimeMillis();
    public long last_connected_ms = 0L;
    public String last_error = null;
    /** Tools reported by the last successful probe. */
    public List<McpTool> tools = new ArrayList<>();

    public static class McpTool {
        public String name = "";
        public String description = "";
        public String input_schema = "";

        public McpTool() {}

        public McpTool(String name, String description, String inputSchema) {
            this.name = name;
            this.description = description == null ? "" : description;
            this.input_schema = inputSchema == null ? "" : inputSchema;
        }

        public String summary() {
            String d = description == null ? "" : description.trim();
            if (d.length() > 120) d = d.substring(0, 120) + "...";
            return name + (d.isEmpty() ? "" : " - " + d);
        }
    }

    public void normalize() {
        if (id == null || id.isEmpty()) id = UUID.randomUUID().toString();
        if (name == null || name.trim().isEmpty()) name = command == null ? "server" : command;
        if (description == null) description = "";
        if (transport == null || transport.isEmpty()) transport = "stdio";
        if (command == null) command = "";
        if (args == null) args = new ArrayList<>();
        if (env == null) env = new LinkedHashMap<>();
        if (tools == null) tools = new ArrayList<>();
        if (installed_at_ms <= 0L) installed_at_ms = System.currentTimeMillis();
    }

    /** Folder-safe name used for the per-server install directory. */
    public String slug() {
        String base = (name == null ? "" : name).trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-");
        base = base.replaceAll("^-+", "").replaceAll("-+$", "");
        if (base.isEmpty()) base = "server";
        if (base.length() > 48) base = base.substring(0, 48);
        return base;
    }

    /** Full command line shown in the UI. */
    public String commandLine() {
        StringBuilder sb = new StringBuilder(command == null ? "" : command);
        if (args != null) for (String a : args) sb.append(' ').append(a);
        return sb.toString().trim();
    }

    public static mcp_server_spec stdio(String name, String command, List<String> args) {
        mcp_server_spec s = new mcp_server_spec();
        s.name = name;
        s.command = command;
        s.args = args == null ? new ArrayList<>() : new ArrayList<>(args);
        s.normalize();
        return s;
    }
}
