package genesys.anvil_logic.modules.harness.owlcat_video_harness;

import genesys.anvil_logic.modules.harness.harness_key_vault;
import genesys.anvil_logic.modules.harness.harness_provider_config;
import genesys.anvil_logic.modules.harness.harness_provider_store;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Video provider presets and helpers.
 * Reuses harness vault/store for key sealing so we don't duplicate encryption.
 * Adds video-specific gateways (Fal, Runway, Kling, Google, Pixabay etc.) on top
 * of the existing OpenRouter/Groq providers.
 */
public final class owlcat_video_config {

    public static final class VideoProvider {
        public final String id;
        public final String label;
        public final String baseUrl;
        public final String envVar;
        public final String description;
        public final boolean isStockFree;
        public final String websiteUrl;
        public VideoProvider(String id, String label, String baseUrl, String envVar, String description, boolean stockFree, String websiteUrl) {
            this.id = id; this.label = label; this.baseUrl = baseUrl; this.envVar = envVar; this.description = description; this.isStockFree = stockFree; this.websiteUrl = websiteUrl;
        }
    }

    public static final List<VideoProvider> CATALOG = new ArrayList<>();
    static {
        CATALOG.add(new VideoProvider("fal", "Fal.ai", "https://api.fal.ai", "FAL_KEY", "FLUX images + Kling/Veo/Seedance video via fal.ai", false, "https://fal.ai/dashboard/keys"));
        CATALOG.add(new VideoProvider("google", "Google AI", "https://generativelanguage.googleapis.com", "GOOGLE_API_KEY", "Imagen 4 + Veo 3.1 + Gemini TTS (700+ voices)", false, "https://aistudio.google.com/apikey"));
        CATALOG.add(new VideoProvider("openai", "OpenAI", "https://api.openai.com/v1", "OPENAI_API_KEY", "GPT Image + TTS", false, "https://platform.openai.com/api-keys"));
        CATALOG.add(new VideoProvider("runway", "Runway", "https://api.runwayml.com", "RUNWAY_API_KEY", "Gen-4 Turbo / Seedance 2.5 via Runway", false, "https://dev.runwayml.com/"));
        CATALOG.add(new VideoProvider("kling_official", "Kling Official", "https://api-singapore.klingai.com", "KLING_API_KEY", "Kling direct: video+image+avatar", false, "https://app.klingai.com/global/dev/api-key"));
        CATALOG.add(new VideoProvider("minimax", "MiniMax", "https://api.minimax.chat/v1", "MINIMAX_API_KEY", "Hailuo H3 video + image", false, "https://platform.minimax.io/user-center/basic-information/interface-key"));
        CATALOG.add(new VideoProvider("replicate", "Replicate", "https://api.replicate.com", "REPLICATE_API_TOKEN", "Seedance + WAN hosted", false, "https://replicate.com/account/api-tokens"));
        CATALOG.add(new VideoProvider("elevenlabs", "ElevenLabs", "https://api.elevenlabs.io", "ELEVENLABS_API_KEY", "Premium TTS + music", false, "https://elevenlabs.io/app/settings/api-keys"));
        CATALOG.add(new VideoProvider("suno", "Suno", "https://api.sunoaiapi.com", "SUNO_API_KEY", "Full songs + instrumentals", false, "https://sunoapi.org/"));
        CATALOG.add(new VideoProvider("pexels", "Pexels (free)", "https://api.pexels.com", "PEXELS_API_KEY", "Free stock footage + images (no cost)", true, "https://www.pexels.com/api/"));
        CATALOG.add(new VideoProvider("pixabay", "Pixabay (free)", "https://pixabay.com/api", "PIXABAY_API_KEY", "Free stock (5M+ assets)", true, "https://pixabay.com/api/docs/"));
        CATALOG.add(new VideoProvider("higgsfield", "Higgsfield", "https://api.higgsfield.ai", "HIGGSFIELD_API_KEY", "Multi-model (Kling/Veo/Sora) + Soul ID", false, "https://cloud.higgsfield.ai/api-keys"));
        CATALOG.add(new VideoProvider("heygen", "HeyGen", "https://api.heygen.com", "HEYGEN_API_KEY", "Avatar + multi-model gateway", false, "https://app.heygen.com/settings/api"));
        CATALOG.add(new VideoProvider("ark", "Volcengine Ark", "https://ark.cn-beijing.volces.com/api/v3", "ARK_API_KEY", "Seedance 2.5 direct", false, "https://console.volcengine.com/ark/region:ark+open/apiKey"));
    }

    private owlcat_video_config() { throw new AssertionError("no instances"); }

    public static VideoProvider byId(String id) {
        if (id == null) return null;
        for (VideoProvider v : CATALOG) if (v.id.equalsIgnoreCase(id)) return v;
        return null;
    }

    public static boolean hasKey(VideoProvider vp) {
        if (vp == null) return false;
        if (owlcat_video_key_store.hasAny(vp.id)) return true;
        // legacy single-key fallback via harness store
        String envVal = System.getenv(vp.envVar);
        if (envVal != null && !envVal.trim().isEmpty()) return true;
        for (harness_provider_config c : harness_provider_store.all()) {
            if (c.label != null && c.label.toLowerCase().contains(vp.label.toLowerCase())) {
                if (c.has_key()) return true;
            }
            if (c.base_url != null && vp.baseUrl != null && c.base_url.contains(vp.baseUrl)) {
                if (c.has_key()) return true;
            }
        }
        return false;
    }

    public static String getKey(VideoProvider vp) {
        if (vp == null) return "";
        String ks = owlcat_video_key_store.peekFirstKey(vp.id);
        if (ks != null && !ks.isEmpty()) return ks;
        String envVal = System.getenv(vp.envVar);
        if (envVal != null && !envVal.trim().isEmpty()) return envVal.trim().split(",")[0].trim();
        for (harness_provider_config c : harness_provider_store.all()) {
            if (c.label != null && c.label.toLowerCase().contains(vp.label.toLowerCase())) {
                String k = c.get_api_key();
                if (k != null && !k.isEmpty()) return k;
            }
        }
        return "";
    }

    public static List<String> getKeys(VideoProvider vp) {
        if (vp == null) return new ArrayList<>();
        List<String> dec = owlcat_video_key_store.getDecryptedKeys(vp.id);
        if (!dec.isEmpty()) return dec;
        String single = getKey(vp);
        if (single != null && !single.isEmpty()) {
            List<String> l = new ArrayList<>(); l.add(single); return l;
        }
        return new ArrayList<>();
    }

    public static int getKeyCount(VideoProvider vp) {
        if (vp == null) return 0;
        int c = owlcat_video_key_store.count(vp.id);
        if (c > 0) return c;
        // env or legacy counts as 1 if present
        return hasKey(vp) ? 1 : 0;
    }

    public static void setKey(VideoProvider vp, String plainKey) {
        if (vp == null) return;
        String key = plainKey == null ? "" : plainKey.trim();
        owlcat_video_key_store.setSingleKey(vp.id, key);
        // also mirror to legacy harness store for backwards compat (single)
        harness_provider_config existing = null;
        for (harness_provider_config c : harness_provider_store.all()) {
            if (c.label != null && c.label.equalsIgnoreCase(vp.label)) { existing = c; break; }
            if (c.base_url != null && vp.baseUrl != null && c.base_url.equalsIgnoreCase(vp.baseUrl)) { existing = c; break; }
        }
        if (key.isEmpty()) {
            if (existing != null) { existing.api_key_encrypted = ""; harness_provider_store.upsert(existing); }
        } else {
            if (existing == null) {
                harness_provider_config cfg = harness_provider_config.preset(vp.label, vp.baseUrl);
                cfg.set_api_key(key); harness_provider_store.upsert(cfg);
            } else { existing.set_api_key(key); harness_provider_store.upsert(existing); }
        }
        owlcat_video_logger.info("config: setKey " + vp.id + " keySet=" + !key.isEmpty());
    }

    public static void addKey(VideoProvider vp, String plainKey) {
        if (vp == null || plainKey == null || plainKey.trim().isEmpty()) return;
        owlcat_video_key_store.addKey(vp.id, plainKey.trim());
        owlcat_video_logger.info("config: addKey " + vp.id + " total=" + getKeyCount(vp));
    }

    public static boolean removeKey(VideoProvider vp, int idx) {
        if (vp == null) return false;
        boolean ok = owlcat_video_key_store.removeKey(vp.id, idx);
        owlcat_video_logger.info("config: removeKey " + vp.id + " idx=" + idx + " ok=" + ok);
        return ok;
    }

    public static void openWebsite(VideoProvider vp) {
        if (vp == null || vp.websiteUrl == null || vp.websiteUrl.isEmpty()) return;
        try {
            String url = vp.websiteUrl;
            owlcat_video_logger.info("config: open website " + vp.id + " -> " + url);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new java.net.URI(url));
            } else {
                // fallback: try cmd start
                String os = System.getProperty("os.name").toLowerCase();
                if (os.contains("win")) new ProcessBuilder("cmd", "/c", "start", "", url).start();
                else if (os.contains("mac")) new ProcessBuilder("open", url).start();
                else new ProcessBuilder("xdg-open", url).start();
            }
        } catch (Exception e) {
            owlcat_video_logger.error("config: open website failed " + e.getMessage(), e);
        }
    }

    public static int configuredCount() {
        int c = 0;
        for (VideoProvider vp : CATALOG) if (hasKey(vp)) c++;
        return c;
    }

    public static int totalKeyCount() {
        int t = 0;
        for (VideoProvider vp : CATALOG) t += getKeyCount(vp);
        return t;
    }

    public static List<VideoProvider> configured() {
        List<VideoProvider> out = new ArrayList<>();
        for (VideoProvider vp : CATALOG) if (hasKey(vp)) out.add(vp);
        return out;
    }

    public static List<VideoProvider> freeStock() {
        List<VideoProvider> out = new ArrayList<>();
        for (VideoProvider vp : CATALOG) if (vp.isStockFree) out.add(vp);
        return out;
    }
}
