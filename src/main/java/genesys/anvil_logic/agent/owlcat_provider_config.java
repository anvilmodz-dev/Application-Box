package genesys.anvil_logic.agent;

import spawner.main_frame;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One AI provider (label, base URL, encrypted API key, enabled flag, cached models).
 *
 * <p>The sealed key is persisted twice: inside {@code owlcat_providers.json} and as
 * an entry in the shared application cache ({@code anvil_memory_cache.dat}). Every
 * reader therefore sees the same key, including views that were already open.</p>
 */
public class owlcat_provider_config {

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

    public boolean has_key() {
        return api_key_encrypted != null && !api_key_encrypted.isEmpty() || has_cached_key();
    }

    public String get_api_key() {
        if (api_key_encrypted != null && !api_key_encrypted.isEmpty()) {
            String plain = owlcat_key_vault.unseal(api_key_encrypted);
            if (plain != null && !plain.isEmpty()) return plain;
            // Value readable only through the legacy root-level vault key.
            owlcat_logger.warn("provider: stored key for " + label + " could not be decrypted - checking cache mirror");
        }
        String mirrored = cached_key_blob();
        if (mirrored != null && !mirrored.isEmpty()) {
            String plain = owlcat_key_vault.unseal(mirrored);
            if (plain != null && !plain.isEmpty()) {
                // Keep the record in step so the next save writes the current vault key.
                api_key_encrypted = mirrored;
                return plain;
            }
        }
        return "";
    }

    public void set_api_key(String plain) {
        if (plain == null || plain.trim().isEmpty()) {
            api_key_encrypted = "";
            write_cached_key("");
        } else {
            api_key_encrypted = owlcat_key_vault.seal(plain.trim());
            write_cached_key(api_key_encrypted);
        }
    }

    public String key_preview() {
        if (!has_key()) return "no key";
        String plain = get_api_key();
        if (plain.isEmpty()) return "key unreadable";
        if (plain.length() <= 4) return "....";
        return "...." + plain.substring(plain.length() - 4);
    }

    // ---- shared-cache mirror ----

    private String cache_key() { return owlcat_constants.CACHE_KEY_PREFIX + id; }

    private String cached_key_blob() {
        try {
            if (main_frame.cacheManager == null) return null;
            return main_frame.cacheManager.read_from_cache(cache_key());
        } catch (Exception e) {
            return null;
        }
    }

    private boolean has_cached_key() {
        String blob = cached_key_blob();
        return blob != null && !blob.isEmpty();
    }

    private void write_cached_key(String blob) {
        try {
            if (main_frame.cacheManager == null) return;
            main_frame.cacheManager.write_to_cache(cache_key(), blob == null ? "" : blob);
        } catch (Exception e) {
            owlcat_logger.warn("provider: cache mirror write failed for " + label + " - " + e.getMessage());
        }
    }

    public static owlcat_provider_config preset(String label, String baseUrl) {
        owlcat_provider_config c = new owlcat_provider_config();
        c.label = label;
        c.base_url = baseUrl;
        return c;
    }
}
