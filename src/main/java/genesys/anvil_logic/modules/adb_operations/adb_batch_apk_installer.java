package genesys.anvil_logic.modules.adb_operations;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static spawner.main_frame.appendToLog;

public class adb_batch_apk_installer {

    public static int executeAdbInstall(File apkFile) throws Exception {
        return executeAdbInstall(apkFile, false);
    }

    public static int executeAdbInstall(File apkFile, boolean useRecompiledAdb) throws Exception {
        if (useRecompiledAdb) {
            return executeAdbInstallWithPush(apkFile);
        }
        List<String> command = List.of(adb_connector.resolveAdbPath(), "install", "-r", apkFile.getAbsolutePath());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);

        Process process = builder.start();

        StringBuilder fullOutput = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                appendToLog("   [ADB] " + line + "\n","info");
                fullOutput.append(line).append("\n");
            }
        }

        int exitCode = process.waitFor();

        if (exitCode != 0) {
            String cause = extractInstallErrorCause(fullOutput.toString());
            appendToLog("[ADB] Install failed (exit " + exitCode + "): " + cause + "\n", "error");
        } else {
            appendToLog("[ADB] Install succeeded (exit 0)\n", "result");
        }

        return exitCode;
    }

    private static int executeAdbInstallWithPush(File apkFile) throws Exception {
        String remoteDir = "/data/local/tmp";
        String remotePath = remoteDir + "/" + apkFile.getName();

        // Check device storage first
        if (!checkDeviceStorage(apkFile.length())) {
            appendToLog("[ADB] Aborting install: insufficient device storage.\n", "error");
            return -2;
        }

        // Push APK to remote RecompiledAdb path
        appendToLog("[ADB] Pushing " + apkFile.getName() + " to " + remotePath + "\n", "debug");
        ProcessBuilder push = new ProcessBuilder(adb_connector.resolveAdbPath(), "push", apkFile.getAbsolutePath(), remotePath);
        push.redirectErrorStream(true);
        Process pp = push.start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(pp.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) appendToLog("   [ADB] " + line + "\n", "info");
        }
        int pushExit = pp.waitFor();
        if (pushExit != 0) {
            appendToLog("[ADB] Push failed (exit " + pushExit + ")\n", "error");
            return pushExit;
        }

        appendToLog("[ADB] Stored at " + remotePath + "\n", "result");

        // Install from remote path
        List<String> command = List.of(adb_connector.resolveAdbPath(), "shell", "pm", "install", "-r", remotePath);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();

        StringBuilder fullOutput = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                appendToLog("   [ADB] " + line + "\n","info");
                fullOutput.append(line).append("\n");
            }
        }

        int exitCode = process.waitFor();

        if (exitCode != 0) {
            String cause = extractInstallErrorCause(fullOutput.toString());
            appendToLog("[ADB] Install failed (exit " + exitCode + "): " + cause + "\n", "error");
        } else {
            appendToLog("[ADB] Install succeeded from RecompiledAdb\n", "result");
        }

        return exitCode;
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
            // Try to extract the full failure message
            Pattern fp = Pattern.compile("Failure\\s*\\[?([^\\]]+)\\]?", Pattern.CASE_INSENSITIVE);
            Matcher fm = fp.matcher(output);
            if (fm.find()) return fm.group(1).trim();
            return "Install failure (see ADB log above)";
        }
        if (low.contains("error")) {
            Pattern ep = Pattern.compile("Error:\\s*(.+)", Pattern.CASE_INSENSITIVE);
            Matcher em = ep.matcher(output);
            if (em.find()) return em.group(1).trim();
            return "Unknown install error (see ADB log)";
        }

        return "Install failed (exit code != 0)";
    }

    public static boolean checkDeviceStorage(long requiredBytes) {
        try {
            ProcessBuilder pb = new ProcessBuilder(adb_connector.resolveAdbPath(), "shell", "df", "/data");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) out.append(line).append("\n");
            }
            p.waitFor();

            String output = out.toString();
            Pattern availP = Pattern.compile("([\\d]+)\\s+([\\d]+)%\\s+/(?:data)?", Pattern.CASE_INSENSITIVE);
            Matcher m = availP.matcher(output);
            if (m.find()) {
                long availableKB = Long.parseLong(m.group(1).replaceAll("\\D", ""));
                long availableBytes = availableKB * 1024;
                long requiredMB = requiredBytes / (1024 * 1024);
                long availableMB = availableBytes / (1024 * 1024);

                appendToLog("[ADB] Device storage: " + availableMB + " MB available, need " + requiredMB + " MB\n", "info");

                if (availableBytes < requiredBytes) {
                    appendToLog("[ADB] WARNING: Not enough storage on device (" + availableMB + " MB available, " + requiredMB + " MB needed)\n", "error");
                    return false;
                }
                return true;
            }

            // Fallback: try df -h /data
            Pattern availP2 = Pattern.compile("([\\d.]+[KMG])\\s+([\\d]+)%", Pattern.CASE_INSENSITIVE);
            Matcher m2 = availP2.matcher(output);
            if (m2.find()) {
                String avail = m2.group(1);
                appendToLog("[ADB] Available storage (df): " + avail + "\n", "info");
                return true; // Assume enough if we can't parse precisely
            }

            appendToLog("[ADB] Could not parse device storage, proceeding anyway\n", "debug");
            return true;
        } catch (Exception e) {
            appendToLog("[ADB] Storage check error: " + e.getMessage() + "\n", "debug");
            return true; // Proceed if we can't check
        }
    }

    public static List<File> getApkFiles(File directory) {
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase().endsWith(".apk"));
        if (files == null) {
            return new ArrayList<>();
        }
        return List.of(files);
    }

    public static boolean launchInstalledApp(String packageName) {
        try {
            List<String> command = List.of(adb_connector.resolveAdbPath(), "shell", "monkey", "-p", packageName, "1");
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    appendToLog("   [ADB] " + line + "\n", "info");
                }
            }
            int exitCode = process.waitFor();
            if (exitCode == 0) {
                appendToLog("Launched " + packageName + " on device.\n", "result");
                return true;
            } else {
                appendToLog("Failed to launch " + packageName + " (exit " + exitCode + ")\n", "error");
                return false;
            }
        } catch (Exception e) {
            appendToLog("Error launching app: " + e.getMessage() + "\n", "error");
            return false;
        }
    }

}
