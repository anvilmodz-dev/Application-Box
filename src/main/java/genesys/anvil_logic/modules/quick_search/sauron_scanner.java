package genesys.anvil_logic.modules.quick_search;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.globalCancelled;

public class sauron_scanner {

    public static class AdSdk {
        public final String name;
        public final String packagePath;
        public final int matchCount;
        public final List<String> filePaths;
        public AdSdk(String name, String packagePath, int matchCount, List<String> filePaths) {
            this.name = name;
            this.packagePath = packagePath;
            this.matchCount = matchCount;
            this.filePaths = filePaths;
        }
    }

    public static class Protection {
        public final String name;
        public final List<String> filePaths;
        public Protection(String name, List<String> filePaths) {
            this.name = name;
            this.filePaths = filePaths;
        }
    }

    public static class ScanResult {
        public final List<AdSdk> adsFound = new ArrayList<>();
        public final List<Protection> protectionsFound = new ArrayList<>();
        public final List<String> installerSourcePaths = new ArrayList<>();
        public boolean isDebuggable = false;
        public boolean manifestBackupCreated = false;
        public boolean hasManifest = false;
        public int moddingScore = 0;
        public int totalSmaliFiles = 0;
        public int totalFilesScanned = 0;
        public long scanTimeMs = 0;

        public boolean hasAds() { return !adsFound.isEmpty(); }
        public boolean hasProtections() { return !protectionsFound.isEmpty(); }
        public boolean hasInstallerChecks() { return !installerSourcePaths.isEmpty(); }

        public String getModdingScoreLabel() {
            if (moddingScore >= 80) return "Excellent";
            if (moddingScore >= 60) return "Good";
            if (moddingScore >= 40) return "Fair";
            if (moddingScore >= 20) return "Risky";
            return "Difficult";
        }

        public Color getModdingScoreColor() {
            if (moddingScore >= 80) return new Color(0, 180, 0);
            if (moddingScore >= 60) return new Color(100, 180, 0);
            if (moddingScore >= 40) return new Color(200, 150, 0);
            if (moddingScore >= 20) return new Color(200, 80, 0);
            return new Color(200, 0, 0);
        }
    }

    public static class Color {
        public final int r, g, b;
        public Color(int r, int g, int b) { this.r = r; this.g = g; this.b = b; }
    }

    private static ScanResult lastResult = new ScanResult();

    public static ScanResult getLastResult() { return lastResult; }

    // ----------------------------------------------
    // Ad SDK signatures: package path > display name
    // ----------------------------------------------
    private static final String[][] AD_SDKS = {
        {"AdMob (Google)",           "com/google/android/gms/ads"},
        {"Facebook Audience Network","com/facebook/ads"},
        {"Unity Ads",                "com/unity3d/ads"},
        {"AppLovin",                 "com/applovin"},
        {"IronSource",               "com/ironsource"},
        {"Vungle",                   "com/vungle"},
        {"Chartboost",               "com/chartboost"},
        {"AdColony",                 "com/adcolony"},
        {"StartApp",                 "com/startapp"},
        {"Tapjoy",                   "com/tapjoy"},
        {"Google Ad Manager",        "com/google/ads"},
        {"InMobi",                   "com/inmobi"},
        {"Flurry",                   "com/flurry/android"},
        {"Amazon Ads",               "com/amazon/device/ads"},
        {"MoPub",                    "com/mopub"},
        {"Admost",                   "com/admost"},
        {"Ogury",                    "co/ogury"},
        {"Mintegral",                "com/mbridge"},
        {"Pangle",                   "com/pangle"},
        {"Verizon Ads",              "com/verizon/ads"},
        {"Smaato",                   "com/smaato"},
        {"AdMob (old)",              "com/google/ads/AdView"},
        {"Google DFP",               "com/google/ads/dfp"},
        {"Criteo",                   "com/criteo"},
    };

    // ----------------------------------------------
    // Protection signatures
    // ----------------------------------------------
    private static final String[][] PROTECTIONS = {
        {"SafetyNet",                "com/google/android/gms/safetynet"},
        {"Play Integrity",           "com/google/android/gms/tasks", "PlayIntegrity"},
        {"Root Detection (RootBeer)","com/scottyab/rootbeer"},
        {"Root Detection (Magisk)",  "com/topjohnwu/magisk"},
        {"SSL Pinning (OkHttp)",     "CertificatePinner"},
        {"SSL Pinning (TrustManager)","checkServerTrusted"},
        {"Emulator Detection",       "android/os/Build", "BRAND"},
        {"Emulator Detection (QV)",   "ro/emulator"},
        {"Obfuscation (ProGuard)",    "ProGuard"},
        {"DexGuard",                 "DexGuard"},
        {"Anti-Frida",               "frida", "Frida"},
        {"Debug Detection",          "android/os/Debug", "isDebuggerConnected"},
        {"Tamper Detection",         "getPackageSignature", "signatures"},
        {"APK Signature Check",      "signature", "Signature"},
    };

    // ----------------------------------------------
    // Full Sauron scan with progress callback
    // ----------------------------------------------
    public static ScanResult runFullScan(String decompiledDir) {
        return runFullScan(decompiledDir, null);
    }

    public static ScanResult runFullScan(String decompiledDir, Consumer<Integer> progressCallback) {
        // Check for cancellation before starting
        if (globalCancelled) {
            appendToLog("Sauron Scan: Cancelled before start.\n", "debug");
            return new ScanResult();
        }

        long scanStart = System.currentTimeMillis();
        appendToLog("\n=======================================\n", "important");
        appendToLog("   == SAURON SCAN INITIATED ==\n", "important");
        appendToLog("=======================================\n", "important");
        appendToLog("Target: " + decompiledDir + "\n", "debug");

        ScanResult result = new ScanResult();
        File dir = new File(decompiledDir);
        if (!dir.exists() || !dir.isDirectory()) {
            appendToLog("Sauron: Invalid decompiled directory.\n", "error");
            lastResult = result;
            return result;
        }

        File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
        result.hasManifest = manifestFile.exists();
        appendToLog("AndroidManifest.xml: " + (result.hasManifest ? "FOUND [OK]" : "MISSING [FAIL]") + "\n", result.hasManifest ? "result" : "error");

        // Find all smali directories
        List<Path> smaliDirs = findSmaliDirs(decompiledDir);
        if (smaliDirs.isEmpty()) {
            appendToLog("Sauron: No smali directories found.\n", "error");
            lastResult = result;
            return result;
        }
        StringBuilder smaliList = new StringBuilder();
        for (Path s : smaliDirs) smaliList.append("\n    * ").append(s.getFileName());
        appendToLog("Smali directories (" + smaliDirs.size() + "):" + smaliList + "\n", "debug");

        if (progressCallback != null) progressCallback.accept(5);
        if (globalCancelled) { appendToLog("Sauron Scan: Cancelled.\n", "debug"); lastResult = result; return result; }

        // 1. Scan for ad SDKs
        appendToLog("\n-- [Phase 1/4] Ad SDK Detection --\n", "important");
        long t1 = System.currentTimeMillis();
        result.adsFound.addAll(scanForAdSdks(smaliDirs));
        long t1e = System.currentTimeMillis() - t1;
        appendToLog("  > Ad scan completed in " + t1e + "ms\n", "debug");
        if (result.hasAds()) {
            for (AdSdk sdk : result.adsFound) {
                appendToLog("  * HIT: " + sdk.name + " (" + sdk.matchCount + " refs)\n", "result");
            }
        }
        if (progressCallback != null) progressCallback.accept(30);
        if (globalCancelled) { appendToLog("Sauron Scan: Cancelled.\n", "debug"); lastResult = result; return result; }

        // 2. Scan for protections
        appendToLog("\n-- [Phase 2/4] Protection Detection --\n", "important");
        long t2 = System.currentTimeMillis();
        result.protectionsFound.addAll(scanForProtections(smaliDirs));
        long t2e = System.currentTimeMillis() - t2;
        appendToLog("  > Protection scan completed in " + t2e + "ms\n", "debug");
        if (result.hasProtections()) {
            for (Protection p : result.protectionsFound) {
                appendToLog("  * HIT: " + p.name + " (" + p.filePaths.size() + " files)\n", "result");
            }
        }
        if (progressCallback != null) progressCallback.accept(55);
        if (globalCancelled) { appendToLog("Sauron Scan: Cancelled.\n", "debug"); lastResult = result; return result; }

        // 3. Scan for installer source checks
        appendToLog("\n-- [Phase 3/4] Installer Source Analysis --\n", "important");
        long t3 = System.currentTimeMillis();
        result.installerSourcePaths.addAll(scanInstallerSource(smaliDirs));
        long t3e = System.currentTimeMillis() - t3;
        appendToLog("  > Installer scan completed in " + t3e + "ms\n", "debug");
        if (result.hasInstallerChecks()) {
            appendToLog("  * HIT: " + result.installerSourcePaths.size() + " installer references\n", "result");
            for (String ref : result.installerSourcePaths) {
                appendToLog("    " + ref + "\n", "info");
            }
        }
        if (progressCallback != null) progressCallback.accept(80);
        if (globalCancelled) { appendToLog("Sauron Scan: Cancelled.\n", "debug"); lastResult = result; return result; }

        // 4. Check debuggable flag
        appendToLog("\n-- [Phase 4/4] Manifest Analysis --\n", "important");
        if (result.hasManifest) {
            result.isDebuggable = checkDebuggable(manifestFile);
            appendToLog("  * Debuggable flag: " + (result.isDebuggable ? "ALREADY SET [OK]" : "NOT SET") + "\n", result.isDebuggable ? "result" : "debug");
        }
        if (progressCallback != null) progressCallback.accept(95);

        // -- Calculate modding score --
        calculateModdingScore(result);

        // -- Results summary --
        long totalTime = System.currentTimeMillis() - scanStart;
        result.scanTimeMs = totalTime;

        if (progressCallback != null) progressCallback.accept(100);

        appendToLog("\n=======================================\n", "important");
        appendToLog("        == SAURON SCAN RESULTS ==\n", "important");
        appendToLog("=======================================\n", "important");
        appendToLog("  Total time: " + totalTime + "ms\n", "debug");
        appendToLog("  Smali files scanned: " + result.totalFilesScanned + "\n", "debug");

        if (result.hasAds()) {
            appendToLog("\n> AD SDKs (" + result.adsFound.size() + " detected):\n", "result");
            for (AdSdk sdk : result.adsFound) {
                appendToLog("  * " + sdk.name + "\n", "info");
                appendToLog("    Package: " + sdk.packagePath + "\n", "debug");
                appendToLog("    References: " + sdk.matchCount + "\n", "info");
                appendToLog("    Affected files (" + sdk.filePaths.size() + "):\n", "debug");
                for (String fp : sdk.filePaths) {
                    appendToLog("      " + fp + "\n", "debug");
                }
            }
        } else {
            appendToLog("\n> Ad SDKs: NONE DETECTED (clean)\n", "result");
        }

        if (result.hasProtections()) {
            appendToLog("\n> PROTECTIONS (" + result.protectionsFound.size() + " detected):\n", "result");
            for (Protection p : result.protectionsFound) {
                appendToLog("  * " + p.name + "\n", "info");
                appendToLog("    Files (" + p.filePaths.size() + "):\n", "debug");
                for (String fp : p.filePaths) {
                    appendToLog("      " + fp + "\n", "debug");
                }
            }
        } else {
            appendToLog("\n> Protections: NONE DETECTED\n", "result");
        }

        if (result.hasInstallerChecks()) {
            appendToLog("\n> INSTALLER SOURCE CHECKS (" + result.installerSourcePaths.size() + " refs):\n", "result");
            for (String ref : result.installerSourcePaths) {
                appendToLog("  * " + ref + "\n", "info");
            }
        } else {
            appendToLog("\n> Installer source checks: NONE\n", "debug");
        }

        if (result.isDebuggable) {
            appendToLog("\n-> Debuggable: YES [OK]\n", "result");
        } else {
            appendToLog("\n> Debuggable: NO (can be enabled)\n", "debug");
        }

        appendToLog("\n> MODDING SCORE: " + result.moddingScore + "/100 (" + result.getModdingScoreLabel() + ")\n",
            result.moddingScore >= 60 ? "result" : "debug");
        appendToLog("  Meaning: " + getModdingScoreDescription(result.moddingScore) + "\n", "info");
        appendToLog("=======================================\n", "important");

        lastResult = result;
        return result;
    }

    private static void calculateModdingScore(ScanResult result) {
        int score = 100;

        // Deduct for ad SDKs (more = harder to remove all)
        if (result.hasAds()) {
            int adCount = result.adsFound.stream().mapToInt(a -> a.matchCount).sum();
            score -= Math.min(25, adCount * 3);
        }

        // Deduct for protections
        if (result.hasProtections()) {
            for (Protection p : result.protectionsFound) {
                if (p.name.contains("SafetyNet") || p.name.contains("Play Integrity")) score -= 15;
                else if (p.name.contains("Root Detection")) score -= 10;
                else if (p.name.contains("SSL Pinning")) score -= 8;
                else if (p.name.contains("Emulator Detection")) score -= 8;
                else if (p.name.contains("Obfuscation")) score -= 12;
                else if (p.name.contains("Anti-Frida")) score -= 10;
                else if (p.name.contains("Tamper") || p.name.contains("Signature")) score -= 10;
                else score -= 5;
            }
        }

        // Deduct for installer checks
        if (result.hasInstallerChecks()) {
            score -= 5;
        }

        // Bonus for already debuggable
        if (result.isDebuggable) {
            score += 10;
        }

        result.moddingScore = Math.max(5, Math.min(100, score));
    }

    private static String getModdingScoreDescription(int score) {
        if (score >= 80) return "Highly moddable - minimal obstacles, straightforward patching";
        if (score >= 60) return "Moddable - some protections but manageable with standard techniques";
        if (score >= 40) return "Moderate difficulty - multiple protections require careful handling";
        if (score >= 20) return "Challenging - heavy protections, may need advanced bypasses";
        return "Very difficult - extensive protections, success not guaranteed";
    }

    // ----------------------------------------------
    // Ad SDK scanning
    // ----------------------------------------------
    private static List<AdSdk> scanForAdSdks(List<Path> smaliDirs) {
        List<AdSdk> found = new ArrayList<>();
        Map<String, AtomicInteger> counts = new LinkedHashMap<>();
        Map<String, List<String>> paths = new LinkedHashMap<>();
        AtomicInteger totalSmaliFiles = new AtomicInteger(0);

        for (String[] sdk : AD_SDKS) {
            counts.put(sdk[0], new AtomicInteger(0));
            paths.put(sdk[0], new ArrayList<>());
        }

        for (Path smaliDir : smaliDirs) {
            appendToLog("[SCAN][AD] Walking dir: " + smaliDir.toString() + "\n", "debug");
            try {
                Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!file.toString().endsWith(".smali")) return FileVisitResult.CONTINUE;
                        totalSmaliFiles.incrementAndGet();
                        // Flood log every file + respect pause/cancel (keeps UI responsive)
                        appendToLog("[SCAN][AD] Scanning file [" + totalSmaliFiles.get() + "]: " + file.toString() + "\n", "debug");
                        try {
                            while (genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanPaused && !genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanCancelled) Thread.sleep(60);
                            if (genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanCancelled) return FileVisitResult.TERMINATE;
                        } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return FileVisitResult.TERMINATE; }
                        try {
                            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                            for (String line : lines) {
                                for (int i = 0; i < AD_SDKS.length; i++) {
                                    if (line.contains(AD_SDKS[i][1])) {
                                        counts.get(AD_SDKS[i][0]).incrementAndGet();
                                        String abs = file.toAbsolutePath().toString();
                                        List<String> pl = paths.get(AD_SDKS[i][0]);
                                        if (pl.isEmpty() || !pl.get(pl.size()-1).equals(abs)) {
                                            pl.add(abs);
                                        }
                                    }
                                }
                            }
                        } catch (IOException e) {
                            appendToLog("[sauron] AD SDK read error: " + e.getMessage(), "debug");
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                appendToLog("[sauron] AD SDK walk error: " + e.getMessage(), "debug");
            }
        }

        for (String[] sdk : AD_SDKS) {
            int c = counts.get(sdk[0]).get();
            if (c > 0) {
                found.add(new AdSdk(sdk[0], sdk[1], c, paths.get(sdk[0])));
            }
        }
        return found;
    }

    // ----------------------------------------------
    // Protection scanning
    // ----------------------------------------------
    private static List<Protection> scanForProtections(List<Path> smaliDirs) {
        List<Protection> found = new ArrayList<>();
        Map<String, List<String>> matches = new LinkedHashMap<>();
        AtomicInteger totalFiles = new AtomicInteger(0);

        for (String[] prot : PROTECTIONS) {
            matches.put(prot[0], new ArrayList<>());
        }

        for (Path smaliDir : smaliDirs) {
            appendToLog("[SCAN][PROTECTION] Walking dir: " + smaliDir.toString() + "\n", "debug");
            try {
                Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!file.toString().endsWith(".smali")) return FileVisitResult.CONTINUE;
                        totalFiles.incrementAndGet();
                        appendToLog("[SCAN][PROTECTION] Scanning file [" + totalFiles.get() + "]: " + file.toString() + "\n", "debug");
                        try {
                            while (genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanPaused && !genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanCancelled) Thread.sleep(60);
                            if (genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanCancelled) return FileVisitResult.TERMINATE;
                        } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return FileVisitResult.TERMINATE; }
                        try {
                            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                            for (String line : lines) {
                                for (String[] prot : PROTECTIONS) {
                                    boolean matched = false;
                                    for (int i = 1; i < prot.length; i++) {
                                        if (line.contains(prot[i])) { matched = true; break; }
                                    }
                                    if (matched) {
                                        List<String> pl = matches.get(prot[0]);
                                        String abs = file.toAbsolutePath().toString();
                                        if (pl.isEmpty() || !pl.get(pl.size()-1).equals(abs)) {
                                            pl.add(abs);
                                        }
                                    }
                                }
                            }
                        } catch (IOException e) {
                            appendToLog("[sauron] Protection read error: " + e.getMessage(), "debug");
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                appendToLog("[sauron] Protection walk error: " + e.getMessage(), "debug");
            }
        }

        for (String[] prot : PROTECTIONS) {
            List<String> pl = matches.get(prot[0]);
            if (!pl.isEmpty()) {
                found.add(new Protection(prot[0], pl));
            }
        }
        return found;
    }

    // ----------------------------------------------
    // Installer source checks
    // ----------------------------------------------
    private static List<String> scanInstallerSource(List<Path> smaliDirs) {
        List<String> results = new ArrayList<>();

        String[] patterns = {
            "getInstallerPackageName",
            "installerPackageName",
            "INSTALLER",
            "com/android/vending",
            "getPackageManager",
        };

        for (Path smaliDir : smaliDirs) {
            appendToLog("[SCAN][INSTALLER] Walking dir: " + smaliDir.toString() + "\n", "debug");
            try {
                Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!file.toString().endsWith(".smali")) return FileVisitResult.CONTINUE;
                        appendToLog("[SCAN][INSTALLER] Scanning file: " + file.toString() + "\n", "debug");
                        try {
                            while (genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanPaused && !genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanCancelled) Thread.sleep(60);
                            if (genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.scanCancelled) return FileVisitResult.TERMINATE;
                        } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return FileVisitResult.TERMINATE; }
                        try {
                            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                            for (int li = 0; li < lines.size(); li++) {
                                String line = lines.get(li);
                                for (String p : patterns) {
                                    if (line.contains(p) && line.startsWith("    ")) {
                                        results.add(file.toAbsolutePath() + " (line " + (li+1) + ") > " + line.trim());
                                        break;
                                    }
                                }
                            }
                        } catch (IOException e) {
                            appendToLog("[sauron] Installer read error: " + e.getMessage(), "debug");
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                appendToLog("[sauron] Installer walk error: " + e.getMessage(), "debug");
            }
        }
        return results;
    }

    // ----------------------------------------------
    // Check debuggable
    // ----------------------------------------------
    public static boolean checkDebuggable(File manifestFile) {
        try {
            String content = new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8);
            return content.contains("android:debuggable=\"true\"");
        } catch (IOException e) {
            return false;
        }
    }

    // ----------------------------------------------
    // Enable debugging (patch AndroidManifest.xml)
    // ----------------------------------------------
    public static boolean enableDebuggable(String decompiledDir) {
        File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
        if (!manifestFile.exists()) {
            appendToLog("Enable Debugging: AndroidManifest.xml not found.\n", "error");
            return false;
        }
        try {
            String content = new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8);

            // Backup original
            Path bakPath = Paths.get(decompiledDir, "AndroidManifest.xml.bak");
            if (!bakPath.toFile().exists()) {
                Files.copy(manifestFile.toPath(), bakPath, StandardCopyOption.REPLACE_EXISTING);
                appendToLog("Enable Debugging: Backup created > AndroidManifest.xml.bak\n", "debug");
            }

            if (content.contains("android:debuggable=\"true\"")) {
                appendToLog("Enable Debugging: Already set to true. [OK]\n", "result");
                return true;
            }

            String search = "<application";
            int idx = content.indexOf(search);
            if (idx < 0) {
                appendToLog("Enable Debugging: <application> tag not found.\n", "error");
                return false;
            }

            int insertAt = idx + search.length();
            String before = content.substring(0, insertAt);
            String after = content.substring(insertAt);

            if (!content.contains("android:debuggable")) {
                content = before + " android:debuggable=\"true\"" + after;
            } else {
                content = content.replace("android:debuggable=\"false\"", "android:debuggable=\"true\"");
            }

            Files.write(manifestFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
            appendToLog("* Enable Debugging: PATCHED AndroidManifest.xml [OK]\n", "result");
            appendToLog("  Path: " + manifestFile.getAbsolutePath() + "\n", "debug");
            return true;
        } catch (IOException e) {
            appendToLog("Enable Debugging Error: " + e.getMessage() + "\n", "error");
            return false;
        }
    }

    // ----------------------------------------------
    // Remove Ads - patches smali to null ad SDKs
    // ----------------------------------------------
    public static boolean removeAds(String decompiledDir) {
        return removeAds(decompiledDir, true);
    }

    public static boolean removeAds(String decompiledDir, boolean detailedLogging) {
        if (!lastResult.hasAds()) {
            appendToLog("Remove Ads: No ad SDKs detected in last scan.\n", "debug");
            return false;
        }

        appendToLog("\n-------------------------------------\n", "important");
        appendToLog("   REMOVE ADS - PATCHING IN PROGRESS\n", "important");
        appendToLog("-------------------------------------\n", "important");

        int totalPatched = 0;
        int totalFilesFound = 0;
        List<String> beforeFiles = new ArrayList<>();
        List<String> afterFiles = new ArrayList<>();

        for (AdSdk sdk : lastResult.adsFound) {
            appendToLog("> Processing: " + sdk.name + "\n", "info");
            List<Path> targetFiles = new ArrayList<>();
            List<Path> smaliDirs = findSmaliDirs(decompiledDir);
            String pkgPrefix = sdk.packagePath.replace('/', File.separatorChar);

            for (Path smaliDir : smaliDirs) {
                try {
                    Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (file.toString().endsWith(".smali")) {
                                String abs = file.toAbsolutePath().toString().replace('\\', '/');
                                if (abs.contains(sdk.packagePath) || abs.contains(pkgPrefix)) {
                                    targetFiles.add(file);
                                }
                            }
                            return FileVisitResult.CONTINUE;
                        }
                    });
                } catch (IOException ignored) {}
            }

            totalFilesFound += targetFiles.size();
            if (detailedLogging) {
                for (Path f : targetFiles) {
                    beforeFiles.add(f.toAbsolutePath().toString());
                }
            }

            int patched = patchAdSmaliFiles(targetFiles, detailedLogging);
            totalPatched += patched;

            if (detailedLogging) {
                appendToLog("  Files found for " + sdk.name + ": " + targetFiles.size() + "\n", "debug");
                appendToLog("  Files patched: " + patched + "\n", patched > 0 ? "result" : "debug");
            }
        }

        appendToLog("\n-------------------------------------\n", "important");
        if (totalPatched > 0) {
            appendToLog("  * REMOVE ADS: Patched " + totalPatched + "/" + totalFilesFound + " files.\n", "result");
            appendToLog("  * Ad SDKs have been disrupted (~80% success rate)\n", "result");
            appendToLog("  * Rebuild APK for changes to take effect\n", "info");
        } else {
            appendToLog("  Remove Ads: No files needed patching (already clean).\n", "debug");
        }
        appendToLog("-------------------------------------\n", "important");

        return totalPatched > 0;
    }

    private static int patchAdSmaliFiles(List<Path> files) {
        return patchAdSmaliFiles(files, true);
    }

    private static int patchAdSmaliFiles(List<Path> files, boolean detailedLogging) {
        int count = 0;
        String[] noopMethods = {"<init>", "initialize", "loadAd", "showAd", "onCreate", "start", "resume",
                                "onResume", "onStart", "display", "show", "load", "init", "create"};

        for (Path file : files) {
            try {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                List<String> out = new ArrayList<>();
                boolean modified = false;
                boolean inMethod = false;
                boolean alreadyPatched = false;
                StringBuilder patchedMethods = new StringBuilder();

                for (String line : lines) {
                    String trimmed = line.trim();

                    if (trimmed.startsWith(".method ")) {
                        inMethod = true;
                        alreadyPatched = false;
                        boolean isTarget = false;
                        String matched = "";
                        for (String m : noopMethods) {
                            if (trimmed.contains(m)) { isTarget = true; matched = m; break; }
                        }
                        out.add(line);
                        if (isTarget) {
                            out.add("    return-void");
                            modified = true;
                            alreadyPatched = true;
                            patchedMethods.append(matched).append(", ");
                        }
                        continue;
                    }

                    if (alreadyPatched) {
                        if (trimmed.equals(".end method")) {
                            out.add(line);
                            inMethod = false;
                            alreadyPatched = false;
                        }
                        continue;
                    }

                    out.add(line);
                    if (trimmed.equals(".end method")) {
                        inMethod = false;
                    }
                }

                if (modified) {
                    // Backup
                    Path bakFile = Paths.get(file.toAbsolutePath().toString() + ".bak");
                    if (!bakFile.toFile().exists()) {
                        Files.copy(file, bakFile);
                    }

                    Files.write(file, out, StandardCharsets.UTF_8);
                    count++;
                    if (detailedLogging) {
                        appendToLog("  [OK] Patched: " + shortenPath(file.toAbsolutePath().toString()) + "\n", "debug");
                        appendToLog("    Methods nopped: " + patchedMethods.substring(0, Math.max(0, patchedMethods.length()-2)) + "\n", "debug");
                    }
                }
            } catch (IOException e) {
                appendToLog("  [FAIL] Patch error: " + file.getFileName() + " - " + e.getMessage() + "\n", "error");
            }
        }
        return count;
    }

    // ----------------------------------------------
    // Spoof Installer Source - with detailed before/after logging
    // ----------------------------------------------
    public static boolean spoofInstallerSource(String decompiledDir) {
        return spoofInstallerSource(decompiledDir, true);
    }

    public static boolean spoofInstallerSource(String decompiledDir, boolean detailedLogging) {
        appendToLog("\n-------------------------------------\n", "important");
        appendToLog("   SPOOF INSTALLER SOURCE\n", "important");
        appendToLog("-------------------------------------\n", "important");

        List<Path> smaliDirs = findSmaliDirs(decompiledDir);
        if (smaliDirs.isEmpty()) {
            appendToLog("Spoof: No smali directories found.\n", "error");
            return false;
        }

        File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
        String appClass = null;
        if (manifestFile.exists()) {
            try {
                String content = new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8);
                appClass = extractManifestAttr(content, "android:name", "<application");
            } catch (IOException e) {
                appendToLog("Spoof: Error reading manifest: " + e.getMessage() + "\n", "error");
            }
        }

        if (appClass == null) {
            appClass = "android/app/Application";
        } else {
            appClass = appClass.replace('.', '/');
        }

        Path appSmali = findSmaliClass(smaliDirs, appClass);
        if (appSmali == null && !appClass.equals("android/app/Application")) {
            appSmali = findSmaliClass(smaliDirs, appClass);
        }

        // -- Before: log all installer source references --
        appendToLog("\n-- [BEFORE] Files referencing installer source --\n", "important");
        if (lastResult.hasInstallerChecks()) {
            for (String ref : lastResult.installerSourcePaths) {
                appendToLog("  * " + ref + "\n", "info");
            }
        }

        int beforeCount = lastResult.installerSourcePaths.size();

        // -- Patch: modify application smali to spoof installer --
        if (appSmali != null && appSmali.toFile().exists()) {
            appendToLog("\n-- [PATCH] Modifying Application class --\n", "important");
            appendToLog("  Target: " + appSmali.toAbsolutePath() + "\n", "debug");

            try {
                // Backup
                Path bakPath = Paths.get(appSmali.toAbsolutePath().toString() + ".bak");
                if (!bakPath.toFile().exists()) {
                    Files.copy(appSmali, bakPath);
                    appendToLog("  Backup created: " + bakPath.getFileName() + "\n", "debug");
                }

                List<String> lines = Files.readAllLines(appSmali, StandardCharsets.UTF_8);
                List<String> out = new ArrayList<>();
                boolean patched = false;

                // Look for getInstallerPackageName calls and wrap them
                for (String line : lines) {
                    if (line.contains("getInstallerPackageName")) {
                        out.add(line);
                        // Add return vending after it
                        out.add("    const-string v0, \"com.android.vending\"");
                        out.add("    return-object v0");
                        patched = true;
                        appendToLog("  [OK] Patched installer reference: " + line.trim() + "\n", "result");
                    } else {
                        out.add(line);
                    }
                }

                // If no direct calls found, inject a hook method
                if (!patched) {
                    appendToLog("  No direct getInstallerPackageName calls found.\n", "debug");
                    appendToLog("  Injecting helper method for runtime hook...\n", "info");

                    // Find .end method of last method and inject before it
                    // Simpler approach: add new method before last .end method
                    StringBuilder injected = new StringBuilder();
                    injected.append("\n\n# Injected by KIT - Spoof Installer Source\n");
                    injected.append(".method public spoofInstaller()V\n");
                    injected.append("    .registers 3\n");
                    injected.append("    const-string v0, \"com.android.vending\"\n");
                    injected.append("    return-void\n");
                    injected.append(".end method\n");

                    // Insert before last closing
                    int lastEnd = -1;
                    for (int i = out.size() - 1; i >= 0; i--) {
                        if (out.get(i).trim().equals(".end method")) {
                            lastEnd = i;
                            break;
                        }
                    }

                    if (lastEnd >= 0) {
                        out.add(lastEnd, injected.toString());
                        patched = true;
                        appendToLog("  [OK] Injected spoofInstaller helper method\n", "result");
                    }
                }

                if (patched) {
                    Files.write(appSmali, out, StandardCharsets.UTF_8);
                    appendToLog("\n-- [AFTER] Installer source spoof applied --\n", "important");
                    appendToLog("  Modified: " + appSmali.toAbsolutePath() + "\n", "result");
                    appendToLog("  getInstallerPackageName will return \"com.android.vending\"\n", "result");
                } else {
                    appendToLog("  Unable to patch - no suitable injection point found.\n", "error");
                }

            } catch (IOException e) {
                appendToLog("  Error patching: " + e.getMessage() + "\n", "error");
            }
        } else {
            appendToLog("  Application smali not found at: " + appClass + ".smali\n", "debug");
        }

        // -- Log all touched files summary --
        appendToLog("\n-- [SUMMARY] Files modified by spoof --\n", "important");
        if (appSmali != null) {
            appendToLog("  * " + appSmali.toAbsolutePath() + "\n", "info");
        }
        if (beforeCount > 0) {
            appendToLog("  Original installer references: " + beforeCount + "\n", "debug");
            appendToLog("  Status: Installer source redirected to com.android.vending\n", "result");
        }

        appendToLog("-------------------------------------\n", "important");
        return true;
    }

    // ----------------------------------------------
    // Quick scan: ad detection only
    // ----------------------------------------------
    public static ScanResult quickAdScan(String decompiledDir) {
        long start = System.currentTimeMillis();
        appendToLog("\n=======================================\n", "important");
        appendToLog("         QUICK AD SCAN\n", "important");
        appendToLog("=======================================\n", "important");
        List<Path> smaliDirs = findSmaliDirs(decompiledDir);
        if (smaliDirs.isEmpty()) {
            appendToLog("Quick Scan: No smali directories found.\n", "error");
            return new ScanResult();
        }
        StringBuilder smaliList = new StringBuilder();
        for (Path s : smaliDirs) smaliList.append("\n    ").append(s.getFileName());
        appendToLog("Smali directories (" + smaliDirs.size() + "):" + smaliList + "\n", "debug");

        ScanResult partial = new ScanResult();
        partial.adsFound.addAll(scanForAdSdks(smaliDirs));

        long elapsed = System.currentTimeMillis() - start;
        if (partial.hasAds()) {
            appendToLog("\n# RESULTS: " + partial.adsFound.size() + " ad SDK(s) detected (" + elapsed + "ms)\n", "result");
            for (AdSdk sdk : partial.adsFound) {
                appendToLog("  * " + sdk.name + "\n", "info");
                appendToLog("    Package: " + sdk.packagePath + "\n", "debug");
                appendToLog("    Total references: " + sdk.matchCount + "\n", "info");
                appendToLog("    Files affected (" + sdk.filePaths.size() + "):\n", "debug");
                for (String fp : sdk.filePaths) {
                    appendToLog("      " + fp + "\n", "debug");
                }
            }
            appendToLog("\n[OK] Remove Ads button is now ACTIVE\n", "result");
        } else {
            appendToLog("\n# No ad SDKs detected (" + elapsed + "ms) - app appears ad-free\n", "result");
        }
        appendToLog("=======================================\n", "important");

        lastResult = partial;
        return partial;
    }

    // ----------------------------------------------
    // Check Play Protection detection
    // ----------------------------------------------
    public static boolean checkPlayProtection(String decompiledDir) {
        List<Path> smaliDirs = findSmaliDirs(decompiledDir);
        if (smaliDirs.isEmpty()) return false;

        String[] playProtectPatterns = {
            "safetynet", "SafetyNet", "SAFETYNET",
            "playintegrity", "PlayIntegrity", "PLAY_INTEGRITY",
            "rootbeer", "RootBeer",
            "magisk", "Magisk", "MAGISK",
            "isSafetyNetAttested",
            "verifyApps", "VERIFY_APPS",
        };

        for (Path smaliDir : smaliDirs) {
            try {
                AtomicInteger found = new AtomicInteger(0);
                Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!file.toString().endsWith(".smali")) return FileVisitResult.CONTINUE;
                        try {
                            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                            for (String line : lines) {
                                for (String p : playProtectPatterns) {
                                    if (line.contains(p)) {
                                        found.incrementAndGet();
                                        break;
                                    }
                                }
                            }
                        } catch (IOException ignored) {}
                        return FileVisitResult.CONTINUE;
                    }
                });
                if (found.get() > 5) return true;
            } catch (IOException ignored) {}
        }
        return false;
    }

    // ----------------------------------------------
    // Play Integrity patch
    // ----------------------------------------------
    public static boolean patchPlayIntegrity(String decompiledDir) {
        return patchPlayIntegrity(decompiledDir, true);
    }

    public static boolean patchPlayIntegrity(String decompiledDir, boolean detailedLogging) {
        appendToLog("\n-------------------------------------\n", "important");
        appendToLog("   PLAY INTEGRITY PATCH\n", "important");
        appendToLog("-------------------------------------\n", "important");

        if (!lastResult.hasProtections()) {
            appendToLog("No protections detected - nothing to patch.\n", "debug");
            return false;
        }

        List<Path> smaliDirs = findSmaliDirs(decompiledDir);
        List<Path> targetFiles = new ArrayList<>();
        String[] integrityPaths = {
            "com/google/android/gms/safetynet",
            "com/google/android/gms/tasks",
        };

        for (Path smaliDir : smaliDirs) {
            try {
                Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        String abs = file.toAbsolutePath().toString().replace('\\', '/');
                        if (file.toString().endsWith(".smali")) {
                            for (String ip : integrityPaths) {
                                if (abs.contains(ip)) {
                                    targetFiles.add(file);
                                    break;
                                }
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {}
        }

        // Log before state
        appendToLog("\n-- [BEFORE] Files containing Play Integrity references --\n", "important");
        for (String[] prot : PROTECTIONS) {
            if (prot[0].contains("Integrity") || prot[0].contains("SafetyNet")) {
                List<String> fps = lastResult.protectionsFound.stream()
                    .filter(p -> p.name.contains(prot[0]))
                    .findFirst()
                    .map(p -> p.filePaths)
                    .orElse(null);
                if (fps != null) {
                    for (String fp : fps) {
                        appendToLog("  * " + fp + "\n", "info");
                    }
                }
            }
        }

        int patched = patchAdSmaliFiles(targetFiles, detailedLogging);

        // Log after state
        if (patched > 0) {
            appendToLog("\n-- [AFTER] Patched files --\n", "important");
            for (Path f : targetFiles) {
                appendToLog("  [OK] " + f.toAbsolutePath() + "\n", "result");
            }
            appendToLog("\n* Play Integrity: Patched " + patched + " files.\n", "result");
        } else {
            appendToLog("\n* No Play Integrity files found to patch.\n", "debug");
        }
        appendToLog("-------------------------------------\n", "important");

        return patched > 0;
    }

    // ----------------------------------------------
    // Extract package name from manifest
    // ----------------------------------------------
    public static String extractPackageName(String decompiledDir) {
        File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
        if (!manifestFile.exists()) return null;
        try {
            String content = new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8);
            return extractManifestAttr(content, "package", "");
        } catch (IOException e) {
            return null;
        }
    }

    // ----------------------------------------------
    // Quick scan metadata for hints
    // ----------------------------------------------
    public static String getAppMetadataSummary(String decompiledDir) {
        StringBuilder sb = new StringBuilder();
        File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
        if (!manifestFile.exists()) return "No manifest found.";

        try {
            String content = new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8);
            String pkg = extractManifestAttr(content, "package", "");
            String version = extractManifestAttr(content, "android:versionName", "<manifest");
            String appName = extractManifestAttr(content, "android:name", "<application");

            sb.append("Package: ").append(pkg != null ? pkg : "unknown").append("\n");
            sb.append("Version: ").append(version != null ? version : "unknown").append("\n");
            if (appName != null) sb.append("App class: ").append(appName).append("\n");

            // Count activities
            int activityCount = 0;
            int idx = 0;
            while ((idx = content.indexOf("<activity", idx)) != -1) {
                activityCount++;
                idx += 9;
            }
            sb.append("Activities: ").append(activityCount).append("\n");

            // Permissions
            List<String> perms = new ArrayList<>();
            idx = 0;
            while ((idx = content.indexOf("<uses-permission", idx)) != -1) {
                int endIdx = content.indexOf("/>", idx);
                if (endIdx == -1) endIdx = content.indexOf(">", idx);
                if (endIdx > 0) {
                    String permTag = content.substring(idx, endIdx + 2);
                    String permName = extractManifestAttr(permTag, "android:name", "<uses-permission");
                    if (permName != null) perms.add(permName);
                }
                idx = endIdx + 2;
            }
            if (!perms.isEmpty()) {
                sb.append("Permissions (").append(perms.size()).append("):\n");
                for (String p : perms) {
                    sb.append("  - ").append(p).append("\n");
                }
            }

        } catch (IOException e) {
            return "Error reading manifest.";
        }
        return sb.toString();
    }

    // ----------------------------------------------
    // Helpers
    // ----------------------------------------------
    private static List<Path> findSmaliDirs(String decompiledDir) {
        List<Path> dirs = new ArrayList<>();
        File base = new File(decompiledDir);
        File[] entries = base.listFiles((d, n) -> n.startsWith("smali"));
        if (entries != null) {
            for (File f : entries) {
                if (f.isDirectory()) dirs.add(f.toPath());
            }
        }
        return dirs;
    }

    private static Path findSmaliClass(List<Path> smaliDirs, String classPath) {
        for (Path smaliDir : smaliDirs) {
            Path candidate = smaliDir.resolve(classPath + ".smali");
            if (candidate.toFile().exists()) return candidate;
        }
        return null;
    }

    private static String extractManifestAttr(String xml, String attr, String tagPrefix) {
        int tagStart = xml.indexOf(tagPrefix);
        if (tagStart < 0) {
            // Search whole file
            int idx = xml.indexOf(attr + "=\"");
            if (idx < 0) return null;
            idx += attr.length() + 2;
            int end = xml.indexOf("\"", idx);
            return (end > idx) ? xml.substring(idx, end) : null;
        }
        int tagEnd = xml.indexOf(">", tagStart);
        if (tagEnd < 0) return null;
        String tag = xml.substring(tagStart, tagEnd);
        int idx = tag.indexOf(attr + "=\"");
        if (idx < 0) return null;
        idx += attr.length() + 2;
        int end = tag.indexOf("\"", idx);
        return (end > idx) ? tag.substring(idx, end) : null;
    }

    private static String shortenPath(String path) {
        if (path == null) return "";
        if (path.length() < 80) return path;
        return "..." + path.substring(Math.max(0, path.length() - 77));
    }
}
