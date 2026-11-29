package genesys.dependencies;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Central registry + verification for every external tool the application
 * depends on at runtime.
 *
 * Two tool sources are covered:
 *  1. ApkBox_Environment/Resources/ next to the JAR (apktool.jar, adb.exe,
 *     apksigner.jar, keystore, aapt2, zipalign, apkeep, APKEditor.jar,
 *     7z.exe, scrcpy.exe, ffmpeg, yt-dlp, ...)
 *  2. PATH / well-known install locations (java, frida, python, pip, node,
 *     Notepad++, Android SDK for the AVD workshop, ...)
 *
 * Probes never launch GUI applications: Resources files are checked with
 * File.isFile, PATH tools with `where`/`which` or a `--version` run that
 * exits immediately (safe for CLI tools only).
 *
 * Panels should gate on the per-tool helpers (e.g. isApktoolAvailable())
 * or call verifyAndLog() once and inspect the returned report.
 */
public class ensure_my_tools_exist {

    private static final long PROBE_TIMEOUT_S = 10;

    public static final class ToolStatus {
        public final String name;
        public final String category;
        public final boolean required;
        public final boolean found;
        public final String resolvedPath;
        public final String fixHint;

        public ToolStatus(String name, String category, boolean required,
                          boolean found, String resolvedPath, String fixHint) {
            this.name = name;
            this.category = category;
            this.required = required;
            this.found = found;
            this.resolvedPath = resolvedPath == null ? "" : resolvedPath;
            this.fixHint = fixHint == null ? "" : fixHint;
        }

        public String oneLine() {
            String tag = found ? "[OK] " : (required ? "[MISS] " : "[--] ");
            String line = tag + name + (found ? " -> " + resolvedPath : " NOT FOUND (" + fixHint + ")");
            return line;
        }
    }

    // ===================== paths =====================
    //
    // Resources are grouped by use case:
    //   reverse_engineering/ : apktool, apksigner, aapt, zipalign, editor jars,
    //                          keystore, IL2CPP/.NET tooling, crypto
    //   networking/          : adb, scrcpy, wireless/pentest tooling
    //   media_tools/         : ffmpeg, yt-dlp
    //   downloaders/         : apkeep
    //   compression/         : 7-Zip
    //   ui/                  : icons
    //
    // Resolution is recursive so a tool still resolves if a user drops it in
    // the Resources root (older installs keep working).

    public static final String DIR_RE          = "reverse_engineering";
    public static final String DIR_NETWORKING  = "networking";
    public static final String DIR_MEDIA       = "media_tools";
    public static final String DIR_DOWNLOADERS = "downloaders";
    public static final String DIR_COMPRESSION = "compression";
    public static final String DIR_UI          = "ui";

    /** Canonical Resources dir: <jar-parent>/ApkBox_Environment/Resources/ */
    public static String resourcesHome() {
        try {
            return genesys.memory.local_storage.get_default_path()
                    + "ApkBox_Environment" + File.separator + "Resources" + File.separator;
        } catch (Exception e) {
            return "ApkBox_Environment" + File.separator + "Resources" + File.separator;
        }
    }

    /** Absolute path of a category folder inside Resources (always trailing separator). */
    public static String resourceDir(String subdir) {
        String home = resourcesHome();
        if (subdir == null || subdir.trim().isEmpty()) return home;
        File dir = new File(home, subdir.trim());
        if (!dir.exists()) dir.mkdirs();
        return dir.getAbsolutePath() + File.separator;
    }

    /** Recursively finds a file by exact name (or simple {@code prefix*suffix} glob) under Resources. */
    public static File findTool(String name) {
        File hit = firstExistingResource(name);
        if (hit != null) return hit;
        return null;
    }

    /** Best-effort absolute path for a tool; falls back to the Resources root. */
    public static String toolPath(String name) {
        File f = findTool(name);
        return f != null ? f.getAbsolutePath() : new File(resourcesHome(), name).getAbsolutePath();
    }

    /**
     * Recursively resolves the first matching file under Resources. Matching
     * is case-insensitive; a name containing '*' is a prefix/suffix glob.
     * Searches the root first, then each category folder.
     */
    private static File firstExistingResource(String... names) {
        String home = resourcesHome();
        File root = new File(home);
        for (String n : names) {
            File found = searchFor(root, n, 0);
            if (found != null) return found;
        }
        return null;
    }

    private static File searchFor(File dir, String pattern, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 4) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        // shallow pass: exact/glob match at this level
        for (File f : files) {
            if (!f.isFile()) continue;
            String ln = f.getName().toLowerCase();
            if (pattern.indexOf('*') >= 0) {
                String prefix = pattern.substring(0, pattern.indexOf('*')).toLowerCase();
                String suffix = pattern.substring(pattern.indexOf('*') + 1).toLowerCase();
                if (ln.startsWith(prefix) && ln.endsWith(suffix)) return f;
            } else if (ln.equals(pattern.toLowerCase())) {
                return f;
            }
        }
        // recurse into sub-folders
        for (File f : files) {
            if (!f.isDirectory()) continue;
            File found = searchFor(f, pattern, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    // ===================== probes =====================

    /**
     * Non-launching PATH lookup. Windows: `where <cmd>`, unix: `which <cmd>`.
     * Returns the resolved absolute path or null.
     */
    public static String probeOnPath(String cmd) {
        List<String> probe = new ArrayList<>();
        if (isWindows()) { probe.add("where"); probe.add(cmd); }
        else { probe.add("which"); probe.add(cmd); }
        try {
            ProcessBuilder pb = new ProcessBuilder(probe);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) out.append(line).append("\n");
            }
            boolean done = p.waitFor(PROBE_TIMEOUT_S, TimeUnit.SECONDS);
            if (!done) { p.destroyForcibly(); return null; }
            if (p.exitValue() != 0) return null;
            String first = out.toString().trim().split("\\R")[0].trim();
            return first.isEmpty() ? null : first;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Runs a CLI tool with `--version` (must exit immediately; CLI tools
     * only, never GUI apps). Returns true on exit code 0.
     */
    public static boolean probeVersion(String... command) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                while (br.readLine() != null) { /* drain */ }
            }
            boolean done = p.waitFor(PROBE_TIMEOUT_S, TimeUnit.SECONDS);
            if (!done) { p.destroyForcibly(); return false; }
            return p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    // ===================== APK toolchain (Resources) =====================

    public static ToolStatus checkApktool() {
        File f = firstExistingResource("apktool.jar");
        return new ToolStatus("apktool.jar", "APK toolchain", true, f != null,
                f == null ? "" : f.getAbsolutePath(),
                "Drop apktool.jar into Resources/reverse_engineering/");
    }

    public static ToolStatus checkApksigner() {
        File f = firstExistingResource("apksigner.jar");
        return new ToolStatus("apksigner.jar", "APK toolchain", true, f != null,
                f == null ? "" : f.getAbsolutePath(),
                "Drop apksigner.jar into Resources/reverse_engineering/");
    }

    public static ToolStatus checkDefaultKeystore() {
        File f = firstExistingResource("anvil_default_keystore.jks");
        return new ToolStatus("anvil_default_keystore.jks", "APK toolchain", true, f != null,
                f == null ? "" : f.getAbsolutePath(),
                "Restore the keystore into Resources/reverse_engineering/keystore/ or set a custom keystore in the APK Tool panel");
    }

    public static ToolStatus checkAapt2() {
        File f = firstExistingResource("aapt2.exe", "aapt2");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("aapt2");
        if (!ok && path != null) ok = true;
        return new ToolStatus("aapt2", "APK toolchain", true, ok, ok ? path : "",
                "Drop aapt2(.exe) into Resources/reverse_engineering/ (Android SDK build-tools)");
    }

    public static ToolStatus checkZipalign() {
        File f = firstExistingResource("zipalign.exe", "zipalign");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("zipalign");
        if (!ok && path != null) ok = true;
        return new ToolStatus("zipalign", "APK toolchain", true, ok, ok ? path : "",
                "Drop zipalign(.exe) into Resources/reverse_engineering/ (Android SDK build-tools)");
    }

    public static ToolStatus checkApkeep() {
        File f = firstExistingResource("apkeep.exe", "apkeep");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("apkeep");
        if (!ok && path != null) ok = true;
        return new ToolStatus("apkeep", "BOM downloader", true, ok, ok ? path : "",
                "Drop apkeep(.exe) into Resources/downloaders/ (github.com/EFForg/apkeep)");
    }

    public static ToolStatus checkApkEditor() {
        File f = firstExistingResource("APKEditor.jar", "apkeditor.jar", "APKEditor-*.jar");
        return new ToolStatus("APKEditor.jar", "BOM downloader", true, f != null,
                f == null ? "" : f.getAbsolutePath(),
                "Drop APKEditor.jar into Resources/reverse_engineering/ (BOM merge step needs it)");
    }

    public static ToolStatus checkSevenZip() {
        File f = firstExistingResource("7z.exe", "7z");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath(isWindows() ? "7z" : "7zz");
        if (!ok && path != null) ok = true;
        return new ToolStatus("7-Zip (7z)", "BOM downloader", true, ok, ok ? path : "",
                "Drop 7z.exe into Resources/compression/ or install 7-Zip");
    }

    // ===================== Device & ADB =====================

    /** Mirrors adb_connector.resolveAdbPath() candidate order without touching DDMLib. */
    public static ToolStatus checkAdb() {
        List<File> candidates = new ArrayList<>();
        candidates.add(findTool("adb.exe"));
        candidates.add(findTool("adb"));
        String home = System.getProperty("user.home");
        if (home != null) {
            candidates.add(new File(home + File.separator + "AppData/Local/Android/Sdk/platform-tools/adb.exe"));
            candidates.add(new File(home + File.separator + "Android/Sdk/platform-tools/adb.exe"));
            candidates.add(new File(home + File.separator + ".android/platform-tools/adb.exe"));
        }
        String sdkEnv = System.getenv("ANDROID_HOME");
        if (sdkEnv == null || sdkEnv.trim().isEmpty()) sdkEnv = System.getenv("ANDROID_SDK_ROOT");
        if (sdkEnv != null && !sdkEnv.trim().isEmpty()) {
            candidates.add(new File(sdkEnv.trim(), "platform-tools/adb.exe"));
            candidates.add(new File(sdkEnv.trim(), "platform-tools/adb"));
        }
        for (File f : candidates) {
            if (f != null && f.isFile()) {
                return new ToolStatus("adb", "Device & ADB", true, true, f.getAbsolutePath(), "");
            }
        }
        String onPath = probeOnPath("adb");
        if (onPath != null) return new ToolStatus("adb", "Device & ADB", true, true, onPath, "");
        return new ToolStatus("adb", "Device & ADB", true, false, "",
                "Drop adb.exe into Resources/networking/adb/ or install Android platform-tools");
    }

    public static ToolStatus checkScrcpy() {
        File f = firstExistingResource("scrcpy.exe", "scrcpy");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("scrcpy");
        if (!ok && path != null) ok = true;
        return new ToolStatus("scrcpy", "Device & ADB", false, ok, ok ? path : "",
                "Drop scrcpy.exe into Resources/networking/scrcpy/ (screen mirror)");
    }

    // ===================== Frida =====================

    public static ToolStatus checkFrida() {
        String onPath = probeOnPath("frida");
        boolean ok = onPath != null && probeVersion("frida", "--version");
        if (!ok && onPath != null) ok = true; // on PATH but --version probe failed; still report path
        return new ToolStatus("frida (frida-tools)", "Frida", false, ok, ok ? onPath : "",
                "pip install frida-tools (needs Python + pip on PATH)");
    }

    public static ToolStatus checkFridaPs() {
        String onPath = probeOnPath("frida-ps");
        return new ToolStatus("frida-ps", "Frida", false, onPath != null, onPath == null ? "" : onPath,
                "Ships with frida-tools: pip install frida-tools");
    }

    // ===================== Media =====================

    public static ToolStatus checkFfmpeg() {
        File f = firstExistingResource("ffmpeg.exe", "ffmpeg");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("ffmpeg");
        if (!ok && path != null) ok = true;
        return new ToolStatus("ffmpeg", "Media", false, ok, ok ? path : "",
                "Drop ffmpeg(.exe) into Resources/media_tools/ffmpeg/ (MP3 export + loudness need it; WAV works without)");
    }

    public static ToolStatus checkYtDlp() {
        File f = firstExistingResource("yt-dlp.exe", "yt-dlp");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("yt-dlp");
        if (!ok && path != null) ok = true;
        return new ToolStatus("yt-dlp", "Media", false, ok, ok ? path : "",
                "Drop yt-dlp(.exe) into Resources/media_tools/ (github.com/yt-dlp/yt-dlp/releases)");
    }

    // ===================== Search =====================

    public static ToolStatus checkRipgrep() {
        File f = firstExistingResource("rg.exe", "rg");
        boolean ok = f != null;
        String path = ok ? f.getAbsolutePath() : probeOnPath("rg");
        if (!ok && path != null) ok = true;
        return new ToolStatus("ripgrep (rg)", "Search", false, ok, ok ? path : "",
                "Drop rg(.exe) into Resources/search/ (github.com/BurntSushi/ripgrep/releases)");
    }

    // ===================== Runtimes =====================

    public static ToolStatus checkJava() {
        boolean ok = probeVersion("java", "-version");
        String onPath = ok ? probeOnPath("java") : null;
        return new ToolStatus("java", "Runtimes", true, ok, ok && onPath != null ? onPath : (ok ? "java" : ""),
                "Install a JDK (Gradle needs Java 24) and add java to PATH");
    }

    public static ToolStatus checkPython() {
        String[] names = isWindows()
                ? new String[]{"python.exe", "python3.exe", "py.exe"}
                : new String[]{"python3", "python"};
        for (String n : names) {
            String p = probeOnPath(n);
            if (p != null) return new ToolStatus("python", "Runtimes", false, true, p, "");
        }
        return new ToolStatus("python", "Runtimes", false, false, "",
                "Install Python 3.x and add it to PATH (frida installer + OwlCat tools need it)");
    }

    public static ToolStatus checkPip() {
        String onPath = probeOnPath(isWindows() ? "pip.exe" : "pip3");
        if (onPath == null && isWindows()) onPath = probeOnPath("pip");
        if (onPath == null && !isWindows()) onPath = probeOnPath("pip");
        return new ToolStatus("pip", "Runtimes", false, onPath != null, onPath == null ? "" : onPath,
                "Ships with Python 3.x (python -m ensurepip)");
    }

    public static ToolStatus checkNode() {
        String onPath = probeOnPath(isWindows() ? "node.exe" : "node");
        if (onPath == null) onPath = probeOnPath("node");
        if (onPath == null) onPath = probeOnPath("nodejs");
        return new ToolStatus("node", "Runtimes", false, onPath != null, onPath == null ? "" : onPath,
                "Install Node.js (OwlCat video remotion composer needs it)");
    }

    // ===================== Editors =====================

    /**
     * Compatibility entry point. Non-launching: checks
     * standard install paths + PATH lookup, never starts the editor.
     */
    public static boolean isNotepadPlusPlusAvailable() {
        return checkNotepadPlusPlus().found;
    }

    public static ToolStatus checkNotepadPlusPlus() {
        if (!isWindows()) {
            return new ToolStatus("Notepad++", "Editors", false, false, "",
                    "Windows-only editor integration");
        }
        String[] commonPaths = {
                "C:\\Program Files\\Notepad++\\notepad++.exe",
                "C:\\Program Files (x86)\\Notepad++\\notepad++.exe"
        };
        for (String path : commonPaths) {
            if (new File(path).isFile()) {
                return new ToolStatus("Notepad++", "Editors", false, true, path, "");
            }
        }
        String onPath = probeOnPath("notepad++");
        if (onPath != null) return new ToolStatus("Notepad++", "Editors", false, true, onPath, "");
        return new ToolStatus("Notepad++", "Editors", false, false, "",
                "Install Notepad++ (optional smali editor)");
    }

    // ===================== Android SDK (AVD workshop) =====================

    public static String resolveSdkRoot() {
        List<String> candidates = new ArrayList<>();
        try {
            // keys actually written by the AVD panels (spawn panel + integrity config)
            String[] keys = {"EMU_WS_SDK", "AVD_PIPE_sdk_path", "avd_sdk_path", "avd.sdk_path"};
            if (spawner.main_frame.cacheManager != null) {
                for (String k : keys) {
                    String cached = spawner.main_frame.cacheManager.read_from_cache(k);
                    if (cached != null && !cached.trim().isEmpty()) candidates.add(cached.trim());
                }
            }
        } catch (Exception ignored) {}
        try {
            File lp = new File("local.properties");
            if (lp.isFile()) {
                String txt = new String(java.nio.file.Files.readAllBytes(lp.toPath()));
                for (String line : txt.split("\\R")) {
                    line = line.trim();
                    if (line.startsWith("sdk.dir")) {
                        String v = line.substring(line.indexOf('=') + 1).trim();
                        if (!v.isEmpty()) candidates.add(v);
                    }
                }
            }
        } catch (Exception ignored) {}
        String env = System.getenv("ANDROID_HOME");
        if (env != null && !env.trim().isEmpty()) candidates.add(env.trim());
        env = System.getenv("ANDROID_SDK_ROOT");
        if (env != null && !env.trim().isEmpty()) candidates.add(env.trim());
        String home = System.getProperty("user.home");
        if (home != null) {
            candidates.add(home + File.separator + "AppData" + File.separator + "Local" + File.separator + "Android" + File.separator + "Sdk");
            candidates.add(home + File.separator + "Android" + File.separator + "Sdk");
        }
        for (String c : candidates) {
            if (c != null && new File(c).isDirectory()) return c;
        }
        return null;
    }

    public static ToolStatus checkAndroidSdk() {
        String sdk = resolveSdkRoot();
        if (sdk == null) {
            return new ToolStatus("Android SDK", "AVD workshop", false, false, "",
                    "Set ANDROID_HOME / ANDROID_SDK_ROOT or pick the SDK in the AVD panel");
        }
        List<String> missing = new ArrayList<>();
        if (!(new File(sdk, "emulator/emulator.exe").isFile() || new File(sdk, "emulator/emulator").isFile())) missing.add("emulator");
        if (!(new File(sdk, "platform-tools/adb.exe").isFile() || new File(sdk, "platform-tools/adb").isFile())) missing.add("platform-tools/adb");
        if (!(new File(sdk, "cmdline-tools/latest/bin/avdmanager.bat").isFile()
                || new File(sdk, "cmdline-tools/latest/bin/avdmanager").isFile()
                || new File(sdk, "tools/bin/avdmanager.bat").isFile())) missing.add("avdmanager");
        if (!missing.isEmpty()) {
            return new ToolStatus("Android SDK (" + sdk + ")", "AVD workshop", false, false, sdk,
                    "SDK incomplete, missing: " + String.join(", ", missing));
        }
        return new ToolStatus("Android SDK", "AVD workshop", false, true, sdk, "");
    }

    // ===================== aggregate =====================

    public static List<ToolStatus> verifyAll() {
        List<ToolStatus> out = new ArrayList<>();
        out.add(checkJava());
        out.add(checkApktool());
        out.add(checkApksigner());
        out.add(checkDefaultKeystore());
        out.add(checkAapt2());
        out.add(checkZipalign());
        out.add(checkAdb());
        out.add(checkApkeep());
        out.add(checkApkEditor());
        out.add(checkSevenZip());
        out.add(checkScrcpy());
        out.add(checkFrida());
        out.add(checkFridaPs());
        out.add(checkFfmpeg());
        out.add(checkYtDlp());
        out.add(checkRipgrep());
        out.add(checkPython());
        out.add(checkPip());
        out.add(checkNode());
        out.add(checkNotepadPlusPlus());
        out.add(checkAndroidSdk());
        return out;
    }

    public static List<ToolStatus> missingRequired(List<ToolStatus> all) {
        List<ToolStatus> out = new ArrayList<>();
        for (ToolStatus t : all) if (t.required && !t.found) out.add(t);
        return out;
    }

    public static boolean allRequiredPresent() {
        return missingRequired(verifyAll()).isEmpty();
    }

    // ---- convenience booleans for panels ----

    public static boolean isApktoolAvailable() { return checkApktool().found; }
    public static boolean isApksignerAvailable() { return checkApksigner().found; }
    public static boolean isAapt2Available() { return checkAapt2().found; }
    public static boolean isZipalignAvailable() { return checkZipalign().found; }
    public static boolean isAdbAvailable() { return checkAdb().found; }
    public static boolean isApkeepAvailable() { return checkApkeep().found; }
    public static boolean isApkEditorAvailable() { return checkApkEditor().found; }
    public static boolean isSevenZipAvailable() { return checkSevenZip().found; }
    public static boolean isFfmpegAvailable() { return checkFfmpeg().found; }
    public static boolean isYtDlpAvailable() { return checkYtDlp().found; }
    public static boolean isRipgrepAvailable() { return checkRipgrep().found; }
    public static boolean isFridaAvailable() { return checkFrida().found; }
    public static boolean isPythonAvailable() { return checkPython().found; }

    /**
     * Runs the full sweep and logs a compact aligned table: one log line
     * per tool so colors apply per status - green ("result") for found
     * tools, red ("error") for missing ones. Marks: [OK] found,
     * [MISS] REQUIRED but missing, [--] optional and missing. A blank line
     * follows every category title. Full table also goes to stdout (visible
     * even before the UI is up). Returns the status list for callers.
     */
    public static List<ToolStatus> verifyAndLog() {
        List<ToolStatus> all = verifyAll();
        int nameW = 0;
        for (ToolStatus t : all) nameW = Math.max(nameW, t.name.length());

        StringBuilder full = new StringBuilder();
        full.append("\n\n\nTool check  (").append(resourcesHome()).append(")\n");
        logLine("\n\n\nTool check  (" + resourcesHome() + ")", "important");

        String lastCat = "";

        for (ToolStatus t : all) {
            if (!t.category.equals(lastCat)) {
                lastCat = t.category;
                full.append("-- ").append(lastCat).append(" --\n\n");
                logLine("-- " + lastCat + " --", "important");
                logLine("", "important");
            }
            String line;
            String mode;
            if (t.found) {
                line = "[OK]   " + padRight(t.name, nameW) + "  " + shorten(t.resolvedPath, 70);
                mode = "result";
            } else if (t.required) {
                line = "[MISS] " + padRight(t.name, nameW) + "  missing - " + t.fixHint;
                mode = "error";
            } else {
                line = "[--]   " + padRight(t.name, nameW) + "  missing - " + t.fixHint;
                mode = "error";
            }
            full.append(line).append("\n");
            logLine(line, mode);
        }
        List<ToolStatus> missing = missingRequired(all);
        String summary;
        String summaryMode;
        if (missing.isEmpty()) {
            summary = "Required tools: all present\n\n";
            summaryMode = "result";
        } else {
            List<String> names = new ArrayList<>();
            for (ToolStatus t : missing) names.add(t.name);
            summary = "Required MISSING (" + missing.size() + "): " + String.join(", ", names);
            summaryMode = "error";
        }
        full.append(summary);
        System.out.println(full.toString());
        logLine(summary, summaryMode);
        return all;
    }

    private static void logLine(String line, String mode) {
        try {
            spawner.main_frame.appendToLog(line, mode);
        } catch (Exception ignored) {}
    }

    private static String padRight(String s, int w) {
        if (s == null) s = "";
        if (s.length() >= w) return s;
        StringBuilder b = new StringBuilder(s);
        while (b.length() < w) b.append(' ');
        return b.toString();
    }

    private static String shorten(String path, int max) {
        if (path == null) return "";
        if (path.length() <= max) return path;
        return "..." + path.substring(path.length() - max + 3);
    }

}
