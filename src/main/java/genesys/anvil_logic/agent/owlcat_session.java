package genesys.anvil_logic.agent;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import genesys.memory.local_storage;
import spawner.main_frame;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * OwlCat Agent session: runs the agent loop (streaming chat + tool execution)
 * against a selected provider/model within a project root.
 */
public final class owlcat_session {

    static final int MAX_STEPS = owlcat_constants.MAX_STEPS;
    private static final int MAX_TOOL_OUTPUT_CHARS = owlcat_constants.MAX_TOOL_OUTPUT_CHARS;
    private static final int MAX_CONTEXT_CHARS = owlcat_constants.MAX_CONTEXT_CHARS;
    private static final int MAX_SYSTEM_CHARS = owlcat_constants.MAX_SYSTEM_CHARS;
    private static final int MAX_HISTORY = owlcat_constants.MAX_HISTORY;

    public enum State { IDLE, THINKING, TOOL_EXEC, WAITING_MODEL, DONE, ERROR, CANCELLED }

    public static final class AgentEvent {
        public enum Type { USER_PROMPT, STATUS, ASSISTANT_TEXT, TOOL_CALL, FILE_EDIT, SHELL, ERROR, DONE, MEMORY }
        public final Type type;
        public String title;
        public String body;
        public boolean streaming;
        public long atMs = System.currentTimeMillis();
        /** Owning session id - the UI drops events from a chat it is not showing. */
        public String sessionId;
        AgentEvent(Type t, String title, String body) { this.type = t; this.title = title; this.body = body; }
    }

    public interface EventListener { void onEvent(AgentEvent event); void onStateChanged(State newState); }

    public final String id = UUID.randomUUID().toString();
    public final File projectRoot;
    public final long startedAtMs = System.currentTimeMillis();

    private final owlcat_toolbox toolbox;
    private final owlcat_memory_manager memory;
    private volatile EventListener listener;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    /** Guards against a second overlapping run on the same conversation. */
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile State state = State.IDLE;

    private String providerId;
    private String providerLabel;
    private volatile String modelId;
    private volatile String activePrompt = "";
    private String reasoningEffort = "medium";
    private double temperature = 0.2;
    private int maxTokens = 4096;

    private final List<owlcat_api_connections.Msg> messages = new ArrayList<>();
    private final List<AgentEvent> history = new ArrayList<>();
    private final List<String> auditLog = new ArrayList<>();
    private final Object msgLock = new Object();
    private volatile long currentRunStartMs = 0;
    /** Thread running the agent loop, so Stop can abort its network stream. */
    private volatile Thread activeRunThread = null;

    public owlcat_session(File projectRoot) {
        this.projectRoot = projectRoot;
        this.toolbox = new owlcat_toolbox(projectRoot);
        this.memory = new owlcat_memory_manager(projectRoot);
        owlcat_logger.debug("session: created id=" + id.substring(0,8) + " root=" + (projectRoot==null?"null":projectRoot.getAbsolutePath()));
    }

    public owlcat_toolbox getToolbox() { return toolbox; }
    public owlcat_memory_manager getMemory() { return memory; }
    public void setListener(EventListener l) { this.listener = l; owlcat_logger.debug("session: listener set id=" + id.substring(0,8)); }
    public List<AgentEvent> getHistory() { synchronized (history) { return new ArrayList<>(history); } }
    public State getState() { return state; }
    public synchronized void setModel(String providerId, String providerLabel, String modelId) {
        this.providerId = providerId; this.providerLabel = providerLabel; this.modelId = modelId;
        owlcat_logger.info("session: setModel provider=" + providerLabel + " model=" + modelId);
    }
    public String getModelId() { return modelId; }
    public String getProviderLabel() { return providerLabel; }
    public void setReasoningEffort(String v) { this.reasoningEffort = v == null ? "medium" : v; owlcat_logger.debug("session: effort=" + this.reasoningEffort); }
    public String getReasoningEffort() { return reasoningEffort; }
    public void setTemperature(double t) { this.temperature = t; }
    public void setMaxTokens(int m) { this.maxTokens = Math.max(256, Math.min(16000, m)); }
    public List<String> getAuditLog() { synchronized (auditLog) { return new ArrayList<>(auditLog); } }
    public void cancel() {
        cancelled.set(true);
        Thread t = activeRunThread;
        if (t != null) owlcat_api_connections.abort(t);
        setState(State.CANCELLED);
        emit(AgentEvent.Type.STATUS, "Cancelled", "Stop requested...");
        owlcat_logger.warn("session: cancel requested id=" + id.substring(0,8));
    }
    public boolean isCancelled() { return cancelled.get(); }

    /** True while a run owns this conversation; a second submit is refused, not queued. */
    public boolean isRunning() { return running.get(); }

    public void setPermissionAsker(owlcat_toolbox.PermissionAsker a) { toolbox.setPermissionAsker(a); }

    public String run(String userPrompt, String apiKey, String baseUrl) {
        if (!running.compareAndSet(false, true)) {
            owlcat_logger.warn("session: run refused - already running id=" + id.substring(0,8));
            return "";
        }
        activeRunThread = Thread.currentThread();
        try {
            return runInternal(userPrompt, apiKey, baseUrl);
        } finally {
            activeRunThread = null;
            running.set(false);
        }
    }

    private String runInternal(String userPrompt, String apiKey, String baseUrl) {
        long runStartMs = System.currentTimeMillis();
        currentRunStartMs = runStartMs;
        owlcat_logger.info("session: run start id=" + id.substring(0,8) + " prompt=" + truncateLog(userPrompt, 120) + " model=" + shortModel());
        try {
            cancelled.set(false);
            activePrompt = userPrompt == null ? "" : userPrompt;
            setState(State.THINKING);
            emit(AgentEvent.Type.USER_PROMPT, "You    ", userPrompt);
            if (modelId == null || providerId == null) return failRun("No model selected");
            synchronized (msgLock) {
                if (messages.isEmpty()) seedConversation(userPrompt);
                else messages.add(new owlcat_api_connections.Msg("user", userPrompt));
            }
            owlcat_logger.debug("session: messages seeded total=" + messages.size());

            String lastText = "";
            for (int step = 1; step <= MAX_STEPS && !cancelled.get(); step++) {
                setState(State.WAITING_MODEL);
                emit(AgentEvent.Type.STATUS, "Model", "Step " + step + "/" + MAX_STEPS + " - " + providerLabel + " - " + shortModel() + " - " + reasoningEffort);
                owlcat_logger.debug("session: step " + step + " waiting model");

                AgentEvent streamEvt = new AgentEvent(AgentEvent.Type.ASSISTANT_TEXT, "Assistant", ""); streamEvt.sessionId = id;
                streamEvt.streaming = true;
                StringBuilder streamBuf = new StringBuilder();
                try {
                    List<owlcat_api_connections.Msg> snapshot = snapshotMessagesBudgeted();
                    owlcat_logger.debug("session: streamChat snapshot msgs=" + snapshot.size() + " chars~" + estimateChars(snapshot));
                    lastText = owlcat_api_connections.streamChat(makeProvider(baseUrl, apiKey), modelId, snapshot, effectiveTemperature(), maxTokens, cancelled, new owlcat_api_connections.StreamListener() {
                        @Override public void onDelta(String text) {
                            if (text == null || text.isEmpty()) return;
                            synchronized (streamBuf) {
                                streamBuf.append(text);
                                streamEvt.body = stripToolBlocks(streamBuf.toString());
                                EventListener l = listener;
                                if (l != null) try { l.onEvent(streamEvt); } catch (Exception e) { owlcat_logger.warn("session: listener onDelta threw " + e.getMessage()); }
                            }
                        }
                        @Override public void onDone(String full) { owlcat_logger.debug("session: stream onDone chars=" + (full==null?0:full.length())); }
                    });
                    owlcat_logger.info("session: step " + step + " stream done chars=" + lastText.length());
                } catch (java.io.IOException e) {
                    if (cancelled.get()) { finishCancelled(); return lastText; }
                    owlcat_logger.error("session: IOException step " + step, e);
                    return failRun("Network error: " + e.getMessage());
                } catch (owlcat_api_connections.ApiException e) {
                    owlcat_logger.error("session: ApiException step " + step + " code=" + e.httpCode + " " + e.getMessage());
                    return failRun(e.getMessage() + (e.rawBody.isEmpty()?"":" | " + truncateLog(e.rawBody, 300)));
                }
                streamEvt.streaming = false;
                streamEvt.body = stripToolBlocks(lastText);
                emitRaw(streamEvt);

                if (cancelled.get()) { finishCancelled(); return lastText; }

                List<ToolCall> calls = ToolCall.parse(lastText);
                owlcat_logger.debug("session: parsed tool calls=" + calls.size());
                if (calls.isEmpty()) {
                    if (step <= 2 && isFileOpRequest(activePrompt) && step < MAX_STEPS) {
                        owlcat_logger.warn("session: no tool but file-op detected, forcing retry step " + step + " prompt=" + truncateLog(activePrompt, 60));
                        synchronized (msgLock) {
                            messages.add(new owlcat_api_connections.Msg("assistant", lastText));
                            String lastFile = "C:\\\\Users\\\\Public\\\\Desktop\\\\hello.txt";
                            synchronized (auditLog) {
                                if (!auditLog.isEmpty()) {
                                    String last = auditLog.get(auditLog.size()-1);
                                    int idx = last.indexOf("->");
                                    if (idx > 0) {
                                        String p = last.substring(idx+2).trim();
                                        if (!p.isEmpty() && p.contains("Desktop")) lastFile = p.replace("\\", "\\\\");
                                    }
                                }
                            }
                            String nudge = "SYSTEM: You MUST emit an OwlCat-tool block NOW. User requested: \"" + truncateLog(activePrompt, 80) + "\" but you gave no tool. "
                                    + "Immediately emit ONE tool: {\"tool\":\"write_file\",\"args\":{\"path\":\"" + lastFile + "\",\"content\":\"<YOUR CONTENT HERE>\"}} "
                                    + "Example for xmpp: {\"tool\":\"write_file\",\"args\":{\"path\":\"C:\\\\Users\\\\Public\\\\Desktop\\\\hello.txt\",\"content\":\"<stream><message><body>hi</body></message></stream>\"}} "
                                    + "OR exec_shell: {\"tool\":\"exec_shell\",\"args\":{\"command\":\"echo YOUR_CONTENT > \\\"C:\\\\Users\\\\Public\\\\Desktop\\\\hello.txt\\\"\"}} "
                                    + "No prose without tool. Emit tool NOW.";
                            messages.add(new owlcat_api_connections.Msg("user", nudge));
                        }
                        emit(AgentEvent.Type.STATUS, "Retry", "No tool emitted but file op requested - nudging model to emit tool...");
                        continue;
                    }
                    memory.recordRuntime(userPrompt, summarize(lastText));
                    setState(State.DONE);
                    int totalLines;
                    synchronized (auditLog) { totalLines = auditLog.size(); }
                    String finalText = stripToolBlocks(lastText);
                    long elapsed = System.currentTimeMillis() - runStartMs;
                    String durStr = formatDuration(elapsed);
                    emit(AgentEvent.Type.DONE, "Done", "Completed");
                    owlcat_logger.result("session: done steps=" + step + " ops=" + totalLines + " in " + durStr + " (" + elapsed + "ms)");
                    owlcat_logger.info("owlcat: task completed in " + durStr + " | prompt=" + truncateLog(userPrompt, 60) + " | ops=" + totalLines);
                    return lastText;
                }

                setState(State.TOOL_EXEC);
                StringBuilder results = new StringBuilder("[");
                boolean first = true;
                for (ToolCall call : calls) {
                    if (cancelled.get()) break;
                    owlcat_logger.info("session: exec tool " + call.name + " " + call.argsSummary());
                    owlcat_toolbox.ToolResult tr = executeWithEvents(call);
                    if (!first) results.append(',');
                    results.append("{\"tool\":\"").append(jsonEscape(call.name)).append("\",\"ok\":").append(tr.ok).append(",\"result\":\"").append(jsonEscape(truncate(tr.output))).append("\"}");
                    first = false;
                }
                results.append(']');
                synchronized (msgLock) {
                    messages.add(new owlcat_api_connections.Msg("assistant", lastText));
                    messages.add(new owlcat_api_connections.Msg("user", "TOOL RESULTS (continue or give final answer if done):\n" + results));
                    budgetMessagesIfNeeded();
                }
            }
            if (!cancelled.get()) {
                owlcat_logger.warn("session: step budget hit " + MAX_STEPS);
                emit(AgentEvent.Type.ERROR, "Step budget", "Hit " + MAX_STEPS + "-step cap before finishing.");
                setState(State.ERROR);
                memory.recordRuntime(activePrompt, "Hit step budget");
            } else finishCancelled();
            return "";
        } catch (Exception e) {
            owlcat_logger.error("session: unexpected", e);
            return failRun("Unexpected: " + e);
        }
    }

    private double effectiveTemperature() {
        switch (reasoningEffort) {
            case "minimal": return 0.1;
            case "low": return 0.15;
            case "high": return 0.3;
            default: return temperature;
        }
    }

    private void seedConversation(String userPrompt) {
        String sys = buildSystemPrompt();
        if (sys.length() > MAX_SYSTEM_CHARS) {
            owlcat_logger.warn("session: system prompt truncated " + sys.length() + " -> " + MAX_SYSTEM_CHARS);
            sys = sys.substring(0, MAX_SYSTEM_CHARS) + "\n...[system truncated]";
        }
        messages.add(new owlcat_api_connections.Msg("system", sys));
        String ctx = buildInitialContext();
        if (!ctx.isEmpty()) {
            String combined = ctx + "\n\n---\n\nUSER REQUEST:\n" + userPrompt;
            if (combined.length() > 8000) combined = combined.substring(0, 8000) + "\n...[context truncated]";
            messages.add(new owlcat_api_connections.Msg("user", combined));
        } else messages.add(new owlcat_api_connections.Msg("user", userPrompt));
        owlcat_logger.debug("session: seedConversation done msgs=" + messages.size());
    }

    private String buildSystemPrompt() {
        StringBuilder sb = new StringBuilder(8000);
        sb.append("You are OwlCat Harness, an expert polyglot coding agent for smali, java, c++, rust, python, js and more.\n");
        sb.append("You operate inside a project at: ").append(projectRoot.getAbsolutePath()).append("\n\n");
        sb.append("## Tools\nEmit tool calls as:\n```owlcat-tool\n{\"tool\":\"<name>\",\"args\":{...}}\n```\n");
        sb.append("Also supports `owlcat-tool` alias.\n");
        sb.append("Batch independent calls in one reply. You will get TOOL RESULTS then continue. When done, reply with final prose and NO tool blocks.\n\n");
        sb.append("Available tools:\n");
        sb.append("- read_file {path}\n");
        sb.append("- write_file {path, content}\n");
        sb.append("- replace_in_file {path, find, replace}\n");
        sb.append("- append_file {path, content}\n");
        sb.append("- delete_path {path}\n");
        sb.append("- create_dir {path}\n");
        sb.append("- list_dir {path}\n");
        sb.append("- search_text {query, scope?, regex?}\n");
        sb.append("- find_files {pattern}\n");
        sb.append("- project_tree {depth?}\n");
        sb.append("- file_info {path}\n");
        sb.append("- sanity_check {path}\n");
        sb.append("- exec_shell {command, workdir?} - runs shell commands, shows output\n");
        sb.append("- list_skills {} - names of installed skills\n");
        sb.append("- use_skill {name} - loads the full instructions of an installed skill\n");
        sb.append("- mcp_list {} - MCP servers and their tools\n");
        sb.append("- mcp_call {server, tool, args} - runs one tool on an installed MCP server\n\n");
        sb.append("## Rules\n");
        sb.append("1. Paths relative to PROJECT ROOT. Outside requires user permission - you MUST still emit the tool call; a dialog will ask the user to Approve/Deny. Never assume permission - always try the tool.\n");
        sb.append("2. Explore BEFORE editing: read, list, search.\n");
        sb.append("3. Prefer replace_in_file for surgical edits; write_file only for new/overwrite. For absolute Windows paths (e.g., C:\\Users\\Public\\Desktop\\file.js) prefer exec_shell as it is fastest and most reliable.\n");
        sb.append("4. After .smali edits, run sanity_check.\n");
        sb.append("5. Use exec_shell to run builds, tests, git, etc. Show commands.\n");
        sb.append("6. Update AGENT_MEMORY.md with key discoveries.\n");
        sb.append("7. Be concise but thorough. Support all languages.\n");
        sb.append("8. Reasoning effort is ").append(reasoningEffort).append(" - adjust depth accordingly.\n");
        sb.append("9. CRITICAL: You MUST emit a tool call for every file or shell action. Never just describe what you would do.\n");
        sb.append("10. Example - create file on Desktop:\n```owlcat-tool\n{\"tool\":\"exec_shell\",\"args\":{\"command\":\"echo console.log('hello') > \\\"C:\\\\Users\\\\Public\\\\Desktop\\\\example.js\\\"\"}}\n```\n");

        String skills = genesys.anvil_logic.agent.mcp_and_skills.skills_registry.promptBlock();
        if (!skills.isEmpty()) {
            sb.append("\n## Installed skills\nCall use_skill with one of these names before following it:\n").append(trim(skills, 3000)).append('\n');
        }
        String mcp = genesys.anvil_logic.agent.mcp_and_skills.mcp_registry.promptBlock();
        if (!mcp.isEmpty()) {
            sb.append("\n## MCP servers\nUse mcp_call {server, tool, args} to run them:\n").append(trim(mcp, 3000)).append('\n');
        }

        String runtime = safeReadRuntime();
        if (runtime != null && !runtime.isEmpty()) sb.append("\n## Recent runtime memory\n").append(trim(runtime, 4000)).append("\n");
        String persistent = safeReadPersistent();
        if (persistent != null && !persistent.isEmpty()) sb.append("\n## Project memory (AGENT_MEMORY.md)\n").append(trim(persistent, 6000)).append("\n");
        owlcat_logger.debug("session: buildSystemPrompt chars=" + sb.length());
        return sb.toString();
    }

    private String buildInitialContext() {
        StringBuilder sb = new StringBuilder();
        sb.append("PROJECT TREE (depth 3):\n");
        owlcat_toolbox.ToolResult tree = toolbox.execute("project_tree", com.google.gson.JsonParser.parseString("{}").getAsJsonObject());
        String out = tree.output == null ? "" : tree.output;
        if (out.length() > 6000) out = out.substring(0, 6000) + "\n...[tree truncated]";
        sb.append(out).append("\n");
        return sb.toString();
    }

    private owlcat_toolbox.ToolResult executeWithEvents(ToolCall call) {
        emit(AgentEvent.Type.STATUS, "Tool", call.name + " " + call.argsSummary());
        owlcat_toolbox.ToolResult tr = toolbox.execute(call.name, call.args);
        if ("write_file".equals(call.name) || "replace_in_file".equals(call.name)) {
            synchronized (auditLog) { auditLog.add(call.name + " -> " + call.arg("path")); }
            AgentEvent edit = new AgentEvent(AgentEvent.Type.FILE_EDIT, prettyTool(call.name), call.arg("path") + "\n" + tr.output);
            emitRaw(edit);
        } else if ("exec_shell".equals(call.name)) {
            AgentEvent shell = new AgentEvent(AgentEvent.Type.SHELL, "Shell: " + call.arg("command"), tr.output);
            emitRaw(shell);
        } else if ("sanity_check".equals(call.name)) {
            emit(AgentEvent.Type.STATUS, tr.ok ? "Sanity passed" : "Sanity issues", tr.output);
        } else {
            AgentEvent toolEvt = new AgentEvent(AgentEvent.Type.TOOL_CALL, prettyTool(call.name), call.argsSummary() + "\n-> " + truncate(tr.output));
            emitRaw(toolEvt);
        }
        if ("delete_path".equals(call.name)) synchronized (auditLog) { auditLog.add("delete -> " + call.arg("path")); }
        owlcat_logger.debug("session: tool executed " + call.name + " ok=" + tr.ok);
        return tr;
    }

    static final class ToolCall {
        final String name; final com.google.gson.JsonObject args; final String raw;
        ToolCall(String n, com.google.gson.JsonObject a, String r) { name=n; args=a; raw=r; }
        String arg(String k) { try { if (args!=null && args.has(k) && !args.get(k).isJsonNull()) return args.get(k).getAsString(); } catch(Exception ignored){} return "?"; }
        String argsSummary() { try { if(args==null) return ""; if(args.has("content")){ com.google.gson.JsonObject slim=args.deepCopy(); String c=slim.get("content").getAsString(); if(c.length()>80) c=c.substring(0,80)+"...("+c.length()+" chars)"; slim.remove("content"); slim.addProperty("content",c); return slim.toString(); } return args.toString(); } catch(Exception e){ return ""; } }
        static List<ToolCall> parse(String text) {
            List<ToolCall> out=new ArrayList<>();
            if(text==null) return out;
            int idx=0;
            boolean foundFenced = false;
            while(true){
                int start=text.indexOf("```", idx);
                if(start<0) break;
                int nl=text.indexOf('\n', start);
                if(nl<0) break;
                String tag=text.substring(start+3, nl).trim().toLowerCase(java.util.Locale.ROOT);
                int end=text.indexOf("```", nl);
                if(end<0) break;
                String body=text.substring(nl+1,end).trim();
                idx=end+3;
                boolean tagged=tag.equals("owlcat-tool")||tag.equals("owlcat_tool")||tag.equals("anvil-tool")||tag.equals("anvil_tool");
                boolean isJsonTag = tag.equals("json");
                if(!tagged && !isJsonTag) continue;
                try{
                    com.google.gson.JsonElement el=com.google.gson.JsonParser.parseString(body);
                    if(el==null||!el.isJsonObject()) continue;
                    com.google.gson.JsonObject o=el.getAsJsonObject();
                    String name=null;
                    if(o.has("tool") && o.get("tool").isJsonPrimitive()) name=o.get("tool").getAsString();
                    else if(o.has("name") && o.get("name").isJsonPrimitive()) name=o.get("name").getAsString();
                    else continue;
                    com.google.gson.JsonObject args=o.has("args")&&o.get("args").isJsonObject()?o.getAsJsonObject("args"):o;
                    out.add(new ToolCall(name,args,body));
                    foundFenced = true;
                } catch(Exception ignored){}
            }
            if (foundFenced) return out;
            String[] lines = text.split("\n");
            for (String line : lines) {
                String t = line.trim();
                if (t.length() < 10) continue;
                if (!t.startsWith("{") || !t.endsWith("}")) continue;
                if (!t.contains("\"tool\"") && !t.contains("'tool'")) continue;
                try {
                    com.google.gson.JsonElement el=com.google.gson.JsonParser.parseString(t);
                    if(el==null||!el.isJsonObject()) continue;
                    com.google.gson.JsonObject o=el.getAsJsonObject();
                    String name=null;
                    if(o.has("tool") && o.get("tool").isJsonPrimitive()) name=o.get("tool").getAsString();
                    else if(o.has("name") && o.get("name").isJsonPrimitive()) name=o.get("name").getAsString();
                    else continue;
                    com.google.gson.JsonObject args=o.has("args")&&o.get("args").isJsonObject()?o.getAsJsonObject("args"):o;
                    boolean dup=false; for(ToolCall c: out) if(c.raw.equals(t)) dup=true;
                    if(!dup) out.add(new ToolCall(name,args,t));
                } catch(Exception ignored){}
            }
            if (out.isEmpty()) {
                Pattern p = Pattern.compile("\\{\\s*\"tool\"\\s*:\\s*\"[^\"]+\"[^}]*\\}");
                java.util.regex.Matcher m = p.matcher(text);
                while(m.find()){
                    String cand = m.group();
                    try{
                        com.google.gson.JsonElement el=com.google.gson.JsonParser.parseString(cand);
                        if(el==null||!el.isJsonObject()) continue;
                        com.google.gson.JsonObject o=el.getAsJsonObject();
                        String name=o.get("tool").getAsString();
                        com.google.gson.JsonObject args=o.has("args")&&o.get("args").isJsonObject()?o.getAsJsonObject("args"):o;
                        out.add(new ToolCall(name,args,cand));
                    }catch(Exception ignored){}
                    if(out.size()>=8) break;
                }
            }
            return out;
        }
    }

    static String stripToolBlocks(String text) {
        if(text==null) return "";
        String s = text.replaceAll("(?s)```\\s*(?:owlcat|anvil)[_-]tool.*?```\\s*", "").trim();
        s = s.replaceAll("(?m)^```\\s*$", "").trim();
        return s;
    }

    private owlcat_provider_config makeProvider(String baseUrl, String apiKey){ owlcat_provider_config p=new owlcat_provider_config(); p.label=providerLabel!=null?providerLabel:"provider"; p.base_url=baseUrl; p.set_api_key(apiKey); return p; }

    private List<owlcat_api_connections.Msg> snapshotMessages(){
        synchronized(msgLock){ return new ArrayList<>(messages); }
    }

    private List<owlcat_api_connections.Msg> snapshotMessagesBudgeted(){
        synchronized(msgLock){
            int total = estimateChars(messages);
            if (total <= MAX_CONTEXT_CHARS) return new ArrayList<>(messages);
            owlcat_logger.warn("session: context budget exceeded " + total + " > " + MAX_CONTEXT_CHARS + " - trimming");
            budgetMessagesIfNeeded();
            return new ArrayList<>(messages);
        }
    }

    private void budgetMessagesIfNeeded(){
        if (messages.isEmpty()) return;
        int total = estimateChars(messages);
        if (total <= MAX_CONTEXT_CHARS) return;
        List<owlcat_api_connections.Msg> kept = new ArrayList<>();
        owlcat_api_connections.Msg system = null;
        for (owlcat_api_connections.Msg m : messages) if ("system".equals(m.role)) { system = m; break; }
        if (system != null) kept.add(system);
        int budget = MAX_CONTEXT_CHARS - (system == null ? 0 : system.content.length());
        List<owlcat_api_connections.Msg> reverse = new ArrayList<>();
        for (int i = messages.size()-1; i >=0; i--) {
            owlcat_api_connections.Msg m = messages.get(i);
            if ("system".equals(m.role)) continue;
            int len = m.content == null ? 0 : m.content.length();
            if (reverse.isEmpty() && len > budget) {
                String truncated = m.content.substring(m.content.length() - budget);
                reverse.add(new owlcat_api_connections.Msg(m.role, "...[truncated] " + truncated));
                break;
            }
            if (len + 50 > budget) break;
            reverse.add(0, m);
            budget -= (len + 50);
            if (budget <= 0) break;
        }
        kept.addAll(reverse);
        messages.clear();
        messages.addAll(kept);
        owlcat_logger.info("session: budget trimmed messages " + kept.size() + " chars~" + estimateChars(kept));
    }

    private static int estimateChars(List<owlcat_api_connections.Msg> msgs){
        int sum = 0;
        for (owlcat_api_connections.Msg m : msgs) sum += (m.content == null ? 0 : m.content.length()) + 20;
        return sum;
    }

    private void finishCancelled(){
        long elapsed = currentRunStartMs==0?0:System.currentTimeMillis()-currentRunStartMs;
        String d = formatDuration(elapsed);
        setState(State.CANCELLED); emit(AgentEvent.Type.STATUS,"Cancelled","Run stopped after " + d + "."); owlcat_logger.warn("session: finished cancelled in " + d);
        owlcat_logger.info("owlcat: task cancelled in " + d + " (" + elapsed + "ms)");
    }

    private String failRun(String msg){
        long elapsed = currentRunStartMs==0?0:System.currentTimeMillis()-currentRunStartMs;
        String d = formatDuration(elapsed);
        owlcat_logger.error("session: failRun " + msg + " in " + d);
        owlcat_logger.info("owlcat: task failed in " + d + " | " + truncateLog(msg, 100));
        emit(AgentEvent.Type.ERROR,"Failed","[" + d + "] " + msg); setState(State.ERROR); memory.recordRuntime(activePrompt,"FAILED: "+msg); return ""; }

    private String safeReadRuntime(){ try{ return memory.readRuntimeTail(); }catch(Exception e){ owlcat_logger.warn("session: safeReadRuntime fail " + e.getMessage()); return ""; } }

    private String safeReadPersistent(){ try{ return memory.readPersistent(); }catch(Exception e){ owlcat_logger.warn("session: safeReadPersistent fail " + e.getMessage()); return ""; } }

    private void setState(State s){
        this.state=s;
        owlcat_logger.debug("session: state -> " + s + " id=" + id.substring(0,8));
        EventListener l=listener;
        if(l!=null) try{l.onStateChanged(s);}catch(Exception e){ owlcat_logger.warn("session: onStateChanged threw " + e.getMessage());}
    }

    private void retain(AgentEvent evt){
        synchronized(history){
            if(!history.isEmpty()){
                AgentEvent last=history.get(history.size()-1);
                boolean same = last.type==evt.type && last.title!=null && last.title.equals(evt.title) && last.streaming;
                if(same && (evt.streaming || !evt.body.isEmpty())){ history.set(history.size()-1, evt); return; }
            }
            history.add(evt); if(history.size()>MAX_HISTORY) history.remove(0);
        }
    }

    private void emit(AgentEvent.Type type, String title, String body){ AgentEvent evt=new AgentEvent(type,title,body); evt.sessionId=id; retain(evt); owlcat_logger.debug("session: emit " + type + " " + title); EventListener l=listener; if(l!=null) try{l.onEvent(evt);}catch(Exception e){ owlcat_logger.warn("session: onEvent threw " + e.getMessage());} }

    private AgentEvent emitRaw(AgentEvent evt){ if (evt.sessionId == null) evt.sessionId = id; retain(evt); owlcat_logger.debug("session: emitRaw " + evt.type + " " + evt.title); EventListener l=listener; if(l!=null) try{l.onEvent(evt);}catch(Exception e){ owlcat_logger.warn("session: onEvent threw " + e.getMessage());} return evt; }

    private String shortModel(){ return modelId==null?"?":(modelId.length()>34?modelId.substring(0,34)+"...":modelId); }

    private static String summarize(String text){ String c=stripToolBlocks(text).replace('\n',' ').trim(); return c.length()>300?c.substring(0,300)+"...":c; }

    private static String truncate(String s){ if(s==null) return ""; return s.length()>MAX_TOOL_OUTPUT_CHARS? s.substring(0,MAX_TOOL_OUTPUT_CHARS)+"...[truncated]":s; }

    private static String truncateLog(String s, int max){ if(s==null) return ""; return s.length()>max? s.substring(0,max)+"...":s; }

    private static String jsonEscape(String s){ if(s==null) return ""; StringBuilder sb=new StringBuilder(s.length()+8); for(int i=0;i<s.length();i++){ char ch=s.charAt(i); switch(ch){ case '"': sb.append("\\\""); break; case '\\': sb.append("\\\\"); break; case '\n': sb.append("\\n"); break; case '\r': sb.append("\\r"); break; case '\t': sb.append("\\t"); break; default: if(ch<0x20) sb.append(String.format("\\u%04x",(int)ch)); else sb.append(ch);} } return sb.toString(); }

    private static String prettyTool(String raw){
        switch(raw){
            case "read_file": return "Read file";
            case "write_file": return "Write file";
            case "replace_in_file": return "Edit file";
            case "append_file": return "Append";
            case "delete_path": return "Delete";
            case "create_dir": return "Create folder";
            case "list_dir": return "List folder";
            case "search_text": return "Search";
            case "find_files": return "Find files";
            case "project_tree": return "Project tree";
            case "file_info": return "File info";
            case "sanity_check": return "Sanity check";
            case "exec_shell": return "Shell";
            case "list_skills": return "Skills";
            case "use_skill": return "Skill";
            case "mcp_list": return "MCP list";
            case "mcp_call": return "MCP call";
            default: return raw;
        }
    }

    private static String trim(String s,int max){ if(s==null) return ""; return s.length()<=max? s: s.substring(s.length()-max); }

    private static String formatDuration(long ms){
        if(ms<1000) return ms+"ms";
        long s = ms/1000;
        if(s<60) return String.format(java.util.Locale.ROOT, "%.1fs", ms/1000.0);
        long m = s/60; s%=60;
        return m+"m "+s+"s";
    }

    private static boolean isFileOpRequest(String prompt){
        if (prompt == null) return false;
        String p = prompt.toLowerCase(java.util.Locale.ROOT);
        if (p.contains("write") || p.contains("create") || p.contains("update") || p.contains("add") || p.contains("put") || p.contains("append")) {
            if (p.contains("file") || p.contains("there") || p.contains("here") || p.contains("that file") || p.contains("hello") || p.contains("desktop") || p.contains("txt") || p.contains("xmpp") || p.contains("xml") || p.contains("365")) return true;
        }
        return p.contains("desktop") || p.contains("write_file") || p.contains("make file") || p.contains("new file") || p.contains("in there") || p.contains("in that file");
    }

    // --- Session hub ---
    private static final Map<String, owlcat_session> active = new java.util.concurrent.ConcurrentHashMap<>();
    private static ExecutorService executor;
    private static ScheduledExecutorService pruner;
    private static final int PRUNE_HOURS = owlcat_constants.PRUNE_HOURS;
    private static final int MAX_ACTIVE_SESSIONS = owlcat_constants.MAX_ACTIVE_SESSIONS;
    private static final long PRUNE_MILLIS = owlcat_constants.PRUNE_MILLIS;

    static {
        ensurePruner();
    }

    public static owlcat_session create(File projectRoot) {
        if (active.size() >= MAX_ACTIVE_SESSIONS) {
            owlcat_logger.warn("hub: max active sessions reached " + MAX_ACTIVE_SESSIONS + " - pruning aggressively");
            pruneAggressive();
        }
        owlcat_session s = new owlcat_session(projectRoot);
        active.put(s.id, s);
        owlcat_logger.info("hub: created session " + s.id.substring(0,8) + " root=" + (projectRoot==null?"null":projectRoot.getAbsolutePath()) + " total=" + active.size());
        prune();
        return s;
    }

    public static owlcat_session latestFor(File projectRoot) {
        owlcat_session best = null;
        for (owlcat_session s : active.values()) {
            if (!samePath(s.projectRoot, projectRoot)) continue;
            if (best == null || s.startedAtMs > best.startedAtMs) best = s;
        }
        return best;
    }

    private static boolean samePath(File a, File b) {
        if (a == null || b == null) return a == b;
        try {
            String ca = a.getCanonicalPath();
            String cb = b.getCanonicalPath();
            boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWin) return ca.equalsIgnoreCase(cb);
            return ca.equals(cb);
        } catch (Exception e) { return a.getAbsolutePath().equals(b.getAbsolutePath()); }
    }

    /** Queues one run; returns false when the session is already busy or the pool refused it. */
    public static boolean submit(owlcat_session session, String prompt, String apiKey, String baseUrl) {
        if (session == null) return false;
        if (session.isRunning()) {
            owlcat_logger.warn("hub: submit refused - session " + session.id.substring(0,8) + " is already running");
            return false;
        }
        ensureExecutor();
        owlcat_logger.info("hub: submit session=" + session.id.substring(0,8) + " prompt=" + (prompt==null?0:prompt.length()) + " chars");
        try {
            executor.execute(() -> {
                try { session.run(prompt, apiKey, baseUrl); } catch (Exception e) { owlcat_logger.error("hub: session run threw", e); }
            });
            return true;
        } catch (Exception e) {
            owlcat_logger.error("hub: submit rejected by executor", e);
            return false;
        }
    }

    private static synchronized void ensureExecutor() {
        if (executor == null || executor.isShutdown() || (executor instanceof java.util.concurrent.ThreadPoolExecutor && ((java.util.concurrent.ThreadPoolExecutor)executor).isTerminated())) {
            executor = new java.util.concurrent.ThreadPoolExecutor(2, 4, 60L, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
                Thread t = new Thread(r, "owlcat-worker-" + System.nanoTime());
                t.setDaemon(true);
                return t;
            });
            ((java.util.concurrent.ThreadPoolExecutor)executor).allowCoreThreadTimeOut(true);
            owlcat_logger.info("hub: executor (re)created core=2 max=4");
        }
    }

    private static synchronized void ensurePruner() {
        if (pruner == null || pruner.isShutdown()) {
            pruner = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "owlcat-pruner"); t.setDaemon(true); return t; });
            pruner.scheduleWithFixedDelay(() -> {
                try { prune(); } catch (Exception e) { owlcat_logger.warn("hub: prune scheduled failed " + e.getMessage()); }
            }, 30, 30, java.util.concurrent.TimeUnit.MINUTES);
        }
    }

    private static void prune() {
        long cutoff = System.currentTimeMillis() - PRUNE_MILLIS;
        int before = active.size();
        Iterator<Map.Entry<String, owlcat_session>> it = active.entrySet().iterator();
        int removed = 0;
        while (it.hasNext()) {
            owlcat_session s = it.next().getValue();
            switch (s.getState()) {
                case DONE: case ERROR: case CANCELLED: if (s.startedAtMs < cutoff) { it.remove(); removed++; } break;
                default: break;
            }
        }
        if (removed > 0) owlcat_logger.info("hub: prune removed " + removed + " sessions (before=" + before + " after=" + active.size() + ")");
    }

    private static void pruneAggressive() {
        long now = System.currentTimeMillis();
        active.entrySet().removeIf(e -> {
            owlcat_session s = e.getValue();
            boolean old = (now - s.startedAtMs) > 30 * 60 * 1000;
            return old && (s.getState() == State.DONE || s.getState() == State.ERROR || s.getState() == State.CANCELLED);
        });
    }
}
