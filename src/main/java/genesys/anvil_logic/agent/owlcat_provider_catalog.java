package genesys.anvil_logic.agent;

import genesys.memory.local_storage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Locale;

/**
 * Single source of truth for built-in AI provider presets.
 *
 * <p>OwlCat chat, AI API settings, OwlCat Video and every other AI feature read
 * this list so the same providers appear in every picker. Entries with an empty
 * base URL (TokenRaa, Custom) are selectable in the Add Provider dialog but are
 * never seeded automatically because the user has to supply the endpoint.</p>
 */
public final class owlcat_provider_catalog {

    private owlcat_provider_catalog() { throw new AssertionError("no instances"); }

    /** Bumped when new built-in providers are added; triggers a one-time migration. */
    public static final int VERSION = 2;

    /**
     * Preset rows: {display label, base URL, short note}.
     * Empty URL means "user supplies the endpoint".
     */
    public static final String[][] PRESETS = {
            {"Groq", "https://api.groq.com/openai/v1", "OpenAI-compatible"},
            {"OpenRouter", "https://openrouter.ai/api/v1", "OpenAI-compatible"},
            {"DeepSeek", "https://api.deepseek.com/v1", "OpenAI-compatible"},
            {"Google Gemini", "https://generativelanguage.googleapis.com/v1beta", "Native Gemini API"},
            {"NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "OpenAI-compatible"},
            {"AgentRouter", "https://agentrouter.org/v1", "OpenAI-compatible"},
            {"TokenRaa", "", "Paste the TokenRaa endpoint"},
            {"FreeLLMAPI", "http://localhost:3001/v1", "Local FreeLLMAPI router"},
            {"Together AI", "https://api.together.xyz/v1", "OpenAI-compatible"},
            {"Ollama (local)", "http://127.0.0.1:11434/v1", "Local models"},
            {"Custom", "", "Any OpenAI-compatible endpoint"}
    };

    public static String labelAt(int index) {
        return index >= 0 && index < PRESETS.length ? PRESETS[index][0] : "";
    }

    public static String urlAt(int index) {
        return index >= 0 && index < PRESETS.length ? PRESETS[index][1] : "";
    }

    public static String noteAt(int index) {
        return index >= 0 && index < PRESETS.length ? PRESETS[index][2] : "";
    }

    /** Base URL for a preset label, or null when the label is not a preset. */
    public static String urlForLabel(String label) {
        if (label == null) return null;
        for (String[] row : PRESETS) {
            if (row[0].equalsIgnoreCase(label.trim())) return row[1];
        }
        return null;
    }

    public static boolean isPresetLabel(String label) {
        return urlForLabel(label) != null;
    }

    /** True when the given list already contains the preset URL. */
    public static boolean hasUrl(Collection<String> urls, String url) {
        if (url == null || url.trim().isEmpty()) return true;
        String norm = normalize(url);
        if (urls != null) {
            for (String u : urls) {
                if (u != null && normalize(u).equals(norm)) return true;
            }
        }
        return false;
    }

    /** Normalizes a base URL for duplicate detection (case, whitespace, trailing slashes). */
    public static String normalize(String url) {
        if (url == null) return "";
        return url.trim().replaceAll("/+$", "").toLowerCase(Locale.ROOT);
    }

    private static File markerFile() {
        return new File(local_storage.get_owlcat_dir(), "provider_catalog_version.dat");
    }

    /** One-time migration check; a deleted provider is never re-added by force. */
    public static synchronized boolean needsMigration() {
        try {
            File f = markerFile();
            if (!f.isFile()) return true;
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            return Integer.parseInt(s) < VERSION;
        } catch (Exception e) {
            return true;
        }
    }

    public static synchronized void markMigrated() {
        try {
            Files.writeString(markerFile().toPath(), Integer.toString(VERSION), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }
}
