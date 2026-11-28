package genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager;

import genesys.memory.local_storage;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static spawner.main_frame.appendToLog;

public class emulator_controller {

    private final avd_integrity_config cfg;
    private final adb_shell_util adb;
    private final String sdkRoot;
    private final String emulatorPath;
    private final String avdmanagerPath;
    private Process emulatorProcess;

    private static volatile boolean hasLoggedEnv = false;

    public emulator_controller(avd_integrity_config cfg) {
        this.cfg = cfg;
        this.sdkRoot = resolveSdkRoot();
        this.emulatorPath = resolveEmulator();
        String adbPath = resolveAdb();
        this.adb = new adb_shell_util(adbPath);
        this.avdmanagerPath = resolveAvdmanager();
        logEnvironment();
    }

    public adb_shell_util adb() {
        return adb;
    }

    public String sdkRoot() {
        return sdkRoot;
    }

    public String emulatorPath() {
        return emulatorPath;
    }

    private String resolveSdkRoot() {
        String c = cfg.sdkPath();
        if (c != null && !c.trim().isEmpty() && new File(c.trim()).isDirectory()) return c.trim();
        String d = avd_integrity_config.autoDetectSdk();
        if (d != null) {
            cfg.setSdkPath(d);
            return d;
        }
        return null;
    }

    private String resolveAdb() {
        if (sdkRoot != null) {
            File f = new File(sdkRoot, "platform-tools/adb.exe");
            if (f.isFile()) return f.getAbsolutePath();
            File g = new File(sdkRoot, "platform-tools/adb");
            if (g.isFile()) return g.getAbsolutePath();
        }
        return "adb";
    }

    private String resolveEmulator() {
        if (sdkRoot != null) {
            File f = new File(sdkRoot, "emulator/emulator.exe");
            if (f.isFile()) return f.getAbsolutePath();
            File g = new File(sdkRoot, "emulator/emulator");
            if (g.isFile()) return g.getAbsolutePath();
        }
        return "emulator";
    }

    private String resolveAvdmanager() {
        if (sdkRoot != null) {
            File f = new File(sdkRoot, "cmdline-tools/latest/bin/avdmanager.bat");
            if (f.isFile()) return f.getAbsolutePath();
            File g = new File(sdkRoot, "cmdline-tools/latest/bin/avdmanager");
            if (g.isFile()) return g.getAbsolutePath();
            File h = new File(sdkRoot, "tools/bin/avdmanager.bat");
            if (h.isFile()) return h.getAbsolutePath();
        }
        return "avdmanager";
    }

    private void logEnvironment() {
        if (hasLoggedEnv) return;
        hasLoggedEnv = true;
        appendToLog("SDK root    : " + (sdkRoot == null ? "(not found)" : sdkRoot), "info");
        appendToLog("ADB         : " + adb.getAdbPath(), "info");
        appendToLog("Emulator    : " + emulatorPath, "info");
        appendToLog("avdmanager  : " + avdmanagerPath, "info");
    }

    public List<String> listAvds() {
        List<String> out = new ArrayList<>();
        try {
            ProcessBuilder pb = new ProcessBuilder(emulatorPath, "-list-avds");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.trim().isEmpty()) out.add(line.trim());
                }
            }
            if (!p.waitFor(30, TimeUnit.SECONDS)) p.destroyForcibly();
        } catch (Exception e) {
            appendToLog("emulator -list-avds failed: " + e.getMessage(), "error");
        }
        return out;
    }

    public boolean isAvdPresent(String name) {
        if (name == null) return false;
        for (String a : listAvds()) {
            if (a.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    public boolean createAvd() {
        String name = cfg.avdName();
        if (isAvdPresent(name)) {
            appendToLog("AVD '" + name + "' already exists. Skipping creation.", "result");
            return true;
        }
        String image = avd_integrity_config.DEFAULT_SYSTEM_IMAGE;
        List<String> args = new ArrayList<>();
        args.add("create");
        args.add("avd");
        args.add("-n");
        args.add(name);
        args.add("-k");
        args.add(image);
        String profile = cfg.deviceProfile();
        boolean withProfile = profile != null && !profile.trim().isEmpty();
        if (withProfile) {
            args.add("-d");
            args.add(profile);
        }
        args.add("--force");
        appendToLog("Creating AVD '" + name + "' image=" + image + (withProfile ? " device=" + profile : ""), "important");
        int rc = runAvdmanager(args, 180);
        if (rc != 0 && withProfile) {
            appendToLog("Device profile '" + profile + "' rejected. Retrying without it.", "warning");
            rc = runAvdmanager(List.of("create", "avd", "-n", name, "-k", image, "--force"), 180);
        }
        boolean ok = rc == 0 && isAvdPresent(name);
        appendToLog(ok ? "AVD is ready." : "AVD creation failed (rc=" + rc + ").", ok ? "result" : "error");
        return ok;
    }

    public boolean deleteAvd() {
        String name = cfg.avdName();
        appendToLog("Deleting AVD '" + name + "'...", "important");
        killEmulator();
        int rc = runAvdmanager(List.of("delete", "avd", "-n", name), 60);
        boolean cleaned = true;
        File avdHome = new File(System.getProperty("user.home"), ".android/avd");
        if (avdHome.isDirectory()) {
            File ini = new File(avdHome, name + ".ini");
            if (ini.exists()) cleaned &= ini.delete();
            File avdDir = new File(avdHome, name + ".avd");
            if (avdDir.isDirectory()) cleaned &= local_storage.delete_path(avdDir.getAbsolutePath());
        }
        boolean ok = rc == 0 && !isAvdPresent(name);
        appendToLog(ok ? "AVD deleted." : "AVD delete may have partially failed (rc=" + rc + ", cleanup=" + cleaned + ").",
                ok ? "result" : "error");
        return ok;
    }

    private int runAvdmanager(List<String> args, long timeoutSec) {
        List<String> cmd = new ArrayList<>();
        String lower = avdmanagerPath.toLowerCase();
        if (lower.endsWith(".bat") || lower.endsWith(".cmd") || lower.indexOf('\\') < 0) {
            cmd.add("cmd.exe");
            cmd.add("/c");
        }
        cmd.add(avdmanagerPath);
        cmd.addAll(args);
        appendToLog("avdmanager > " + String.join(" ", cmd), "debug");
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            if (sdkRoot != null) {
                pb.environment().put("ANDROID_HOME", sdkRoot);
                pb.environment().put("ANDROID_SDK_ROOT", sdkRoot);
            }
            pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
            Process p = pb.start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    appendToLog("  avdmanager | " + line, "info");
                }
            }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                appendToLog("avdmanager timed out.", "error");
                return -1;
            }
            return p.exitValue();
        } catch (Exception e) {
            appendToLog("avdmanager execution error: " + e.getMessage(), "error");
            return -1;
        }
    }

    public String deviceSerial() {
        adb_shell_util.AdbResult d = adb.run(List.of("devices"), 15, false);
        String configured = cfg.serial();
        List<String> emulators = new ArrayList<>();
        boolean configuredOnline = false;
        for (String line : d.output.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("List of")) continue;
            String[] parts = t.split("\\s+");
            if (parts.length < 2) continue;
            if (!parts[1].equals("device")) continue;
            if (configured != null && !configured.isEmpty() && parts[0].equals(configured)) {
                if (parts[0].startsWith("emulator-")) configuredOnline = true;
            }
            if (parts[0].startsWith("emulator-")) emulators.add(parts[0]);
        }
        if (configuredOnline) return configured;
        if (!emulators.isEmpty()) {
            emulators.sort((a, b) -> Integer.compare(emulatorPort(a), emulatorPort(b)));
            if (configured != null && !configured.isEmpty() && !configured.startsWith("emulator-")) {
                appendToLog("Configured serial '" + configured + "' is not an emulator; selected " + emulators.get(0) + " instead.", "warning");
            }
            return emulators.get(0);
        }
        return null;
    }

    private static int emulatorPort(String serial) {
        try {
            int idx = serial.indexOf('-');
            return idx < 0 ? Integer.MAX_VALUE : Integer.parseInt(serial.substring(idx + 1));
        } catch (Exception e) {
            return Integer.MAX_VALUE;
        }
    }

    public boolean waitForBoot(long timeoutMs) {
        long start = System.currentTimeMillis();
        long deadline = start + timeoutMs;
        boolean deviceLogged = false;
        int lastProgress = -1;
        adb.quietMode = true;
        // Slow-PC fix: cache the serial after first sighting instead of spawning
        // `adb devices` on every 2s tick. Re-query only if the shell probe fails
        // (device vanished) or no device has been seen yet.
        String cachedSerial = null;
        try {
            while (System.currentTimeMillis() < deadline) {
                if (cachedSerial == null) cachedSerial = deviceSerial();
                String serial = cachedSerial;
                if (serial != null) {
                    if (!deviceLogged) {
                        deviceLogged = true;
                        appendToLog("Device " + serial + " appeared in adb after " + (System.currentTimeMillis() - start)
                                + "ms. Waiting for Android to finish booting...", "debug");
                    }
                    adb_shell_util.AdbResult b = adb.shellOn(serial,
                            "getprop sys.boot_completed; getprop sys.boot_progress", 15, false);
                    if (!b.success()) {
                        // Device vanished mid-boot - drop cache so next tick re-queries.
                        cachedSerial = null;
                    }
                    if (b.success()) {
                        String[] parts = b.output.trim().split("\\s+");
                        if (parts.length > 0 && "1".equals(parts[0].trim())) {
                            appendToLog("sys.boot_completed=1 - Android fully booted after "
                                    + (System.currentTimeMillis() - start) + "ms.", "debug");
                            return true;
                        }
                        if (parts.length > 1) {
                            try {
                                int v = Integer.parseInt(parts[1].trim());
                                if (v >= lastProgress + 10) {
                                    lastProgress = v;
                                    appendToLog("Boot progress: " + v + "%  (elapsed "
                                            + (System.currentTimeMillis() - start) + "ms)", "debug");
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return false;
                }
            }
            appendToLog("Boot wait timed out after " + timeoutMs + "ms. Last seen device: "
                    + (deviceLogged ? "present" : "none") + ".", "warning");
            return false;
        } finally {
            adb.quietMode = false;
        }
    }

    public boolean launchEmulator(boolean wipeData, long bootTimeoutMs) {
        return launchEmulator(wipeData, bootTimeoutMs, false);
    }

    public boolean launchEmulator(boolean wipeData, long bootTimeoutMs, boolean fastBoot) {
        String name = cfg.avdName();
        long launchStart = System.currentTimeMillis();
        String extra = cfg.extraArgs();
        String mode = resolveBootMode(wipeData, fastBoot);
        String modeLabel;
        switch (mode) {
            case "cold":
                modeLabel = "COLD BOOT - no snapshot";
                break;
            case "coldSave":
                modeLabel = "FRESH BOOT - snapshot saved (Magisk guard)";
                break;
            default:
                modeLabel = "QUICK BOOT - snapshot";
                break;
        }
        appendToLog("Launching emulator: " + emulatorPath + " -avd " + name
                + (wipeData ? " -wipe-data" : "")
                + "  [" + modeLabel + "]", "important");
        String reason = bootBlockReason(wipeData, fastBoot);
        if (reason != null) {
            appendToLog("FAST BOOT GUARD: " + reason + " Forcing -no-snapshot-load (fresh boot, snapshot re-saved on exit).", "warning");
        }
        List<String> cmd = buildLaunchCommand(wipeData, fastBoot, extra);
        // Important (not debug): START must leave the exact launch command in the log.
        appendToLog("Emulator command: " + String.join(" ", cmd), "important");
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            File logDir = new File(local_storage.get_default_path(), "ApkBox_Environment/Logs");
            if (!logDir.exists()) logDir.mkdirs();
            File logFile = new File(logDir, "emulator_" + System.currentTimeMillis() + ".log");
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile));
            emulatorProcess = pb.start();
            appendToLog("Emulator process started (PID " + emulatorProcess.pid() + "). Log: " + logFile.getName(), "info");
        } catch (Exception e) {
            appendToLog("Failed to launch emulator: " + e.getMessage(), "error");
            return false;
        }
        appendToLog("Waiting for Android boot (timeout " + (bootTimeoutMs / 1000) + "s)...", "debug");
        boolean booted = waitForBoot(bootTimeoutMs);
        long bootElapsed = System.currentTimeMillis() - launchStart;
        appendToLog(booted ? "Emulator booted." : "Emulator did not finish booting in time.", booted ? "result" : "warning");
        appendToLog("Emulator boot elapsed: " + bootElapsed + "ms", "debug");
        if (booted && !"cold".equals(mode)) clearSnapshotDirty();
        if (booted) {
            try {
                // One `adb devices` for both probes (slow-PC: fewer process spawns
                // while the guest is still settling after boot).
                String serial = deviceSerial();
                String av = androidVersion(serial);
                appendToLog("Android version: " + av, "info");
                String rs = rootStatus(serial);
                appendToLog("Root status: " + rs, rs.startsWith("ROOTED") ? "result" : "info");
            } catch (Exception ex) {
                appendToLog("Device detect failed: " + ex.getMessage(), "debug");
            }
        }
        return booted;
    }

    public List<String> buildLaunchCommand(boolean wipeData, boolean fastBoot, String extraArgs) {
        List<String> cmd = new ArrayList<>();
        cmd.add(emulatorPath);
        cmd.add("-avd");
        cmd.add(cfg.avdName());
        String mode = resolveBootMode(wipeData, fastBoot);
        if ("cold".equals(mode)) {
            cmd.add("-no-snapshot");
        } else if ("coldSave".equals(mode)) {
            cmd.add("-no-snapshot-load");
        }
        cmd.add("-no-audio");
        cmd.add("-no-boot-anim");
        if (wipeData) cmd.add("-wipe-data");
        // Always set: network emulation + metrics cost CPU even on cold boot (slow-PC fix).
        cmd.add("-no-metrics");
        cmd.add("-netspeed");
        cmd.add("full");
        cmd.add("-netdelay");
        cmd.add("none");
        // Force hardware acceleration unless the user already set -accel explicitly.
        // Without HAXM/WHPX the emulator silently falls back to full emulation (10x slower).
        boolean hasAccel = extraArgs != null && extraArgs.matches("(?s).*-accel\\b.*");
        if (!hasAccel) {
            cmd.add("-accel");
            cmd.add("on");
        }
        if (extraArgs != null && !extraArgs.trim().isEmpty()) {
            cmd.addAll(Arrays.asList(extraArgs.trim().split("\\s+")));
        }
        return cmd;
    }

    public String resolveBootMode(boolean wipeData, boolean fastBoot) {
        if (wipeData || !fastBoot) return "cold";
        if (snapshotDirty()) return "coldSave";
        if (isMagiskPatched() && snapshotMissingOrOlderThanRamdisk()) return "coldSave";
        return "quick";
    }

    public String bootBlockReason(boolean wipeData, boolean fastBoot) {
        if (wipeData || !fastBoot) return null;
        if (snapshotDirty()) return "Magisk state changed since the last snapshot (dirty marker set by the pipeline).";
        if (isMagiskPatched() && snapshotMissingOrOlderThanRamdisk())
            return "Magisk-patched AVD has no valid fresh quick-boot snapshot.";
        return null;
    }

    // ---------------- snapshot guard (protect Magisk / rootAVD workflows) ----------------

    private File avdHomeDir() {
        String home = System.getenv("ANDROID_AVD_HOME");
        if (home != null && !home.trim().isEmpty()) return new File(home.trim());
        return new File(System.getProperty("user.home"), ".android/avd");
    }

    private File avdConfigFile() {
        return new File(new File(avdHomeDir(), cfg.avdName() + ".avd"), "config.ini");
    }

    private File avdDir() {
        return new File(avdHomeDir(), cfg.avdName() + ".avd");
    }

    private File snapshotDir() {
        return new File(avdDir(), "snapshots");
    }

    private File dirtyMarker() {
        return new File(avdDir(), "magisk_snapshot_dirty");
    }

    public boolean snapshotDirty() {
        return dirtyMarker().isFile();
    }

    public void invalidateSnapshots(String reason) {
        File snap = snapshotDir();
        boolean deleted = false;
        if (snap.isDirectory()) {
            deleted = local_storage.delete_path(snap.getAbsolutePath());
        }
        try {
            Files.createDirectories(avdDir().toPath());
        } catch (Exception ignored) {
        }
        try {
            Files.writeString(dirtyMarker().toPath(), String.valueOf(System.currentTimeMillis()), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
        appendToLog("Snapshot guard: invalidated quick-boot snapshots " + (deleted ? "(deleted)" : "(none found)")
                + " - " + reason + ". Next boot is forced fresh to protect the Magisk setup.", "warning");
    }

    public void clearSnapshotDirty() {
        File m = dirtyMarker();
        if (m.isFile() && m.delete()) {
            appendToLog("Snapshot guard cleared - quick boot is permitted again.", "debug");
        }
    }

    public boolean isMagiskPatched() {
        File ramdisk = ramdiskImg();
        if (ramdisk == null || !ramdisk.isFile()) return false;
        return new File(ramdisk.getParentFile(), "ramdisk.img.bak").isFile();
    }

    private boolean snapshotMissingOrOlderThanRamdisk() {
        File snap = snapshotDir();
        if (!snap.isDirectory()) return true;
        long newest = newestFileTime(snap);
        if (newest <= 0) return true;
        File ramdisk = ramdiskImg();
        if (ramdisk == null || !ramdisk.isFile()) return false;
        return newest < ramdisk.lastModified();
    }

    private long newestFileTime(File dir) {
        long best = 0;
        File[] entries = dir.listFiles();
        if (entries == null) return 0;
        for (File f : entries) {
            if (f.isDirectory()) best = Math.max(best, newestFileTime(f));
            else best = Math.max(best, f.lastModified());
        }
        return best;
    }

    private File ramdiskImg() {
        try {
            File ini = avdConfigFile();
            if (!ini.isFile()) return null;
            for (String line : Files.readAllLines(ini.toPath(), StandardCharsets.UTF_8)) {
                int idx = line.indexOf('=');
                if (idx <= 0) continue;
                String key = line.substring(0, idx).trim();
                if ("image.sysdir.1".equals(key)) {
                    String sysdir = line.substring(idx + 1).trim();
                    File img = new File(sdkRoot == null ? "." : sdkRoot, sysdir + "ramdisk.img");
                    return img;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public boolean relaunchAndWaitBoot(long bootTimeoutMs) {
        return relaunchAndWaitBoot(bootTimeoutMs, false);
    }

    public boolean relaunchAndWaitBoot(long bootTimeoutMs, boolean fastBoot) {
        killEmulator();
        try {
            Thread.sleep(4000);
        } catch (InterruptedException ignored) {
        }
        return launchEmulator(false, bootTimeoutMs, fastBoot);
    }

    public void killEmulator() {
        String serial = deviceSerial();
        if (serial != null) {
            adb.runOn(serial, List.of("emu", "kill"), 15, true);
        }
        if (emulatorProcess != null && emulatorProcess.isAlive()) {
            try {
                emulatorProcess.destroyForcibly();
            } catch (Exception ignored) {
            }
        }
        emulatorProcess = null;
    }

    public boolean verifyRoot(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String serial = deviceSerial();
            if (serial != null) {
                adb_shell_util.AdbResult r = adb.suOn(serial, "id", 20, false);
                if (r.success() && r.output.contains("uid=0")) return true;
            }
            try {
                Thread.sleep(2500);
            } catch (InterruptedException e) {
                return false;
            }
        }
        return false;
    }

    // ---------------- device detection ----------------

    private String getProp(String serial, String key) {
        adb_shell_util.AdbResult r = adb.shellOn(serial, "getprop " + key, 15, false);
        return r.success() ? r.output.trim() : "";
    }

    public String androidVersion() {
        return androidVersion(deviceSerial());
    }

    /**
     * Slow-PC fix: single adb invocation for all three props instead of three
     * spawns. Pass a cached serial to avoid a second `adb devices` call.
     */
    public String androidVersion(String serial) {
        if (serial == null) return "no device is online via adb";
        adb_shell_util.AdbResult r = adb.shellOn(serial,
                "getprop ro.build.version.release; getprop ro.build.version.sdk; getprop ro.product.model",
                15, false);
        if (!r.success()) return "Android ? (getprop failed)";
        String[] lines = r.output.split("\n", -1);
        String rel = lines.length > 0 ? lines[0].trim() : "";
        String sdk = lines.length > 1 ? lines[1].trim() : "";
        String model = lines.length > 2 ? lines[2].trim() : "";
        String result = "Android " + (rel.isEmpty() ? "?" : rel);
        if (!sdk.isEmpty()) result += " / API " + sdk;
        if (!model.isEmpty()) result += " / " + model;
        return result;
    }

    public boolean isRooted() {
        return isRooted(deviceSerial());
    }

    /**
     * Slow-PC fix: max 2 adb invocations (su id + one combined shell probe)
     * instead of 3, and serial is passed in so callers do one `adb devices`.
     */
    public boolean isRooted(String serial) {
        if (serial == null) return false;
        adb_shell_util.AdbResult id = adb.suOn(serial, "id", 15, false);
        if (id.success() && id.output.contains("uid=0")) return true;
        adb_shell_util.AdbResult probe = adb.shellOn(serial,
                "ls /data/adb/magisk >/dev/null 2>&1 && echo MAGISK_PRESENT; command -v su >/dev/null 2>&1 && echo SU_PRESENT",
                15, false);
        if (!probe.success()) return false;
        return probe.output.contains("MAGISK_PRESENT") || probe.output.contains("SU_PRESENT");
    }

    public String rootStatus() {
        return rootStatus(deviceSerial());
    }

    /**
     * Slow-PC fix: one serial lookup + 2 adb calls total (su id + combined
     * magisk/su probe). Old code did 2 serial lookups + up to 5 adb calls.
     */
    public String rootStatus(String serial) {
        if (serial == null) return "no device is online via adb";
        adb_shell_util.AdbResult id = adb.suOn(serial, "id", 15, false);
        boolean suWorks = id.success() && id.output.contains("uid=0");
        adb_shell_util.AdbResult probe = adb.shellOn(serial,
                "ls /data/adb/magisk >/dev/null 2>&1 && echo M; command -v su >/dev/null 2>&1 && echo S",
                15, false);
        boolean viaMagisk = probe.success() && probe.output.contains("M");
        boolean suPresent = probe.success() && probe.output.contains("S");
        if (!suWorks && !viaMagisk && !suPresent) return "NOT ROOTED";
        if (viaMagisk && suWorks) return "ROOTED (Magisk, su granted)";
        if (viaMagisk) return "ROOTED (Magisk present, su denied to adb shell)";
        if (suWorks) return "ROOTED (su -> uid=0)";
        return "ROOTED (su binary present, not granted)";
    }
}
