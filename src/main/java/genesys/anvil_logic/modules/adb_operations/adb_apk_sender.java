package genesys.anvil_logic.modules.adb_operations;

import genesys.dependencies.ensure_my_tools_exist;

import javax.swing.*;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static spawner.main_frame.mainFrameInstance;
import genesys.notifications.NotificationManager;

import static genesys.memory.local_storage.selectDirectory;
import static genesys.networking.tools.network_tools.send_metric_data;
import static spawner.main_frame.appendToLog;

public class adb_apk_sender {

    public static final String[] INTERNAL_ROOTS = {
                "/storage/emulated/0",      // Primary internal storage (most devices)
            //  "/storage/emulated/0/Android/data", // App-specific writable area
            //  "/sdcard",                 // Standard Symlink (may be SD card on some devices)
            //  "/mnt/sdcard",             // Legacy Symlink
                "/storage/self/primary",   // Modern Android symlink
            //  "/mnt/user/0/primary",     // Direct mount point
                "/storage/emulated/legacy" // Backward compatibility layer
    };

    ///

    // In adb_apk_sender.java

    public static void send_and_install(String apk_full_path) {
        send_and_install(apk_full_path, false);
    }

    public static void send_and_install(String apk_full_path, boolean installAfterSend) {
        try {
            String adbPath = ensure_my_tools_exist.toolPath("adb.exe");

            // 1. Check Device Connectivity
            String deviceId = getFirstConnectedDevice(adbPath);
            if (deviceId == null) {
                appendToLog("No Adb Devices Found", "error");
                appendToLog("By connecting to adb you can send built apks wireless-ly to your phone and install them automatically, see adb connection panel for usage", "important");
                int retry = JOptionPane.showConfirmDialog(mainFrameInstance,
                    "No ADB device detected.\nConnect your phone with USB debugging or use wireless ADB, then press Yes to retry.\nPress No to skip installation.",
                    "ADB Device Not Found", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (retry == JOptionPane.YES_OPTION) {
                    send_and_install(apk_full_path, installAfterSend);
                }
                return;
            }

            // 2. Validate Input File
            File selectedFile = new File(apk_full_path);
            if (!selectedFile.exists() || !selectedFile.isFile()) {
                appendToLog("Failed to send, File not found or invalid : " + apk_full_path, "error");
                return;
            }

            String localApkPath = selectedFile.getAbsolutePath();
            String apkFileName = selectedFile.getName();

            // 3. User Confirmation
            int response = JOptionPane.showConfirmDialog(mainFrameInstance, "Send " + apkFileName + " to " + deviceId + "?", "ADB Transfer", JOptionPane.YES_NO_OPTION);
            if (response != JOptionPane.YES_OPTION) return;

            // 4. Choose remote path: /storage/emulated/0/RecompiledAdb/ for file transfer,
            //    /data/local/tmp/ for install (SELinux blocks pm install from /storage/emulated/0/)
            String remoteDir = installAfterSend
                ? "/data/local/tmp"
                : findValidRemoteRoot(adbPath, deviceId) + "/RecompiledAdb";
            String remoteFullPath = remoteDir + "/" + apkFileName;

            appendToLog("Targeting: " + remoteFullPath, "important");

            // 5. Remote Prep (create dir for push-only, just cleanup for install)
            executeAdb(adbPath, "-s", deviceId, "shell",
                installAfterSend
                    ? "rm -f '" + remoteFullPath + "'"
                    : "mkdir -p '" + remoteDir + "' && rm -f '" + remoteFullPath + "'");

            // 6. Check device storage before push
            long apkSize = selectedFile.length();
            appendToLog("APK size: " + formatBytes(apkSize) + ", checking device storage...", "debug");

            // 7. Push the APK
            appendToLog("Uploading " + apkFileName + "...", "debug");
            executeAdb(adbPath, "-s", deviceId, "push", localApkPath, remoteFullPath);

            appendToLog("Transfer complete: " + remoteFullPath, "result");
            NotificationManager.showSuccess("APK sent via ADB");
            send_metric_data("Adb Transfer Success");

            // 8. Optional installation with storage check and error cause
            if (installAfterSend) {
                appendToLog("Installing " + apkFileName + " on " + deviceId + "...", "debug");

                // Check device storage
                if (apkSize > 0) {
                    ProcessBuilder dfPb = new ProcessBuilder(adbPath, "-s", deviceId, "shell", "df", "/data");
                    Process dfP = dfPb.start();
                    try (BufferedReader dr = new BufferedReader(new InputStreamReader(dfP.getInputStream()))) {
                        String dl; while ((dl = dr.readLine()) != null) {}
                    }
                    dfP.waitFor();
                }

                StringBuilder installOutput = new StringBuilder();
                Process installProc = new ProcessBuilder(adbPath, "-s", deviceId, "shell", "pm install -r '" + remoteFullPath + "'")
                    .redirectErrorStream(true).start();
                try (BufferedReader ir = new BufferedReader(new InputStreamReader(installProc.getInputStream()))) {
                    String il; while ((il = ir.readLine()) != null) {
                        appendToLog("   [ADB] " + il, "info");
                        installOutput.append(il).append("\n");
                    }
                }
                int installExit = installProc.waitFor();

                if (installExit == 0) {
                    appendToLog("Installation successful", "result");
                    NotificationManager.showSuccess("APK installed on device");
                } else {
                    String cause = extractInstallErrorCause(installOutput.toString());
                    appendToLog("Installation failed: " + cause + " (exit " + installExit + ")", "error");
                }
            }

        } catch (Exception e) {
            appendToLog("Critical Error Sending Via Adb : " + e.getMessage(), "error");
            JOptionPane.showMessageDialog(mainFrameInstance, "Error: " + e.getMessage());
        }
    }

    // Helper to get exit code from ADB commands (needed for install result)
    private static int executeAdbCommandWithResult(String adbPath, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(adbPath);
        command.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        return p.waitFor();
    }

    ///

    public static String findValidRemoteRoot(String adbPath, String deviceId) throws Exception {

        System.out.println("Confirming remote device : "+deviceId);
        System.out.println("Confirming remote path   : "+adbPath);

        for (String root : INTERNAL_ROOTS) {

            System.out.println("Currently checking    : "+root);

            ProcessBuilder pb = new ProcessBuilder(adbPath, "-s", deviceId, "shell", "[ -d " + root + " ] && echo 'exists'");
            Process p = pb.start();

            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {

                if ("exists".equals(r.readLine())) {
                    System.out.println("Root path found : "+root);
                    return root;
                }

            }

        }

        return "/storage/self/primary"; // Absolute fallback

    }

    public static String getFirstConnectedDevice(String adbPath) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(adbPath, "devices");
        Process process = pb.start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.endsWith("device")) {
                    return line.split("\\s+")[0]; // Returns the Serial ID
                }
            }
        }
        return null;
    }

    private static void executeAdb(String adbPath, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(adbPath);
        command.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        p.waitFor();
    }

    private static String extractInstallErrorCause(String output) {
        if (output == null || output.isEmpty()) return "Unknown error (no output)";
        String low = output.toLowerCase();

        if (low.contains("insufficient storage")) return "Insufficient storage on device";
        if (low.contains("not enough space")) return "Not enough space on device";
        if (low.contains("already exists") || low.contains("existing")) return "App already exists (use -r flag)";
        if (low.contains("signature")) return "Signature mismatch - app signed with different key";
        if (low.contains("parse error")) return "Parse error - APK file may be corrupt or incompatible";
        if (low.contains("incompatible")) return "APK incompatible with device architecture or Android version";
        if (low.contains("no space left")) return "No space left on device";
        if (low.contains("failure")) {
            java.util.regex.Pattern fp = java.util.regex.Pattern.compile("Failure\\s*\\[?([^\\]]+)\\]?", java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.regex.Matcher fm = fp.matcher(output);
            if (fm.find()) return fm.group(1).trim();
            return "Install failure (see ADB log above)";
        }
        if (low.contains("error")) {
            java.util.regex.Pattern ep = java.util.regex.Pattern.compile("Error:\\s*(.+)", java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.regex.Matcher em = ep.matcher(output);
            if (em.find()) return em.group(1).trim();
            return "Unknown install error (see ADB log)";
        }
        return "Install failed (exit code != 0)";
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), "KMGTPE".charAt(exp - 1));
    }
}