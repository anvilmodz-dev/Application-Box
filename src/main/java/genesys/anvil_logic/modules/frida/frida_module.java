package genesys.anvil_logic.modules.frida;

import genesys.task_registry;

import javax.swing.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.mainFrameInstance;

public class frida_module {

    public static JLabel pid_label;

    private static Process activeFridaProcess;
    private static String cachedPackageName;
    private static final ExecutorService executor = Executors.newCachedThreadPool();

    ///

    public static void scan_pid_for_apk(String apk_or_package, boolean no_pause, String conn_mode, String conn_value) {
        appendToLog("========================================" ,"info");
        appendToLog("[Scanner] Starting PID scan for: " + apk_or_package,"info");

        // --- Input Validation ---
        if (apk_or_package == null || apk_or_package.trim().isEmpty()) {
            appendToLog("[Scanner] Error: Input is empty. Please provide a Package Name (e.g. com.example.app).","info");
            show_error("Input is empty. Please enter a package name.");
            updatePidLabel("Err");
            return;
        }

        if ((conn_mode.equals("-H") || conn_mode.equals("-D")) && conn_value.trim().isEmpty()) {
            String errorMsg = "Connection mode " + conn_mode + " requires a Host/Port or Device ID.";
            appendToLog("[Scanner] Error: " + errorMsg,"info");
            show_error(errorMsg);
            updatePidLabel("Err");
            return;
        }

        cachedPackageName = apk_or_package.trim();
        appendToLog("[Scanner] Target Mode: " + conn_mode + (conn_value.isEmpty() ? "" : " " + conn_value),"info");

        // --- Execute in Background ---
        executor.submit(() -> {
            try {
                // 1. Build Command
                // frida-ps <mode> <value> -ai
                List<String> cmd = new ArrayList<>();
                cmd.add("frida-ps");

                // Add device connection arguments
                cmd.add(conn_mode);
                if (!conn_value.isEmpty()) {
                    cmd.add(conn_value);
                }

                cmd.add("-ai"); // Applications and extra info

                appendToLog("[Scanner] Executing: " + String.join(" ", cmd) + "...","info");

                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(true); // Merge STDERR into STDOUT
                Process p = pb.start();

                BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                String foundPid = null;
                String foundName = null;
                boolean found = false;

                // Log the output for debugging/transparency
                appendToLog("[Scanner] --- frida-ps Output Start ---","info");

                // 2. Read Output and Parse PID
                while ((line = reader.readLine()) != null) {
                    appendToLog("[Frida-PS] " + line,"info");

                    // Look for package name match
                    if (line.toLowerCase().contains(cachedPackageName.toLowerCase())) {
                        // Regex to grab the first number (PID) from the start of the line
                        Pattern pattern = Pattern.compile("^\\s*(\\d+)\\s+");
                        Matcher matcher = pattern.matcher(line);

                        if (matcher.find()) {
                            foundPid = matcher.group(1);
                            foundName = line.trim();
                            found = true;
                            break; // Stop at first match
                        }
                    }
                }

                appendToLog("[Scanner] --- frida-ps Output End ---","info");

                int exitCode = p.waitFor();

                if (exitCode != 0) {
                    appendToLog("[Scanner] Error: frida-ps exited with code " + exitCode + ". Is frida-server running?","info");
                    updatePidLabel("Failed");
                    return;
                }

                // 3. Update GUI based on Result
                if (found) {
                    final String finalPid = foundPid;
                    appendToLog("[Scanner] SUCCESS: Found process '" + foundName + "' with PID: " + finalPid,"info");
                    SwingUtilities.invokeLater(() -> {
                        if (pid_label != null) {
                            pid_label.setText(" PID: " + finalPid + " ");
                            pid_label.setForeground(new java.awt.Color(0, 128, 0)); // Green
                        }
                    });
                } else {
                    appendToLog("[Scanner] Process not found. Ensure the app is running on the device/host.","info");
                    updatePidLabel("Not Found");
                }

            } catch (IOException e) {

                appendToLog("[Scanner] IO Error: Cannot execute 'frida-ps'. Check PATH and permissions. Message: " + e.getMessage(),"info");
                show_error("Frida Scan Failed: Check if Frida is installed and frida-server is running on the device.");
                updatePidLabel("Error");

            } catch (Exception e) {

                appendToLog("[Scanner] General Exception: " + e.getMessage(),"info");
                e.printStackTrace();
                updatePidLabel("Error");

            }
        });
    }

    public static void execute_frida_script(String script_source, boolean no_pause, boolean isSpawn, String conn_mode, String conn_value) {

        // --- 1. Input Validation ---
        if (script_source == null || script_source.trim().isEmpty()) {
            show_error("Script is empty, nothing to execute.");
            return;
        }

        if (cachedPackageName == null || cachedPackageName.isEmpty()) {
            show_error("No target set. Please Scan PID or enter a package name first.");
            return;
        }

        if ((conn_mode.equals("-H") || conn_mode.equals("-D")) && conn_value.trim().isEmpty()) {
            String errorMsg = "Connection mode " + conn_mode + " requires a Host/Port or Device ID.";
            show_error(errorMsg);
            return;
        }

        // --- 2. Check for existing sessions ---
        if (activeFridaProcess != null && activeFridaProcess.isAlive()) {
            int choice = JOptionPane.showConfirmDialog(mainFrameInstance,
                    "A Frida session is already active. Terminate it and start new?",
                    "Active Session", JOptionPane.YES_NO_OPTION);

            if (choice == JOptionPane.YES_OPTION) {
                exit_frida();
            } else {
                return;
            }
        }

        // --- 3. UI Logging and Setup ---
        appendToLog("\n========================================","info");
        String modeType = isSpawn ? "SPAWN (Early Hook / -f)" : "ATTACH (Late Hook / -n)";
        appendToLog("[Frida] Operation: " + modeType , "info");
        appendToLog("[Frida] Target: " + cachedPackageName, "info");
        appendToLog("[Frida] Connection: " + conn_mode + (conn_value.isEmpty() ? "" : " " + conn_value), "info");

        // --- 4. Execute in Background Thread ---
        executor.submit(() -> {
            File tempScript = null;
            try {
                // A. Create Temp Script File
                tempScript = File.createTempFile("frida_inject_", ".js");
                Files.write(tempScript.toPath(), script_source.getBytes(StandardCharsets.UTF_8));
                appendToLog("[Frida] Temp script created: " + tempScript.getName(), "info");

                // B. Build Command List: frida <mode> <value> <-f|-n> <pkg> -l <script> [--no-pause]
                List<String> cmd = new ArrayList<>();
                cmd.add("frida");

                // Connection Mode
                cmd.add(conn_mode);
                if (!conn_value.isEmpty()) {
                    cmd.add(conn_value);
                }

                // Attach/Spawn Mode
                if (isSpawn) {
                    cmd.add("-f");
                } else {
                    cmd.add("-n");
                }
                cmd.add(cachedPackageName); // The Package Name

                // Script file
                cmd.add("-l");
                cmd.add(tempScript.getAbsolutePath());

                // Pause handling
                if (no_pause || isSpawn) {
                    cmd.add("--no-pause");
                    appendToLog("[Frida] Flag: --no-pause active.", "info");
                } else {
                    appendToLog("[Frida] Process will start PAUSED. Execution will begin once %resume is sent (or app starts).", "info");
                }

                appendToLog("[Frida] Executing shell command: " + String.join(" ", cmd), "info");

                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(true);

                activeFridaProcess = pb.start();
                task_registry.register("frida", activeFridaProcess, cmd);

                appendToLog("[Frida-CLI] --- Output Stream Start ---", "info");
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(activeFridaProcess.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        appendToLog("[Frida-CLI] " + line, "info");
                    }
                }

                int exitCode = activeFridaProcess.waitFor();
                appendToLog("[Frida] Session ended. Exit code: " + exitCode, "info");

                SwingUtilities.invokeLater(() -> {
                    if(pid_label != null) pid_label.setText(" PID: - ");
                });

            } catch (IOException e) {
                appendToLog("[Frida] IO Error (Shell Execution): Could not run 'frida'. Check if Frida is installed and in your PATH.", "info");
                show_error("Frida Execution Failed: Check PATH or if frida-server is running on the device/host.");
                updatePidLabel("Error");
            } catch (Exception e) {
                appendToLog("[Frida] General Exception during execution: " + e.getMessage(), "info");
                e.printStackTrace();
                updatePidLabel("Error");
            } finally {
                // E. Cleanup
                if (tempScript != null && tempScript.exists()) {
                    tempScript.delete();
                }
                activeFridaProcess = null;
            }
        });
    }

    ///

    public static void exit_frida() {
        appendToLog("[Frida] Requesting termination...","info");
        if (activeFridaProcess != null && activeFridaProcess.isAlive()) {
            activeFridaProcess.destroyForcibly();
            appendToLog("[Frida] Process killed forcefully.","info");
            activeFridaProcess = null;
        } else {
            appendToLog("[Frida] No active session to kill.","info");
        }
        updatePidLabel(" - ");
    }

    private static void show_error(String msg) {
        SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(mainFrameInstance, msg, "Frida Error", JOptionPane.ERROR_MESSAGE)
        );
    }

    /// 
    
    private static void updatePidLabel(String text) {
        SwingUtilities.invokeLater(() -> {
            if (pid_label != null) {
                pid_label.setText(" PID: " + text + " ");
                if (text.equals(" - ")) {
                    pid_label.setForeground(new java.awt.Color(0, 120, 215)); // Reset Blue
                } else {
                    pid_label.setForeground(java.awt.Color.RED);
                }
            }
        });
    }
    
}
