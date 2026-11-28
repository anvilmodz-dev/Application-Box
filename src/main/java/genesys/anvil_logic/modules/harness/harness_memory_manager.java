package genesys.anvil_logic.modules.harness;

import genesys.memory.local_storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class harness_memory_manager {

    public static final String MEMORY_FILE_NAME = "AGENT_MEMORY.md";
    private static final int RUNTIME_MAX_CHARS = 12_000;
    private static final int INJECT_MAX_CHARS = 6_000;
    private static final int MAX_FILE_BYTES = 1_000_000;

    private final File projectRoot;
    private final File runtimeFile;
    // thread-safe formatter instead of SimpleDateFormat
    private static final java.time.format.DateTimeFormatter FMT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US);

    private static String nowStr() { return java.time.LocalDateTime.now().format(FMT); }

    public harness_memory_manager(File projectRoot) {
        this.projectRoot = projectRoot != null ? projectRoot : new File(local_storage.get_default_path());
        File dir = new File(local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "harness" + File.separator + "runtime_memory");
        if (!dir.isDirectory()) dir.mkdirs();
        this.runtimeFile = new File(dir, slug(this.projectRoot.getAbsolutePath()) + ".md");
        harness_logger.debug("memory: init project=" + this.projectRoot.getAbsolutePath() + " runtime=" + this.runtimeFile.getAbsolutePath() + " memoryFile=" + memoryFile().getAbsolutePath());
    }

    public File memoryFile() {
        File custom = getSavedMemoryFile(projectRoot);
        if (custom != null && custom.isFile()) return custom;
        // fallback to default AGENT_MEMORY.md
        return new File(projectRoot, MEMORY_FILE_NAME);
    }

    // --- custom .md handling ---
    private static String memoryCacheKey(File projectRoot) {
        if (projectRoot == null) return "harness_memory_file_default";
        return "harness_memory_file_" + slug(projectRoot.getAbsolutePath());
    }
    public static File getSavedMemoryFile(File projectRoot) {
        try {
            if (spawner.main_frame.cacheManager == null) return null;
            String p = spawner.main_frame.cacheManager.read_from_cache(memoryCacheKey(projectRoot));
            if (p == null || p.trim().isEmpty()) return null;
            File f = new File(p.trim());
            if (f.isFile()) return f;
            // stale cache: file gone
            return null;
        } catch (Exception e) { return null; }
    }
    public static void saveMemoryFile(File projectRoot, File mdFile) {
        try {
            if (spawner.main_frame.cacheManager != null && mdFile != null) {
                spawner.main_frame.cacheManager.write_to_cache(memoryCacheKey(projectRoot), mdFile.getAbsolutePath());
                harness_logger.info("memory: saved custom md " + mdFile.getAbsolutePath() + " for " + projectRoot.getAbsolutePath());
            }
        } catch (Exception e) { harness_logger.warn("memory: saveMemoryFile failed " + e.getMessage()); }
    }
    public static void clearSavedMemoryFile(File projectRoot) {
        try { if (spawner.main_frame.cacheManager != null) spawner.main_frame.cacheManager.write_to_cache(memoryCacheKey(projectRoot), ""); } catch (Exception ignored) {}
    }
    /**
     * Discovery: look for any .md in project (top 2 levels) and return best candidate.
     * Prefers AGENT_MEMORY.md > MEMORY.md > CLAUDE.md > any .md. Called once when project path is set.
     */
    public static File discoverMdFile(File projectRoot) {
        if (projectRoot == null || !projectRoot.isDirectory()) return null;
        try {
            // check saved first
            File saved = getSavedMemoryFile(projectRoot);
            if (saved != null) return saved;
            // check default AGENT_MEMORY.md
            File def = new File(projectRoot, MEMORY_FILE_NAME);
            if (def.isFile()) return def;
            // scan top 2 levels for any .md
            File[] level1 = projectRoot.listFiles();
            if (level1 == null) return null;
            List<File> mds = new ArrayList<>();
            for (File f : level1) {
                if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".md")) mds.add(f);
                else if (f.isDirectory() && !f.getName().startsWith(".") && f.getName().length() < 40) {
                    File[] sub = f.listFiles();
                    if (sub != null) for (File s : sub) if (s.isFile() && s.getName().toLowerCase(Locale.ROOT).endsWith(".md")) mds.add(s);
                }
            }
            if (mds.isEmpty()) return null;
            // prefer known names
            for (File m : mds) if (m.getName().equalsIgnoreCase("AGENT_MEMORY.md")) return m;
            for (File m : mds) if (m.getName().equalsIgnoreCase("MEMORY.md")) return m;
            for (File m : mds) if (m.getName().equalsIgnoreCase("CLAUDE.md")) return m;
            for (File m : mds) if (m.getName().equalsIgnoreCase("README.md") && m.length() < 20000) return m;
            // else first
            return mds.get(0);
        } catch (Exception e) { harness_logger.warn("memory: discoverMdFile failed " + e.getMessage()); return null; }
    }

    public synchronized String readPersistent() {
        File f = memoryFile();
        if (!f.isFile()) return "";
        if (f.length() > MAX_FILE_BYTES) {
            harness_logger.warn("memory: persistent file too large " + f.length() + " - truncating read");
        }
        try {
            String s = slurp(f);
            harness_logger.debug("memory: readPersistent " + s.length() + " chars");
            return s;
        } catch (IOException e) { harness_logger.warn("memory: readPersistent failed " + e.getMessage()); return ""; }
    }

    public synchronized String ensurePersistent(String projectName) {
        File f = memoryFile();
        if (f.isFile()) return readPersistent();
        String skeleton = "# " + sanitizeTitle(projectName) + " - Agent Memory\n\n> Living notes maintained by AI and user.\n\n## Project Overview\n\n- Root: `" + projectRoot.getName() + "`\n\n## Key Files\n\n- (agent will fill)\n\n## Conventions & Gotchas\n\n- (none recorded yet)\n\n## Session Log\n";
        writePersistent(skeleton);
        harness_logger.info("memory: created persistent skeleton for " + projectName);
        return skeleton;
    }

    public synchronized boolean writePersistent(String content) {
        if (content == null) content = "";
        if (content.length() > MAX_FILE_BYTES) {
            harness_logger.warn("memory: writePersistent truncating " + content.length() + " -> " + MAX_FILE_BYTES);
            content = content.substring(0, MAX_FILE_BYTES);
        }
        File f = memoryFile();
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try {
            java.nio.file.Files.writeString(tmp.toPath(), content, StandardCharsets.UTF_8);
            try {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ae) {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            harness_logger.info("memory: writePersistent ok " + content.length() + " chars -> " + f.getAbsolutePath());
            return true;
        } catch (IOException e) { harness_logger.error("memory: writePersistent failed", e); return false; }
    }

    public synchronized void appendSessionEntry(String summary) {
        if (summary == null || summary.trim().isEmpty()) return;
        String entry = "\n### " + nowStr() + "\n" + summary.trim() + "\n";
        appendFile(memoryFile(), entry);
        harness_logger.debug("memory: appendSessionEntry " + summary.length() + " chars");
    }

    public synchronized void recordRuntime(String prompt, String outcome) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n## ").append(nowStr()).append('\n');
        if (prompt != null) { String p = prompt.trim(); sb.append("**Prompt:** ").append(safeTrunc(p, 400)).append('\n'); }
        if (outcome != null && !outcome.trim().isEmpty()) { String o = outcome.trim(); sb.append("**Outcome:** ").append(safeTrunc(o, 1200)).append('\n'); }
        String entry = sb.toString();
        appendFile(runtimeFile, entry);
        harness_logger.debug("memory: recordRuntime prompt=" + (prompt==null?0:prompt.length()) + " outcome=" + (outcome==null?0:outcome.length()));
        trimRuntime();
    }

    public synchronized String readRuntimeTail() {
        if (!runtimeFile.isFile()) return "";
        try {
            String all = slurp(runtimeFile);
            if (all.length() <= INJECT_MAX_CHARS) return all;
            String tail = "...[older trimmed]\n" + safeSubstring(all, all.length() - INJECT_MAX_CHARS, all.length());
            harness_logger.debug("memory: readRuntimeTail total=" + all.length() + " tail=" + tail.length());
            return tail;
        } catch (IOException e) { harness_logger.warn("memory: readRuntimeTail failed " + e.getMessage()); return ""; }
    }

    private synchronized void trimRuntime() {
        try {
            if (!runtimeFile.isFile() || runtimeFile.length() <= RUNTIME_MAX_CHARS * 2L) return;
            String all = slurp(runtimeFile);
            if (all.length() > RUNTIME_MAX_CHARS * 2L) {
                String kept = "...[older trimmed]\n" + safeSubstring(all, all.length() - RUNTIME_MAX_CHARS, all.length());
                File tmp = new File(runtimeFile.getParentFile(), runtimeFile.getName() + ".tmp");
                java.nio.file.Files.writeString(tmp.toPath(), kept, StandardCharsets.UTF_8);
                try {
                    java.nio.file.Files.move(tmp.toPath(), runtimeFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ae) {
                    java.nio.file.Files.move(tmp.toPath(), runtimeFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                harness_logger.debug("memory: trimRuntime kept " + kept.length());
            }
        } catch (IOException e) { harness_logger.warn("memory: trimRuntime failed " + e.getMessage()); }
    }

    private static synchronized void appendFile(File f, String text) {
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            // synchronized file append via FileChannel lock
            try (FileOutputStream fos = new FileOutputStream(f, true);
                 java.nio.channels.FileChannel ch = fos.getChannel();
                 java.nio.channels.FileLock lock = ch.lock()) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) { harness_logger.error("memory: appendFile failed " + f.getAbsolutePath(), e); }
    }

    private static String slurp(File f) throws IOException {
        if (f.length() > MAX_FILE_BYTES * 2L) harness_logger.warn("memory: slurp large file " + f.length());
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder((int) Math.min(f.length() + 16, 4_000_000));
            char[] buf = new char[8192]; int n;
            while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
            return sb.toString();
        }
    }

    private static String slug(String s) {
        if (s == null) s = "unknown";
        String base = s.replaceAll("[^A-Za-z0-9._-]+", "_");
        // cap length to avoid FS limits (255) - keep 150 + hash
        if (base.length() > 150) {
            String hash = Integer.toHexString(s.hashCode());
            base = base.substring(0, 120) + "_" + hash + "_" + base.substring(base.length() - 20);
            if (base.length() > 180) base = base.substring(0, 180);
        }
        // prepend hash to avoid collision between /a/b_c and /a_b/c
        String hashPrefix = Integer.toHexString(s.hashCode()).replace("-", "n");
        return hashPrefix + "_" + base;
    }

    private static String sanitizeTitle(String s) {
        if (s == null || s.trim().isEmpty()) return "Project";
        String t = s.trim();
        t = t.replaceAll("[\\r\\n]+", " ");
        return t.length() > 80 ? t.substring(0, 80) : t;
    }

    private static String safeTrunc(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return safeSubstring(s, 0, max) + "...";
    }

    private static String safeSubstring(String s, int start, int end) {
        if (s == null) return "";
        start = Math.max(0, start);
        end = Math.min(s.length(), end);
        if (start >= end) return "";
        // avoid splitting surrogate pair
        if (start > 0 && Character.isLowSurrogate(s.charAt(start))) start--;
        if (end < s.length() && Character.isHighSurrogate(s.charAt(end - 1)) && Character.isLowSurrogate(s.charAt(end))) end--;
        // also avoid splitting at combining? best effort
        return s.substring(start, end);
    }
}
