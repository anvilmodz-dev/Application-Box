package genesys.anvil_logic.modules.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class harness_provider_config {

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

    public boolean is_enabled() {
        return enabled == null || enabled;
    }

    public boolean has_key() {
        return api_key_encrypted != null && !api_key_encrypted.isEmpty();
    }

    public String get_api_key() {
        if (!has_key()) return "";
        return harness_key_vault.unseal(api_key_encrypted);
    }

    public void set_api_key(String plain) {
        if (plain == null || plain.trim().isEmpty()) {
            api_key_encrypted = "";
        } else {
            api_key_encrypted = harness_key_vault.seal(plain.trim());
        }
    }

    public String key_preview() {
        if (!has_key()) return "no key";
        String plain = get_api_key();
        if (plain.length() <= 4) return "....";
        return "...." + plain.substring(plain.length() - 4);
    }

    public static harness_provider_config preset(String label, String baseUrl) {
        harness_provider_config c = new harness_provider_config();
        c.label = label;
        c.base_url = baseUrl;
        return c;
    }
}
