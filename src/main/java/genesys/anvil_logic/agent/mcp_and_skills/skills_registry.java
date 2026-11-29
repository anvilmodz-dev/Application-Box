package genesys.anvil_logic.agent.mcp_and_skills;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import genesys.anvil_logic.agent.owlcat_logger;
import genesys.memory.local_storage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Agent skills installed in {@code ApkBox_Environment/OwlCat/skills}.
 *
 * <p>A skill is a folder holding {@code SKILL.md} (or a single {@code .md} file).
 * The file starts with an optional front matter block:</p>
 *
 * <pre>
 * ---
 * name: readme-writing
 * description: How to write a clear README for this project
 * ---
 * ...instructions...
 * </pre>
 *
 * <p>Only the name and description are injected into every prompt; the full body
 * is loaded on demand through the {@code use_skill} tool so a large skill library
 * never eats the context window.</p>
 */
public final class skills_registry {

    private static final String INDEX_FILE = "skills.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final Map<String, Boolean> toggles = new LinkedHashMap<>();
    private static volatile boolean loaded;

    private skills_registry() { throw new AssertionError("no instances"); }

    /** One installed skill. */
    public static final class Skill {
        public String name = "";
        public String description = "";
        public File file;
        public boolean enabled = true;

        public String summary() {
            String d = description == null ? "" : description.trim();
            if (d.length() > 140) d = d.substring(0, 140) + "...";
            return name + (d.isEmpty() ? "" : " - " + d);
        }
    }

    public static File dir() { return local_storage.get_owlcat_skills_dir(); }

    private static File indexFile() { return new File(dir(), INDEX_FILE); }

    public static synchronized void load() {
        toggles.clear();
        File f = indexFile();
        if (f.isFile()) {
            try {
                String json = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                Map<String, Boolean> map = GSON.fromJson(json, new com.google.gson.reflect.TypeToken<Map<String, Boolean>>() {}.getType());
                if (map != null) toggles.putAll(map);
            } catch (Exception e) {
                owlcat_logger.warn("skills: index read failed - " + e.getMessage());
            }
        }
        loaded = true;
        owlcat_logger.debug("skills: loaded index for " + dir().getAbsolutePath());
    }

    private static void ensureLoaded() { if (!loaded) load(); }

    private static synchronized void saveIndex() {
        try {
            Files.writeString(indexFile().toPath(), GSON.toJson(toggles), StandardCharsets.UTF_8);
        } catch (Exception e) {
            owlcat_logger.warn("skills: index write failed - " + e.getMessage());
        }
    }

    /** Scans the skills folder; every sub folder or markdown file becomes a skill. */
    public static List<Skill> all() {
        ensureLoaded();
        List<Skill> out = new ArrayList<>();
        File[] kids = dir().listFiles();
        if (kids == null) return out;
        java.util.Arrays.sort(kids, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File k : kids) {
            if (k.isDirectory()) {
                File md = findMarkdown(k);
                if (md != null) out.add(parse(k.getName(), md));
            } else if (k.isFile() && k.getName().toLowerCase(Locale.ROOT).endsWith(".md")) {
                String base = k.getName().substring(0, k.getName().length() - 3);
                if (base.equalsIgnoreCase("README")) continue;
                out.add(parse(base, k));
            }
        }
        return out;
    }

    private static File findMarkdown(File folder) {
        File direct = new File(folder, "SKILL.md");
        if (direct.isFile()) return direct;
        File lower = new File(folder, "skill.md");
        if (lower.isFile()) return lower;
        File[] kids = folder.listFiles();
        if (kids != null) {
            for (File k : kids) if (k.isFile() && k.getName().toLowerCase(Locale.ROOT).endsWith(".md")) return k;
        }
        return null;
    }

    private static Skill parse(String fallbackName, File md) {
        Skill s = new Skill();
        s.name = fallbackName;
        s.file = md;
        try {
            String body = Files.readString(md.toPath(), StandardCharsets.UTF_8);
            Map<String, String> meta = frontMatter(body);
            if (meta.containsKey("name") && !meta.get("name").trim().isEmpty()) s.name = meta.get("name").trim();
            s.description = meta.getOrDefault("description", firstParagraph(meta.isEmpty() ? body : stripFrontMatter(body)));
        } catch (Exception e) {
            owlcat_logger.warn("skills: could not read " + md.getAbsolutePath() + " - " + e.getMessage());
        }
        Boolean enabled = toggles.get(s.name.toLowerCase(Locale.ROOT));
        s.enabled = enabled == null || enabled;
        return s;
    }

    public static List<Skill> enabled() {
        List<Skill> out = new ArrayList<>();
        for (Skill s : all()) if (s.enabled) out.add(s);
        return out;
    }

    public static Skill byName(String name) {
        if (name == null) return null;
        for (Skill s : all()) {
            if (name.equalsIgnoreCase(s.name) || name.equalsIgnoreCase(s.file.getParentFile().getName())) return s;
        }
        return null;
    }

    /** Full markdown body of a skill, or null when missing. */
    public static String readBody(String name) {
        Skill s = byName(name);
        if (s == null || s.file == null || !s.file.isFile()) return null;
        try {
            return stripFrontMatter(Files.readString(s.file.toPath(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            owlcat_logger.warn("skills: read failed for " + name + " - " + e.getMessage());
            return null;
        }
    }

    public static synchronized void setEnabled(Skill s, boolean enabled) {
        if (s == null) return;
        toggles.put(s.name.toLowerCase(Locale.ROOT), enabled);
        saveIndex();
        owlcat_logger.info("skills: " + s.name + (enabled ? " enabled" : " disabled"));
        notifyChanged();
    }

    /** Installs a single markdown file (reading its name from front matter). */
    public static synchronized String installFile(File source) {
        if (source == null || !source.isFile()) return "Choose an existing .md file";
        if (!source.getName().toLowerCase(Locale.ROOT).endsWith(".md")) return "Skill must be a .md file";
        try {
            String body = Files.readString(source.toPath(), StandardCharsets.UTF_8);
            return installText(body, source.getName().substring(0, source.getName().length() - 3));
        } catch (Exception e) {
            owlcat_logger.error("skills: install failed", e);
            return "Install failed: " + e.getMessage();
        }
    }

    /** Installs from pasted markdown. Folder name comes from the front matter name. */
    public static synchronized String installText(String markdown, String fallbackName) {
        if (markdown == null || markdown.trim().isEmpty()) return "Skill content is empty";
        String slug = slugOf(frontMatter(markdown).getOrDefault("name", fallbackName == null ? "skill" : fallbackName));
        File folder = new File(dir(), slug);
        if (folder.isDirectory()) return "A skill named \"" + slug + "\" is already installed";
        if (!folder.mkdirs() && !folder.isDirectory()) return "Could not create " + folder.getAbsolutePath();
        try {
            Files.writeString(new File(folder, "SKILL.md").toPath(), markdown, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "Write failed: " + e.getMessage();
        }
        loaded = false;
        owlcat_logger.result("skills: installed " + slug + " -> " + folder.getAbsolutePath());
        notifyChanged();
        return "Installed skill \"" + slug + "\"";
    }

    public static synchronized void delete(Skill s) {
        if (s == null || s.file == null) return;
        File folder = s.file.getParentFile();
        if (folder != null && folder.isDirectory() && folder.getParentFile() != null
                && folder.getParentFile().equals(dir())) {
            deleteRecursively(folder);
        } else if (s.file.isFile()) {
            if (!s.file.delete()) owlcat_logger.warn("skills: could not delete " + s.file.getAbsolutePath());
        }
        toggles.remove(s.name.toLowerCase(Locale.ROOT));
        saveIndex();
        loaded = false;
        owlcat_logger.warn("skills: removed " + s.name);
        notifyChanged();
    }

    /** Name + description block for the system prompt. Empty when nothing is installed. */
    public static String promptBlock() {
        StringBuilder sb = new StringBuilder();
        for (Skill s : enabled()) {
            sb.append("- ").append(s.name).append(": ").append(s.description == null ? "" : s.description).append('\n');
        }
        return sb.toString().trim();
    }

    // ---- front matter helpers ----

    private static Map<String, String> frontMatter(String markdown) {
        Map<String, String> out = new LinkedHashMap<>();
        if (markdown == null || !markdown.startsWith("---")) return out;
        int end = markdown.indexOf("\n---", 3);
        if (end < 0) return out;
        String block = markdown.substring(3, end);
        for (String line : block.split("\n")) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (value.startsWith("\"") && value.endsWith("\"") && value.length() > 1) value = value.substring(1, value.length() - 1);
            out.put(key, value);
        }
        return out;
    }

    private static String stripFrontMatter(String markdown) {
        if (markdown == null) return "";
        if (!markdown.startsWith("---")) return markdown;
        int end = markdown.indexOf("\n---", 3);
        if (end < 0) return markdown;
        int bodyStart = markdown.indexOf('\n', end + 1);
        return bodyStart < 0 ? "" : markdown.substring(bodyStart + 1).trim();
    }

    private static String firstParagraph(String markdown) {
        if (markdown == null) return "";
        for (String line : markdown.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith(">")) continue;
            return t.length() > 160 ? t.substring(0, 160) + "..." : t;
        }
        return "";
    }

    private static String slugOf(String name) {
        String base = name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-");
        base = base.replaceAll("^-+", "").replaceAll("-+$", "");
        if (base.isEmpty()) base = "skill";
        return base.length() > 48 ? base.substring(0, 48) : base;
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursively(k);
        if (!f.delete()) owlcat_logger.debug("skills: could not delete " + f.getAbsolutePath());
    }

    public static void addListener(Runnable r) {
        if (r != null && !listeners.contains(r)) listeners.add(r);
    }

    public static void removeListener(Runnable r) { listeners.remove(r); }

    private static void notifyChanged() {
        for (Runnable r : new ArrayList<>(listeners)) {
            try { r.run(); } catch (Exception e) { owlcat_logger.warn("skills: listener threw " + e.getMessage()); }
        }
    }

    public static String summaryLine() {
        int total = all().size();
        int on = enabled().size();
        return total + (total == 1 ? " skill" : " skills") + " (" + on + " enabled) in " + dir().getAbsolutePath();
    }
}
