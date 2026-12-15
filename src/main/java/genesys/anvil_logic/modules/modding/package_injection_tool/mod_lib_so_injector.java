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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
        JButton extractInjectBtn = new JButton("Pick .so & Inject");
        extractInjectBtn.setPreferredSize(new Dimension(150, 34));
        extractInjectBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        extractInjectBtn.setFont(extractInjectBtn.getFont().deriveFont(Font.BOLD));
        extractInjectBtn.setToolTipText("Scan the source APK, tick which native libraries to carry into the target APK, then rebuild it with zipalign + apksigner");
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
                    List<so_entry> found = collectSoEntries(sourceFile);
                    if (found.isEmpty()) {
                        appendToLog("No .so libraries found in " + sourceFile.getName() + " - nothing to inject.", "warning");
                        deleteDirectory(tempDir.toFile());
                        return;
                    }
                    appendToLog("Found " + found.size() + " native library file(s) in " + sourceFile.getName(), "info");

                    List<String> selected = pickSoEntries(sourceFile, found);
                    if (selected == null || selected.isEmpty()) {
                        appendToLog("Native .so injection cancelled - no libraries selected.", "important");
                        deleteDirectory(tempDir.toFile());
                        return;
                    }
                    appendToLog("Selected " + selected.size() + " of " + found.size() + " library file(s).", "info");

                    boolean cancelled = false;
                    Set<String> chosen = new HashSet<>(selected);
                    try (ZipFile zf = new ZipFile(sourceFile)) {
                        Enumeration<? extends ZipEntry> entries = zf.entries();
                        while (entries.hasMoreElements()) {
                            if (Thread.currentThread().isInterrupted()) {
                                appendToLog("Native .so injection cancelled.", "important");
                                cancelled = true;
                                break;
                            }
                            ZipEntry entry = entries.nextElement();
                            if (!chosen.contains(entry.getName())) continue;
                            Path outFile = tempDir.resolve(entry.getName());
                            Files.createDirectories(outFile.getParent());
                            try (InputStream is = zf.getInputStream(entry)) {
                                Files.copy(is, outFile, StandardCopyOption.REPLACE_EXISTING);
                            }
                            appendToLog(" Extracted: " + entry.getName(), "debug");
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
            if (!run_apksigner(resourcesPath, alignedPath, finalPath, false)) {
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

    // ==================================================================
    // Native library picker: scan the source APK, let the user tick which
    // .so files to carry over, and only extract those.
    // ==================================================================

    /** One native library entry found inside the source APK. */
    private static final class so_entry {
        final String zipPath;
        final String abi;
        final String fileName;
        final long size;

        so_entry(String zipPath, long size) {
            this.zipPath = zipPath;
            String[] parts = zipPath.split("/");
            this.abi = parts.length >= 3 ? parts[1] : "?";
            this.fileName = parts.length >= 3 ? parts[2] : zipPath;
            this.size = Math.max(0L, size);
        }
    }

    /** A rendered row in the picker (kept so the filter can show/hide it). */
    private static final class so_row {
        final JPanel panel;
        final JCheckBox box;
        final String haystack;
        final so_entry entry;

        so_row(JPanel panel, JCheckBox box, so_entry entry) {
            this.panel = panel;
            this.box = box;
            this.entry = entry;
            this.haystack = (entry.fileName + " " + entry.abi).toLowerCase(Locale.ROOT);
        }
    }

    private static List<so_entry> collectSoEntries(File sourceApk) {
        List<so_entry> out = new ArrayList<>();
        try (ZipFile zf = new ZipFile(sourceApk)) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String n = e.getName();
                if (n.startsWith("lib/") && n.toLowerCase(Locale.ROOT).endsWith(".so")) {
                    out.add(new so_entry(n, e.getSize()));
                }
            }
        } catch (Exception ex) {
            appendToLog("Could not read native libraries from " + sourceApk.getName() + ": " + ex.getMessage(), "error");
        }
        out.sort((a, b) -> {
            int c = a.abi.compareToIgnoreCase(b.abi);
            return c != 0 ? c : a.fileName.compareToIgnoreCase(b.fileName);
        });
        return out;
    }

    private static String humanSize(long bytes) {
        if (bytes >= 1024L * 1024L) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        if (bytes >= 1024L) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        return bytes + " B";
    }

    /**
     * Shows the library picker and returns the zip paths the user ticked,
     * or {@code null} when the dialog was cancelled.
     */
    private static List<String> pickSoEntries(File sourceApk, List<so_entry> entries) {
        final java.util.concurrent.atomic.AtomicReference<List<String>> result =
                new java.util.concurrent.atomic.AtomicReference<>(null);

        Runnable show = () -> {
            Window owner = mainFrameInstance;
            JDialog dlg = new JDialog(owner, "Native libraries", Dialog.ModalityType.APPLICATION_MODAL);
            dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
            dlg.setSize(640, 540);
            dlg.setMinimumSize(new Dimension(500, 360));
            dlg.setLocationRelativeTo(owner);
            dlg.setLayout(new BorderLayout(0, 0));
            dlg.getContentPane().setBackground(spawner.app_theme.panelBg());

            Color textColor = spawner.app_theme.text();
            Color mutedColor = spawner.app_theme.muted();

            JPanel header = new JPanel();
            header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
            header.setBorder(BorderFactory.createEmptyBorder(14, 16, 10, 16));
            JLabel title = new JLabel("Choose native libraries to inject");
            title.setFont(new Font("Segoe UI", Font.BOLD, 16));
            title.setForeground(textColor);
            JLabel sub = new JLabel(entries.size() + " .so file(s) in " + sourceApk.getName()
                    + " - tick the ones to carry into the target APK.");
            sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
            sub.setForeground(mutedColor);
            header.add(title);
            header.add(Box.createVerticalStrut(3));
            header.add(sub);
            dlg.add(header, BorderLayout.NORTH);

            JPanel toolbar = new JPanel(new BorderLayout(8, 0));
            toolbar.setBorder(BorderFactory.createEmptyBorder(0, 16, 8, 16));
            JTextField filter = new JTextField();
            filter.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter by library or ABI");
            JButton selectAll = new JButton("Select all");
            JButton selectNone = new JButton("Select none");
            for (JButton b : new JButton[]{selectAll, selectNone}) {
                b.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderColor: $Component.accentColor");
            }
            JPanel toolbarRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            toolbarRight.add(selectAll);
            toolbarRight.add(selectNone);
            toolbar.add(filter, BorderLayout.CENTER);
            toolbar.add(toolbarRight, BorderLayout.EAST);

            JPanel list = new JPanel();
            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            list.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
            List<so_row> rows = new ArrayList<>();

            for (so_entry e : entries) {
                JCheckBox box = new JCheckBox(e.fileName);
                box.setSelected(true);
                box.setOpaque(false);
                box.setFont(new Font("Consolas", Font.PLAIN, 12));
                box.setForeground(textColor);
                box.setToolTipText(e.zipPath);

                JLabel abi = new JLabel(e.abi);
                abi.setFont(new Font("Consolas", Font.PLAIN, 10));
                abi.setForeground(mutedColor);
                abi.setPreferredSize(new Dimension(100, 18));
                abi.setHorizontalAlignment(SwingConstants.RIGHT);
                JLabel size = new JLabel(humanSize(e.size));
                size.setFont(new Font("Consolas", Font.PLAIN, 10));
                size.setForeground(mutedColor);
                size.setPreferredSize(new Dimension(74, 18));
                size.setHorizontalAlignment(SwingConstants.RIGHT);

                JPanel meta = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
                meta.setOpaque(false);
                meta.add(abi);
                meta.add(size);

                JPanel row = new JPanel(new BorderLayout(8, 0));
                row.setOpaque(false);
                row.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
                row.setAlignmentX(Component.LEFT_ALIGNMENT);
                row.add(box, BorderLayout.CENTER);
                row.add(meta, BorderLayout.EAST);
                rows.add(new so_row(row, box, e));
                list.add(row);
            }

            JScrollPane scroll = new JScrollPane(list);
            scroll.setBorder(BorderFactory.createLineBorder(spawner.app_theme.innerBorder(), 1, true));
            scroll.getViewport().setBackground(spawner.app_theme.panelBg());
            scroll.getVerticalScrollBar().setUnitIncrement(14);
            JPanel scrollWrap = new JPanel(new BorderLayout());
            scrollWrap.setBorder(BorderFactory.createEmptyBorder(0, 16, 8, 16));
            scrollWrap.add(scroll, BorderLayout.CENTER);

            JLabel summary = new JLabel();
            summary.setFont(new Font("Consolas", Font.PLAIN, 10));
            summary.setForeground(mutedColor);

            JButton cancel = new JButton("Cancel");
            JButton inject = new JButton("Inject selected");
            inject.putClientProperty(FlatClientProperties.STYLE,
                    "background: $Component.accentColor; foreground: #FFFFFF; arc: 10; focusWidth: 0");

            Runnable update = () -> {
                int selected = 0;
                long bytes = 0;
                for (so_row r : rows) {
                    if (r.box.isSelected()) {
                        selected++;
                        bytes += r.entry.size;
                    }
                }
                summary.setText(selected + " of " + rows.size() + " selected  -  " + humanSize(bytes));
                inject.setEnabled(selected > 0);
                inject.setToolTipText(selected == 0 ? "Tick at least one library" : "Inject the ticked libraries into the target APK");
            };

            for (so_row r : rows) r.box.addItemListener(e -> update.run());
            selectAll.addActionListener(e -> {
                for (so_row r : rows) if (r.panel.isVisible()) r.box.setSelected(true);
                update.run();
            });
            selectNone.addActionListener(e -> {
                for (so_row r : rows) if (r.panel.isVisible()) r.box.setSelected(false);
                update.run();
            });
            filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                private void refilter() {
                    String q = filter.getText() == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
                    for (so_row r : rows) r.panel.setVisible(q.isEmpty() || r.haystack.contains(q));
                    list.revalidate();
                    list.repaint();
                }
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
            });

            cancel.addActionListener(e -> dlg.dispose());
            inject.addActionListener(e -> {
                List<String> picked = new ArrayList<>();
                for (so_row r : rows) if (r.box.isSelected()) picked.add(r.entry.zipPath);
                result.set(picked);
                dlg.dispose();
            });

            JPanel footer = new JPanel(new BorderLayout(8, 0));
            footer.setBorder(BorderFactory.createEmptyBorder(6, 16, 12, 16));
            footer.add(summary, BorderLayout.WEST);
            JPanel footerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            footerRight.add(cancel);
            footerRight.add(inject);
            footer.add(footerRight, BorderLayout.EAST);

            JPanel center = new JPanel(new BorderLayout(0, 0));
            center.add(toolbar, BorderLayout.NORTH);
            center.add(scrollWrap, BorderLayout.CENTER);
            dlg.add(center, BorderLayout.CENTER);
            dlg.add(footer, BorderLayout.SOUTH);

            dlg.getRootPane().setDefaultButton(inject);
            dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                    KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                    JComponent.WHEN_IN_FOCUSED_WINDOW);

            update.run();
            dlg.setVisible(true);
        };

        try {
            if (SwingUtilities.isEventDispatchThread()) show.run();
            else SwingUtilities.invokeAndWait(show);
        } catch (Exception ex) {
            appendToLog("Native library picker failed: " + ex.getMessage(), "error");
            return null;
        }
        return result.get();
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
            "/mnt/sdcard2",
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
