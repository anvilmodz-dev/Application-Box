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
 * Core non-UI OwlCat classes: logger, key vault, provider config, provider store.
 * All OwlCat source lives in the genesys.owlcat package.
 */

/** Central harness logger routed to main logcat. */
/** Central harness logger routed to main logcat. */
final class owlcat_logger {
    private static final Logger JUL = Logger.getLogger("owlcat");
    private static final String PREFIX = "[owlcat] ";
    private owlcat_logger() { throw new AssertionError("no instances"); }
    public static void debug(String msg) { log(msg, "debug"); JUL.log(Level.FINE, PREFIX + msg); }
    public static void info(String msg)  { log(msg, "important"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void result(String msg){ log(msg, "result"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void warn(String msg)  { log(msg, "warning"); JUL.log(Level.WARNING, PREFIX + msg); }
    public static void error(String msg) { log(msg, "error"); JUL.log(Level.SEVERE, PREFIX + msg); }
    public static void error(String msg, Throwable t) {
        String full = msg + (t == null ? "" : " | " + t.getClass().getSimpleName() + ": " + t.getMessage());
        log(full, "error");
        JUL.log(Level.SEVERE, PREFIX + full, t);
    }
    private static void log(String msg, String mode) {
        main_frame.appendToLog(msg, mode);
    }
}

/** Encrypted API key vault (AES-GCM). */
/** Encrypted API key vault (AES-GCM). */
final class owlcat_key_vault {
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_LEN = 12;
    private static final int SALT_LEN_LEGACY = 4;
    private static final byte[] XOR_KEY_LEGACY = "ColdHandVaultKey".getBytes(StandardCharsets.UTF_8);
    private static final String VAULT_FILE = owlcat_constants.VAULT_FILE;
    private static volatile SecretKeySpec CACHED_KEY;
    private static final Object LOCK = new Object();
    private owlcat_key_vault() { throw new AssertionError("no instances"); }

    private static SecretKeySpec vaultKey() {
        SecretKeySpec cached = CACHED_KEY;
        if (cached != null) return cached;
        synchronized (LOCK) {
            if (CACHED_KEY != null) return CACHED_KEY;
            try {
                File kf = new File(local_storage.get_default_path() + owlcat_constants.ENV_HARNESS_DIR + File.separator + VAULT_FILE);
                if (kf.isFile()) {
                    try {
                        byte[] raw = Files.readAllBytes(kf.toPath());
                        String s = new String(raw, StandardCharsets.UTF_8).trim();
                        if (!s.isEmpty()) {
                            byte[] decoded = Base64.getDecoder().decode(s);
                            if (decoded.length == 32) {
                                SecretKeySpec k = new SecretKeySpec(decoded, "AES");
                                CACHED_KEY = k;
                                owlcat_logger.debug("vault: loaded existing key " + kf.getAbsolutePath());
                                return k;
                            } else {
                                owlcat_logger.warn("vault: key file has wrong length " + decoded.length + " - regenerating");
                            }
                        }
                    } catch (Exception readEx) {
                        owlcat_logger.warn("vault: failed to read key file, regenerating: " + readEx.getMessage());
                    }
                }
                byte[] key = new byte[32];
                new SecureRandom().nextBytes(key);
                File parent = kf.getParentFile();
                if (parent != null) parent.mkdirs();
                File tmp = new File(kf.getParentFile(), VAULT_FILE + ".tmp");
                Files.writeString(tmp.toPath(), Base64.getEncoder().encodeToString(key), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp.toPath(), kf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException am) {
                    Files.move(tmp.toPath(), kf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                try {
                    java.nio.file.attribute.PosixFileAttributeView v = Files.getFileAttributeView(kf.toPath(), java.nio.file.attribute.PosixFileAttributeView.class);
                    if (v != null) v.setPermissions(java.util.EnumSet.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
                } catch (Exception ignore) {}
                try { kf.setReadable(false, false); kf.setReadable(true, true); kf.setWritable(false, false); kf.setWritable(true, true); } catch (Exception ignore) {}
                SecretKeySpec k = new SecretKeySpec(key, "AES");
                CACHED_KEY = k;
                owlcat_logger.result("vault: generated new 256-bit key at " + kf.getAbsolutePath());
                return k;
            } catch (Exception e) {
                owlcat_logger.error("vault: vaultKey generation failed", e);
                SecretKeySpec ephemeral = CACHED_KEY;
                if (ephemeral != null) return ephemeral;
                byte[] rnd = new byte[32];
                new SecureRandom().nextBytes(rnd);
                SecretKeySpec ek = new SecretKeySpec(rnd, "AES");
                CACHED_KEY = ek;
                owlcat_logger.warn("vault: using ephemeral in-memory key (keys will not survive restart)");
                return ek;
            }
        }
    }

    public static String seal(String plain) {
        if (plain == null) plain = "";
        try {
            SecretKeySpec key = vaultKey();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[IV_LEN + ct.length];
            System.arraycopy(iv, 0, out, 0, IV_LEN);
            System.arraycopy(ct, 0, out, IV_LEN, ct.length);
            String b64 = Base64.getEncoder().encodeToString(out);
            owlcat_logger.debug("vault: sealed " + plain.length() + " chars -> " + b64.length() + " b64");
            return b64;
        } catch (Exception e) {
            owlcat_logger.error("vault: seal failed", e);
            return "";
        }
    }

    public static String unseal(String blob) {
        if (blob == null || blob.isEmpty()) return "";
        try {
            if (blob.startsWith("X1:")) {
                owlcat_logger.warn("vault: decoding legacy X1 blob (migrate to GCM on next save)");
                byte[] all = Base64.getDecoder().decode(blob.substring(3));
                if (all.length <= SALT_LEN_LEGACY) return "";
                byte[] salt = Arrays.copyOf(all, SALT_LEN_LEGACY);
                byte[] body = Arrays.copyOfRange(all, SALT_LEN_LEGACY, all.length);
                return new String(xorBytesLegacy(body, salt), StandardCharsets.UTF_8);
            }
            byte[] all = Base64.getDecoder().decode(blob);
            if (all.length <= IV_LEN) return "";
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(all, 0, iv, 0, IV_LEN);
            byte[] ct = new byte[all.length - IV_LEN];
            System.arraycopy(all, IV_LEN, ct, 0, ct.length);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, vaultKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            String plain = new String(c.doFinal(ct), StandardCharsets.UTF_8);
            owlcat_logger.debug("vault: unsealed " + blob.length() + " b64 -> " + plain.length() + " chars");
            return plain;
        } catch (Exception e) {
            owlcat_logger.error("vault: unseal failed", e);
            return "";
        }
    }

    private static byte[] xorBytesLegacy(byte[] in, byte[] salt) {
        byte[] out = new byte[in.length];
        for (int i = 0; i < in.length; i++) {
            out[i] = (byte) (in[i] ^ XOR_KEY_LEGACY[i % XOR_KEY_LEGACY.length] ^ salt[i % salt.length]);
        }
        return out;
    }
}

/** Provider configuration (API key, base URL, enabled state, cached models). */
class owlcat_provider_config {
    public enum Protocol { OPENAI_COMPATIBLE }
    public String id = UUID.randomUUID().toString();
    public String label = "";
    public String protocol = Protocol.OPENAI_COMPATIBLE.name();
    public String base_url = "";
    public String api_key_encrypted = "";
    public Boolean enabled;
    public long created_at_ms = System.currentTimeMillis();
    public long last_verified_ms = 0L;
    public int model_count = 0;
    public List<String> cached_models = new ArrayList<>();
    public transient boolean testing = false;
    public transient String last_error = null;

    public void normalize() {
        if (id == null || id.isEmpty()) id = UUID.randomUUID().toString();
        if (label == null) label = "";
        if (protocol == null || protocol.isEmpty()) protocol = Protocol.OPENAI_COMPATIBLE.name();
        if (base_url == null) base_url = "";
        if (api_key_encrypted == null) api_key_encrypted = "";
        if (cached_models == null) cached_models = new ArrayList<>();
        if (created_at_ms <= 0L) created_at_ms = System.currentTimeMillis();
        if (model_count < 0) model_count = 0;
    }

    public boolean is_enabled() { return enabled == null || enabled; }
    public boolean has_key() { return api_key_encrypted != null && !api_key_encrypted.isEmpty(); }
    public String get_api_key() {
        if (!has_key()) return "";
        return owlcat_key_vault.unseal(api_key_encrypted);
    }
    public void set_api_key(String plain) {
        if (plain == null || plain.trim().isEmpty()) {
            api_key_encrypted = "";
        } else {
            api_key_encrypted = owlcat_key_vault.seal(plain.trim());
        }
    }
    public String key_preview() {
        if (!has_key()) return "no key";
        String plain = get_api_key();
        if (plain.length() <= 4) return "....";
        return "...." + plain.substring(plain.length() - 4);
    }
    public static owlcat_provider_config preset(String label, String baseUrl) {
        owlcat_provider_config c = new owlcat_provider_config();
        c.label = label;
        c.base_url = baseUrl;
        return c;
    }
}

/** Persisted provider store: load/save/upsert/delete providers from owlcat_providers.json. */
final class owlcat_provider_store {
    private static final String FILE_NAME = owlcat_constants.PROVIDERS_FILE_NAME;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<owlcat_provider_config> providers = new CopyOnWriteArrayList<>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private owlcat_provider_store() { throw new AssertionError("no instances"); }

    public static File file() {
        File dir = new File(local_storage.get_default_path() + File.separator + owlcat_constants.ENV_HARNESS_DIR);
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, FILE_NAME);
    }

    public static synchronized void load() {
        owlcat_logger.debug("provider_store: load() start");
        File f = file();
        providers.clear();
        if (f.isFile()) {
            if (f.length() > 2_000_000) {
                owlcat_logger.warn("provider_store: file too large (" + f.length() + " bytes) - ignoring");
            } else {
                try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                    List<owlcat_provider_config> loaded = GSON.fromJson(r, new TypeToken<List<owlcat_provider_config>>() {}.getType());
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
        owlcat_logger.info("provider_store: providers ready: " + providers.size());
    }

    private static final int MAX_PROVIDERS = owlcat_constants.MAX_PROVIDERS;
    private static final int MAX_CACHED_MODELS = owlcat_constants.MAX_CACHED_MODELS;
    private static final int MAX_MODEL_ID_LEN = owlcat_constants.MAX_MODEL_ID_LEN;

    private static void seedDefaults() {
        try {
            owlcat_provider_config g = owlcat_provider_config.preset("Groq", "https://api.groq.com/openai/v1");
            g.normalize(); providers.add(g);
            owlcat_provider_config o = owlcat_provider_config.preset("OpenRouter", "https://openrouter.ai/api/v1");
            o.normalize(); providers.add(o);
            owlcat_provider_config d = owlcat_provider_config.preset("DeepSeek", "https://api.deepseek.com/v1");
            d.normalize(); providers.add(d);
            owlcat_provider_config gm = owlcat_provider_config.preset("Gemini", "https://generativelanguage.googleapis.com/v1beta");
            gm.normalize(); providers.add(gm);
            if (!providers.isEmpty()) save();
        } catch (Exception ignored) {}
    }

    public static synchronized boolean save() {
        try {
            File f = file();
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            File tmp = new File(parent, FILE_NAME + ".tmp");
            try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                List<owlcat_provider_config> snap = new ArrayList<>();
                for (owlcat_provider_config c : providers) {
                    owlcat_provider_config copy = GSON.fromJson(GSON.toJson(c), owlcat_provider_config.class);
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
            owlcat_logger.debug("provider_store: saved " + providers.size() + " providers -> " + f.getAbsolutePath());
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
        if (r != null && !listeners.contains(r)) listeners.add(r);
    }
    public static void removeListener(Runnable r) { listeners.remove(r); }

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
        c.normalize();
        sanitizeProvider(c);
        if (!isValidUrl(c.base_url)) {
            owlcat_logger.warn("provider_store: upsert rejected invalid url: " + c.base_url);
            return;
        }
        if (c.label == null || c.label.trim().isEmpty()) c.label = hostOf(c.base_url);
        for (int i = 0; i < providers.size(); i++) {
            if (c.id.equals(providers.get(i).id)) {
                providers.set(i, c);
                owlcat_logger.info("provider_store: upsert updated id=" + c.id + " label=" + c.label);
                save(); notifyChanged(); return;
            }
        }
        for (owlcat_provider_config ex : providers) {
            if (ex.base_url != null && ex.base_url.equalsIgnoreCase(c.base_url)) {
                c.id = ex.id;
                providers.set(providers.indexOf(ex), c);
                owlcat_logger.info("provider_store: upsert merged duplicate url " + c.base_url);
                save(); notifyChanged(); return;
            }
        }
        if (providers.size() >= MAX_PROVIDERS) {
            owlcat_logger.warn("provider_store: upsert rejected, max providers reached " + MAX_PROVIDERS);
            return;
        }
        providers.add(c);
        owlcat_logger.info("provider_store: upsert added label=" + c.label + " url=" + c.base_url);
        save(); notifyChanged();
    }
    public static synchronized void delete(String id) {
        if (id == null) return;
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
        int imported = 0;
        try {
            com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(json);
            if (el == null) return "Invalid JSON";
            if (el.isJsonArray()) {
                for (com.google.gson.JsonElement e : el.getAsJsonArray()) if (tryAddNative(e)) imported++;
                if (imported > 0) { save(); notifyChanged(); }
                return imported > 0 ? "Imported " + imported + " provider(s)" : "No providers found";
            }
            if (!el.isJsonObject()) return "Unrecognised shape";
            com.google.gson.JsonObject obj = el.getAsJsonObject();
            if (obj.has("providers") && obj.get("providers").isJsonArray()) {
                for (com.google.gson.JsonElement e : obj.getAsJsonArray("providers")) if (e.isJsonObject() && tryAddNative(e)) imported++;
                if (imported > 0) { save(); notifyChanged(); }
                return imported > 0 ? "Imported " + imported + " provider(s)" : "providers array empty";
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
            return true;
        } catch (Exception e) { return false; }
    }
    private static void sanitizeProvider(owlcat_provider_config c) {
        if (c == null) return;
        if (c.cached_models == null) c.cached_models = new ArrayList<>();
        if (c.cached_models.size() > MAX_CACHED_MODELS) {
            c.cached_models = new ArrayList<>(c.cached_models.subList(0, MAX_CACHED_MODELS));
            c.model_count = c.cached_models.size();
        }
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
            case "gemini": return presetGemini();
            case "together": return owlcat_provider_config.preset("Together AI", "https://api.together.xyz/v1");
            case "ollama":
            case "ollama-local": return presetOllama();
            default: return owlcat_provider_config.preset(slug, "");
        }
    }
    public static owlcat_provider_config presetOpenRouter() { return owlcat_provider_config.preset("OpenRouter", "https://openrouter.ai/api/v1"); }
    public static owlcat_provider_config presetGroq() { return owlcat_provider_config.preset("Groq", "https://api.groq.com/openai/v1"); }
    public static owlcat_provider_config presetDeepSeek() { return owlcat_provider_config.preset("DeepSeek", "https://api.deepseek.com/v1"); }
    public static owlcat_provider_config presetGemini() { return owlcat_provider_config.preset("Gemini", "https://generativelanguage.googleapis.com/v1beta"); }
    public static owlcat_provider_config presetOllama() {
        owlcat_provider_config c = owlcat_provider_config.preset("Ollama (local)", "http://127.0.0.1:11434/v1");
        c.set_api_key("ollama");
        return c;
    }
    public static owlcat_provider_config presetCustom() { return owlcat_provider_config.preset("Custom OpenAI-compatible", ""); }

}

/**
 * Agent memory manager: persistent AGENT_MEMORY.md, runtime memory, custom .md discovery.
 */
final class owlcat_memory_manager {

    public static final String MEMORY_FILE_NAME = owlcat_constants.MEMORY_FILE_NAME;
    private static final int RUNTIME_MAX_CHARS = owlcat_constants.RUNTIME_MAX_CHARS;
    private static final int INJECT_MAX_CHARS = owlcat_constants.INJECT_MAX_CHARS;
    private static final int MAX_FILE_BYTES = owlcat_constants.MAX_FILE_BYTES;

    private final File projectRoot;
    private final File runtimeFile;
    private static final java.time.format.DateTimeFormatter FMT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.US);
    private static String nowStr() { return java.time.LocalDateTime.now().format(FMT); }

    public owlcat_memory_manager(File projectRoot) {
        this.projectRoot = projectRoot != null ? projectRoot : new File(local_storage.get_default_path());
        File dir = new File(local_storage.get_default_path() + File.separator + owlcat_constants.ENV_HARNESS_DIR + File.separator + owlcat_constants.RUNTIME_MEMORY_DIR);
        if (!dir.isDirectory()) dir.mkdirs();
        this.runtimeFile = new File(dir, slug(this.projectRoot.getAbsolutePath()) + ".md");
        owlcat_logger.debug("memory: init project=" + this.projectRoot.getAbsolutePath() + " runtime=" + this.runtimeFile.getAbsolutePath() + " memoryFile=" + memoryFile().getAbsolutePath());
    }

    public File memoryFile() {
        File custom = getSavedMemoryFile(projectRoot);
        if (custom != null && custom.isFile()) return custom;
        return new File(projectRoot, MEMORY_FILE_NAME);
    }

    private static String memoryCacheKey(File projectRoot) {
        if (projectRoot == null) return "harness_memory_file_default";
        return owlcat_constants.MEMORY_CACHE_KEY_PREFIX + slug(projectRoot.getAbsolutePath());
    }
    public static File getSavedMemoryFile(File projectRoot) {
        try {
            if (spawner.main_frame.cacheManager == null) return null;
            String p = spawner.main_frame.cacheManager.read_from_cache(memoryCacheKey(projectRoot));
            if (p == null || p.trim().isEmpty()) return null;
            File f = new File(p.trim());
            if (f.isFile()) return f;
            return null;
        } catch (Exception e) { return null; }
    }
    public static void saveMemoryFile(File projectRoot, File mdFile) {
        try {
            if (spawner.main_frame.cacheManager != null && mdFile != null) {
                spawner.main_frame.cacheManager.write_to_cache(memoryCacheKey(projectRoot), mdFile.getAbsolutePath());
                owlcat_logger.info("memory: saved custom md " + mdFile.getAbsolutePath() + " for " + projectRoot.getAbsolutePath());
            }
        } catch (Exception e) { owlcat_logger.warn("memory: saveMemoryFile failed " + e.getMessage()); }
    }
    public static void clearSavedMemoryFile(File projectRoot) {
        try { if (spawner.main_frame.cacheManager != null) spawner.main_frame.cacheManager.write_to_cache(memoryCacheKey(projectRoot), ""); } catch (Exception ignored) {}
    }
    public static File discoverMdFile(File projectRoot) {
        if (projectRoot == null || !projectRoot.isDirectory()) return null;
        try {
            File saved = getSavedMemoryFile(projectRoot);
            if (saved != null) return saved;
            File def = new File(projectRoot, MEMORY_FILE_NAME);
            if (def.isFile()) return def;
            File[] level1 = projectRoot.listFiles();
            if (level1 == null) return null;
            List<File> mds = new ArrayList<>();
            for (File f : level1) {
                if (f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".md")) mds.add(f);
                else if (f.isDirectory() && !f.getName().startsWith(".") && f.getName().length() < 40) {
                    File[] sub = f.listFiles();
                    if (sub != null) for (File s : sub) if (s.isFile() && s.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".md")) mds.add(s);
                }
            }
            if (mds.isEmpty()) return null;
            for (File m : mds) if (m.getName().equalsIgnoreCase("AGENT_MEMORY.md")) return m;
            for (File m : mds) if (m.getName().equalsIgnoreCase("MEMORY.md")) return m;
            for (File m : mds) if (m.getName().equalsIgnoreCase("CLAUDE.md")) return m;
            for (File m : mds) if (m.getName().equalsIgnoreCase("README.md") && m.length() < 20000) return m;
            return mds.get(0);
        } catch (Exception e) { owlcat_logger.warn("memory: discoverMdFile failed " + e.getMessage()); return null; }
    }
    public synchronized String readPersistent() {
        File f = memoryFile();
        if (!f.isFile()) return "";
        if (f.length() > MAX_FILE_BYTES) {
            owlcat_logger.warn("memory: persistent file too large " + f.length() + " - truncating read");
        }
        try {
            String s = slurp(f);
            owlcat_logger.debug("memory: readPersistent " + s.length() + " chars");
            return s;
        } catch (IOException e) { owlcat_logger.warn("memory: readPersistent failed " + e.getMessage()); return ""; }
    }
    public synchronized String ensurePersistent(String projectName) {
        File f = memoryFile();
        if (f.isFile()) return readPersistent();
        String skeleton = "# " + sanitizeTitle(projectName) + " - Agent Memory\n\n> Living notes maintained by AI and user.\n\n## Project Overview\n\n- Root: `" + projectRoot.getName() + "`\n\n## Key Files\n\n- (agent will fill)\n\n## Conventions & Gotchas\n\n- (none recorded yet)\n\n## Session Log\n";
        writePersistent(skeleton);
        owlcat_logger.info("memory: created persistent skeleton for " + projectName);
        return skeleton;
    }
    public synchronized boolean writePersistent(String content) {
        if (content == null) content = "";
        if (content.length() > MAX_FILE_BYTES) {
            owlcat_logger.warn("memory: writePersistent truncating " + content.length() + " -> " + MAX_FILE_BYTES);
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
            owlcat_logger.info("memory: writePersistent ok " + content.length() + " chars -> " + f.getAbsolutePath());
            return true;
        } catch (IOException e) { owlcat_logger.error("memory: writePersistent failed", e); return false; }
    }
    public synchronized void appendSessionEntry(String summary) {
        if (summary == null || summary.trim().isEmpty()) return;
        String entry = "\n### " + nowStr() + "\n" + summary.trim() + "\n";
        appendFile(memoryFile(), entry);
        owlcat_logger.debug("memory: appendSessionEntry " + summary.length() + " chars");
    }
    public synchronized void recordRuntime(String prompt, String outcome) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n## ").append(nowStr()).append('\n');
        if (prompt != null) { String p = prompt.trim(); sb.append("**Prompt:** ").append(safeTrunc(p, 400)).append('\n'); }
        if (outcome != null && !outcome.trim().isEmpty()) { String o = outcome.trim(); sb.append("**Outcome:** ").append(safeTrunc(o, 1200)).append('\n'); }
        String entry = sb.toString();
        appendFile(runtimeFile, entry);
        owlcat_logger.debug("memory: recordRuntime prompt=" + (prompt==null?0:prompt.length()) + " outcome=" + (outcome==null?0:outcome.length()));
        trimRuntime();
    }
    public synchronized String readRuntimeTail() {
        if (!runtimeFile.isFile()) return "";
        try {
            String all = slurp(runtimeFile);
            if (all.length() <= INJECT_MAX_CHARS) return all;
            String tail = "...[older trimmed]\n" + safeSubstring(all, all.length() - INJECT_MAX_CHARS, all.length());
            owlcat_logger.debug("memory: readRuntimeTail total=" + all.length() + " tail=" + tail.length());
            return tail;
        } catch (IOException e) { owlcat_logger.warn("memory: readRuntimeTail failed " + e.getMessage()); return ""; }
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
                owlcat_logger.debug("memory: trimRuntime kept " + kept.length());
            }
        } catch (IOException e) { owlcat_logger.warn("memory: trimRuntime failed " + e.getMessage()); }
    }
    private static synchronized void appendFile(File f, String text) {
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            try (FileOutputStream fos = new FileOutputStream(f, true);
                 java.nio.channels.FileChannel ch = fos.getChannel();
                 java.nio.channels.FileLock lock = ch.lock()) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) { owlcat_logger.error("memory: appendFile failed " + f.getAbsolutePath(), e); }
    }
    private static String slurp(File f) throws IOException {
        if (f.length() > MAX_FILE_BYTES * 2L) owlcat_logger.warn("memory: slurp large file " + f.length());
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
        if (base.length() > 150) {
            String hash = Integer.toHexString(s.hashCode());
            base = base.substring(0, 120) + "_" + hash + "_" + base.substring(base.length() - 20);
            if (base.length() > 180) base = base.substring(0, 180);
        }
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
        if (start > 0 && Character.isLowSurrogate(s.charAt(start))) start--;
        if (end < s.length() && Character.isHighSurrogate(s.charAt(end - 1)) && Character.isLowSurrogate(s.charAt(end))) end--;
        return s.substring(start, end);
    }
}

/**
 * OwlCat Agent session: runs the agent loop (streaming chat + tool execution)
 * against a selected provider/model within a project root.
 */
final class owlcat_session {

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
    public void cancel() { cancelled.set(true); setState(State.CANCELLED); emit(AgentEvent.Type.STATUS, "Cancelled", "Stop requested..."); owlcat_logger.warn("session: cancel requested id=" + id.substring(0,8)); }
    public boolean isCancelled() { return cancelled.get(); }
    public void setPermissionAsker(owlcat_toolbox.PermissionAsker a) { toolbox.setPermissionAsker(a); }

    public String run(String userPrompt, String apiKey, String baseUrl) {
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

                AgentEvent streamEvt = new AgentEvent(AgentEvent.Type.ASSISTANT_TEXT, "Assistant", "");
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
        sb.append("- exec_shell {command, workdir?} - runs shell commands, shows output\n\n");
        sb.append("## Rules\n");
        sb.append("1. Paths relative to PROJECT ROOT. Outside requires user permission - you MUST still emit the tool call; a dialog will ask the user to Approve/Deny. Never assume permission - always try the tool.\n");
        sb.append("2. Explore BEFORE editing: read, list, search.\n");
        sb.append("3. Prefer replace_in_file for surgical edits; write_file only for new/overwrite.\n");
        sb.append("4. After .smali edits, run sanity_check.\n");
        sb.append("5. Use exec_shell to run builds, tests, git, etc.\n");
        sb.append("6. Update AGENT_MEMORY.md with key discoveries.\n");
        sb.append("7. Be concise but thorough. Support all languages.\n");
        sb.append("8. Reasoning effort is ").append(reasoningEffort).append(" - adjust depth accordingly.\n");
        sb.append("9. CRITICAL: You MUST emit a tool call for every file or shell action.\n");
        sb.append("10. Example - create file on Desktop:\n```owlcat-tool\n{\"tool\":\"exec_shell\",\"args\":{\"command\":\"echo console.log('hello') > \\\"C:\\\\Users\\\\Public\\\\Desktop\\\\example.js\\\"\"}}\n```\n");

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

    private void emit(AgentEvent.Type type, String title, String body){ AgentEvent evt=new AgentEvent(type,title,body); retain(evt); owlcat_logger.debug("session: emit " + type + " " + title); EventListener l=listener; if(l!=null) try{l.onEvent(evt);}catch(Exception e){ owlcat_logger.warn("session: onEvent threw " + e.getMessage());} }

    private AgentEvent emitRaw(AgentEvent evt){ retain(evt); owlcat_logger.debug("session: emitRaw " + evt.type + " " + evt.title); EventListener l=listener; if(l!=null) try{l.onEvent(evt);}catch(Exception e){ owlcat_logger.warn("session: onEvent threw " + e.getMessage());} return evt; }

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

    public static void submit(owlcat_session session, String prompt, String apiKey, String baseUrl) {
        ensureExecutor();
        owlcat_logger.info("hub: submit session=" + session.id.substring(0,8) + " prompt=" + (prompt==null?0:prompt.length()) + " chars");
        executor.execute(() -> {
            try { session.run(prompt, apiKey, baseUrl); } catch (Exception e) { owlcat_logger.error("hub: session run threw", e); }
        });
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

/**
 * OwlCat toolbox: file read/write/replace/delete, directory ops, search,
 * project tree, shell execution, smali sanity check. Sandboxed to project root.
 */
final class owlcat_toolbox {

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
        int[] scanned = {0};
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
        owlcat_logger.debug("toolbox: search_text needle=" + needle + " hits=" + hits.size() + " scanned=" + scanned[0]);
        if (hits.isEmpty()) return new ToolResult("search_text", "\""+needle+"\"", "no matches (scanned " + scanned[0] + " files)", true);
        StringBuilder sb=new StringBuilder(hits.size()+" match(es) (scanned "+scanned[0]+"):\n"); for(String h:hits) sb.append(h).append('\n');
        if (hits.size()>=MAX_SEARCH_HITS) sb.append("(cap reached)");
        if (scanned[0]>=MAX_SEARCH_FILES) sb.append(" (scan cap " + MAX_SEARCH_FILES + " files)");
        return new ToolResult("search_text", "\""+needle+"\"", sb.toString(), true);
    }

    private ToolResult findFiles(com.google.gson.JsonObject a) {
        String pattern = str(a, "pattern"); if (pattern==null||pattern.isEmpty()) pattern="*";
        if (pattern.length() > MAX_PATTERN_LEN) pattern = pattern.substring(0, MAX_PATTERN_LEN);
        Pattern glob = globToRegex(pattern);
        List<String> found=new ArrayList<>();
        int[] scanned = {0};
        walk(projectRoot, f->{
            if(found.size()>=MAX_SEARCH_HITS) return false;
            if(scanned[0]++ >= MAX_SEARCH_FILES) return false;
            if(f.isDirectory()) return true;
            if(isOutside(f)) return true;
            if(glob.matcher(f.getName()).matches()||glob.matcher(relPath(f)).matches()) found.add(relPath(f));
            return true;
        });
        owlcat_logger.debug("toolbox: find_files pattern=" + pattern + " found=" + found.size() + " scanned=" + scanned[0]);
        if(found.isEmpty()) return new ToolResult("find_files", pattern, "no files matched (scanned " + scanned[0] + ")", true);
        StringBuilder sb=new StringBuilder(found.size()+" file(s):\n"); for(String s:found) sb.append(s).append('\n');
        if (scanned[0] >= MAX_SEARCH_FILES) sb.append("(scan cap)");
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

    private ToolResult sanityCheck(com.google.gson.JsonObject a) throws IOException {
        String rel = str(a, "path");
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