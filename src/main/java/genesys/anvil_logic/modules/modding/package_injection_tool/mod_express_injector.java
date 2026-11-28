package genesys.anvil_logic.modules.modding.package_injection_tool;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.adb_operations.adb_apk_sender;
import genesys.anvil_logic.modules.modding.apktool.apktool_wrapper;
import genesys.memory.local_storage;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static genesys.memory.local_storage.get_default_path;
import static spawner.main_frame.*;

public class mod_express_injector {

    private static JTextField expressApkField;
    private static JTextField watchDirField;
    private static JToggleButton watchApkToggleBtn;
    private static JLabel expressStatusLabel;
    private static ScheduledExecutorService watchExecutor;
    private static ScheduledExecutorService apkWatchExecutor;
    private static long lastApkModified = 0;
    private static final Set<String> seenWatchApks = new HashSet<>();

    public static JPanel build_express_panel() {
        JPanel expressPanel = new JPanel(new GridBagLayout());
        expressPanel.setBorder(BorderFactory.createTitledBorder(
                null, "Express Injection",
                TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION,
                new Font("SansSerif", Font.BOLD, 14)));
        GridBagConstraints egbc = new GridBagConstraints();
        egbc.fill = GridBagConstraints.HORIZONTAL;
        egbc.insets = new Insets(4, 4, 4, 4);

        egbc.gridx = 0; egbc.gridy = 0; egbc.weightx = 0.0; egbc.gridwidth = 1;
        JLabel targetRootLabel = new JLabel("Decompiled Target Apk Root:");
        targetRootLabel.setToolTipText("The decompiled APK folder that will receive the mod injection. This is your target application");
        expressPanel.add(targetRootLabel, egbc);

        expressApkField = new JTextField(40);
        expressApkField.setToolTipText("Path to the decompiled target APK folder. Drop a folder here or use Browse to select it");
        egbc.gridx = 1; egbc.weightx = 1.0;
        expressPanel.add(expressApkField, egbc);

        JPanel apkActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton browseApkBtn = new JButton("Browse");
        browseApkBtn.setPreferredSize(new Dimension(150, 34));
        browseApkBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        browseApkBtn.setToolTipText("Browse for a decompiled APK target folder");
        browseApkBtn.addActionListener(e -> {
            JFileChooser fc = local_storage.chooser(expressApkField.getText(),
                    JFileChooser.FILES_ONLY, "Select APK");
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("APK files (*.apk)", "apk"));
            if (fc.showOpenDialog(expressPanel) == JFileChooser.APPROVE_OPTION) {
                expressApkField.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        apkActions.add(browseApkBtn);

        watchApkToggleBtn = new JToggleButton("Watch APK");
        watchApkToggleBtn.setToolTipText("Enable watch mode: automatically re-injects when the source mod APK changes. Useful for iterative mod development");
        watchApkToggleBtn.addActionListener(e -> {
            if (watchApkToggleBtn.isSelected()) {
                String apkPath = expressApkField.getText().trim();
                if (apkPath.isEmpty() || !new File(apkPath).isFile()) {
                    JOptionPane.showMessageDialog(expressPanel, "Select a valid APK file first.", "Invalid APK", JOptionPane.WARNING_MESSAGE);
                    watchApkToggleBtn.setSelected(false);
                    return;
                }
                startWatchingApk(apkPath);
                watchApkToggleBtn.setText("Stop Watch");
                expressStatusLabel.setText("Watching APK: " + new File(apkPath).getName());
            } else {
                stopWatchingApk();
                watchApkToggleBtn.setText("Watch APK");
                expressStatusLabel.setText("APK watch stopped");
            }
        });
        apkActions.add(watchApkToggleBtn);
        egbc.gridx = 2; egbc.weightx = 0.0;
        expressPanel.add(apkActions, egbc);

        egbc.gridx = 0; egbc.gridy = 1; egbc.weightx = 0.0;
        JLabel watchDirLabel = new JLabel("Mod Source Apk Root (Skeleton):");
        watchDirLabel.setToolTipText("The decompiled mod source folder that contains the smali/JNI files to inject. Used as the skeleton for express injections");
        expressPanel.add(watchDirLabel, egbc);

        watchDirField = new JTextField(40);
        watchDirField.setToolTipText("Select the decompiled mod source folder - this is the payload that gets injected into targets");
        egbc.gridx = 1; egbc.weightx = 1.0;
        expressPanel.add(watchDirField, egbc);

        JPanel watchActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton browseWatchBtn = new JButton("Browse");
        browseWatchBtn.setPreferredSize(new Dimension(150, 34));
        browseWatchBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        browseWatchBtn.setToolTipText("Browse for the decompiled mod source folder (skeleton) containing the payload to inject");
        browseWatchBtn.addActionListener(e -> {
            JFileChooser fc = local_storage.chooser(watchDirField.getText(),
                    JFileChooser.DIRECTORIES_ONLY, "Select mod source folder");
            if (fc.showOpenDialog(expressPanel) == JFileChooser.APPROVE_OPTION) {
                watchDirField.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        watchActions.add(browseWatchBtn);
        egbc.gridx = 2; egbc.weightx = 0.0;
        expressPanel.add(watchActions, egbc);

        egbc.gridx = 0; egbc.gridy = 2; egbc.gridwidth = 3; egbc.weightx = 1.0;
        JPanel exprActionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        JButton expressInjectBtn = new JButton("Express Inject");
        expressInjectBtn.setPreferredSize(new Dimension(150, 34));
        expressInjectBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        expressInjectBtn.setFont(expressInjectBtn.getFont().deriveFont(Font.BOLD));
        expressInjectBtn.setToolTipText("One-click express injection: decompiles the target APK, injects mod from source skeleton, rebuilds, signs, and optionally sends over ADB");
        expressInjectBtn.addActionListener(e -> {
            String apk = expressApkField.getText().trim();
            List<String> targets = new ArrayList<>();
            String cached = cacheManager.read_from_cache(DESTINATION_KEY);
            if (cached != null && !cached.isEmpty()) {
                for (String s : cached.split("\n")) if (!s.isBlank()) targets.add(s);
            }
            if (targets.isEmpty()) {
                JOptionPane.showMessageDialog(expressPanel, "Add at least one target first.", "No Targets", JOptionPane.WARNING_MESSAGE);
                return;
            }
            expressInject(apk, targets);
        });

        mod_injection_tool_gui.buildAfterInjectCheckbox.setSelected(cacheManager.loadCheckbox("build_after_inject", false));
        mod_injection_tool_gui.buildAfterInjectCheckbox.setToolTipText("Automatically rebuild (apktool build), zipalign, and sign the APK after injection completes");
        mod_injection_tool_gui.buildAfterInjectCheckbox.addItemListener(e -> cacheManager.saveCheckbox("build_after_inject", mod_injection_tool_gui.buildAfterInjectCheckbox));
        mod_injection_tool_gui.sendOverAdbCheckbox.setSelected(cacheManager.loadCheckbox("send_over_adb", false));
        mod_injection_tool_gui.sendOverAdbCheckbox.setToolTipText("Send the built APK to a connected Android device via ADB after rebuilding");
        mod_injection_tool_gui.sendOverAdbCheckbox.addItemListener(e -> cacheManager.saveCheckbox("send_over_adb", mod_injection_tool_gui.sendOverAdbCheckbox));
        mod_injection_tool_gui.installAfterSendCheckbox.setSelected(cacheManager.loadCheckbox("install_after_send", false));
        mod_injection_tool_gui.installAfterSendCheckbox.setToolTipText("Automatically install the APK on the device after ADB transfer completes");
        mod_injection_tool_gui.installAfterSendCheckbox.addItemListener(e -> cacheManager.saveCheckbox("install_after_send", mod_injection_tool_gui.installAfterSendCheckbox));

        exprActionRow.add(expressInjectBtn);
        exprActionRow.add(mod_injection_tool_gui.buildAfterInjectCheckbox);
        exprActionRow.add(mod_injection_tool_gui.sendOverAdbCheckbox);
        exprActionRow.add(mod_injection_tool_gui.installAfterSendCheckbox);
        expressPanel.add(exprActionRow, egbc);

        egbc.gridx = 0; egbc.gridy = 3; egbc.gridwidth = 3; egbc.weightx = 1.0;
        expressStatusLabel = new JLabel("Ready");
        expressStatusLabel.setFont(expressStatusLabel.getFont().deriveFont(Font.ITALIC));
        expressPanel.add(expressStatusLabel, egbc);

        return expressPanel;
    }

    // ================================================================
    // Express Injection Pipeline
    // ================================================================

    private static void expressInject(String apkPath, List<String> targets) {
        new Thread(() -> {
            long injectStartTime = System.currentTimeMillis();
            try {
                expressStatusLabel.setText("Decompiling APK...");
                appendToLog("\n=== EXPRESS INJECTION STARTED ===\n", "important");
                appendToLog("APK: " + apkPath, "debug");

                boolean decompiled = apktool_wrapper.payload_run_apktool_decompile(apkPath, true, false);
                if (!decompiled) {
                    SwingUtilities.invokeLater(() -> {
                        expressStatusLabel.setText("Decompilation failed");
                        JOptionPane.showMessageDialog(mainFrameInstance, "Failed to decompile APK.", "Express Error", JOptionPane.ERROR_MESSAGE);
                    });
                    return;
                }

                String apkName = new File(apkPath).getName();
                String decompiledDir = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Decompiled" + File.separator + apkName;

                File decompDir = new File(decompiledDir);
                if (!decompDir.exists() || !decompDir.isDirectory()) {
                    SwingUtilities.invokeLater(() -> {
                        expressStatusLabel.setText("Decompiled dir not found");
                        JOptionPane.showMessageDialog(mainFrameInstance, "Decompiled directory not found:\n" + decompiledDir, "Express Error", JOptionPane.ERROR_MESSAGE);
                    });
                    return;
                }

                appendToLog("Decompiled to: " + decompiledDir, "result");
                expressStatusLabel.setText("Injecting targets...");

                int successCount = 0;
                int failCount = 0;
                List<String> builtApks = new ArrayList<>();

                for (String target : targets) {
                    File destFile = new File(target);
                    if (!destFile.exists()) {
                        appendToLog("ERROR: Target does not exist: " + target, "error");
                        failCount++;
                        continue;
                    }

                    appendToLog("Injecting into: " + target, "debug");
                    try {
                        mod_injection_tool_gui.execute_smali_logic(decompiledDir, target, true);
                        successCount++;

                        if (mod_injection_tool_gui.buildAfterInjectCheckbox.isSelected()) {
                            expressStatusLabel.setText("Building: " + destFile.getName());
                            appendToLog("Building APK: " + target, "debug");
                            boolean built = apktool_wrapper.payload_run_apktool_recompile(target, true);
                            if (built) {
                                String builtApkName = new File(target).getName();
                                if (!builtApkName.endsWith(".apk")) builtApkName += ".apk";
                                String builtPath = local_storage.get_default_path()
                                        + "ApkBox_Environment" + File.separator + "Compiled" + File.separator + builtApkName;
                                builtApks.add(builtPath);
                            }
                        }
                    } catch (Exception ex) {
                        appendToLog("FATAL ERROR (" + target + "): " + ex.getMessage(), "error");
                        failCount++;
                    }
                }

                appendToLog("\n=== INJECTION SUMMARY ===\n" +
                        "Success: " + successCount + " | Failed: " + failCount, "debug");

                if (mod_injection_tool_gui.buildAfterInjectCheckbox.isSelected() && !builtApks.isEmpty() && mod_injection_tool_gui.sendOverAdbCheckbox.isSelected()) {
                    expressStatusLabel.setText("Pushing to ADB ...");
                    adb_apk_sender.send_and_install(decompiledDir, true);
                } else if (mod_injection_tool_gui.buildAfterInjectCheckbox.isSelected() && !builtApks.isEmpty()) {
                    expressStatusLabel.setText("Build complete (ADB send disabled)");
                }

                long duration = System.currentTimeMillis() - injectStartTime;
                long min = duration / 60000;
                long sec = (duration % 60000) / 1000;
                appendToLog("Express Injection completed in: " + min + "m " + sec + "s\n", "debug");

                SwingUtilities.invokeLater(() -> {
                    expressStatusLabel.setText("Express Injection complete");
                    appendToLog("=== EXPRESS INJECTION FINISHED ===\n", "important");
                });

            } catch (Exception e) {
                appendToLog("Express Injection critical error: " + e.getMessage(), "error");
                SwingUtilities.invokeLater(() -> expressStatusLabel.setText("Error: " + e.getMessage()));
            }
        }, "express-inject").start();
    }

    // ================================================================
    // File Watcher (Polling-based)
    // ================================================================

    private static void startWatching(String dirPath) {
        stopWatching();
        seenWatchApks.clear();
        File dir = new File(dirPath);
        if (dir.isDirectory()) {
            File[] existing = dir.listFiles((d, n) -> n.toLowerCase().endsWith(".apk"));
            if (existing != null) {
                for (File f : existing) seenWatchApks.add(f.getName());
            }
        }
        watchExecutor = Executors.newSingleThreadScheduledExecutor();
        watchExecutor.scheduleAtFixedRate(() -> {
            try {
                File watchDir = new File(dirPath);
                if (!watchDir.isDirectory()) return;
                File[] apks = watchDir.listFiles((d, n) -> n.toLowerCase().endsWith(".apk"));
                if (apks == null) return;
                for (File apk : apks) {
                    if (!seenWatchApks.contains(apk.getName())) {
                        seenWatchApks.add(apk.getName());
                        SwingUtilities.invokeLater(() -> {
                            int choice = JOptionPane.showConfirmDialog(mainFrameInstance,
                                    "New APK detected:\n" + apk.getName() + "\n\nStart Express Injection?",
                                    "APK Detected", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                            if (choice == JOptionPane.YES_OPTION) {
                                expressApkField.setText(apk.getAbsolutePath());
                                List<String> targets = new ArrayList<>();
                                String cached = cacheManager.read_from_cache(DESTINATION_KEY);
                                if (cached != null && !cached.isEmpty()) {
                                    for (String s : cached.split("\n")) if (!s.isBlank()) targets.add(s);
                                }
                                if (targets.isEmpty()) {
                                    JOptionPane.showMessageDialog(mainFrameInstance, "Add targets first.", "No Targets", JOptionPane.WARNING_MESSAGE);
                                    return;
                                }
                                expressInject(apk.getAbsolutePath(), targets);
                            }
                        });
                    }
                }
            } catch (Exception ignored) {}
        }, 3, 3, TimeUnit.SECONDS);
        appendToLog("Started watching: " + dirPath, "debug");
    }

    private static void stopWatching() {
        if (watchExecutor != null && !watchExecutor.isShutdown()) {
            watchExecutor.shutdownNow();
            watchExecutor = null;
        }
        seenWatchApks.clear();
    }

    // ================================================================
    // APK File Watcher (monitors a single APK for modifications)
    // ================================================================

    private static void startWatchingApk(String apkPath) {
        stopWatchingApk();
        File apkFile = new File(apkPath);
        lastApkModified = apkFile.lastModified();
        apkWatchExecutor = Executors.newSingleThreadScheduledExecutor();
        apkWatchExecutor.scheduleAtFixedRate(() -> {
            try {
                File f = new File(apkPath);
                if (!f.isFile()) return;
                long mod = f.lastModified();
                if (mod != lastApkModified) {
                    lastApkModified = mod;
                    SwingUtilities.invokeLater(() -> {
                        expressStatusLabel.setText("APK changed, auto-injecting...");
                        appendToLog("[Auto] APK modified: " + f.getName(), "important");
                        List<String> targets = new ArrayList<>();
                        String cached = cacheManager.read_from_cache(DESTINATION_KEY);
                        if (cached != null && !cached.isEmpty()) {
                            for (String s : cached.split("\n")) if (!s.isBlank()) targets.add(s);
                        }
                        if (targets.isEmpty()) {
                            appendToLog("[Auto] No targets configured, skipping.", "warning");
                            return;
                        }
                        expressInject(apkPath, targets);
                    });
                }
            } catch (Exception ignored) {}
        }, 3, 3, TimeUnit.SECONDS);
        appendToLog("Started watching APK: " + apkPath, "debug");
    }

    private static void stopWatchingApk() {
        if (apkWatchExecutor != null && !apkWatchExecutor.isShutdown()) {
            apkWatchExecutor.shutdownNow();
            apkWatchExecutor = null;
        }
    }
}
