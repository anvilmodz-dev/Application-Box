package genesys.anvil_logic.modules.modding.apktool;

import genesys.anvil_logic.modules.harness.harness_api_client;
import genesys.anvil_logic.modules.harness.harness_provider_config;
import genesys.anvil_logic.modules.harness.harness_provider_store;

import static genesys.anvil_logic.modules.modding.ai_use_case_prompt_headers.*;


public class ai_helpers {

    public static String analyze_apk_package(String package_name, String version, String scan_summary) {
        if (package_name == null || package_name.isEmpty()) return null;
        String prompt = "Package: " + package_name + "\nVersion: " + (version != null ? version : "unknown") + "\n\nSauron Scan Results:\n" + (scan_summary != null ? scan_summary : "No scan data") + "\n\nProvide full app details: latest version, creator, release date, download count, similar apps, plus reverse engineering analysis, known mods, il2cpp analysis (if Unity game), protections, and deep modding approach. Go as deep as possible with real method names, offsets, and patterns.";
        return callWithGuide(prompt, APK_ANALYSIS_PROMPT, 0.3);
    }
    public static String solve_apk_error(String error_log) {
        if (error_log == null || error_log.isEmpty()) return null;
        String prompt = "APKTool Error:\n" + error_log + "\n\nProvide the fix/solution.";
        return callWithGuide(prompt, APK_ERROR_SOLUTIONS_PROMPT, 0.2);
    }
    public static String get_mod_links(String package_name) {
        if (package_name == null || package_name.isEmpty()) return null;
        String prompt = "Find modded APK sources for: " + package_name + "\nReturn 5-10 real, working mod links with source name, URL, and what the mod offers.";
        return callWithGuide(prompt, MOD_LINKS_PROMPT, 0.2);
    }

    private static String callWithGuide(String prompt, String guide, double temp) {
        try {
            harness_provider_store.load();
            harness_provider_config chosen = null;
            String model = null;
            for (harness_provider_config p : harness_provider_store.enabled()) {
                if (p.cached_models != null && !p.cached_models.isEmpty() && p.has_key()) { chosen = p; model = p.cached_models.get(0); break; }
            }
            if (chosen == null) {
                for (harness_provider_config p : harness_provider_store.all()) if (p.has_key()) { chosen = p; model = p.cached_models!=null&&!p.cached_models.isEmpty()?p.cached_models.get(0):"openai/gpt-oss-120b"; break; }
            }
            if (chosen == null || model == null) return null;
            java.util.List<harness_api_client.Msg> msgs = new java.util.ArrayList<>();
            msgs.add(new harness_api_client.Msg("system", guide));
            msgs.add(new harness_api_client.Msg("user", prompt));
            java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
            return harness_api_client.streamChat(chosen, model, msgs, temp, 4096, cancel, null);
        } catch (Exception e) { return null; }
    }

}
