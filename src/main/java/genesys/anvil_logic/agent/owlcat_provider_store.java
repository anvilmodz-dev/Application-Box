package genesys.anvil_logic.agent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import genesys.memory.local_storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class owlcat_provider_store {

    private static final String FILE_NAME = "owlcat_providers.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<owlcat_provider_config> providers = new CopyOnWriteArrayList<>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static final int MAX_PROVIDERS = 64;
    private static final int MAX_CACHED_MODELS = 500;
    private static final int MAX_MODEL_ID_LEN = 256;
    /** Last known owlcat_providers.json timestamp, shared with owlcat_provider_store. */
    private static volatile long lastSyncMs = 0L;

    private owlcat_provider_store() { throw new AssertionError("no instances"); }

    public static File file() {
        return new File(local_storage.get_owlcat_dir(), FILE_NAME);
    }

    private static final String ENCRYPTED_FILE_MARKER = "ENC:OWLCAT_PROVIDERS:v1:";

    public static synchronized void load() {
        owlcat_logger.debug("provider_store: load() start");
        File f = file();
        providers.clear();
        if (f.isFile()) {
            if (f.length() > 2_000_000) {
                owlcat_logger.warn("provider_store: file too large (" + f.length() + " bytes) - ignoring");
            } else {
                try {
                    String content = Files.readString(f.toPath(), StandardCharsets.UTF_8).trim();
                    String json;
                    
                    if (content.startsWith(ENCRYPTED_FILE_MARKER)) {
                        // Encrypted file - decrypt using owlcat_key_vault (shared file)
                        String encrypted = content.substring(ENCRYPTED_FILE_MARKER.length());
                        json = owlcat_key_vault.unseal(encrypted);
                        owlcat_logger.debug("provider_store: decrypted providers file");
                    } else {
                        // Plain JSON (older format): read it, the next save encrypts it.
                        json = content;
                        owlcat_logger.warn("provider_store: loaded plain providers file - will encrypt on next save");
                    }
                    
                    List<owlcat_provider_config> loaded = GSON.fromJson(json, new TypeToken<List<owlcat_provider_config>>() {}.getType());
                    if (loaded != null) {
                        for (owlcat_provider_config c : loaded) {
                            if (c != null) {
                                c.normalize();
                                sanitizeProvider(c);
                                if (c.id != null && isValidUrl(c.base_url)) providers.add(c);
                                else owlcat_logger.warn("provider_store: skipped entry with invalid url: " + c.base_url);
                                if (providers.size() >= MAX_PROVIDERS) break;
                            }
                        }
                    }
                    owlcat_logger.info("provider_store: loaded " + providers.size() + " providers from disk");
                } catch (Exception e) {
                    owlcat_logger.error("provider_store: load failed", e);
                }
            }
        }
        if (providers.isEmpty()) {
            owlcat_logger.debug("provider_store: no providers, seeding defaults");
            seedDefaults();
        }
        ensureCatalogDefaults();
        rememberSync();
        owlcat_logger.info("provider_store: providers ready: " + providers.size());
    }

    /**
     * Reloads the provider file when another writer changed it (AI API settings,
     * OwlCat Video, another window) so one view never overwrites the other's keys.
     * Public so a settings dialog can force a fresh view on close.
     */
    public static synchronized void reloadIfChanged() {
        syncIfChanged();
    }

    /** Force reload from disk (used after a settings dialog saved a key). */
    public static synchronized void reload() {
        load();
        notifyChanged();
    }

    private static void syncIfChanged() {
        try {
            File f = file();
            long disk = f.lastModified();
            if (disk != 0L && disk != lastSyncMs) {
                owlcat_logger.debug("provider_store: external change detected, reloading");
                load();
            }
            lastSyncMs = f.lastModified();
        } catch (Exception ignored) {
        }
    }

    private static void rememberSync() {
        try { lastSyncMs = file().lastModified(); } catch (Exception ignored) { }
    }

    // Fresh installs start with keyless presets (public base URLs only, no keys).
    // The user adds their own API key at runtime via Manage API Keys
    // ("+ Add Provider" / Edit / Verify) and then picks a model.
    private static void seedDefaults() {
        try {
            for (String[] row : owlcat_provider_catalog.PRESETS) {
                String url = row[1];
                if (url == null || url.trim().isEmpty()) continue;
                owlcat_provider_config c = owlcat_provider_config.preset(row[0], url);
                c.normalize();
                providers.add(c);
            }
            if (!providers.isEmpty()) save();
        } catch (Exception ignored) {}
    }

    /**
     * One-time migration: adds built-in providers introduced after the user's
     * file was created (NVIDIA, AgentRouter, FreeLLMAPI, ...) without touching
     * existing entries or keys. A provider the user deleted stays deleted
     * because the catalog version marker is written once.
     */
    private static void ensureCatalogDefaults() {
        try {
            if (!owlcat_provider_catalog.needsMigration()) return;
            boolean changed = false;
            for (String[] row : owlcat_provider_catalog.PRESETS) {
                String url = row[1];
                if (url == null || url.trim().isEmpty()) continue;
                boolean exists = false;
                for (owlcat_provider_config c : providers) {
                    if (c.base_url != null
                            && owlcat_provider_catalog.normalize(c.base_url)
                                    .equals(owlcat_provider_catalog.normalize(url))) {
                        exists = true;
                        break;
                    }
                }
                if (!exists && providers.size() < MAX_PROVIDERS) {
                    owlcat_provider_config c = owlcat_provider_config.preset(row[0], url);
                    c.normalize();
                    providers.add(c);
                    changed = true;
                    owlcat_logger.info("provider_store: catalog added " + row[0] + " (" + url + ")");
                }
            }
            if (changed) save();
            owlcat_provider_catalog.markMigrated();
        } catch (Exception e) {
            owlcat_logger.warn("provider_store: catalog migration failed " + e.getMessage());
        }
    }

    public static synchronized boolean save() {
        try {
            File f = file();
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            File tmp = new File(parent, FILE_NAME + ".tmp");
            
            // Serialize providers to JSON
            List<owlcat_provider_config> snap = new ArrayList<>();
            for (owlcat_provider_config c : providers) {
                owlcat_provider_config copy = GSON.fromJson(GSON.toJson(c), owlcat_provider_config.class);
                sanitizeProvider(copy);
                // Re-seal every key with the current vault key; values readable only through
                // the root-level fallback key are migrated here.
                if (copy.api_key_encrypted != null && !copy.api_key_encrypted.isEmpty()) {
                    String plain = owlcat_key_vault.unseal(copy.api_key_encrypted);
                    if (!plain.isEmpty()) copy.api_key_encrypted = owlcat_key_vault.seal(plain);
                }
                snap.add(copy);
            }
            String json = GSON.toJson(snap);
            
            // Encrypt the entire JSON using owlcat_key_vault (shared file)
            String encrypted = ENCRYPTED_FILE_MARKER + owlcat_key_vault.seal(json);
            
            try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                w.write(encrypted);
            }
            try {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException am) {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            owlcat_logger.debug("provider_store: saved " + providers.size() + " providers (encrypted) -> " + f.getAbsolutePath());
            rememberSync();
            return true;
        } catch (Exception e) {
            owlcat_logger.error("provider_store: save failed", e);
            return false;
        }
    }

    private static void notifyChanged() {
        owlcat_logger.debug("provider_store: notifyChanged listeners=" + listeners.size());
        for (Runnable r : new ArrayList<>(listeners)) {
            try { r.run(); } catch (Exception e) { owlcat_logger.warn("provider_store: listener threw " + e.getMessage()); }
        }
    }

    public static void addListener(Runnable r) {
        if (r != null && !listeners.contains(r)) {
            listeners.add(r);
            owlcat_logger.debug("provider_store: listener added total=" + listeners.size());
        }
    }

    public static void removeListener(Runnable r) { listeners.remove(r); owlcat_logger.debug("provider_store: listener removed total=" + listeners.size()); }

    public static List<owlcat_provider_config> all() { return new ArrayList<>(providers); }

    public static List<owlcat_provider_config> enabled() {
        List<owlcat_provider_config> out = new ArrayList<>();
        for (owlcat_provider_config p : providers) if (p.is_enabled()) out.add(p);
        return out;
    }

    public static boolean hasAnyUsable() {
        if (providers.isEmpty()) load();
        for (owlcat_provider_config p : providers) if (p.is_enabled() && p.has_key()) return true;
        return false;
    }

    public static synchronized void upsert(owlcat_provider_config c) {
        if (c == null) return;
        syncIfChanged();
        c.normalize();
        sanitizeProvider(c);
        if (!isValidUrl(c.base_url)) {
            owlcat_logger.warn("provider_store: upsert rejected invalid url: " + c.base_url);
            return;
        }
        if (c.label == null || c.label.trim().isEmpty()) c.label = hostOf(c.base_url);
        // dedup by base_url (case-insensitive) if id collision not found but url already exists and id differs -> update existing instead of dup
        for (int i = 0; i < providers.size(); i++) {
            if (c.id.equals(providers.get(i).id)) {
                providers.set(i, c);
                owlcat_logger.info("provider_store: upsert updated id=" + c.id + " label=" + c.label);
                save();
                notifyChanged();
                return;
            }
        }
        // check url duplicate (avoid 2 OpenRouter entries)
        for (owlcat_provider_config ex : providers) {
            if (ex.base_url != null && ex.base_url.equalsIgnoreCase(c.base_url)) {
                // merge: keep existing id but update fields
                c.id = ex.id;
                providers.set(providers.indexOf(ex), c);
                owlcat_logger.info("provider_store: upsert merged duplicate url " + c.base_url);
                save();
                notifyChanged();
                return;
            }
        }
        if (providers.size() >= MAX_PROVIDERS) {
            owlcat_logger.warn("provider_store: upsert rejected, max providers reached " + MAX_PROVIDERS);
            return;
        }
        providers.add(c);
        owlcat_logger.info("provider_store: upsert added label=" + c.label + " url=" + c.base_url);
        save();
        notifyChanged();
    }

    public static synchronized void delete(String id) {
        if (id == null) return;
        syncIfChanged();
        boolean removed = false;
        for (owlcat_provider_config p : providers) {
            if (p.id.equals(id)) { removed = providers.remove(p); owlcat_logger.info("provider_store: deleted " + p.label + " (" + id + ")"); break; }
        }
        if (removed) { save(); notifyChanged(); }
    }

    public static owlcat_provider_config byId(String id) {
        if (id == null) return null;
        for (owlcat_provider_config p : providers) if (p.id.equals(id)) return p;
        return null;
    }

    public static String importJson(String json) {
        owlcat_logger.info("provider_store: importJson " + (json == null ? 0 : json.length()) + " chars");
        if (json == null || json.trim().isEmpty()) return "File is empty";
        if (json.length() > 1_000_000) { owlcat_logger.warn("provider_store: import json too large"); return "File too large (>1MB)"; }
        syncIfChanged();
        int imported = 0;
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(json);
            if (el == null) return "Invalid JSON";
            if (el.isJsonArray()) {
                for (com.google.gson.JsonElement e : el.getAsJsonArray()) if (tryAddNative(e)) imported++;
                if (imported > 0) { save(); notifyChanged(); }
                String res = imported > 0 ? "Imported " + imported + " provider(s)" : "No providers found";
                owlcat_logger.info("provider_store: " + res);
                return res;
            }
            if (!el.isJsonObject()) return "Unrecognised shape";
            com.google.gson.JsonObject obj = el.getAsJsonObject();
            if (obj.has("providers") && obj.get("providers").isJsonArray()) {
                for (com.google.gson.JsonElement e : obj.getAsJsonArray("providers")) if (e.isJsonObject() && tryAddNative(e)) imported++;
                if (imported > 0) { save(); notifyChanged(); }
                String res = imported > 0 ? "Imported " + imported + " provider(s)" : "providers array empty";
                owlcat_logger.info("provider_store: " + res);
                return res;
            }
            if ((obj.has("api_key") || obj.has("apiKey") || obj.has("key")) && obj.has("base_url")) {
                owlcat_provider_config c = new owlcat_provider_config();
                c.label = strOr(obj, "name", "label", "id");
                if (c.label.isEmpty()) c.label = hostOf(strOr(obj, "base_url"));
                c.base_url = strOr(obj, "base_url", "baseUrl");
                if (!isValidUrl(c.base_url)) return "Invalid base_url: " + c.base_url;
                String key = strOr(obj, "api_key", "apiKey", "key");
                if (!key.isEmpty()) c.set_api_key(key);
                upsert(c);
                owlcat_logger.info("provider_store: imported single provider " + c.label);
                return "Imported provider \"" + c.label + "\"";
            }
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> en : obj.entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                com.google.gson.JsonObject inner = en.getValue().getAsJsonObject();
                String key = strOr(inner, "key", "api_key", "apiKey");
                if (key.isEmpty()) continue;
                owlcat_provider_config preset = presetForSlug(en.getKey());
                preset.set_api_key(key);
                String customUrl = strOr(inner, "base_url", "baseUrl", "url");
                if (!customUrl.isEmpty()) {
                    if (!isValidUrl(customUrl)) { owlcat_logger.warn("provider_store: skip slug " + en.getKey() + " invalid url " + customUrl); continue; }
                    preset.base_url = customUrl;
                }
                upsert(preset);
                imported++;
            }
            if (imported > 0) { owlcat_logger.info("provider_store: imported " + imported + " slug providers"); return "Imported " + imported + " provider(s)"; }
            return "No keys found";
        } catch (Exception e) {
            owlcat_logger.error("provider_store: import failed", e);
            return "Invalid JSON: " + e.getMessage();
        }
    }

    private static boolean tryAddNative(com.google.gson.JsonElement e) {
        try {
            owlcat_provider_config c = GSON.fromJson(e, owlcat_provider_config.class);
            if (c == null) return false;
            c.normalize();
            sanitizeProvider(c);
            if (c.base_url.isEmpty() || !isValidUrl(c.base_url)) { owlcat_logger.warn("provider_store: tryAddNative rejected invalid url " + c.base_url); return false; }
            if (c.label.isEmpty()) c.label = hostOf(c.base_url);
            for (owlcat_provider_config ex : providers) if (ex.id.equals(c.id)) { owlcat_logger.debug("provider_store: tryAddNative duplicate id " + c.id); return false; }
            for (owlcat_provider_config ex : providers) if (ex.base_url.equalsIgnoreCase(c.base_url)) { owlcat_logger.debug("provider_store: tryAddNative duplicate url " + c.base_url); return false; }
            if (providers.size() >= MAX_PROVIDERS) { owlcat_logger.warn("provider_store: tryAddNative max reached"); return false; }
            providers.add(c);
            owlcat_logger.info("provider_store: tryAddNative added " + c.label);
            return true;
        } catch (Exception ex) { owlcat_logger.warn("provider_store: tryAddNative failed " + ex.getMessage()); return false; }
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
                owlcat_logger.debug("provider_store: http non-localhost url " + s);
            }
            return true;
        } catch (Exception e) { return false; }
    }

    private static void sanitizeProvider(owlcat_provider_config c) {
        if (c == null) return;
        if (c.cached_models == null) c.cached_models = new ArrayList<>();
        if (c.cached_models.size() > MAX_CACHED_MODELS) {
            owlcat_logger.warn("provider_store: truncating cached_models " + c.cached_models.size() + " -> " + MAX_CACHED_MODELS);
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

    public static owlcat_provider_config presetForSlug(String slug) {
        if (slug == null) return owlcat_provider_config.preset("Custom", "");
        switch (slug.toLowerCase(java.util.Locale.ROOT)) {
            case "openrouter": return presetOpenRouter();
            case "groq": return presetGroq();
            case "deepseek": return presetDeepSeek();
            case "gemini":
            case "google":
            case "google-gemini": return presetGemini();
            case "nvidia":
            case "nvidia-nim": return presetNVIDIA();
            case "agentrouter":
            case "agent-router": return presetAgentRouter();
            case "tokenraa":
            case "token-raa": return presetTokenRaa();
            case "freellmapi":
            case "free-llm-api": return presetFreeLLMAPI();
            case "together":
            case "together-ai": return presetTogether();
            case "ollama":
            case "ollama-local": return presetOllama();
            default: return owlcat_provider_config.preset(slug, "");
        }
    }

    public static owlcat_provider_config presetOpenRouter() { return owlcat_provider_config.preset("OpenRouter", "https://openrouter.ai/api/v1"); }
    public static owlcat_provider_config presetGroq() { return owlcat_provider_config.preset("Groq", "https://api.groq.com/openai/v1"); }
    public static owlcat_provider_config presetDeepSeek() { return owlcat_provider_config.preset("DeepSeek", "https://api.deepseek.com/v1"); }
    public static owlcat_provider_config presetGemini() { return owlcat_provider_config.preset("Google Gemini", "https://generativelanguage.googleapis.com/v1beta"); }
    public static owlcat_provider_config presetNVIDIA() { return owlcat_provider_config.preset("NVIDIA NIM", "https://integrate.api.nvidia.com/v1"); }
    public static owlcat_provider_config presetAgentRouter() { return owlcat_provider_config.preset("AgentRouter", "https://agentrouter.org/v1"); }
    public static owlcat_provider_config presetTokenRaa() { return owlcat_provider_config.preset("TokenRaa", ""); }
    public static owlcat_provider_config presetFreeLLMAPI() { return owlcat_provider_config.preset("FreeLLMAPI", "http://localhost:3001/v1"); }
    public static owlcat_provider_config presetTogether() { return owlcat_provider_config.preset("Together AI", "https://api.together.xyz/v1"); }
    public static owlcat_provider_config presetOllama() {
        owlcat_provider_config c = owlcat_provider_config.preset("Ollama (local)", "http://127.0.0.1:11434/v1");
        c.set_api_key("ollama");
        return c;
    }
    public static owlcat_provider_config presetCustom() { return owlcat_provider_config.preset("Custom OpenAI-compatible", ""); }
}
