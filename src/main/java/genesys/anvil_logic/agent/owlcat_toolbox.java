package genesys.anvil_logic.agent;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import genesys.dependencies.ensure_my_tools_exist;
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
 * OwlCat toolbox: file read/write/replace/delete, directory ops, search,
 * project tree, shell execution, smali sanity check. Sandboxed to project root.
 */
public final class owlcat_toolbox {

    private static final long MAX_READ_BYTES = owlcat_constants.MAX_READ_BYTES;
    private static final long MAX_WRITE_BYTES = owlcat_constants.MAX_WRITE_BYTES;
    private static final int MAX_TREE_ENTRIES = owlcat_constants.MAX_TREE_ENTRIES;
    private static final int MAX_SEARCH_HITS = owlcat_constants.MAX_SEARCH_HITS;
    private static final int MAX_SEARCH_FILES = owlcat_constants.MAX_SEARCH_FILES;
    private static final int MAX_EXEC_OUTPUT = owlcat_constants.MAX_EXEC_OUTPUT;
    private static final int MAX_EXEC_SECONDS = owlcat_constants.MAX_EXEC_SECONDS;
    private static final int MAX_QUERY_LEN = owlcat_constants.MAX_QUERY_LEN;
    private static final int MAX_PATTERN_LEN = owlcat_constants.MAX_PATTERN_LEN;

    public final File projectRoot;

    public static final class ToolResult {
        public final String tool;
        public final String argsSummary;
        public final String output;
        public final boolean ok;
        public final String beforeSnippet;
        public final String afterSnippet;
        public final int linesAdded;
        public final int linesRemoved;

        ToolResult(String tool, String argsSummary, String output, boolean ok) {
            this(tool, argsSummary, output, ok, null, null, 0, 0);
        }

        ToolResult(String tool, String argsSummary, String output, boolean ok, String before, String after, int removed, int added) {
            this.tool = tool; this.argsSummary = argsSummary; this.output = output; this.ok = ok;
            this.beforeSnippet = before; this.afterSnippet = after; this.linesRemoved = removed; this.linesAdded = added;
        }
    }

    public owlcat_toolbox(File projectRoot) {
        File r = projectRoot;
        if (r != null && r.isFile()) r = r.getParentFile();
        this.projectRoot = r;
        owlcat_logger.debug("toolbox: init root=" + (r == null ? "(null)" : r.getAbsolutePath()));
    }

    public boolean ready() { return projectRoot != null && projectRoot.isDirectory(); }

    public interface PermissionAsker { boolean allowOutside(String absPath); }

    private PermissionAsker asker = path -> false;

    public void setPermissionAsker(PermissionAsker a) { this.asker = a != null ? a : path -> false; }

    public ToolResult execute(String name, com.google.gson.JsonObject args) {
        if (!ready()) {
            owlcat_logger.warn("toolbox: execute rejected, project root not set tool=" + name);
            return new ToolResult(name, "", "ERROR: project root not set", false);
        }
        long t0 = System.currentTimeMillis();
        owlcat_logger.debug("toolbox: execute start tool=" + name + " args=" + safeStr(args));
        try {
            ToolResult tr;
            switch (name) {
                case "read_file": tr = readFile(args); break;
                case "write_file": tr = writeFile(args); break;
                case "append_file": tr = appendFile(args); break;
                case "replace_in_file": tr = replaceInFile(args); break;
                case "delete_path": tr = deletePath(args); break;
                case "create_dir": tr = createDir(args); break;
                case "list_dir": tr = listDir(args); break;
                case "search_text": tr = searchText(args); break;
                case "find_files": tr = findFiles(args); break;
                case "project_tree": tr = projectTree(args); break;
                case "file_info": tr = fileInfo(args); break;
                case "sanity_check": tr = sanityCheck(args); break;
                case "exec_shell": tr = execShell(args); break;
                case "list_skills": tr = listSkills(); break;
                case "use_skill": tr = useSkill(args); break;
                case "mcp_list": tr = mcpList(); break;
                case "mcp_call": tr = mcpCall(args); break;
                default: tr = new ToolResult(name, "", "ERROR: unknown tool '" + name + "'", false); break;
            }
            long ms = System.currentTimeMillis() - t0;
            logTool(tr, ms);
            return tr;
        } catch (Exception e) {
            long ms = System.currentTimeMillis() - t0;
            owlcat_logger.error("toolbox: execute exception tool=" + name + " " + e.getMessage(), e);
            ToolResult tr = new ToolResult(name, safeStr(args), "ERROR: " + e.getMessage(), false);
            logTool(tr, ms);
            return tr;
        }
    }

    private void logTool(ToolResult tr, long ms) {
        String header = "[owlcat:" + tr.tool + "] " + tr.argsSummary + " (" + ms + "ms) ok=" + tr.ok;
        if (!tr.ok) {
            owlcat_logger.warn(header + " | " + truncateLog(tr.output, 180));
            return;
        }
        if (tr.tool.equals("exec_shell")) {
            owlcat_logger.info(header);
            if (tr.output != null && !tr.output.isEmpty() && tr.output.length() < 600) {
                owlcat_logger.debug("toolbox: " + truncateLog(tr.output, 400));
            }
        } else if (tr.tool.equals("project_tree") || tr.tool.equals("search_text") || tr.tool.equals("find_files") || tr.tool.equals("list_dir")) {
            int chars = tr.output == null ? 0 : tr.output.length();
            int lines = chars == 0 ? 0 : tr.output.split("\n", -1).length;
            owlcat_logger.debug(header + " | " + lines + " lines, " + chars + " chars");
        } else if (tr.tool.equals("read_file")) {
            owlcat_logger.debug(header);
        } else if (tr.tool.equals("write_file") || tr.tool.equals("replace_in_file")) {
            owlcat_logger.result(header + " diff -" + tr.linesRemoved + " +" + tr.linesAdded);
        } else {
            owlcat_logger.debug(header);
        }
    }

    private ToolResult readFile(com.google.gson.JsonObject a) throws IOException {
        String rel = str(a, "path");
        if (rel == null || rel.trim().isEmpty()) return fail("read_file", rel, "missing path");
        File f = resolve(rel);
        if (f == null) return fail("read_file", rel, "invalid path");
        if (isOutside(f) && !asker.allowOutside(f.getCanonicalPath())) {
            owlcat_logger.warn("toolbox: read_file denied outside " + f.getAbsolutePath());
            return fail("read_file", rel, "permission denied for outside project: " + f.getAbsolutePath());
        }
        if (!f.isFile()) return fail("read_file", rel, "file not found");
        if (f.length() > MAX_READ_BYTES) return fail("read_file", f.getName(), "file too large (" + f.length() + " bytes)");
        String content = slurp(f);
        String summary = rel + " (" + content.length() + " chars)";
        String out = content.length() > 60000 ? content.substring(0, 60000) + "\n... [truncated " + content.length() + " chars]" : content;
        owlcat_logger.debug("toolbox: read_file ok " + summary);
        return new ToolResult("read_file", summary, out, true);
    }

    private ToolResult writeFile(com.google.gson.JsonObject a) throws IOException {
        String rel = str(a, "path");
        String content = str(a, "content");
        if (rel == null || rel.isEmpty()) return fail("write_file", "", "missing path");
        if (content == null) content = "";
        if (content.length() > MAX_WRITE_BYTES) return fail("write_file", rel, "content too large (" + content.length() + " > " + MAX_WRITE_BYTES + ")");
        File f = resolveOrCreateParents(rel);
        if (f == null) return fail("write_file", rel, "path escapes project?");
        String canPath = safeCanonical(f);
        if (isOutside(f) && !asker.allowOutside(canPath)) {
            owlcat_logger.warn("toolbox: write_file denied outside " + canPath);
            return fail("write_file", rel, "permission denied for outside project: " + canPath);
        }
        String before = f.isFile() ? slurp(f) : "";
        File tmp = new File(f.getParentFile(), f.getName() + ".owlcat.tmp");
        Files.writeString(tmp.toPath(), content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ae) {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        String[] bLines = before.split("\n", -1);
        String[] aLines = content.split("\n", -1);
        int removed = before.isEmpty() ? 0 : bLines.length;
        int added = aLines.length;
        String beforeSnippet = before.isEmpty() ? "(new file)" : before.length() > 2000 ? before.substring(0, 2000) + "..." : before;
        String afterSnippet = content.length() > 2000 ? content.substring(0, 2000) + "..." : content;
        String diff = diffSummary(before, content);
        owlcat_logger.result("toolbox: write_file " + rel + " " + content.length() + " chars");
        return new ToolResult("write_file", rel + " (" + content.length() + " chars)", diff, true, beforeSnippet, afterSnippet, removed, added);
    }

    private ToolResult appendFile(com.google.gson.JsonObject a) throws IOException {
        String rel = str(a, "path");
        String content = str(a, "content");
        if (content == null) content = "";
        if (rel == null || rel.isEmpty()) return fail("append_file", rel, "missing path");
        File f = resolve(rel);
        if (f == null) return fail("append_file", rel, "invalid path");
        if (isOutside(f) && !asker.allowOutside(safeCanonical(f))) {
            owlcat_logger.warn("toolbox: append_file denied outside " + f.getAbsolutePath());
            return fail("append_file", rel, "permission denied for outside project");
        }
        if (!f.isFile()) return writeFile(a);
        try (FileOutputStream fos = new FileOutputStream(f, true);
             java.nio.channels.FileChannel ch = fos.getChannel();
             java.nio.channels.FileLock lock = ch.lock()) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
        owlcat_logger.debug("toolbox: append_file " + rel + " +" + content.length());
        return new ToolResult("append_file", rel + " (+" + content.length() + " chars)", "appended " + content.length() + " chars", true);
    }

    private ToolResult replaceInFile(com.google.gson.JsonObject a) throws IOException {
        String rel = str(a, "path");
        String find = str(a, "find");
        String repl = str(a, "replace");
        if (rel == null || rel.isEmpty()) return fail("replace_in_file", rel, "missing path");
        File f = resolve(rel);
        if (f == null || !f.isFile()) return fail("replace_in_file", rel, "file not found");
        if (isOutside(f) && !asker.allowOutside(safeCanonical(f))) {
            owlcat_logger.warn("toolbox: replace denied outside " + f.getAbsolutePath());
            return fail("replace_in_file", rel, "permission denied for outside project");
        }
        String src = slurp(f);
        if (find == null || find.isEmpty()) return fail("replace_in_file", rel, "missing find");
        int count = countOcc(src, find);
        if (count == 0) return fail("replace_in_file", rel, "find text not found - read file again with exact bytes");
        String updated = src.replace(find, repl == null ? "" : repl);
        File tmp = new File(f.getParentFile(), f.getName() + ".owlcat.tmp");
        Files.writeString(tmp.toPath(), updated, StandardCharsets.UTF_8);
        try {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ae) {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        String beforeSnippet = find.length() > 800 ? find.substring(0, 800) + "..." : find;
        String afterSnippet = (repl != null && repl.length() > 800) ? repl.substring(0, 800) + "..." : (repl == null ? "" : repl);
        String diff = diffSummary(src, updated);
        owlcat_logger.result("toolbox: replace_in_file " + rel + " " + count + "x");
        return new ToolResult("replace_in_file", rel + " " + count + "x", "replaced " + count + " occurrence(s)\n" + diff, true, beforeSnippet, afterSnippet, 1, 1);
    }

    private ToolResult deletePath(com.google.gson.JsonObject a) {
        String rel = str(a, "path");
        if (rel == null || rel.isEmpty()) return fail("delete_path", rel, "missing path");
        File f = resolve(rel);
        if (f == null) return fail("delete_path", rel, "not found");
        try {
            if (f.getCanonicalFile().equals(projectRoot.getCanonicalFile())) return fail("delete_path", rel, "refusing to delete root");
        } catch (IOException e) { return fail("delete_path", rel, "cannot resolve root"); }
        if (isOutside(f) && !asker.allowOutside(safeCanonical(f))) {
            owlcat_logger.warn("toolbox: delete denied outside " + f.getAbsolutePath());
            return fail("delete_path", rel, "permission denied for outside project");
        }
        boolean ok = f.isDirectory() ? deleteRecursively(f) : f.delete();
        owlcat_logger.warn("toolbox: delete_path " + rel + " ok=" + ok);
        return ok ? new ToolResult("delete_path", rel, "deleted " + rel, true) : fail("delete_path", rel, "delete failed");
    }

    private ToolResult createDir(com.google.gson.JsonObject a) throws IOException {
        String rel = str(a, "path");
        if (rel == null || rel.isEmpty()) return fail("create_dir", rel, "missing path");
        File f = resolveOrCreateParents(rel + "/.");
        if (f == null) return fail("create_dir", rel, "escapes root");
        File dir = f.isDirectory() ? f : f.getParentFile();
        if (dir == null) dir = f;
        if (isOutside(dir) && !asker.allowOutside(safeCanonical(dir))) {
            owlcat_logger.warn("toolbox: create_dir denied outside " + dir.getAbsolutePath());
            return fail("create_dir", rel, "permission denied for outside project");
        }
        boolean ok = dir.isDirectory() || dir.mkdirs();
        owlcat_logger.debug("toolbox: create_dir " + rel + " ok=" + ok);
        return ok ? new ToolResult("create_dir", rel, "directory ready: " + rel, true) : fail("create_dir", rel, "mkdirs failed");
    }

    private ToolResult listDir(com.google.gson.JsonObject a) {
        String rel = str(a, "path");
        if (rel == null || rel.isEmpty() || ".".equals(rel)) rel = "";
        File d = resolve(rel);
        if (d == null) return fail("list_dir", rel, "invalid path");
        if (isOutside(d) && !asker.allowOutside(safeCanonical(d))) {
            owlcat_logger.warn("toolbox: list_dir denied outside " + d.getAbsolutePath());
            return fail("list_dir", rel, "permission denied for outside project");
        }
        if (!d.isDirectory()) return fail("list_dir", rel, "not found or not directory");
        File[] kids = d.listFiles();
        if (kids == null) return fail("list_dir", rel, "cannot read");
        Arrays.sort(kids, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        StringBuilder sb = new StringBuilder();
        int dirs=0, files=0;
        for (File k : kids) { if (k.isDirectory()) { dirs++; sb.append("[DIR]  ").append(k.getName()).append("/\n"); } else { files++; sb.append(String.format(Locale.US, "%6d  ", k.length())).append(k.getName()).append('\n'); } }
        sb.insert(0, dirs + " dirs, " + files + " files\n");
        owlcat_logger.debug("toolbox: list_dir " + (rel.isEmpty()?"/":rel) + " dirs=" + dirs + " files=" + files);
        return new ToolResult("list_dir", rel.isEmpty()?"/":rel, sb.toString(), true);
    }

    private ToolResult searchText(com.google.gson.JsonObject a) {
        String needle = str(a, "query");
        String scopeRel = str(a, "scope");
        boolean regex = optBool(a, "regex", false);
        if (needle == null || needle.isEmpty()) return fail("search_text", "", "missing query");
        if (needle.length() > MAX_QUERY_LEN) needle = needle.substring(0, MAX_QUERY_LEN);
        File scope = resolve(scopeRel == null ? "" : scopeRel);
        if (scope == null || !scope.exists()) return fail("search_text", scopeRel, "scope not found");
        if (isOutside(scope) && !asker.allowOutside(safeCanonical(scope))) {
            owlcat_logger.warn("toolbox: search_text denied outside scope " + scope.getAbsolutePath());
            return fail("search_text", scopeRel, "permission denied for outside scope: " + scope.getAbsolutePath());
        }
        Pattern pat;
        try { pat = regex ? Pattern.compile(needle) : Pattern.compile(Pattern.quote(needle.toLowerCase(Locale.ROOT))); } catch (Exception e) { return fail("search_text", needle, "bad regex: " + e.getMessage()); }
        List<String> hits = new ArrayList<>();
        boolean usedRg = searchWithRipgrep(scope, needle, regex, hits);
        int[] scanned = {0};
        if (!usedRg) {
            walk(scope, f -> {
                if (hits.size() >= MAX_SEARCH_HITS) return false;
                if (scanned[0]++ >= MAX_SEARCH_FILES) return false;
                if (f.isDirectory()) return true;
                if (!isTextFile(f) || f.length() > MAX_READ_BYTES) return true;
                if (isOutside(f) && !isOutside(scope)) return true;
                try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                    String line; int ln=0;
                    while ((line=r.readLine())!=null) {
                        ln++;
                        if (ln > 5000) break;
                        boolean hit = pat.matcher(regex?line:line.toLowerCase(Locale.ROOT)).find();
                        if (hit) { String t=line.trim(); hits.add(relPath(f)+":"+ln+": "+(t.length()>200?t.substring(0,200)+"...":t)); break; }
                    }
                } catch (IOException ignored) {}
                return true;
            });
        }
        owlcat_logger.debug("toolbox: search_text needle=" + needle + " hits=" + hits.size() + " engine=" + (usedRg?"ripgrep":"java") + " scanned=" + scanned[0]);
        if (hits.isEmpty()) return new ToolResult("search_text", "\""+needle+"\"", "no matches (" + (usedRg?"ripgrep":"scanned " + scanned[0] + " files") + ")", true);
        StringBuilder sb=new StringBuilder(hits.size()+" match(es) (" + (usedRg?"ripgrep":"scanned "+scanned[0]) + "):\n"); for(String h:hits) sb.append(h).append('\n');
        if (hits.size()>=MAX_SEARCH_HITS) sb.append("(cap reached)");
        if (!usedRg && scanned[0]>=MAX_SEARCH_FILES) sb.append(" (scan cap " + MAX_SEARCH_FILES + " files)");
        return new ToolResult("search_text", "\""+needle+"\"", sb.toString(), true);
    }

    private ToolResult findFiles(com.google.gson.JsonObject a) {
        String pattern = str(a, "pattern"); if (pattern==null||pattern.isEmpty()) pattern="*";
        if (pattern.length() > MAX_PATTERN_LEN) pattern = pattern.substring(0, MAX_PATTERN_LEN);
        Pattern glob = globToRegex(pattern);
        List<String> found=new ArrayList<>();
        boolean usedRg = findWithRipgrep(pattern, found);
        int[] scanned = {0};
        if (!usedRg) {
            walk(projectRoot, f->{
                if(found.size()>=MAX_SEARCH_HITS) return false;
                if(scanned[0]++ >= MAX_SEARCH_FILES) return false;
                if(f.isDirectory()) return true;
                if(isOutside(f)) return true;
                if(glob.matcher(f.getName()).matches()||glob.matcher(relPath(f)).matches()) found.add(relPath(f));
                return true;
            });
        }
        owlcat_logger.debug("toolbox: find_files pattern=" + pattern + " found=" + found.size() + " engine=" + (usedRg?"ripgrep":"java") + " scanned=" + scanned[0]);
        if(found.isEmpty()) return new ToolResult("find_files", pattern, "no files matched (" + (usedRg?"ripgrep":"scanned " + scanned[0]) + ")", true);
        StringBuilder sb=new StringBuilder(found.size()+" file(s) (" + (usedRg?"ripgrep":"scanned "+scanned[0]) + "):\n"); for(String s:found) sb.append(s).append('\n');
        if (!usedRg && scanned[0] >= MAX_SEARCH_FILES) sb.append("(scan cap)");
        return new ToolResult("find_files", pattern, sb.toString(), true);
    }

    private ToolResult projectTree(com.google.gson.JsonObject a) {
        int maxDepth = Math.min(6, Math.max(1, optInt(a, "depth", 3)));
        StringBuilder sb=new StringBuilder(); int[] budget={MAX_TREE_ENTRIES}; renderDir(projectRoot,0,maxDepth,sb,budget);
        if(budget[0]<=0) sb.append("\n(truncated at ").append(MAX_TREE_ENTRIES).append(" entries)");
        owlcat_logger.debug("toolbox: project_tree depth=" + maxDepth + " entries=" + (MAX_TREE_ENTRIES - budget[0]));
        return new ToolResult("project_tree", "root depth="+maxDepth, sb.toString(), true);
    }

    private ToolResult fileInfo(com.google.gson.JsonObject a) {
        String rel=str(a,"path");
        if (rel == null || rel.isEmpty()) rel = "";
        File f=resolve(rel);
        if(f==null) return fail("file_info", rel, "not found");
        if (isOutside(f) && !asker.allowOutside(safeCanonical(f))) {
            owlcat_logger.warn("toolbox: file_info denied outside " + f.getAbsolutePath());
            return fail("file_info", rel, "permission denied for outside project");
        }
        if (!f.exists()) return fail("file_info", rel, "not found");
        String info=(f.isDirectory()?"[DIR] ":"")+relPath(f)+"\nsize: "+f.length()+" bytes\nlast modified: "+new Date(f.lastModified())+"\ncanonical: "+safeCanonical(f);
        owlcat_logger.debug("toolbox: file_info " + rel);
        return new ToolResult("file_info", rel, info, true);
    }

    private ToolResult execShell(com.google.gson.JsonObject a) {
        String cmd = str(a, "command");
        if (cmd == null || cmd.isEmpty()) cmd = str(a, "cmd");
        if (cmd == null || cmd.isEmpty()) return fail("exec_shell", "", "missing command");
        if (cmd.length() > 8000) return fail("exec_shell", cmd.substring(0,100)+"...", "command too long");
        String lower = cmd.toLowerCase(Locale.ROOT);
        String[] blocked = {"rm -rf /", "mkfs", ":(){", "shutdown", "reboot", "format c:", "del /f /s /q c:\\windows", "rd /s /q c:\\"};
        for (String b : blocked) {
            if (lower.contains(b)) {
                owlcat_logger.warn("toolbox: exec_shell blocked dangerous pattern: " + b + " in " + cmd);
                if (!asker.allowOutside("SHELL_BLOCKED:" + b + " => " + cmd)) return fail("exec_shell", cmd, "blocked dangerous command pattern: " + b + " (requires explicit permission)");
            }
        }
        String workDir = str(a, "workdir");
        File wd = workDir != null && !workDir.isEmpty() ? resolve(workDir) : projectRoot;
        if (wd == null || !wd.isDirectory()) wd = projectRoot;
        if (isOutside(wd) && !asker.allowOutside(safeCanonical(wd))) {
            owlcat_logger.warn("toolbox: exec_shell denied outside workdir " + wd.getAbsolutePath());
            return fail("exec_shell", cmd, "permission denied for outside workdir: " + wd.getAbsolutePath());
        }
        for (String absPath : extractAbsolutePaths(cmd)) {
            File absFile = new File(absPath);
            if (absFile.isAbsolute() && isOutside(absFile) && !asker.allowOutside(safeCanonical(absFile))) {
                owlcat_logger.warn("toolbox: exec_shell denied outside path in command: " + absPath);
                return fail("exec_shell", cmd, "permission denied for outside path in command: " + absPath);
            }
        }
        owlcat_logger.info("toolbox: exec_shell start wd=" + wd.getAbsolutePath() + " cmd=" + truncateLog(cmd, 200));
        try {
            boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
            List<String> command = new ArrayList<>();
            if (isWindows) { command.add("cmd.exe"); command.add("/c"); command.add(cmd); }
            else { command.add("sh"); command.add("-c"); command.add(cmd); }
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.directory(wd);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            ExecutorService exec = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "owlcat-shell-reader"); t.setDaemon(true); return t; });
            Future<String> future = exec.submit(() -> {
                StringBuilder out = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    char[] buf = new char[4096];
                    int n;
                    while ((n = r.read(buf)) != -1) {
                        out.append(buf, 0, n);
                        if (out.length() > MAX_EXEC_OUTPUT) { out.append("\n...[output truncated]"); break; }
                    }
                } catch (IOException e) { out.append("\n[read error: ").append(e.getMessage()).append("]"); }
                return out.toString();
            });
            String result;
            try {
                result = future.get(MAX_EXEC_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException te) {
                proc.destroyForcibly();
                future.cancel(true);
                owlcat_logger.warn("toolbox: exec_shell timeout " + MAX_EXEC_SECONDS + "s cmd=" + cmd);
                return new ToolResult("exec_shell", cmd + " -> timeout", "timeout after " + MAX_EXEC_SECONDS + "s\n" + truncateLog(cmd, 500), false);
            } finally { exec.shutdownNow(); }
            boolean done = proc.waitFor(2, TimeUnit.SECONDS);
            int code = done ? proc.exitValue() : -1;
            if (!done) { proc.destroyForcibly(); code = proc.waitFor(); }
            if (result == null) result = "";
            if (result.length() > MAX_EXEC_OUTPUT) result = result.substring(0, MAX_EXEC_OUTPUT) + "...[truncated]";
            String summary = cmd + " -> exit " + code;
            boolean ok = code == 0;
            owlcat_logger.info("toolbox: exec_shell done exit=" + code + " out=" + result.length());
            return new ToolResult("exec_shell", summary, result.isEmpty() ? "(no output) exit " + code : result + "\nexit " + code, ok);
        } catch (Exception e) {
            owlcat_logger.error("toolbox: exec_shell failed", e);
            return fail("exec_shell", cmd, e.getMessage());
        }
    }

    // ---- installed skills and MCP servers ----

    private ToolResult listSkills() {
        List<genesys.anvil_logic.agent.mcp_and_skills.skills_registry.Skill> all =
                genesys.anvil_logic.agent.mcp_and_skills.skills_registry.all();
        if (all.isEmpty()) {
            return new ToolResult("list_skills", "", "No skills installed. Install them in OwlCat settings > MCPs and Skills.", true);
        }
        StringBuilder sb = new StringBuilder();
        for (genesys.anvil_logic.agent.mcp_and_skills.skills_registry.Skill s : all) {
            sb.append(s.enabled ? "[on]  " : "[off] ").append(s.summary()).append('\n');
        }
        return new ToolResult("list_skills", all.size() + " skill(s)", sb.toString().trim(), true);
    }

    private ToolResult useSkill(com.google.gson.JsonObject a) {
        String name = str(a, "name");
        if (name == null || name.trim().isEmpty()) return fail("use_skill", "", "missing name");
        genesys.anvil_logic.agent.mcp_and_skills.skills_registry.Skill skill =
                genesys.anvil_logic.agent.mcp_and_skills.skills_registry.byName(name.trim());
        if (skill == null) return fail("use_skill", name, "skill not installed");
        if (!skill.enabled) return fail("use_skill", name, "skill is disabled");
        String body = genesys.anvil_logic.agent.mcp_and_skills.skills_registry.readBody(skill.name);
        if (body == null) return fail("use_skill", name, "skill content unreadable");
        if (body.length() > 24000) body = body.substring(0, 24000) + "\n...[truncated]";
        return new ToolResult("use_skill", skill.name, body, true);
    }

    private ToolResult mcpList() {
        List<genesys.anvil_logic.agent.mcp_and_skills.mcp_server_spec> servers =
                genesys.anvil_logic.agent.mcp_and_skills.mcp_registry.enabled();
        if (servers.isEmpty()) {
            return new ToolResult("mcp_list", "", "No MCP servers installed. Install them in OwlCat settings > MCPs and Skills.", true);
        }
        StringBuilder sb = new StringBuilder();
        for (genesys.anvil_logic.agent.mcp_and_skills.mcp_server_spec s : servers) {
            sb.append(s.name).append(" - ").append(s.commandLine()).append('\n');
            if (s.tools.isEmpty()) sb.append("  (tools not fetched yet)\n");
            else for (genesys.anvil_logic.agent.mcp_and_skills.mcp_server_spec.McpTool t : s.tools) {
                sb.append("  - ").append(t.summary()).append('\n');
            }
        }
        return new ToolResult("mcp_list", servers.size() + " server(s)", sb.toString().trim(), true);
    }

    private ToolResult mcpCall(com.google.gson.JsonObject a) {
        String serverName = str(a, "server");
        String tool = str(a, "tool");
        if (serverName == null || serverName.trim().isEmpty()) return fail("mcp_call", "", "missing server");
        if (tool == null || tool.trim().isEmpty()) return fail("mcp_call", serverName, "missing tool");
        genesys.anvil_logic.agent.mcp_and_skills.mcp_server_spec spec =
                genesys.anvil_logic.agent.mcp_and_skills.mcp_registry.byName(serverName.trim());
        if (spec == null) return fail("mcp_call", serverName, "server not installed");
        if (!spec.enabled) return fail("mcp_call", serverName, "server is disabled");
        com.google.gson.JsonObject callArgs = new com.google.gson.JsonObject();
        if (a != null && a.has("args")) {
            com.google.gson.JsonElement raw = a.get("args");
            if (raw.isJsonObject()) callArgs = raw.getAsJsonObject();
            else if (raw.isJsonPrimitive()) {
                try {
                    com.google.gson.JsonElement parsed = com.google.gson.JsonParser.parseString(raw.getAsString());
                    if (parsed != null && parsed.isJsonObject()) callArgs = parsed.getAsJsonObject();
                } catch (Exception ignored) { }
            }
        }
        owlcat_logger.info("toolbox: mcp_call " + spec.name + "/" + tool);
        genesys.anvil_logic.agent.mcp_and_skills.mcp_client.CallResult r =
                genesys.anvil_logic.agent.mcp_and_skills.mcp_client.callTool(spec, tool.trim(), callArgs);
        String out = r.text.length() > 24000 ? r.text.substring(0, 24000) + "\n...[truncated]" : r.text;
        return new ToolResult("mcp_call", spec.name + "/" + tool, out, r.ok);
    }

    private ToolResult sanityCheck(com.google.gson.JsonObject a) throws IOException {        String rel = str(a, "path");
        File target = resolve(rel == null ? "" : rel);
        if (target == null || !target.exists()) return fail("sanity_check", rel, "not found");
        if (isOutside(target) && !asker.allowOutside(safeCanonical(target))) {
            owlcat_logger.warn("toolbox: sanity_check denied outside " + target.getAbsolutePath());
            return fail("sanity_check", rel, "permission denied for outside project");
        }
        List<File> files=new ArrayList<>();
        if (target.isFile()) files.add(target);
        else walk(target, f->{ if(f.getName().endsWith(".smali")) files.add(f); return files.size() < 400; });
        StringBuilder report=new StringBuilder(); int total=0, checked=0;
        for(File f:files){ String issues=checkSmaliFile(f); checked++; if(issues!=null){ report.append(relPath(f)).append("\n").append(issues).append('\n'); total+=issues.split("\n").length; } if(checked>=300) break; }
        owlcat_logger.debug("toolbox: sanity_check checked=" + checked + " issues=" + total);
        if(total==0) return new ToolResult("sanity_check", rel==null?"":rel, "OK - "+checked+" smali file(s) passed", true);
        return new ToolResult("sanity_check", rel, total+" issue(s):\n"+report, true);
    }

    private String checkSmaliFile(File f) {
        try (BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            List<String> problems=new ArrayList<>(); Set<String> labelsDefined=new HashSet<>(); List<String[]> labelRefs=new ArrayList<>(); Map<Integer,Integer> pending=new LinkedHashMap<>();
            int declaredV=-1; int methodDepth=0, ln=0; boolean inside=false; String line;
            Pattern pMethod=Pattern.compile("^\\s*\\.method\\b.*$"), pEnd=Pattern.compile("^\\s*\\.end method\\b.*$"), pRegs=Pattern.compile("^\\s*\\.(?:registers|locals)\\s+(\\d+)"), pV=Pattern.compile("\\bv(\\d+)\\b"), pLblDef=Pattern.compile("^\\s*:(\\S+)"), pLblRef=Pattern.compile(":([A-Za-z0-9_$-]+)");
            while((line=r.readLine())!=null){ ln++; String t=line.trim(); if(pMethod.matcher(line).matches()){methodDepth++; inside=true; continue;} if(pEnd.matcher(line).matches()){methodDepth--; if(methodDepth<0) problems.add(ln+": .end without .method"); methodDepth=Math.max(0,methodDepth); if(methodDepth==0) inside=false; continue;} Matcher mr=pRegs.matcher(line); if(mr.find()){ int n=Integer.parseInt(mr.group(1)); if(t.startsWith(".registers")) declaredV=n; continue;} Matcher ld=pLblDef.matcher(line); if(ld.matches()) labelsDefined.add(ld.group(1)); if(inside){ Matcher vr=pV.matcher(t); int maxV=-1; while(vr.find()) maxV=Math.max(maxV,Integer.parseInt(vr.group(1))); if(maxV>=0 && declaredV>=0 && maxV>=declaredV) problems.add(ln+": v"+maxV+" exceeds .registers "+declaredV); if(t.startsWith("invoke-") && !t.contains("/range")) pending.put(ln,0); else if(t.startsWith("move-result") && !pending.isEmpty()) pending.remove(pending.keySet().iterator().next()); if(t.startsWith("goto")||t.startsWith("if-")||t.startsWith("packed-switch")||t.startsWith("sparse-switch")){ Matcher lr=pLblRef.matcher(t); while(lr.find()) labelRefs.add(new String[]{lr.group(1), String.valueOf(ln)}); } } }
            if(methodDepth>0) problems.add("unbalanced .method: "+methodDepth+" unclosed"); for(String[] ref:labelRefs) if(!labelsDefined.contains(ref[0])) problems.add("line "+ref[1]+": undefined label :"+ref[0]);
            return problems.isEmpty()?null:String.join("\n", problems);
        } catch (IOException e) { return "unreadable: "+e.getMessage(); }
    }

    private boolean isOutside(File f) {
        if (f == null || projectRoot == null) return true;
        try {
            String rootCan = projectRoot.getCanonicalPath();
            String fileCan = f.getCanonicalPath();
            boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWin) {
                rootCan = rootCan.toLowerCase(Locale.ROOT);
                fileCan = fileCan.toLowerCase(Locale.ROOT);
            }
            if (fileCan.equals(rootCan)) return false;
            String rootWithSep = rootCan.endsWith(File.separator) ? rootCan : rootCan + File.separator;
            return !fileCan.startsWith(rootWithSep);
        } catch (IOException e) { owlcat_logger.warn("toolbox: isOutside check failed " + e.getMessage()); return true; }
    }

    private void renderDir(File dir, int depth, int maxDepth, StringBuilder sb, int[] budget){ if(depth>maxDepth||budget[0]<=0) return; File[] kids=dir.listFiles(); if(kids==null) return; Arrays.sort(kids,(x,y)->{ if(x.isDirectory()!=y.isDirectory()) return x.isDirectory()?-1:1; return x.getName().compareToIgnoreCase(y.getName()); }); for(File k:kids){ if(budget[0]--<=0) return; sb.append("  ".repeat(depth)).append(k.getName()).append(k.isDirectory()?"/":"").append('\n'); if(k.isDirectory()) renderDir(k,depth+1,maxDepth,sb,budget);} }

    private File resolve(String rel){
        if(rel==null||rel.trim().isEmpty()||"/".equals(rel.trim())) return projectRoot;
        String trimmed = rel.trim();
        boolean isAbsWin = trimmed.matches("^[A-Za-z]:[\\\\/].*");
        boolean isAbsUnix = trimmed.startsWith("/") || trimmed.startsWith("\\");
        File f;
        if (isAbsWin || isAbsUnix) {
            f = new File(trimmed);
        } else {
            String normalized = trimmed.replace('\\','/');
            while(normalized.startsWith("/")) normalized=normalized.substring(1);
            f = new File(projectRoot, normalized);
        }
        return f;
    }

    private File resolveOrCreateParents(String rel) throws IOException {
        File f=resolve(rel);
        if(f==null) return null;
        File parent=f.getParentFile();
        if(parent!=null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new IOException("cannot create parents for "+rel);
        return f;
    }

    private String relPath(File f){
        try {
            String rp = projectRoot.getCanonicalPath();
            String ap = f.getCanonicalPath();
            boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWin) {
                if (ap.toLowerCase(Locale.ROOT).startsWith(rp.toLowerCase(Locale.ROOT))) {
                    String rel = ap.substring(rp.length());
                    if (rel.startsWith(File.separator)) rel = rel.substring(1);
                    return rel.isEmpty() ? "." : rel.replace(File.separatorChar,'/');
                }
            } else {
                if (ap.startsWith(rp)) {
                    String rel = ap.substring(rp.length());
                    if (rel.startsWith(File.separator)) rel = rel.substring(1);
                    return rel.isEmpty() ? "." : rel;
                }
            }
        } catch (IOException ignored) {}
        String rp=projectRoot.getAbsolutePath(); String ap=f.getAbsolutePath(); return ap.startsWith(rp)?ap.substring(rp.length()+1):ap;
    }

    private static boolean isTextFile(File f){ String n=f.getName().toLowerCase(Locale.ROOT); return n.endsWith(".smali")||n.endsWith(".xml")||n.endsWith(".json")||n.endsWith(".txt")||n.endsWith(".md")||n.endsWith(".yml")||n.endsWith(".yaml")||n.endsWith(".properties")||n.endsWith(".ini")||n.endsWith(".java")||n.endsWith(".kt")||n.endsWith(".cpp")||n.endsWith(".c")||n.endsWith(".h")||n.endsWith(".hpp")||n.endsWith(".rs")||n.endsWith(".py")||n.endsWith(".js")||n.endsWith(".ts")||n.endsWith(".html")||n.endsWith(".css")||n.endsWith(".csv")||n.endsWith(".pro")||n.endsWith(".gradle")||n.endsWith(".toml")||n.endsWith(".kts")||n.endsWith(".sh")||n.endsWith(".bat")||n.endsWith(".ps1"); }

    private static String slurp(File f) throws IOException { try(BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))){ StringBuilder sb=new StringBuilder((int)Math.min(f.length()+16, MAX_READ_BYTES)); char[] buf=new char[8192]; int n; while((n=r.read(buf))!=-1) sb.append(buf,0,n); return sb.toString(); } }

    private static boolean deleteRecursively(File f){ File[] kids=f.listFiles(); if(kids!=null) for(File k:kids) deleteRecursively(k); return f.delete(); }

    private static String diffSummary(String before, String after){ String[] b=before.split("\n",-1), aft=after.split("\n",-1); int common=0; while(common<b.length && common<aft.length && b[common].equals(aft[common])) common++; StringBuilder sb=new StringBuilder(); sb.append("diff: ").append(b.length).append(" -> ").append(aft.length).append(" lines"); int rem=b.length-common, add=aft.length-common; if(rem>0||add>0) sb.append(" (").append(rem).append(" removed, +").append(add).append(" added)"); for(int i=Math.max(0,common-2); i<Math.min(aft.length, common+14); i++) sb.append("\n| ").append(aft[i].length()>160?aft[i].substring(0,160)+"...":aft[i].trim()); return sb.toString(); }

    private static int countOcc(String hay, String needle){ int c=0, idx=0; while((idx=hay.indexOf(needle,idx))!=-1){c++; idx+=needle.length();} return c; }

    // --- Optional ripgrep acceleration. Falls back to the Java walker when rg is absent. ---
    private static volatile String ripgrepPath;
    private static volatile boolean ripgrepChecked;

    static String ripgrepExecutable() {
        if (!ripgrepChecked) {
            synchronized (owlcat_toolbox.class) {
                if (!ripgrepChecked) {
                    String found = null;
                    try {
                        ensure_my_tools_exist.ToolStatus st = ensure_my_tools_exist.checkRipgrep();
                        if (st != null && st.found) found = (st.resolvedPath == null || st.resolvedPath.isEmpty()) ? "rg" : st.resolvedPath;
                    } catch (Throwable t) {
                        owlcat_logger.debug("toolbox: ripgrep probe failed: " + t.getMessage());
                    }
                    ripgrepPath = found;
                    ripgrepChecked = true;
                    owlcat_logger.debug("toolbox: ripgrep " + (found == null ? "unavailable - using java search" : "detected at " + found));
                }
            }
        }
        return ripgrepPath;
    }

    private String scopeArg(File scope) {
        try {
            String root = projectRoot.getCanonicalPath();
            String sc = scope.getCanonicalPath();
            boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
            boolean inside = isWin ? sc.toLowerCase(Locale.ROOT).startsWith(root.toLowerCase(Locale.ROOT)) : sc.startsWith(root);
            if (inside) {
                String rel = sc.substring(root.length());
                if (rel.startsWith(File.separator)) rel = rel.substring(1);
                return rel.isEmpty() ? "." : rel;
            }
        } catch (IOException ignored) {}
        return scope.getAbsolutePath();
    }

    /** Runs rg from the project root. Returns null when rg is missing, fails or times out. */
    private static List<String> runRipgrep(List<String> cmd, File dir, int seconds) {
        Process proc = null;
        ExecutorService exec = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            if (dir != null) pb.directory(dir);
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            proc = pb.start();
            final Process p = proc;
            exec = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "owlcat-rg-reader"); t.setDaemon(true); return t; });
            Future<List<String>> future = exec.submit(() -> {
                List<String> lines = new ArrayList<>();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null && lines.size() < MAX_SEARCH_HITS) lines.add(line);
                }
                return lines;
            });
            List<String> lines = future.get(seconds, TimeUnit.SECONDS);
            int exit = proc.waitFor(2, TimeUnit.SECONDS) ? proc.exitValue() : 0;
            if (exit > 1) return null; // rg exit 1 = no matches, 2+ = real error
            return lines;
        } catch (TimeoutException te) {
            if (proc != null) proc.destroyForcibly();
            owlcat_logger.warn("toolbox: ripgrep timed out after " + seconds + "s - using java search");
            return null;
        } catch (Exception e) {
            owlcat_logger.debug("toolbox: ripgrep failed: " + e.getMessage());
            return null;
        } finally {
            if (exec != null) exec.shutdownNow();
        }
    }

    private boolean searchWithRipgrep(File scope, String needle, boolean regex, List<String> hits) {
        String rg = ripgrepExecutable();
        if (rg == null) return false;
        List<String> cmd = new ArrayList<>();
        cmd.add(rg);
        cmd.add("--no-config");
        cmd.add("--no-heading");
        cmd.add("--color"); cmd.add("never");
        cmd.add("--line-number");
        cmd.add("--max-count"); cmd.add("1");
        cmd.add("--max-filesize"); cmd.add("2M");
        cmd.add("--no-ignore");
        cmd.add("--glob"); cmd.add("!.git/**");
        cmd.add("--glob"); cmd.add("!node_modules/**");
        if (!regex) { cmd.add("--fixed-strings"); cmd.add("--ignore-case"); }
        cmd.add("--regexp"); cmd.add(needle);
        cmd.add(scopeArg(scope));
        List<String> lines = runRipgrep(cmd, projectRoot, 25);
        if (lines == null) return false;
        Pattern loc = Pattern.compile(":(\\d+):");
        for (String line : lines) {
            Matcher m = loc.matcher(line);
            if (!m.find()) continue;
            String p = line.substring(0, m.start()).replace('/', File.separatorChar);
            String text = line.substring(m.end()).trim();
            File hitFile = new File(p);
            if (!hitFile.isAbsolute()) hitFile = new File(projectRoot, p);
            hits.add(relPath(hitFile) + ":" + m.group(1) + ": " + (text.length() > 200 ? text.substring(0, 200) + "..." : text));
            if (hits.size() >= MAX_SEARCH_HITS) break;
        }
        return true;
    }

    private boolean findWithRipgrep(String pattern, List<String> found) {
        if (pattern == null || pattern.startsWith("!")) return false; // rg treats leading ! as glob negation
        String rg = ripgrepExecutable();
        if (rg == null) return false;
        List<String> cmd = new ArrayList<>();
        cmd.add(rg);
        cmd.add("--no-config");
        cmd.add("--files");
        cmd.add("--color"); cmd.add("never");
        cmd.add("--no-ignore");
        cmd.add("--glob"); cmd.add("!.git/**");
        cmd.add("--glob"); cmd.add("!node_modules/**");
        cmd.add("--glob"); cmd.add(pattern);
        cmd.add(".");
        List<String> lines = runRipgrep(cmd, projectRoot, 25);
        if (lines == null) return false;
        for (String line : lines) {
            if (line == null || line.isEmpty()) continue;
            String rel = line.replace('\\', '/');
            if (rel.startsWith("./")) rel = rel.substring(2);
            found.add(rel);
            if (found.size() >= MAX_SEARCH_HITS) break;
        }
        return true;
    }

    private static Pattern globToRegex(String glob){ StringBuilder sb=new StringBuilder("^"); for(char ch:glob.toCharArray()) switch(ch){ case '*': sb.append("[^/]*"); break; case '?': sb.append("[^/]"); break; case '.': sb.append("\\."); break; default: if("\\[](){}+^$|".indexOf(ch)>=0) sb.append('\\'); sb.append(ch); } sb.append("$"); return Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE); }

    private static ToolResult fail(String tool, String args, String why){ owlcat_logger.warn("toolbox: fail " + tool + " " + args + " -> " + why); return new ToolResult(tool, args==null?"":args, "ERROR: "+why, false); }

    private static String safeStr(com.google.gson.JsonObject o){ try{return o==null?"null":o.toString();}catch(Exception e){return "";} }

    private static String str(com.google.gson.JsonObject o, String key){ if(o==null||!o.has(key)||o.get(key)==null||o.get(key).isJsonNull()) return null; try { return o.get(key).getAsString(); } catch(Exception e){ return o.get(key).toString(); } }

    private static boolean optBool(com.google.gson.JsonObject o, String k, boolean def){ if(o!=null&&o.has(k)&&o.get(k).isJsonPrimitive()) try{return o.get(k).getAsBoolean();}catch(Exception ignored){} return def; }

    private static int optInt(com.google.gson.JsonObject o, String k, int def){ if(o!=null&&o.has(k)&&o.get(k).isJsonPrimitive()) try{return o.get(k).getAsInt();}catch(Exception ignored){} return def; }

    public interface FileVisitor{ boolean visit(File f); }

    private static void walk(File dir, FileVisitor v){ if(dir==null) return; if(dir.isFile()){v.visit(dir); return;} File[] kids=dir.listFiles(); if(kids==null) return; Arrays.sort(kids, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER)); for(File k:kids){ if(!v.visit(k)) return; if(k.isDirectory()) walk(k,v);} }

    private static String safeCanonical(File f){ try{return f.getCanonicalPath();}catch(Exception e){return f.getAbsolutePath();} }

    private static String truncateLog(String s, int max){ if(s==null) return ""; return s.length()>max? s.substring(0,max)+"...["+s.length()+"]":s; }

    private static List<String> extractAbsolutePaths(String cmd){
        List<String> out = new ArrayList<>();
        if (cmd == null) return out;
        Pattern win = Pattern.compile("[A-Za-z]:\\\\[^\\s\"']+");
        Matcher m = win.matcher(cmd);
        while(m.find()) out.add(m.group());
        Pattern win2 = Pattern.compile("[A-Za-z]:/[^\\s\"']+");
        m = win2.matcher(cmd);
        while(m.find()) out.add(m.group().replace('/', File.separatorChar));
        Pattern unix = Pattern.compile("(?<![\\w/])/(?:home|tmp|Users|data|sdcard|storage|var|etc|usr)[^\\s\"']*");
        m = unix.matcher(cmd);
        while(m.find()) out.add(m.group());
        return out;
    }
}
