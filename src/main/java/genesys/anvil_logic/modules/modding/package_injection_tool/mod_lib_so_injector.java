package genesys.anvil_logic.modules.modding.package_injection_tool;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;
import genesys.notifications.NotificationManager;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static genesys.anvil_logic.modules.adb_operations.adb_apk_sender.findValidRemoteRoot;
import static genesys.anvil_logic.modules.modding.apktool.apktool_helper.run_apksigner;
import static spawner.main_frame.*;

public class mod_lib_so_injector {

    private static JTextField soSourceApkField;
    private static JTextField soTargetApkField;
    private static Thread nativeInjectThread;
    private static JButton nativeInjectBtn;

    public static JPanel build_so_injector_panel() {
        JPanel soPanel = new JPanel(new GridBagLayout());
        soPanel.setBorder(BorderFactory.createTitledBorder(
                null, ".So Extract Injection",
                TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION,
                new Font("SansSerif", Font.BOLD, 14)));
        GridBagConstraints sgbc = new GridBagConstraints();
        sgbc.fill = GridBagConstraints.HORIZONTAL;
        sgbc.insets = new Insets(4, 4, 4, 4);

        sgbc.gridx = 0; sgbc.gridy = 0; sgbc.weightx = 0.0; sgbc.gridwidth = 1;
        JLabel soSourceLabel = new JLabel("Apk with .so payload:");
        soSourceLabel.setToolTipText("Source APK containing the native .so libraries you want to extract and inject into the target APK");
        soPanel.add(soSourceLabel, sgbc);

        soSourceApkField = new JTextField(40);
        soSourceApkField.setToolTipText("Drop or browse for the source APK that contains the .so payload files to extract");
        String cachedSource = cacheManager.read_from_cache(SO_SOURCE_APK_KEY);
        if (cachedSource != null) soSourceApkField.setText(cachedSource);
        local_storage.enable_drag_drop_file(soSourceApkField, true);
        soSourceApkField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache(SO_SOURCE_APK_KEY, soSourceApkField.getText());
            }
        });
        sgbc.gridx = 1; sgbc.weightx = 1.0;
        soPanel.add(soSourceApkField, sgbc);

        JButton browseSourceApkBtn = new JButton("Browse");
        browseSourceApkBtn.setPreferredSize(new Dimension(150, 34));
        browseSourceApkBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        browseSourceApkBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            String current = soSourceApkField.getText().trim();
            if (!current.isEmpty()) {
                File cf = new File(current);
                if (cf.exists()) fc.setCurrentDirectory(cf.isFile() ? cf.getParentFile() : cf);
            } else {
                File defaultDir = new File(local_storage.get_default_path());
                if (defaultDir.exists()) fc.setCurrentDirectory(defaultDir);
            }
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("APK files (*.apk)", "apk"));
            fc.setFileSelectionMode(JFileChooser.FILES_ONLY);
            if (fc.showOpenDialog(soPanel) == JFileChooser.APPROVE_OPTION) {
                soSourceApkField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache(SO_SOURCE_APK_KEY, soSourceApkField.getText());
            }
        });
        sgbc.gridx = 2; sgbc.weightx = 0.0;
        soPanel.add(browseSourceApkBtn, sgbc);

        sgbc.gridx = 0; sgbc.gridy = 1; sgbc.weightx = 0.0;
        JLabel soTargetLabel = new JLabel(".Apk to inject payload:");
        soTargetLabel.setToolTipText("Target APK that will receive the extracted .so libraries. This APK gets rebuilt with the injected payload");
        soPanel.add(soTargetLabel, sgbc);

        soTargetApkField = new JTextField(40);
        soTargetApkField.setToolTipText("Drop or browse for the target APK that will receive the .so payload injection");
        String cachedTarget = cacheManager.read_from_cache(SO_TARGET_APK_KEY);
        if (cachedTarget != null) soTargetApkField.setText(cachedTarget);
        local_storage.enable_drag_drop_file(soTargetApkField, true);
        soTargetApkField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache(SO_TARGET_APK_KEY, soTargetApkField.getText());
            }
        });
        sgbc.gridx = 1; sgbc.weightx = 1.0;
        soPanel.add(soTargetApkField, sgbc);

        JButton browseTargetApkBtn = new JButton("Browse");
        browseTargetApkBtn.setPreferredSize(new Dimension(150, 34));
        browseTargetApkBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        browseTargetApkBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            String current = soTargetApkField.getText().trim();
            if (!current.isEmpty()) {
                File cf = new File(current);
                if (cf.exists()) fc.setCurrentDirectory(cf.isFile() ? cf.getParentFile() : cf);
            } else {
                File defaultDir = new File(local_storage.get_default_path());
                if (defaultDir.exists()) fc.setCurrentDirectory(defaultDir);
            }
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("APK files (*.apk)", "apk"));
            fc.setFileSelectionMode(JFileChooser.FILES_ONLY);
            if (fc.showOpenDialog(soPanel) == JFileChooser.APPROVE_OPTION) {
                soTargetApkField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache(SO_TARGET_APK_KEY, soTargetApkField.getText());
            }
        });
        sgbc.gridx = 2; sgbc.weightx = 0.0;
        soPanel.add(browseTargetApkBtn, sgbc);

        sgbc.gridx = 0; sgbc.gridy = 2; sgbc.gridwidth = 3; sgbc.weightx = 1.0;
        JPanel nativeActionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        JButton extractInjectBtn = new JButton("Extract .so & Inject");
        extractInjectBtn.setPreferredSize(new Dimension(150, 34));
        extractInjectBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        extractInjectBtn.setFont(extractInjectBtn.getFont().deriveFont(Font.BOLD));
        extractInjectBtn.setToolTipText("Extract .so libraries from the source APK and inject them into the target APK. APK is rebuilt with zipalign + apksigner");
        nativeInjectBtn = extractInjectBtn;
        nativeActionRow.add(extractInjectBtn);

        JCheckBox nativeSendAdbCb = new JCheckBox("Send over ADB");
        nativeSendAdbCb.setToolTipText("Transfer the injected APK to a connected Android device via ADB after injection");
        nativeSendAdbCb.setSelected(cacheManager.loadCheckbox("native_send_adb", false));
        nativeSendAdbCb.addItemListener(ie -> cacheManager.saveCheckbox("native_send_adb", nativeSendAdbCb));
        nativeActionRow.add(nativeSendAdbCb);

        JCheckBox nativeInstallCb = new JCheckBox("Install after send");
        nativeInstallCb.setToolTipText("Automatically install the APK on the device after ADB transfer");
        nativeInstallCb.setSelected(cacheManager.loadCheckbox("native_install_adb", false));
        nativeInstallCb.addItemListener(ie -> cacheManager.saveCheckbox("native_install_adb", nativeInstallCb));
        nativeActionRow.add(nativeInstallCb);

        soPanel.add(nativeActionRow, sgbc);

        extractInjectBtn.addActionListener(e -> {
            String sourceApk = soSourceApkField.getText().trim();
            String targetApk = soTargetApkField.getText().trim();

            if (sourceApk.isEmpty() || targetApk.isEmpty()) {
                appendToLog("Set both source APK and target APK.\n", "debug");
                return;
            }

            File sourceFile = new File(sourceApk);
            File targetFile = new File(targetApk);

            if (!sourceFile.isFile()) {
                appendToLog("Source APK not found: " + sourceApk + "\n", "error");
                return;
            }
            if (!targetFile.isFile()) {
                appendToLog("Target APK not found: " + targetApk + "\n", "error");
                return;
            }

            nativeInjectBtn.setEnabled(false);
            nativeInjectThread = new Thread(() -> {
                try {
                    appendToLog("\n=== Native .so Injection (APK-to-APK) ===", "important");
                    appendToLog("Source: " + sourceApk, "debug");
                    appendToLog("Target: " + targetApk, "debug");

                    Path tempDir = Files.createTempDirectory("so_extract_");
                    boolean cancelled = false;
                    try (ZipFile zf = new ZipFile(sourceFile)) {
                        Enumeration<? extends ZipEntry> entries = zf.entries();
                        while (entries.hasMoreElements()) {
                            if (Thread.currentThread().isInterrupted()) {
                                appendToLog("Native .so injection cancelled.", "important");
                                cancelled = true;
                                break;
                            }
                            ZipEntry entry = entries.nextElement();
                            String name = entry.getName();
                            if (name.startsWith("lib/") && name.contains("abstract-lib.so")) {
                                Path outFile = tempDir.resolve(name);
                                Files.createDirectories(outFile.getParent());
                                try (InputStream is = zf.getInputStream(entry)) {
                                    Files.copy(is, outFile, StandardCopyOption.REPLACE_EXISTING);
                                }
                                appendToLog(" Extracted: " + name, "debug");
                            }
                        }
                    }

                    if (!cancelled) {
                        if (Thread.currentThread().isInterrupted()) {
                            appendToLog("Native .so injection cancelled.", "important");
                            cancelled = true;
                        } else {
                            String outputName =  targetFile.getName();
                            String outputPath = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Compiled" + File.separator + outputName;
                            new File(outputPath).getParentFile().mkdirs();
                            injectNativeSo(targetApk, tempDir.toString(), outputPath);
                            appendToLog("Output: " + outputPath, "result");

                            if (nativeSendAdbCb.isSelected()) {
                                String adbPath = ensure_my_tools_exist.toolPath("adb.exe");
                                String deviceId = getFirstConnectedDevice(adbPath);
                                if (deviceId == null) {
                                    appendToLog("No ADB devices found. APK saved at: " + outputPath, "important");
                                } else {
                                    String validRoot = findValidRemoteRoot(adbPath, deviceId);
                                    String remoteDir = validRoot + "/RecompiledAdb";
                                    String apkFileName = new File(outputPath).getName();
                                    String remoteFullPath2 = remoteDir + "/" + apkFileName;
                                    appendToLog("Targeting: " + remoteFullPath2, "important");
                                    executeAdbCommand(adbPath, "-s", deviceId, "shell", "mkdir -p '" + remoteDir + "' && rm -f '" + remoteFullPath2 + "'");
                                    appendToLog("Uploading...", "debug");
                                    executeAdbCommand(adbPath, "-s", deviceId, "push", outputPath, remoteFullPath2);
                                    appendToLog("\n=== Transfer Complete ===", "result");
                                    appendToLog("Original APK: " + sourceApk, "result");
                                    appendToLog("Target APK: " + targetApk, "result");
                                    appendToLog("Injected on device: " + remoteFullPath2, "result");
                                    if (nativeInstallCb.isSelected()) {
                                        int confirm = JOptionPane.showConfirmDialog(mainFrameInstance, "Install " + apkFileName + " on " + deviceId + "?", "Confirm Install", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                                        if (confirm == JOptionPane.YES_OPTION) {
                                            appendToLog("Installing " + apkFileName + "...", "debug");
                                            executeAdbCommand(adbPath, "-s", deviceId, "shell", "pm install -r '" + remoteFullPath2 + "'");
                                            appendToLog("Install complete", "result");
                                        }
                                    }
                                    JOptionPane.showMessageDialog(mainFrameInstance, "Successfully sent:\n" + apkFileName + "\nTo: " + remoteDir, "Transfer Complete", JOptionPane.INFORMATION_MESSAGE);
                                }
                            }
                        }
                    }

                    deleteDirectory(tempDir.toFile());

                } catch (Exception ex) {
                    if (!Thread.currentThread().isInterrupted()) {
                        appendToLog("Native .so injection error: " + ex.getMessage(), "error");
                        ex.printStackTrace();
                    }
                } finally {
                    SwingUtilities.invokeLater(() -> nativeInjectBtn.setEnabled(true));
                    nativeInjectThread = null;
                }
            }, "native-so-inject");
            nativeInjectThread.start();
        });

        return soPanel;
    }

    ///

    public static void injectNativeSo(String apkPath, String soSourceDir, String outputPath) {
        appendToLog("\n=== Native .so Injection ===", "important");
        appendToLog("APK: " + apkPath, "debug");
        appendToLog("SO source: " + soSourceDir, "debug");

        File apkFile = new File(apkPath);
        if (!apkFile.isFile()) {
            appendToLog("APK file not found: " + apkPath, "error");
            return;
        }

        File soDir = new File(soSourceDir);
        if (!soDir.isDirectory()) {
            appendToLog(".so source directory not found: " + soSourceDir, "error");
            return;
        }

        String resourcesPath = ensure_my_tools_exist.resourcesHome();
        String apkName = apkFile.getName();
        String baseCompiled = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Compiled" + File.separator;
        new File(baseCompiled).mkdirs();

        String unsignedPath = baseCompiled + "unsigned_native_" + apkName;
        String alignedPath  = baseCompiled + "aligned_native_" + apkName;
        String finalPath    = (outputPath != null && !outputPath.isEmpty()) ? outputPath : baseCompiled + "native_injected_" + apkName;

        try {
            appendToLog("Building APK with merged .so files...", "debug");
            Set<String> replaced = new HashSet<>();
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(unsignedPath));
                 ZipFile zf = new ZipFile(apkFile)) {

                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    ZipEntry newEntry = new ZipEntry(name);
                    newEntry.setTime(entry.getTime());
                    newEntry.setMethod(entry.getMethod());
                    newEntry.setComment(entry.getComment());
                    newEntry.setExtra(entry.getExtra());
                    if (entry.getMethod() == ZipEntry.STORED) {
                        newEntry.setCompressedSize(entry.getCompressedSize());
                        newEntry.setSize(entry.getSize());
                        newEntry.setCrc(entry.getCrc());
                    }

                    if (name.startsWith("lib/")) {
                        File soFile = new File(soDir, name);
                        if (soFile.isFile()) {
                            replaced.add(name);
                            zos.putNextEntry(newEntry);
                            Files.copy(soFile.toPath(), zos);
                            zos.closeEntry();
                            continue;
                        }
                    }

                    zos.putNextEntry(newEntry);
                    try (InputStream is = zf.getInputStream(entry)) {
                        is.transferTo(zos);
                    }
                    zos.closeEntry();
                }

                appendToLog("Adding .so files from source...", "debug");
                Path soRoot = soDir.toPath();
                List<Path> soFiles;
                try (java.util.stream.Stream<Path> walk = Files.walk(soRoot)) {
                    soFiles = walk.filter(p -> p.toString().endsWith(".so")).collect(java.util.stream.Collectors.toList());
                }
                for (Path soFile : soFiles) {
                    String relative = soRoot.relativize(soFile).toString().replace('\\', '/');
                    if (!replaced.contains(relative)) {
                        try {
                            zos.putNextEntry(new ZipEntry(relative));
                            Files.copy(soFile, zos);
                            zos.closeEntry();
                            appendToLog("  Added: " + relative, "debug");
                        } catch (IOException ex) {
                            appendToLog("  Failed to add: " + relative + " - " + ex.getMessage(), "error");
                        }
                    }
                }
            }

            long unsignedSize = new File(unsignedPath).length();
            appendToLog("Unsigned APK: " + unsignedPath + " (" + unsignedSize + " bytes)", "debug");

            appendToLog("Aligning with zipalign...", "debug");
            ProcessBuilder alignPb = new ProcessBuilder(
                    ensure_my_tools_exist.toolPath("zipalign.exe"), "-v", "-p", "-f", "4", unsignedPath, alignedPath
            );
            alignPb.redirectErrorStream(true);
            Process alignProc = alignPb.start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(alignProc.getInputStream()))) {
                String line; while ((line = r.readLine()) != null) { final String log = line; SwingUtilities.invokeLater(() -> appendToLog(log, "ignore")); }
            }
            int alignCode = alignProc.waitFor();
            if (alignCode != 0) {
                appendToLog("zipalign failed with code: " + alignCode, "error");
                new File(unsignedPath).delete();
                return;
            }

            appendToLog("Signing APK...", "debug");
            if (!run_apksigner(resourcesPath, alignedPath, finalPath)) {
                appendToLog("Signing failed.", "error");
                new File(unsignedPath).delete();
                new File(alignedPath).delete();
                return;
            }

            new File(unsignedPath).delete();
            new File(alignedPath).delete();

            long finalSize = new File(finalPath).length();
            appendToLog("Native .so injection complete: " + finalPath, "result");
            appendToLog("Size: " + finalSize + " bytes", "info");
            NotificationManager.showSuccess("Native .so injection complete");

        } catch (Exception ex) {
            appendToLog("Native .so injection error: " + ex.getMessage(), "error");
            ex.printStackTrace();
        }
    }

    public static void cancelNativeInject() {
        Thread t = nativeInjectThread;
        if (t != null && t.isAlive()) {
            t.interrupt();
        }
    }

    private static void deleteDirectory(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) deleteDirectory(f);
                else f.delete();
            }
        }
        dir.delete();
    }

    // ================================================================
    // ADB Helpers
    // ================================================================

    private static final String[] ADB_INTERNAL_ROOTS = {
            "/storage/emulated/0",
            "/sdcard",
            "/mnt/sdcard",
            "/storage/self/primary",
            "/mnt/user/0/primary",
            "/storage/emulated/legacy"
    };

    private static String getFirstConnectedDevice(String adbPath) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(adbPath, "devices");
        Process process = pb.start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.endsWith("device")) {
                    return line.split("\\s+")[0];
                }
            }
        }
        return null;
    }

    private static void executeAdbCommand(String adbPath, String... args) throws Exception {
        List<String> command = new java.util.ArrayList<>();
        command.add(adbPath);
        command.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        p.waitFor();
    }
}
