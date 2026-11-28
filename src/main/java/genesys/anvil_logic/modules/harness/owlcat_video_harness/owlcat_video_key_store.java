package genesys.anvil_logic.modules.harness.owlcat_video_harness;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import genesys.anvil_logic.modules.harness.harness_key_vault;
import genesys.memory.local_storage;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Multi-key store for OwlCat Video providers.
 * Each provider id maps to a list of encrypted keys (vault-sealed).
 * File: ApkBox_Environment/harness/owlcat_video_keys.json
 * Supports rotation on 429: bridge iterates list.
 * Migration: on first load, imports any legacy single-key entries from harness_provider_store.
 */
public final class owlcat_video_key_store {

    private static final String FILE_NAME = "owlcat_video_keys.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<String, List<String>> store = new ConcurrentHashMap<>();
    private static volatile boolean loaded = false;
    private static final Object LOCK = new Object();
    // round-robin index per provider for rotation
    private static final Map<String, Integer> nextIndex = new ConcurrentHashMap<>();

    private owlcat_video_key_store() { throw new AssertionError("no instances"); }

    private static File file() {
        File dir = new File(local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "harness");
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, FILE_NAME);
    }

    public static void load() {
        synchronized (LOCK) {
            if (loaded) return;
            File f = file();
            store.clear();
            if (f.isFile() && f.length() > 0 && f.length() < 2_000_000) {
                try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                    Map<String, List<String>> raw = GSON.fromJson(r, new TypeToken<Map<String, List<String>>>(){}.getType());
                    if (raw != null) {
                        for (Map.Entry<String, List<String>> e : raw.entrySet()) {
                            String pid = e.getKey();
                            if (pid == null) continue;
                            pid = pid.toLowerCase(Locale.ROOT).trim();
                            List<String> v = e.getValue();
                            if (v == null) continue;
                            List<String> cleaned = new ArrayList<>();
                            for (String enc : v) if (enc != null && !enc.trim().isEmpty()) cleaned.add(enc.trim());
                            if (!cleaned.isEmpty()) store.put(pid, new ArrayList<>(cleaned));
                        }
                    }
                    owlcat_video_logger.info("key_store: loaded " + store.size() + " providers from " + f.getAbsolutePath());
                } catch (Exception ex) {
                    owlcat_video_logger.error("key_store: load failed " + ex.getMessage(), ex);
                }
            }
            if (store.isEmpty()) migrateFromLegacy();
            loaded = true;
        }
    }

    private static void migrateFromLegacy() {
        try {
            // try to import single keys already in harness_provider_store (created by old config)
            for (owlcat_video_config.VideoProvider vp : owlcat_video_config.CATALOG) {
                String single = null;
                // peek harness store without creating new entry
                for (genesys.anvil_logic.modules.harness.harness_provider_config c : genesys.anvil_logic.modules.harness.harness_provider_store.all()) {
                    if (c.label != null && c.label.equalsIgnoreCase(vp.label)) {
                        String k = c.get_api_key();
                        if (k != null && !k.isEmpty()) { single = k; break; }
                    }
                }
                if (single != null && !single.isEmpty()) {
                    List<String> list = new ArrayList<>();
                    list.add(harness_key_vault.seal(single));
                    store.put(vp.id.toLowerCase(Locale.ROOT), list);
                    owlcat_video_logger.info("key_store: migrated legacy key for " + vp.id);
                }
            }
            if (!store.isEmpty()) saveLocked();
        } catch (Exception e) {
            owlcat_video_logger.warn("key_store: migrate failed " + e.getMessage());
        }
    }

    private static void saveLocked() {
        try {
            File f = file();
            File tmp = new File(f.getParentFile(), FILE_NAME + ".tmp");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                GSON.toJson(store, w);
            }
            try {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException am) {
                java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            owlcat_video_logger.debug("key_store: saved " + store.size() + " providers");
        } catch (Exception e) {
            owlcat_video_logger.error("key_store: save failed " + e.getMessage(), e);
        }
    }

    public static List<String> getEncryptedKeys(String providerId) {
        if (providerId == null) return Collections.emptyList();
        load();
        List<String> v = store.get(providerId.toLowerCase(Locale.ROOT));
        return v == null ? Collections.emptyList() : new ArrayList<>(v);
    }

    public static List<String> getDecryptedKeys(String providerId) {
        List<String> enc = getEncryptedKeys(providerId);
        List<String> out = new ArrayList<>();
        for (String e : enc) {
            String plain = harness_key_vault.unseal(e);
            if (plain != null && !plain.isEmpty()) out.add(plain);
        }
        return out;
    }

    public static int count(String providerId) {
        return getEncryptedKeys(providerId).size();
    }

    public static boolean hasAny(String providerId) {
        if (providerId == null) return false;
        // env var counts as one
        owlcat_video_config.VideoProvider vp = owlcat_video_config.byId(providerId);
        if (vp != null) {
            String env = System.getenv(vp.envVar);
            if (env != null && !env.trim().isEmpty()) return true;
        }
        return count(providerId) > 0;
    }

    public static void addKey(String providerId, String plainKey) {
        if (providerId == null || plainKey == null || plainKey.trim().isEmpty()) return;
        load();
        synchronized (LOCK) {
            String pid = providerId.toLowerCase(Locale.ROOT);
            List<String> list = store.computeIfAbsent(pid, k -> new ArrayList<>());
            String enc = harness_key_vault.seal(plainKey.trim());
            // avoid duplicate plain
            for (String e : list) if (plainKey.trim().equals(harness_key_vault.unseal(e))) {
                owlcat_video_logger.warn("key_store: duplicate key ignored for " + pid);
                return;
            }
            if (list.size() >= 12) {
                owlcat_video_logger.warn("key_store: max 12 keys for " + pid + " reached");
                return;
            }
            list.add(enc);
            saveLocked();
            owlcat_video_logger.info("key_store: added key for " + pid + " total=" + list.size());
        }
    }

    public static boolean removeKey(String providerId, int index) {
        if (providerId == null) return false;
        load();
        synchronized (LOCK) {
            String pid = providerId.toLowerCase(Locale.ROOT);
            List<String> list = store.get(pid);
            if (list == null || index < 0 || index >= list.size()) return false;
            list.remove(index);
            if (list.isEmpty()) store.remove(pid);
            else nextIndex.put(pid, 0);
            saveLocked();
            owlcat_video_logger.info("key_store: removed key idx=" + index + " for " + pid + " remaining=" + (list==null?0:list.size()));
            return true;
        }
    }

    public static void setSingleKey(String providerId, String plainKey) {
        if (providerId == null) return;
        load();
        synchronized (LOCK) {
            String pid = providerId.toLowerCase(Locale.ROOT);
            if (plainKey == null || plainKey.trim().isEmpty()) {
                store.remove(pid);
                nextIndex.remove(pid);
                saveLocked();
                owlcat_video_logger.info("key_store: cleared keys for " + pid);
                return;
            }
            List<String> list = new ArrayList<>();
            list.add(harness_key_vault.seal(plainKey.trim()));
            store.put(pid, list);
            nextIndex.put(pid, 0);
            saveLocked();
            owlcat_video_logger.info("key_store: set single key for " + pid);
        }
    }

    public static void setKeys(String providerId, List<String> plainKeys) {
        if (providerId == null) return;
        load();
        synchronized (LOCK) {
            String pid = providerId.toLowerCase(Locale.ROOT);
            List<String> enc = new ArrayList<>();
            if (plainKeys != null) for (String k : plainKeys) if (k != null && !k.trim().isEmpty()) enc.add(harness_key_vault.seal(k.trim()));
            if (enc.isEmpty()) store.remove(pid);
            else {
                if (enc.size() > 12) enc = enc.subList(0, 12);
                store.put(pid, enc);
            }
            nextIndex.put(pid, 0);
            saveLocked();
            owlcat_video_logger.info("key_store: set " + enc.size() + " keys for " + pid);
        }
    }

    public static String nextKey(String providerId) {
        if (providerId == null) return "";
        // env var has priority for first call, but rotation prefers stored list
        List<String> dec = getDecryptedKeys(providerId);
        if (dec.isEmpty()) {
            owlcat_video_config.VideoProvider vp = owlcat_video_config.byId(providerId);
            if (vp != null) {
                String env = System.getenv(vp.envVar);
                if (env != null && !env.trim().isEmpty()) return env.trim().split(",")[0].trim();
            }
            return "";
        }
        if (dec.size() == 1) return dec.get(0);
        String pid = providerId.toLowerCase(Locale.ROOT);
        int idx = nextIndex.getOrDefault(pid, 0) % dec.size();
        nextIndex.put(pid, (idx + 1) % dec.size());
        String k = dec.get(idx);
        owlcat_video_logger.debug("key_store: nextKey " + pid + " idx=" + idx + "/" + dec.size());
        return k;
    }

    public static String peekFirstKey(String providerId) {
        List<String> dec = getDecryptedKeys(providerId);
        if (!dec.isEmpty()) return dec.get(0);
        owlcat_video_config.VideoProvider vp = owlcat_video_config.byId(providerId);
        if (vp != null) {
            String env = System.getenv(vp.envVar);
            if (env != null && !env.trim().isEmpty()) return env.trim().split(",")[0].trim();
        }
        return "";
    }

    public static Map<String, Integer> allCounts() {
        load();
        Map<String, Integer> m = new LinkedHashMap<>();
        for (owlcat_video_config.VideoProvider vp : owlcat_video_config.CATALOG) m.put(vp.id, count(vp.id) + (System.getenv(vp.envVar)!=null && !System.getenv(vp.envVar).trim().isEmpty()?1:0));
        return m;
    }
}
