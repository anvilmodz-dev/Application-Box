package genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager;

import genesys.memory.cache;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public class avd_integrity_config {

    public static final String DEFAULT_AVD_NAME = "Medium_Phone_API_36_Rooted";
    public static final String DEFAULT_DEVICE_PROFILE = "medium_phone";
    public static final String DEFAULT_SYSTEM_IMAGE = "system-images;android-36;google_apis_playstore;x86_64";
    public static final String DEFAULT_RAMDISK_REL = "system-images/android-36/google_apis_playstore/x86_64/ramdisk.img";
    public static final String AVD_CONFIG_DIR = ".avd-api36";

    public static final String[] KNOWN_MODULES = {
        "Zygisk-Next-1.4.4-831-98fd9c6-release.zip",
        "Zygisk-Assistant-v2.1.4-1013f8a-release.zip",
        "Shamiko-v1.2.5-414-release.zip",
        "PlayIntegrityFork-v17.zip",
        "TEESimulator-v3.2-67-Release.zip"
    };
    public static final String NETWORK_FIX_MODULE = "avd-network-fix-v1.5.zip";

    public static final String[][] DENYLIST_ENTRIES = {
        {"com.android.vending", "com.android.vending"},
        {"com.google.android.gms", "com.google.android.gms"},
        {"com.google.android.gms", "com.google.android.gms.unstable"},
        {"gr.nikolasspyr.integritycheck", "gr.nikolasspyr.integritycheck"}
    };

    public static final String PIF_FILE = "custom.pif.prop";
    public static final String TEE_TARGET_FILE = "tricky-target.txt";
    public static final String TEE_SECURITY_FILE = "tricky-security-patch.txt";
    public static final String KEYBOX_FILE = "keybox.xml";

    private static final String PREFIX = "AVD_PIPE_";
    private static final String KEY_SDK = PREFIX + "sdk_path";
    private static final String KEY_RECIPE = PREFIX + "recipe_folder";
    private static final String KEY_AVD = PREFIX + "avd_name";
    private static final String KEY_PROFILE = PREFIX + "device_profile";
    private static final String KEY_RAMDISK = PREFIX + "ramdisk_path";
    private static final String KEY_KEYBOX = PREFIX + "keybox_path";
    private static final String KEY_EXTRA = PREFIX + "extra_args";
    private static final String KEY_NETFIX = PREFIX + "use_network_fix";
    private static final String KEY_ROOTAVD = PREFIX + "rootavd_folder";
    private static final String KEY_MODULES_DIR = PREFIX + "modules_dir";
    private static final String KEY_PUSH_EXTRAS_FOLDER = PREFIX + "push_extras_folder";
    private static final String KEY_PUSH_EXTRAS_DEST = PREFIX + "push_extras_dest";
    private static final String KEY_SERIAL = PREFIX + "serial";
    private static final String KEY_MODULES = PREFIX + "modules";
    private static final String KEY_RESULT = PREFIX + "last_result";

    private final cache store;

    public avd_integrity_config(cache store) {
        this.store = store;
    }

    public String sdkPath() { return nullable(store.read_from_cache(KEY_SDK)); }
    public String recipeFolder() { return nullable(store.read_from_cache(KEY_RECIPE)); }
    public String avdName() { return defaultIfBlank(store.read_from_cache(KEY_AVD), DEFAULT_AVD_NAME); }
    public String deviceProfile() { return defaultIfBlank(store.read_from_cache(KEY_PROFILE), DEFAULT_DEVICE_PROFILE); }
    public String ramdiskPath() { return nullable(store.read_from_cache(KEY_RAMDISK)); }
    public String keyboxPath() { return nullable(store.read_from_cache(KEY_KEYBOX)); }
    public String extraArgs() { return nullable(store.read_from_cache(KEY_EXTRA)); }
    public String pushExtrasFolder() { return nullable(store.read_from_cache(KEY_PUSH_EXTRAS_FOLDER)); }
    public String pushExtrasDest() {
        String v = nullable(store.read_from_cache(KEY_PUSH_EXTRAS_DEST));
        return v == null ? "/sdcard/Download/" : v;
    }
    public String serial() { return nullable(store.read_from_cache(KEY_SERIAL)); }
    public String lastResult() { return nullable(store.read_from_cache(KEY_RESULT)); }
    public boolean useNetworkFix() {
        String v = store.read_from_cache(KEY_NETFIX);
        return v == null ? true : Boolean.parseBoolean(v);
    }

    public void setSdkPath(String v) { store.write_to_cache(KEY_SDK, nz(v)); }
    public void setRecipeFolder(String v) { store.write_to_cache(KEY_RECIPE, nz(v)); }
    public void setAvdName(String v) { store.write_to_cache(KEY_AVD, nz(v)); }
    public void setDeviceProfile(String v) { store.write_to_cache(KEY_PROFILE, nz(v)); }
    public void setRamdiskPath(String v) { store.write_to_cache(KEY_RAMDISK, nz(v)); }
    public void setKeyboxPath(String v) { store.write_to_cache(KEY_KEYBOX, nz(v)); }
    public void setExtraArgs(String v) { store.write_to_cache(KEY_EXTRA, nz(v)); }
    public void setPushExtrasFolder(String v) { store.write_to_cache(KEY_PUSH_EXTRAS_FOLDER, nz(v)); }
    public void setPushExtrasDest(String v) { store.write_to_cache(KEY_PUSH_EXTRAS_DEST, nz(v)); }
    public void setSerial(String v) { store.write_to_cache(KEY_SERIAL, nz(v)); }
    public void setUseNetworkFix(boolean v) { store.write_to_cache(KEY_NETFIX, String.valueOf(v)); }
    public void setLastResult(String v) { store.write_to_cache(KEY_RESULT, nz(v)); }

    public void setSelectedModules(List<String> mods) {
        if (mods == null || mods.isEmpty()) {
            store.write_to_cache(KEY_MODULES, "");
            return;
        }
        store.write_to_cache(KEY_MODULES, String.join("|", mods));
    }

    public List<String> selectedModules() {
        List<String> out = new ArrayList<>();
        String raw = store.read_from_cache(KEY_MODULES);
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split("\\|")) {
            if (!part.trim().isEmpty()) out.add(part.trim());
        }
        return out;
    }

    public File rootAvdDir() {
        String custom = nullable(store.read_from_cache(KEY_ROOTAVD));
        if (custom != null) return new File(custom);
        if (recipeFolder() == null) return null;
        return new File(recipeFolder(), "rootAVD");
    }

    public void setRootAvdDir(String v) {
        store.write_to_cache(KEY_ROOTAVD, v == null || v.trim().isEmpty() ? null : v.trim());
    }

    public File modulesDir() {
        String custom = nullable(store.read_from_cache(KEY_MODULES_DIR));
        if (custom != null) return new File(custom);
        return recipeFolder() == null ? null : new File(recipeFolder());
    }

    public void setModulesDir(String v) {
        store.write_to_cache(KEY_MODULES_DIR, v == null || v.trim().isEmpty() ? null : v.trim());
    }

    public File rootAvdBat() {
        File d = rootAvdDir();
        return d == null ? null : new File(d, "rootAVD.bat");
    }

    public File magiskZip() {
        File d = rootAvdDir();
        return d == null ? null : new File(d, "Magisk.zip");
    }

    public File pifProp() { return cfgFile(PIF_FILE); }
    public File teeTarget() { return cfgFile(TEE_TARGET_FILE); }
    public File teeSecurity() { return cfgFile(TEE_SECURITY_FILE); }

    public File defaultRamdisk() {
        if (sdkPath() == null) return null;
        File f = new File(sdkPath(), DEFAULT_RAMDISK_REL);
        return f.isFile() ? f : null;
    }

    public File pickRamdisk() {
        String r = ramdiskPath();
        if (r != null && !r.trim().isEmpty()) {
            File f = new File(r.trim());
            if (f.isFile()) return f;
        }
        File fromSdk = defaultRamdisk();
        if (fromSdk != null) return fromSdk;
        if (recipeFolder() != null) {
            File rel = new File(recipeFolder(), DEFAULT_RAMDISK_REL);
            if (rel.isFile()) return rel;
        }
        return null;
    }

    /**
     * Resolves a config file for the given file name.
     * The user picks any folder that holds the configs - the file does not have
     * to live in a sub-folder literally named .avd-api36. Lookup order:
     *   1) legacy <recipe>/.avd-api36/<name>
     *   2) straight in the picked folder: <recipe>/<name>
     *   3) any nested sub-folder of the picked folder (recursive, depth-limited)
     */
    private File cfgFile(String name) {
        if (recipeFolder() == null) return null;
        File root = new File(recipeFolder());
        if (!root.isDirectory()) return null;
        File legacy = new File(new File(root, AVD_CONFIG_DIR), name);
        if (legacy.isFile()) return legacy;
        File direct = new File(root, name);
        if (direct.isFile()) return direct;
        return findFileNamed(root, name, 0);
    }

    public String resolveCfgPath(String name) {
        File f = cfgFile(name);
        return f == null ? null : f.getAbsolutePath();
    }

    private static File findFileNamed(File dir, String name, int depth) {
        if (depth > 5) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isFile() && f.getName().equals(name)) return f;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                File hit = findFileNamed(f, name, depth + 1);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    public List<String> validate() {
        List<String> problems = new ArrayList<>();
        if (sdkPath() == null || !new File(sdkPath()).isDirectory()) {
            problems.add("Android SDK root missing or invalid.");
        }
        if (recipeFolder() == null || !new File(recipeFolder()).isDirectory()) {
            problems.add("Recipe folder missing or invalid.");
        }
        File raDir = rootAvdDir();
        if (rootAvdBat() == null || !rootAvdBat().isFile()) {
            problems.add("rootAVD.bat not found (expected "
                    + (raDir == null ? "the configured rootAVD folder" : raDir.getAbsolutePath())
                    + "/rootAVD.bat).");
        }
        if (magiskZip() == null || !magiskZip().isFile()) {
            problems.add("Magisk.zip not found (expected "
                    + (raDir == null ? "the configured rootAVD folder" : raDir.getAbsolutePath())
                    + "/Magisk.zip).");
        }
        File ramdisk = pickRamdisk();
        if (ramdisk == null || !ramdisk.isFile()) {
            problems.add("ramdisk.img not found. Set the ramdisk path from the SDK system-images.");
        }
        if (pifProp() == null || !pifProp().isFile()) {
            problems.add("custom.pif.prop not found (expected inside the recipe folder, e.g. <recipe>/.avd-api36/).");
        }
        if (teeTarget() == null || !teeTarget().isFile()) {
            problems.add("tricky-target.txt not found (expected inside the recipe folder, e.g. <recipe>/.avd-api36/).");
        }
        if (teeSecurity() == null || !teeSecurity().isFile()) {
            problems.add("tricky-security-patch.txt not found (expected inside the recipe folder, e.g. <recipe>/.avd-api36/).");
        }
        if (selectedModules().isEmpty()) {
            problems.add("No Magisk module ZIPs selected.");
        }
        return problems;
    }

    public static String autoDetectSdk() {
        List<String> candidates = new ArrayList<>();
        if (System.getenv("ANDROID_HOME") != null) candidates.add(System.getenv("ANDROID_HOME"));
        if (System.getenv("ANDROID_SDK_ROOT") != null) candidates.add(System.getenv("ANDROID_SDK_ROOT"));
        String fromProps = readSdkFromLocalProperties();
        if (fromProps != null) candidates.add(fromProps);
        for (String c : candidates) {
            if (c != null && !c.trim().isEmpty() && new File(c.trim()).isDirectory()) return c.trim();
        }
        return null;
    }

    private static String readSdkFromLocalProperties() {
        try {
            File lp = new File(System.getProperty("user.dir"), "local.properties");
            if (!lp.isFile()) return null;
            Properties p = new Properties();
            try (InputStream in = new FileInputStream(lp)) {
                p.load(in);
            }
            String s = p.getProperty("sdk.dir");
            if (s == null || s.trim().isEmpty()) return null;
            return s.trim();
        } catch (Exception e) {
            return null;
        }
    }

    public static List<File> discoverModules(String recipeFolder) {
        List<File> out = new ArrayList<>();
        if (recipeFolder == null) return out;
        collectZips(new File(recipeFolder), out);
        collectZips(new File(recipeFolder, "modules"), out);
        return out;
    }

    private static void collectZips(File dir, List<File> out) {
        if (!dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isFile() && f.getName().toLowerCase().endsWith(".zip")) out.add(f);
        }
    }

    private static String nullable(String v) {
        return (v == null || v.trim().isEmpty()) ? null : v.trim();
    }

    private static String nz(String v) {
        return (v == null || v.trim().isEmpty()) ? "" : v.trim();
    }

    private static String defaultIfBlank(String v, String def) {
        return (v == null || v.trim().isEmpty()) ? def : v.trim();
    }
}
