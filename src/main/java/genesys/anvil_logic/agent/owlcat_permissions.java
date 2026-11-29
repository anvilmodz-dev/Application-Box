package genesys.anvil_logic.agent;

import spawner.main_frame;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Outside-project permission state for the OwlCat agent.
 *
 * <p>Paths the user allowed with "allow always" and the master "ask first"
 * switch are stored in the shared application cache, so the decision survives a
 * restart and is visible in the permissions settings dialog.</p>
 */
public final class owlcat_permissions {

    private static final Set<String> allowed = new LinkedHashSet<>();
    private static volatile boolean loaded;

    private owlcat_permissions() { throw new AssertionError("no instances"); }

    private static synchronized void load() {
        if (loaded) return;
        allowed.clear();
        try {
            if (main_frame.cacheManager != null) {
                String raw = main_frame.cacheManager.read_from_cache(owlcat_constants.CACHE_OWLCAT_ALLOWED_PATHS);
                if (raw != null) {
                    for (String line : raw.split("\n")) {
                        String p = line.trim();
                        if (!p.isEmpty()) allowed.add(p);
                    }
                }
            }
        } catch (Exception e) {
            owlcat_logger.warn("permissions: could not read allow list - " + e.getMessage());
        }
        loaded = true;
    }

    private static synchronized void save() {
        try {
            if (main_frame.cacheManager != null) {
                main_frame.cacheManager.write_to_cache(owlcat_constants.CACHE_OWLCAT_ALLOWED_PATHS, String.join("\n", allowed));
            }
        } catch (Exception e) {
            owlcat_logger.warn("permissions: could not save allow list - " + e.getMessage());
        }
    }

    /** When false, every outside-project operation is allowed without a prompt. */
    public static boolean askEnabled() {
        try {
            if (main_frame.cacheManager == null) return true;
            String v = main_frame.cacheManager.read_from_cache(owlcat_constants.CACHE_OWLCAT_ASK_OUTSIDE);
            return v == null || !"false".equalsIgnoreCase(v.trim());
        } catch (Exception e) {
            return true;
        }
    }

    public static void setAskEnabled(boolean ask) {
        try {
            if (main_frame.cacheManager != null) {
                main_frame.cacheManager.write_to_cache(owlcat_constants.CACHE_OWLCAT_ASK_OUTSIDE, String.valueOf(ask));
            }
            owlcat_logger.info("permissions: outside-project prompt " + (ask ? "enabled" : "disabled"));
        } catch (Exception e) {
            owlcat_logger.warn("permissions: could not save ask flag - " + e.getMessage());
        }
    }

    public static List<String> allowedPaths() {
        load();
        return new ArrayList<>(allowed);
    }

    public static boolean isAllowed(String path) {
        if (path == null) return false;
        load();
        return allowed.contains(path);
    }

    public static void allow(String path) {
        if (path == null || path.trim().isEmpty()) return;
        load();
        if (allowed.add(path.trim())) {
            save();
            owlcat_logger.info("permissions: allow-always added " + path);
        }
    }

    public static void revoke(String path) {
        load();
        if (allowed.remove(path)) {
            save();
            owlcat_logger.info("permissions: allow-always removed " + path);
        }
    }

    public static void clear() {
        load();
        allowed.clear();
        save();
        owlcat_logger.warn("permissions: allow-always list cleared");
    }
}
