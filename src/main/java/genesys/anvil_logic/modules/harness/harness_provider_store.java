package genesys.anvil_logic.modules.harness;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import genesys.memory.local_storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class harness_provider_store {

    private static final String FILE_NAME = "owlcat_providers.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<harness_provider_config> providers = new CopyOnWriteArrayList<>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final int MAX_PROVIDERS = 64;
    private static final int MAX_CACHED_MODELS = 500;
    private static final int MAX_MODEL_ID_LEN = 256;

    private harness_provider_store() { throw new AssertionError("no instances"); }

    public static File file() {
        File dir = new File(local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "harness");
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, FILE_NAME);
    }

    public static synchronized void load() {
        harness_logger.debug("provider_store: load() start");
        File f = file();
        providers.clear();
        if (f.isFile()) {
            if (f.length() > 2_000_000) {
                harness_logger.warn("provider_store: file too large (" + f.length() + " bytes) - ignoring");
            } else {
                try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                    List<harness_provider_config> loaded = GSON.fromJson(r, new TypeToken<List<harness_provider_config>>() {}.getType());
                    if (loaded != null) {
                        for (harness_provider_config c : loaded) {
                            if (c != null) {
                                c.normalize();
                                sanitizeProvider(c);
                                if (c.id != null && isValidUrl(c.base_url)) providers.add(c);
                                else harness_logger.warn("provider_store: skipped entry with invalid url: " + c.base_url);
                                if (providers.size() >= MAX_PROVIDERS) break;
                            }
                        }
                    }
                    harness_logger.info("provider_store: loaded " + providers.size() + " providers from disk");
                } catch (Exception e) {
                    harness_logger.error("provider_store: load failed", e);
                }
            }
        }
        if (providers.isEmpty()) {
            harness_logger.debug("provider_store: no providers, seeding defaults");
            seedDefaults();
        }
        harness_logger.info("provider_store: providers ready: " + providers.size());
    }

    // Fresh installs start with keyless presets (public base URLs only, no keys).
    // The user adds their own API key at runtime via OwlCat Agent Setup
    // ("+ Add Provider" / Edit / Verify) and then picks a model.
    private static void seedDefaults() {
        try {
            harness_provider_config g = harness_provider_config.preset("Groq", "https://api.groq.com/openai/v1");
            g.normalize();
            providers.add(g);
            harness_provider_config o = harness_provider_config.preset("OpenRouter", "https://openrouter.ai/api/v1");
            o.normalize();
            providers.add(o);
            harness_provider_config d = harness_provider_config.preset("DeepSeek", "https://api.deepseek.com/v1");
            d.normalize();
            providers.add(d);
            harness_provider_config gm = harness_provider_config.preset("Gemini", "https://generativelanguage.googleapis.com/v1beta");
            gm.normalize();
            providers.add(gm);
            if (!providers.isEmpty()) save();
        } catch (Exception ignored) {}
    }

    public static synchronized boolean save() {
        try {
            File f = file();
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            // atomic write via tmp
            File tmp = new File(parent, FILE_NAME + ".tmp");
            try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                // defensive truncate cached_models before persist
                List<harness_provider_config> snap = new ArrayList<>();
                for (harness_provider_config c : providers) {
                    harness_provider_config copy = GSON.fromJson(GSON.toJson(c), harness_provider_config.class);
                    sanitizeProvider(copy);
                    snap.add(copy);
                }
                GSON.toJson(snap, w);
            }
            try {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException am) {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            harness_logger.debug("provider_store: saved " + providers.size() + " providers -> " + f.getAbsolutePath());
            return true;
        } catch (Exception e) {
            harness_logger.error("provider_store: save failed", e);
            return false;
        }
    }

    private static void notifyChanged() {
        harness_logger.debug("provider_store: notifyChanged listeners=" + listeners.size());
        for (Runnable r : new ArrayList<>(listeners)) {
            try { r.run(); } catch (Exception e) { harness_logger.warn("provider_store: listener threw " + e.getMessage()); }
        }
    }

    public static void addListener(Runnable r) {
        if (r != null && !listeners.contains(r)) {
            listeners.add(r);
            harness_logger.debug("provider_store: listener added total=" + listeners.size());
        }
    }

    public static void removeListener(Runnable r) { listeners.remove(r); harness_logger.debug("provider_store: listener removed total=" + listeners.size()); }

    public static List<harness_provider_config> all() { return new ArrayList<>(providers); }

    public static List<harness_provider_config> enabled() {
        List<harness_provider_config> out = new ArrayList<>();
        for (harness_provider_config p : providers) if (p.is_enabled()) out.add(p);
        return out;
    }

    public static boolean hasAnyUsable() {
        if (providers.isEmpty()) load();
        for (harness_provider_config p : providers) if (p.is_enabled() && p.has_key()) return true;
        return false;
    }

    public static synchronized void upsert(harness_provider_config c) {
        if (c == null) return;
        c.normalize();
        sanitizeProvider(c);
        if (!isValidUrl(c.base_url)) {
            harness_logger.warn("provider_store: upsert rejected invalid url: " + c.base_url);
            return;
        }
        if (c.label == null || c.label.trim().isEmpty()) c.label = hostOf(c.base_url);
        // dedup by base_url (case-insensitive) if id collision not found but url already exists and id differs -> update existing instead of dup
        for (int i = 0; i < providers.size(); i++) {
            if (c.id.equals(providers.get(i).id)) {
                providers.set(i, c);
                harness_logger.info("provider_store: upsert updated id=" + c.id + " label=" + c.label);
                save();
                notifyChanged();
                return;
            }
        }
        // check url duplicate (avoid 2 OpenRouter entries)
        for (harness_provider_config ex : providers) {
            if (ex.base_url != null && ex.base_url.equalsIgnoreCase(c.base_url)) {
                // merge: keep existing id but update fields
                c.id = ex.id;
                providers.set(providers.indexOf(ex), c);
                harness_logger.info("provider_store: upsert merged duplicate url " + c.base_url);
                save();
                notifyChanged();
                return;
            }
        }
        if (providers.size() >= MAX_PROVIDERS) {
            harness_logger.warn("provider_store: upsert rejected, max providers reached " + MAX_PROVIDERS);
            return;
        }
        providers.add(c);
        harness_logger.info("provider_store: upsert added label=" + c.label + " url=" + c.base_url);
        save();
        notifyChanged();
    }

    public static synchronized void delete(String id) {
        if (id == null) return;
        boolean removed = false;
        for (harness_provider_config p : providers) {
            if (p.id.equals(id)) { removed = providers.remove(p); harness_logger.info("provider_store: deleted " + p.label + " (" + id + ")"); break; }
        }
        if (removed) { save(); notifyChanged(); }
    }

    public static harness_provider_config byId(String id) {
        if (id == null) return null;
        for (harness_provider_config p : providers) if (p.id.equals(id)) return p;
        return null;
    }

    public static String importJson(String json) {
        harness_logger.info("provider_store: importJson " + (json == null ? 0 : json.length()) + " chars");
        if (json == null || json.trim().isEmpty()) return "File is empty";
        if (json.length() > 1_000_000) { harness_logger.warn("provider_store: import json too large"); return "File too large (>1MB)"; }
        int imported = 0;
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(json);
            if (el == null) return "Invalid JSON";
            if (el.isJsonArray()) {
                for (com.google.gson.JsonElement e : el.getAsJsonArray()) if (tryAddNative(e)) imported++;
                if (imported > 0) { save(); notifyChanged(); }
                String res = imported > 0 ? "Imported " + imported + " provider(s)" : "No providers found";
                harness_logger.info("provider_store: " + res);
                return res;
            }
            if (!el.isJsonObject()) return "Unrecognised shape";
            com.google.gson.JsonObject obj = el.getAsJsonObject();
            if (obj.has("providers") && obj.get("providers").isJsonArray()) {
                for (com.google.gson.JsonElement e : obj.getAsJsonArray("providers")) if (e.isJsonObject() && tryAddNative(e)) imported++;
                if (imported > 0) { save(); notifyChanged(); }
                String res = imported > 0 ? "Imported " + imported + " provider(s)" : "providers array empty";
                harness_logger.info("provider_store: " + res);
                return res;
            }
            if ((obj.has("api_key") || obj.has("apiKey") || obj.has("key")) && obj.has("base_url")) {
                harness_provider_config c = new harness_provider_config();
                c.label = strOr(obj, "name", "label", "id");
                if (c.label.isEmpty()) c.label = hostOf(strOr(obj, "base_url"));
                c.base_url = strOr(obj, "base_url", "baseUrl");
                if (!isValidUrl(c.base_url)) return "Invalid base_url: " + c.base_url;
                String key = strOr(obj, "api_key", "apiKey", "key");
                if (!key.isEmpty()) c.set_api_key(key);
                upsert(c);
                harness_logger.info("provider_store: imported single provider " + c.label);
                return "Imported provider \"" + c.label + "\"";
            }
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> en : obj.entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                com.google.gson.JsonObject inner = en.getValue().getAsJsonObject();
                String key = strOr(inner, "key", "api_key", "apiKey");
                if (key.isEmpty()) continue;
                harness_provider_config preset = presetForSlug(en.getKey());
                preset.set_api_key(key);
                String customUrl = strOr(inner, "base_url", "baseUrl", "url");
                if (!customUrl.isEmpty()) {
                    if (!isValidUrl(customUrl)) { harness_logger.warn("provider_store: skip slug " + en.getKey() + " invalid url " + customUrl); continue; }
                    preset.base_url = customUrl;
                }
                upsert(preset);
                imported++;
            }
            if (imported > 0) { harness_logger.info("provider_store: imported " + imported + " slug providers"); return "Imported " + imported + " provider(s)"; }
            return "No keys found";
        } catch (Exception e) {
            harness_logger.error("provider_store: import failed", e);
            return "Invalid JSON: " + e.getMessage();
        }
    }

    private static boolean tryAddNative(com.google.gson.JsonElement e) {
        try {
            harness_provider_config c = GSON.fromJson(e, harness_provider_config.class);
            if (c == null) return false;
            c.normalize();
            sanitizeProvider(c);
            if (c.base_url.isEmpty() || !isValidUrl(c.base_url)) { harness_logger.warn("provider_store: tryAddNative rejected invalid url " + c.base_url); return false; }
            if (c.label.isEmpty()) c.label = hostOf(c.base_url);
            for (harness_provider_config ex : providers) if (ex.id.equals(c.id)) { harness_logger.debug("provider_store: tryAddNative duplicate id " + c.id); return false; }
            for (harness_provider_config ex : providers) if (ex.base_url.equalsIgnoreCase(c.base_url)) { harness_logger.debug("provider_store: tryAddNative duplicate url " + c.base_url); return false; }
            if (providers.size() >= MAX_PROVIDERS) { harness_logger.warn("provider_store: tryAddNative max reached"); return false; }
            providers.add(c);
            harness_logger.info("provider_store: tryAddNative added " + c.label);
            return true;
        } catch (Exception ex) { harness_logger.warn("provider_store: tryAddNative failed " + ex.getMessage()); return false; }
    }

    private static String strOr(com.google.gson.JsonObject o, String... keys) {
        for (String k : keys) if (o.has(k) && o.get(k).isJsonPrimitive()) return o.get(k).getAsString();
        return "";
    }

    private static String hostOf(String url) {
        if (url == null) return "Provider";
        try { java.net.URI u = java.net.URI.create(url); String h = u.getHost(); return h != null ? h : "Provider"; } catch (Exception e) { return "Provider"; }
    }

    private static boolean isValidUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String s = url.trim();
        // block dangerous schemes
        String lower = s.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("data:")) return false;
        try {
            java.net.URI u = new java.net.URI(s);
            String scheme = u.getScheme();
            if (scheme == null) return false;
            scheme = scheme.toLowerCase(java.util.Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) return false;
            String host = u.getHost();
            if (host == null || host.isEmpty()) return false;
            // allow any https host, and http only for localhost/private (Ollama)
            if (scheme.equals("http") && !(host.equals("127.0.0.1") || host.equals("localhost") || host.equals("::1"))) {
                // still allow http for custom providers but warn - not reject
                harness_logger.debug("provider_store: http non-localhost url " + s);
            }
            return true;
        } catch (Exception e) { return false; }
    }

    private static void sanitizeProvider(harness_provider_config c) {
        if (c == null) return;
        if (c.cached_models == null) c.cached_models = new ArrayList<>();
        if (c.cached_models.size() > MAX_CACHED_MODELS) {
            harness_logger.warn("provider_store: truncating cached_models " + c.cached_models.size() + " -> " + MAX_CACHED_MODELS);
            c.cached_models = new ArrayList<>(c.cached_models.subList(0, MAX_CACHED_MODELS));
            c.model_count = c.cached_models.size();
        }
        // truncate overlong model ids
        List<String> cleaned = new ArrayList<>();
        for (String m : c.cached_models) {
            if (m == null) continue;
            String t = m.trim();
            if (t.isEmpty()) continue;
            if (t.length() > MAX_MODEL_ID_LEN) t = t.substring(0, MAX_MODEL_ID_LEN);
            cleaned.add(t);
        }
        c.cached_models = cleaned;
        if (c.base_url != null) c.base_url = c.base_url.replaceAll("/+$", "").trim();
    }

    public static harness_provider_config presetForSlug(String slug) {
        if (slug == null) return harness_provider_config.preset("Custom", "");
        switch (slug.toLowerCase(java.util.Locale.ROOT)) {
            case "openrouter": return presetOpenRouter();
            case "groq": return presetGroq();
            case "deepseek": return presetDeepSeek();
            case "gemini": return presetGemini();
            case "together": return harness_provider_config.preset("Together AI", "https://api.together.xyz/v1");
            case "ollama":
            case "ollama-local": return presetOllama();
            default: return harness_provider_config.preset(slug, "");
        }
    }

    public static harness_provider_config presetOpenRouter() { return harness_provider_config.preset("OpenRouter", "https://openrouter.ai/api/v1"); }
    public static harness_provider_config presetGroq() { return harness_provider_config.preset("Groq", "https://api.groq.com/openai/v1"); }
    public static harness_provider_config presetDeepSeek() { return harness_provider_config.preset("DeepSeek", "https://api.deepseek.com/v1"); }
    public static harness_provider_config presetGemini() { return harness_provider_config.preset("Gemini", "https://generativelanguage.googleapis.com/v1beta"); }
    public static harness_provider_config presetOllama() {
        harness_provider_config c = harness_provider_config.preset("Ollama (local)", "http://127.0.0.1:11434/v1");
        c.set_api_key("ollama");
        return c;
    }
    public static harness_provider_config presetCustom() { return harness_provider_config.preset("Custom OpenAI-compatible", ""); }
}
