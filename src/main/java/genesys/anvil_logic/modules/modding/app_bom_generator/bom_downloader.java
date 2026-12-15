package genesys.anvil_logic.modules.modding.app_bom_generator;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.adb_operations.adb_batch_apk_installer;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;
import genesys.anvil_logic.modules.modding.apktool.apktool_helper;
import genesys.anvil_logic.modules.adb_operations.adb_apk_sender;
import static genesys.anvil_logic.modules.adb_operations.adb_batch_apk_installer.executeAdbInstall;
import static genesys.anvil_logic.modules.adb_operations.adb_batch_apk_installer.launchInstalledApp;

import javax.swing.*;
import javax.swing.border.Border;
import java.awt.*;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class bom_downloader {

    private static final String APK_TOOL = "apkeep";
    private static final String APK_EDITOR_JAR = "APKEditor.jar";
    private static final String SEVEN_ZIP = "7z.exe";
    private static final String DEFAULT_SAVE_DIR = "BOM_Downloads";

    private static final String[] APK_SOURCES = {"apk-pure", "apk-mirror", "apk-combo"};

    private static JTextField bomPackageField;
    private static DefaultListModel<String> versionListModel;
    private static JList<String> versionList;
    private static JCheckBox arm64Checkbox, armeabiCheckbox, x86Checkbox, x86_64Checkbox;
    private static JLabel x86SupportLabel;
    private static JProgressBar bomProgressBar;
    private static JLabel bomStatusLabel;
    private static JButton fetchVersionsBtn, downloadBtn;
    private static JTextField bomSavePathField;
    private static JTextField manualUrlField;
    private static JPanel manualUrlPanel;
    private static JLabel sourceLabel;
    private static JCheckBox repackageCheckbox;

    private static final AtomicBoolean bomCancelled = new AtomicBoolean(false);

    private static String getResourcesHome() {
        return ensure_my_tools_exist.resourcesHome();
    }

    private static File getBomSaveDir() {
        return new File(bomSavePathField.getText().trim());
    }

    private static final Dimension BTN_SIZE = new Dimension(150, 34);
    private static final Font TITLE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 14);
    private static final Font LABEL_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    public static final Font CONSOLE_FONT = new Font("Consolas", Font.PLAIN, 11);
    private static final Font CAT_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 11);

    private static void styleBtn(JButton btn) {
        btn.setPreferredSize(BTN_SIZE);
        btn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
    }

    private static JPanel titledPanel(String title) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIManager.getColor("Component.accentColor")),
            title, 0, 0, CAT_FONT, UIManager.getColor("Component.accentColor")));
        return p;
    }

    public static JPanel build_bom_downloader_panel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder((Border) null, "Universal APK Downloader (BOM)", 0, 0, TITLE_FONT));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.weightx = 1.0;

        // Row 0: Package + Save directory
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1; gbc.weightx = 0.0;
        JLabel pkgLabel = new JLabel("Package ID:");
        pkgLabel.setFont(LABEL_FONT);
        panel.add(pkgLabel, gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        bomPackageField = new JTextField("kik.android", 25);
        bomPackageField.setToolTipText("Android package name (e.g. com.example.app)");
        panel.add(bomPackageField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        sourceLabel = new JLabel("Source: apk-pure");
        sourceLabel.setFont(CONSOLE_FONT);
        sourceLabel.setForeground(Color.GRAY);
        panel.add(sourceLabel, gbc);

        gbc.gridx = 3;
        fetchVersionsBtn = new JButton("List Versions");
        styleBtn(fetchVersionsBtn);
        panel.add(fetchVersionsBtn, gbc);

        // Row 1: Save directory
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        JLabel saveLabel = new JLabel("Save to:");
        saveLabel.setFont(LABEL_FONT);
        panel.add(saveLabel, gbc);

        String defaultBomPath = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + DEFAULT_SAVE_DIR;
        String cachedPath = cacheManager.read_from_cache("bom_save_path");
        bomSavePathField = new JTextField(cachedPath != null ? cachedPath : defaultBomPath, 30);
        bomSavePathField.setToolTipText("Directory where universal APKs will be saved");
        bomSavePathField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("bom_save_path", bomSavePathField.getText().trim());
            }
        });
        gbc.gridx = 1; gbc.weightx = 1.0;
        panel.add(bomSavePathField, gbc);

        gbc.gridx = 2; gbc.gridwidth = 2; gbc.weightx = 0.0;
        JButton browseBtn = new JButton("Browse");
        styleBtn(browseBtn);
        browseBtn.setPreferredSize(new Dimension(100, 30));
        browseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle("Select BOM save directory");
            File defaultDir = new File(local_storage.get_default_path() + "ApkBox_Environment");
            if (defaultDir.exists()) fc.setCurrentDirectory(defaultDir);
            String cur = bomSavePathField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf); }
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                String path = fc.getSelectedFile().getAbsolutePath();
                bomSavePathField.setText(path);
                cacheManager.write_to_cache("bom_save_path", path);
            }
        });
        panel.add(browseBtn, gbc);
        gbc.gridwidth = 1;

        // Row 2: Version list
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 4; gbc.weighty = 0.0;
        versionListModel = new DefaultListModel<>();
        versionList = new JList<>(versionListModel);
        versionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane versionScroll = new JScrollPane(versionList);
        versionScroll.setPreferredSize(new Dimension(400, 75));
        JPanel verPanel = titledPanel("Available Versions");
        GridBagConstraints vc = new GridBagConstraints(); vc.fill = 2; vc.weightx = 1.0;
        verPanel.add(versionScroll, vc);
        panel.add(verPanel, gbc);

        // Row 3: ABI Selection + Manual URL
        gbc.gridy = 3;
        JPanel abiPanel = titledPanel("ABI Architectures to Include");
        GridBagConstraints ac = new GridBagConstraints();
        ac.fill = 2; ac.insets = new Insets(2, 6, 2, 6);

        arm64Checkbox = new JCheckBox("arm64-v8a", true);
        arm64Checkbox.setEnabled(false);
        arm64Checkbox.setToolTipText("Required for BOM APK");
        armeabiCheckbox = new JCheckBox("armeabi-v7a", true);
        armeabiCheckbox.setEnabled(false);
        armeabiCheckbox.setToolTipText("Required for BOM APK");
        x86Checkbox = new JCheckBox("x86", false);
        x86_64Checkbox = new JCheckBox("x86_64", false);
        x86SupportLabel = new JLabel("x86: checking...");
        x86SupportLabel.setFont(CONSOLE_FONT);

        ac.gridx = 0; ac.gridy = 0; abiPanel.add(arm64Checkbox, ac);
        ac.gridx = 1; abiPanel.add(armeabiCheckbox, ac);
        ac.gridx = 2; abiPanel.add(x86Checkbox, ac);
        ac.gridx = 3; abiPanel.add(x86_64Checkbox, ac);
        ac.gridx = 4; ac.weightx = 1.0; abiPanel.add(x86SupportLabel, ac);

        // Manual URL panel (hidden by default)
        manualUrlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        manualUrlPanel.setOpaque(false);
        manualUrlPanel.setVisible(false);
        JLabel urlLabel = new JLabel("Manual APK URL:");
        urlLabel.setFont(CONSOLE_FONT);
        manualUrlField = new JTextField(35);
        manualUrlField.setToolTipText("Direct URL to a single APK (fallback when auto sources fail)");
        manualUrlPanel.add(urlLabel);
        manualUrlPanel.add(manualUrlField);
        ac.gridx = 0; ac.gridy = 1; ac.gridwidth = 5;
        abiPanel.add(manualUrlPanel, ac);

        panel.add(abiPanel, gbc);

        // Row 4: Progress bar
        gbc.gridy = 4; gbc.weighty = 0.0;
        bomProgressBar = new JProgressBar(0, 100);
        bomProgressBar.setStringPainted(true);
        bomProgressBar.setValue(0);
        bomProgressBar.setString("Ready");
        bomProgressBar.setPreferredSize(new Dimension(200, 22));
        bomProgressBar.setForeground(new Color(0, 160, 0));
        panel.add(bomProgressBar, gbc);

        // Row 5: Status + Download button
        gbc.gridy = 5; gbc.weighty = 0.0;
        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        bomStatusLabel = new JLabel("Enter a package ID and click List Versions");
        bomStatusLabel.setFont(CONSOLE_FONT);
        bomStatusLabel.setForeground(Color.GRAY);
        actionRow.add(bomStatusLabel, BorderLayout.CENTER);

        repackageCheckbox = new JCheckBox("Repackage to APK", true);
        repackageCheckbox.setToolTipText("Uncheck to save XAPK files as-is without repackaging, aligning, or signing");
        actionRow.add(repackageCheckbox, BorderLayout.WEST);

        downloadBtn = new JButton("Download & Build Universal APK");
        downloadBtn.setBackground(new Color(0, 120, 200));
        downloadBtn.setForeground(Color.WHITE);
        downloadBtn.setFont(downloadBtn.getFont().deriveFont(Font.BOLD, 13f));
        downloadBtn.setPreferredSize(new Dimension(220, 32));
        downloadBtn.setEnabled(false);
        actionRow.add(downloadBtn, BorderLayout.EAST);
        panel.add(actionRow, gbc);

        // Row 6: Spacer to fill remaining vertical space
        gbc.gridy = 6; gbc.weighty = 1.0; gbc.fill = GridBagConstraints.BOTH;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        panel.add(spacer, gbc);

        // === Action Listeners ===
        fetchVersionsBtn.addActionListener(e -> fetchVersions());
        versionList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && versionList.getSelectedValue() != null) {
                downloadBtn.setEnabled(true);
                checkX86Support(versionList.getSelectedValue());
            }
        });
        downloadBtn.addActionListener(e -> startDownload());

        // Restore cached package
        String cachedPkg = cacheManager.read_from_cache("bom_package_id");
        if (cachedPkg != null && !cachedPkg.isEmpty()) bomPackageField.setText(cachedPkg);

        return panel;
    }

    // ===================== VERSION FETCHING =====================

    private static void fetchVersions() {
        String pkgId = bomPackageField.getText().trim();
        if (pkgId.isEmpty()) { JOptionPane.showMessageDialog(null, "Enter a package ID first."); return; }
        cacheManager.write_to_cache("bom_package_id", pkgId);

        fetchVersionsBtn.setEnabled(false);
        bomStatusLabel.setText("Fetching versions...");
        bomProgressBar.setIndeterminate(true);
        bomProgressBar.setString("Fetching...");
        versionListModel.clear();
        downloadBtn.setEnabled(false);
        manualUrlPanel.setVisible(false);

        new Thread(() -> {
            try {
                String toolPath = ensure_my_tools_exist.toolPath(APK_TOOL + ".exe");
                Set<String> allVersions = new LinkedHashSet<>();
                String successfulSource = null;

                // Try each source in order
                for (String source : APK_SOURCES) {
                    String listCmd = String.format("\"%s\" -l -a %s -d %s", toolPath, pkgId, source);
                    appendToLog("Querying " + source + " for " + pkgId + "...");
                    sourceLabel.setText("Source: " + source);

                    List<String> output = new ArrayList<>();
                    try {
                        Process p = Runtime.getRuntime().exec(listCmd);
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                            String line; while ((line = br.readLine()) != null) output.add(line);
                        }
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                            String line; while ((line = br.readLine()) != null) output.add(line);
                        }
                        p.waitFor();

                        Pattern verPattern = Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)*(?:[-.]\\w+)?)");
                        for (String line : output) {
                            Matcher m = verPattern.matcher(line);
                            while (m.find()) {
                                String v = m.group(1);
                                if (!allVersions.contains(v)) allVersions.add(v);
                            }
                        }

                        if (!allVersions.isEmpty()) {
                            successfulSource = source;
                            appendToLog("[OK] " + source + " returned " + allVersions.size() + " version(s)");
                            break;
                        }
                        appendToLog("[WARN] " + source + " returned no versions, trying next source...");
                    } catch (Exception ex) {
                        appendToLog("[WARN] " + source + " failed: " + ex.getMessage());
                    }
                }

                final String src = successfulSource;
                final List<String> sortedVersions = new ArrayList<>(allVersions);
                sortedVersions.sort((a, b) -> compareVersions(b, a));

                SwingUtilities.invokeLater(() -> {
                    bomProgressBar.setIndeterminate(false);
                    bomProgressBar.setValue(0);
                    bomProgressBar.setString("Ready");
                    fetchVersionsBtn.setEnabled(true);

                    if (sortedVersions.isEmpty()) {
                        sourceLabel.setText("Source: none");
                        bomStatusLabel.setText("No versions found via any source");
                        appendToLog("[FAIL] No versions from any source. Try a different package ID or use manual URL.");
                        int ret = JOptionPane.showConfirmDialog(null,
                            "No versions found for \"" + pkgId + "\" on any source.\n\nProvide a direct APK URL instead?",
                            "No Versions Found", JOptionPane.YES_NO_OPTION);
                        if (ret == JOptionPane.YES_OPTION) {
                            manualUrlPanel.setVisible(true);
                            downloadBtn.setEnabled(true);
                        }
                    } else {
                        if (src != null) sourceLabel.setText("Source: " + src);
                        for (String v : sortedVersions) versionListModel.addElement(v);
                        versionList.setSelectedIndex(0);
                        bomStatusLabel.setText("Found " + sortedVersions.size() + " version(s) across all sources");
                        appendToLog("[OK] Total: " + sortedVersions.size() + " version(s). Latest: " + sortedVersions.get(0));
                    }
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    fetchVersionsBtn.setEnabled(true);
                    bomProgressBar.setIndeterminate(false);
                    bomProgressBar.setValue(0);
                    bomProgressBar.setString("Failed");
                    bomStatusLabel.setText("Error: " + ex.getMessage());
                });
                appendToLog("[ERROR] " + ex.getMessage());
            }
        }).start();
    }

    private static void checkX86Support(String version) {
        x86SupportLabel.setText("x86: checking...");
        x86SupportLabel.setForeground(Color.GRAY);
        new Thread(() -> {
            try {
                String pkgId = bomPackageField.getText().trim();
                String toolPath = ensure_my_tools_exist.toolPath(APK_TOOL + ".exe");
                String listCmd = String.format("\"%s\" -l -a %s -d apk-pure", toolPath, pkgId);
                List<String> output = new ArrayList<>();
                Process p = Runtime.getRuntime().exec(listCmd);
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) output.add(line);
                }
                p.waitFor();

                boolean hasX86 = false, hasX86_64 = false;
                for (String line : output) {
                    String low = line.toLowerCase();
                    if (low.contains("x86") && !low.contains("x86_64") && !low.contains("x86-64")) hasX86 = true;
                    if (low.contains("x86_64") || low.contains("x86-64")) hasX86_64 = true;
                }

                final boolean fx86 = hasX86, fx86_64 = hasX86_64;
                SwingUtilities.invokeLater(() -> {
                    if (fx86 || fx86_64) {
                        x86SupportLabel.setText("x86: available across sources");
                        x86SupportLabel.setForeground(new Color(0, 160, 0));
                        x86Checkbox.setEnabled(true);
                        x86_64Checkbox.setEnabled(true);
                        if (fx86) x86Checkbox.setSelected(true);
                        if (fx86_64) x86_64Checkbox.setSelected(true);
                    } else {
                        x86SupportLabel.setText("x86: NOT AVAILABLE");
                        x86SupportLabel.setForeground(Color.RED);
                        x86Checkbox.setEnabled(false);
                        x86_64Checkbox.setEnabled(false);
                        x86Checkbox.setSelected(false);
                        x86_64Checkbox.setSelected(false);
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    x86SupportLabel.setText("x86: could not verify");
                    x86SupportLabel.setForeground(Color.ORANGE);
                });
            }
        }).start();
    }

    // ===================== ZIP INTEGRITY =====================

    private static boolean isZipValid(File f) {
        if (!f.exists() || f.length() < 22) return false;
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] header = new byte[4];
            raf.read(header);
            if (header[0] != 0x50 || header[1] != 0x4B || header[2] != 0x03 || header[3] != 0x04) return false;
            raf.seek(f.length() - 22);
            byte[] eocd = new byte[4];
            raf.read(eocd);
            return eocd[0] == 0x50 && eocd[1] == 0x4B && eocd[2] == 0x05 && eocd[3] == 0x06;
        } catch (Exception e) {
            return false;
        }
    }

    private static int runToolCheck(File apk) {
        try {
            String sevenZip = ensure_my_tools_exist.toolPath(SEVEN_ZIP);
            String cmd = String.format("\"%s\" t \"%s\"", sevenZip, apk.getAbsolutePath());
            Process p = Runtime.getRuntime().exec(cmd);
            return p.waitFor();
        } catch (Exception e) {
            return -1;
        }
    }

    private static boolean integrityCheck(File apk) {
        if (!isZipValid(apk)) {
            appendToLog("[FAIL] ZIP header corrupt: " + apk.getName());
            return false;
        }
        int exit = runToolCheck(apk);
        if (exit != 0) {
            appendToLog("[FAIL] Integrity test failed (exit " + exit + "): " + apk.getName());
            return false;
        }
        appendToLog("[OK] Integrity passed: " + apk.getName() + " (" + formatBytes(apk.length()) + ")");
        return true;
    }

    // ===================== OUTPUT VALIDATION =====================

    private static boolean validateOutputApk(File apk) {
        appendToLog("\n--- Validating output APK ---");
        if (!apk.exists()) { appendToLog("[FAIL] Output APK does not exist"); return false; }
        if (!isZipValid(apk)) { appendToLog("[FAIL] Output APK is not a valid ZIP"); return false; }

        try {
            String aapt = ensure_my_tools_exist.toolPath("aapt2.exe");
            ProcessBuilder pb = new ProcessBuilder(aapt, "dump", "badging", apk.getAbsolutePath());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder output = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line; while ((line = br.readLine()) != null) output.append(line).append("\n");
            }
            int exit = p.waitFor();
            if (exit != 0) { appendToLog("[FAIL] aapt2 badging failed (exit " + exit + ")"); return false; }
            String badging = output.toString();
            if (badging.contains("package:")) {
                Matcher m = Pattern.compile("name='([^']+)'").matcher(badging);
                if (m.find()) appendToLog("[OK] Package: " + m.group(1));
            }
            if (badging.contains("launchable-activity")) {
                appendToLog("[OK] Has launchable activity");
            } else {
                appendToLog("[WARN] No launchable activity found (may still work)");
            }
            long mb = apk.length() / (1024 * 1024);
            appendToLog("[OK] Size: " + mb + " MB");
            appendToLog("--- Validation passed ---\n");
            return true;
        } catch (Exception e) {
            appendToLog("[FAIL] Validation error: " + e.getMessage());
            return false;
        }
    }

    private static void validateNativeLibs(File apk, List<String> selectedArchs) {
        appendToLog("\n--- Checking native libs ---");
        try {
            String aapt = ensure_my_tools_exist.toolPath("aapt2.exe");
            ProcessBuilder pb = new ProcessBuilder(aapt, "dump", "badging", apk.getAbsolutePath());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder output = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line; while ((line = br.readLine()) != null) output.append(line).append("\n");
            }
            p.waitFor();

            Set<String> found = new LinkedHashSet<>();
            for (String line : output.toString().split("\n")) {
                if (line.startsWith("native-code:")) {
                    Matcher m = Pattern.compile("'([^']+)'").matcher(line);
                    while (m.find()) found.add(m.group(1));
                }
            }

            if (found.isEmpty()) {
                appendToLog("[WARN] No native-code entries found. App may not use native libs.", "warning");
                return;
            }
            appendToLog("   Found libs for: " + String.join(", ", found));

            List<String> missing = new ArrayList<>();
            for (String arch : selectedArchs) {
                boolean matched = false;
                for (String f : found) {
                    if (arch.contains(f) || f.contains(arch)) { matched = true; break; }
                }
                if (!matched) missing.add(arch);
            }

            if (!missing.isEmpty()) {
                appendToLog("[FAIL] Output APK missing native libs for: " + String.join(", ", missing), "error");
                appendToLog("   Available: " + String.join(", ", found), "warning");
                appendToLog("   The APK will fail INSTALL_FAILED_NO_MATCHING_ABIS on these architectures.", "error");
            } else {
                appendToLog("[OK] Native libs present for all " + selectedArchs.size() + " selected architecture(s).");
            }
        } catch (Exception e) {
            appendToLog("[WARN] Could not validate native libs: " + e.getMessage(), "warning");
        }
    }

    // ===================== DOWNLOAD & BUILD =====================

    private static void startDownload() {
        String pkgId = bomPackageField.getText().trim();
        String version = versionList.getSelectedValue();
        boolean useManualUrl = manualUrlPanel.isVisible() && !manualUrlField.getText().trim().isEmpty();
        String manualUrl = useManualUrl ? manualUrlField.getText().trim() : null;

        if (!useManualUrl && (pkgId.isEmpty() || version == null)) return;
        if (useManualUrl && manualUrl == null) return;

        downloadBtn.setEnabled(false);
        fetchVersionsBtn.setEnabled(false);
        bomCancelled.set(false);

        List<String> selectedArchs = new ArrayList<>();
        if (arm64Checkbox.isSelected()) selectedArchs.add("arm64-v8a");
        if (armeabiCheckbox.isSelected()) selectedArchs.add("armeabi-v7a");
        if (x86Checkbox.isSelected()) selectedArchs.add("x86");
        if (x86_64Checkbox.isSelected()) selectedArchs.add("x86_64");

        if (selectedArchs.isEmpty() && !useManualUrl) {
            JOptionPane.showMessageDialog(null, "Select at least one ABI architecture.");
            downloadBtn.setEnabled(true); fetchVersionsBtn.setEnabled(true);
            return;
        }

        if (useManualUrl) {
            appendToLog("\n=== BOM Manual URL Download ===");
            appendToLog("URL: " + manualUrl);
        } else {
            appendToLog("\n=== BOM Download Started ===");
            appendToLog("Package: " + pkgId + " / Version: " + version);
            appendToLog("Architectures: " + String.join(", ", selectedArchs));
        }

        new Thread(() -> {
            long globalStart = System.currentTimeMillis();
            try {
                File saveDir = getBomSaveDir();
                if (!saveDir.exists()) saveDir.mkdirs();

                File bomFolder = useManualUrl ? saveDir : new File(saveDir, pkgId + "_" + version);
                if (!bomFolder.exists()) bomFolder.mkdirs();

                Map<String, List<File>> archDownloadMap = new LinkedHashMap<>();
                List<File> collectedFiles = new ArrayList<>();
                File workspace = new File(bomFolder, "temp_builds");

                if (useManualUrl) {
                    SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(10); bomProgressBar.setString("Downloading..."); });
                    bomStatusLabel.setText("Downloading from URL...");
                    File downloaded = downloadFromUrl(manualUrl, workspace, pkgId);
                    if (downloaded != null && downloaded.exists()) {
                        collectedFiles.add(downloaded);
                    } else {
                        throw new RuntimeException("Failed to download from URL");
                    }
                } else {
                    int totalArchs = selectedArchs.size();
                    int completed = 0;

                    // Checkpoint: load completed archs from cache
                    String checkpointKey = "bom_done_" + pkgId + "_" + version;
                    String doneStr = cacheManager.read_from_cache(checkpointKey);
                    Set<String> completedArchs = new HashSet<>();
                    if (doneStr != null && !doneStr.isEmpty()) {
                        completedArchs.addAll(Arrays.asList(doneStr.split(",")));
                    }

                    for (String arch : selectedArchs) {
                        if (bomCancelled.get()) { appendToLog("[CANCELLED] Aborted."); break; }

                        File archDir = new File(workspace, arch);
                        boolean alreadyDone = completedArchs.contains(arch) && hasExistingDownloads(archDir);

                        if (alreadyDone) {
                            // Validate cached files - they might be HTML error pages from a failed prior run
                            List<File> cachedFiles = new ArrayList<>();
                            collectApksAndXapks(archDir, cachedFiles);
                            boolean cachedValid = true;
                            for (File cf : cachedFiles) {
                                if (!isZipValid(cf)) {
                                    appendToLog("[CHECKPOINT] " + cf.getName() + " is corrupt (prior failed run), clearing checkpoint and re-downloading.", "warning");
                                    cachedValid = false;
                                    break;
                                }
                            }
                            if (cachedValid) {
                                appendToLog("[CHECKPOINT] " + arch + " already downloaded, verified valid.");
                            } else {
                                alreadyDone = false;
                                completedArchs.remove(arch);
                                cacheManager.write_to_cache(checkpointKey, String.join(",", completedArchs));
                                deleteRecursive(archDir);
                            }
                        }
                        if (!alreadyDone) {
                            appendToLog("\nDownloading " + arch + "...");
                            bomStatusLabel.setText("Downloading " + arch + "...");
                            runApkeepWithRetry(pkgId, arch, archDir, 4);
                            completedArchs.add(arch);
                            cacheManager.write_to_cache(checkpointKey, String.join(",", completedArchs));
                        }
                        List<File> archFiles = new ArrayList<>();
                        collectApksAndXapks(archDir, archFiles);
                        collectedFiles.addAll(archFiles);
                        archDownloadMap.put(arch, archFiles);
                        completed++;
                        final int pct = (completed * 70) / totalArchs;
                        SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(pct); bomProgressBar.setString("Download " + pct + "%"); });
                    }
                }

                if (!useManualUrl) {
                    double downloadMinutes = (System.currentTimeMillis() - globalStart) / 60000.0;
                    appendToLog(String.format("[TIMING] Download phase: %.2f minutes", downloadMinutes));
                }

                if (collectedFiles.isEmpty()) {
                    appendToLog("[FAIL] No APK/XAPK files downloaded.");
                    SwingUtilities.invokeLater(() -> { bomStatusLabel.setText("No files downloaded"); bomProgressBar.setString("Failed"); });
                    return;
                }

                // Integrity check every collected file before merge
                appendToLog("\n--- Integrity check on " + collectedFiles.size() + " file(s) ---");
                List<File> validFiles = new ArrayList<>();
                for (File f : collectedFiles) {
                    if (integrityCheck(f)) validFiles.add(f);
                    else appendToLog("[WARN] Skipping corrupt file: " + f.getName());
                }
                if (validFiles.isEmpty()) {
                    appendToLog("[FAIL] Per-architecture downloads produced no valid ZIP files. Trying universal download without arch filter...", "warning");
                    File universalDir = new File(workspace, "universal_fallback");
                    try {
                        runFallbackUniversalDownload(pkgId, universalDir, 4);
                        collectedFiles.clear();
                        archDownloadMap.clear();
                        List<File> fallbackFiles = new ArrayList<>();
                        collectApksAndXapks(universalDir, fallbackFiles);
                        for (File f : fallbackFiles) {
                            if (integrityCheck(f)) validFiles.add(f);
                        }
                        if (!validFiles.isEmpty()) {
                            archDownloadMap.put("universal", fallbackFiles);
                        }
                    } catch (Exception ex) {
                        appendToLog("[FAIL] Universal fallback also failed: " + ex.getMessage(), "error");
                    }
                    if (validFiles.isEmpty()) {
                        appendToLog("[FAIL] All files corrupt, giving up.");
                        return;
                    }
                }

                // === Repackage toggle: raw XAPK save mode ===
                if (!repackageCheckbox.isSelected()) {
                    appendToLog("\n--- Repackage disabled: saving raw files (no merge/align/sign) ---");
                    bomStatusLabel.setText("Saving raw files...");
                    SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(90); bomProgressBar.setString("Saving..."); });

                    boolean copiedAny = false;
                    for (File f : validFiles) {
                        String name = f.getName();
                        if (!name.toLowerCase().endsWith(".xapk") && !name.toLowerCase().endsWith(".apk")) continue;
                        if (!name.toLowerCase().endsWith(".xapk")) {
                            name = name.replaceAll("(?i)\\.apk$", "") + ".xapk";
                        }
                        File dest = new File(bomFolder, name);
                        int counter = 1;
                        while (dest.exists()) {
                            String base = name.replaceAll("(?i)\\.xapk$", "");
                            dest = new File(bomFolder, base + "_" + counter + ".xapk");
                            counter++;
                        }
                        try {
                            copyFile(f, dest);
                            copiedAny = true;
                            appendToLog("[OK] Saved: " + dest.getName() + " (" + formatBytes(dest.length()) + ")");
                        } catch (IOException ex) {
                            appendToLog("[FAIL] Could not save " + f.getName() + ": " + ex.getMessage());
                        }
                    }

                    deleteRecursive(workspace);

                    if (!copiedAny) {
                        appendToLog("[FAIL] No files could be saved.");
                        SwingUtilities.invokeLater(() -> { bomStatusLabel.setText("Save failed"); bomProgressBar.setString("Failed"); });
                        return;
                    }

                    appendToLog("\n=== RAW XAPK SAVE COMPLETE ===");
                    appendToLog("Files saved to: " + bomFolder.getAbsolutePath());

                    double totalMinutes = (System.currentTimeMillis() - globalStart) / 60000.0;
                    appendToLog(String.format("Total time: %.2f minutes", totalMinutes));

                    SwingUtilities.invokeLater(() -> {
                        bomProgressBar.setValue(100);
                        bomProgressBar.setString("Complete!");
                        bomStatusLabel.setText("Saved " + validFiles.size() + " file(s)");

                        String[] options = {"Open Folder", "Close"};
                        int choice = JOptionPane.showOptionDialog(null,
                            validFiles.size() + " file(s) saved to:\n" + bomFolder.getAbsolutePath(),
                            "XAPK Save Complete", JOptionPane.YES_NO_OPTION,
                            JOptionPane.INFORMATION_MESSAGE, null, options, options[1]);
                        if (choice == 0) {
                            try { Desktop.getDesktop().open(bomFolder); } catch (Exception ignored) {}
                        }
                    });
                    return;
                }

                // Merge staging
                appendToLog("\nPreparing merge...");
                bomStatusLabel.setText("Preparing merge...");
                SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(85); bomProgressBar.setString("Merging..."); });

                File mergeStaging = new File(workspace, "merge_staging");
                deleteRecursive(mergeStaging); mergeStaging.mkdirs();

                if (!useManualUrl) {
                    List<String> rejectedArchs = new ArrayList<>();
                    if (!arm64Checkbox.isSelected()) rejectedArchs.add("arm64_v8a");
                    if (!armeabiCheckbox.isSelected()) rejectedArchs.add("armeabi_v7a");
                    if (!x86Checkbox.isSelected()) rejectedArchs.add("x86");
                    if (!x86_64Checkbox.isSelected()) rejectedArchs.add("x86_64");

                    // Track XAPK sizes to detect duplicate (universal) downloads
                    Map<Long, String> xapkSizeMap = new HashMap<>();
                    // Track config split original names + sizes to dedup (value = arch name for logging)
                    Map<String, String> configDedupMap = new HashMap<>();
                    boolean hasBase = false;

                    // Process per-architecture downloads
                    for (Map.Entry<String, List<File>> entry : archDownloadMap.entrySet()) {
                        String arch = entry.getKey();
                        for (File f : entry.getValue()) {
                            if (f.getName().toLowerCase().endsWith(".xapk")) {
                                // Dedup: skip if same-size XAPK already extracted
                                if (xapkSizeMap.containsKey(f.length())) {
                                    String prevArch = xapkSizeMap.get(f.length());
                                    appendToLog("[SKIP] " + f.getName() + " same size (" + f.length() + " B) as " + prevArch + " XAPK, likely duplicate universal download.");
                                    continue;
                                }
                                xapkSizeMap.put(f.length(), arch);

                                String archName = f.getName().replaceAll("(?i)\\.xapk$", "");
                                archName = archName.replaceAll("^.*@", "");
                                if (archName.isEmpty()) archName = arch;
                                File xapkTemp = new File(mergeStaging, "." + archName + "_tmp");
                                xapkTemp.mkdirs();
                                appendToLog("Extracting " + f.getName() + "...");
                                extractXapkWith7Zip(f, xapkTemp);
                                File[] inner = xapkTemp.listFiles();
                                if (inner != null) {
                                    for (File apkFile : inner) {
                                        if (apkFile.getName().toLowerCase().endsWith(".apk")) {
                                            boolean isConfig = apkFile.getName().toLowerCase().contains("config.");
                                            if (isConfig) {
                                                // Dedup config splits by original filename + size
                                                String configKey = apkFile.getName() + ":" + apkFile.length();
                                                if (configDedupMap.containsKey(configKey)) {
                                                    appendToLog("  [skip] " + apkFile.getName() + " (duplicate config, already from " + configDedupMap.get(configKey) + ")");
                                                    apkFile.delete();
                                                    continue;
                                                }
                                                configDedupMap.put(configKey, archName);
                                                String flatName = archName + "_" + apkFile.getName();
                                                File dest = new File(mergeStaging, flatName);
                                                apkFile.renameTo(dest);
                                                appendToLog("  [config] " + apkFile.getName() + " -> " + flatName);
                                            } else if (!hasBase) {
                                                File dest = new File(mergeStaging, apkFile.getName());
                                                apkFile.renameTo(dest);
                                                hasBase = true;
                                                appendToLog("  [base] " + apkFile.getName());
                                            } else {
                                                appendToLog("  [skip] " + apkFile.getName() + " (duplicate base)");
                                                apkFile.delete();
                                            }
                                        }
                                    }
                                }
                                deleteRecursive(xapkTemp);
                            } else if (f.getName().toLowerCase().endsWith(".apk")) {
                                // Prefix APK filename with arch to prevent collisions
                                String prefixed = arch + "_" + f.getName();
                                String destPath = prefixed;
                                int counter = 1;
                                while (new File(mergeStaging, destPath).exists()) {
                                    destPath = arch + "_" + counter + "_" + f.getName();
                                    counter++;
                                }
                                copyFile(f, new File(mergeStaging, destPath));
                                appendToLog("Copied " + f.getName() + " -> " + destPath);
                            }
                        }
                    }
                    filterStagingArea(mergeStaging, rejectedArchs);

                    // Warn if merge has fewer arch configs than selected
                    File[] stagingFiles = mergeStaging.listFiles();
                    int configCount = 0;
                    if (stagingFiles != null) {
                        for (File sf : stagingFiles) {
                            if (sf.getName().toLowerCase().contains("config.")) configCount++;
                        }
                    }
                    if (configCount < selectedArchs.size()) {
                        appendToLog("[WARN] Expected ~" + selectedArchs.size() + " config split(s) for " + selectedArchs.size() + " arch(s), found " + configCount + ". Some architectures may not have native libs in output APK.", "warning");
                    }
                } else {
                    // Single APK from manual URL, skip merge
                    for (File f : validFiles) {
                        copyFile(f, new File(mergeStaging, f.getName()));
                    }
                }

                // Run APKEditor merge (skip for single-file manual URL)
                File unsigned = new File(bomFolder, (pkgId + "_Universal_Unsigned.apk"));
                File signedFinal = new File(bomFolder, useManualUrl ? pkgId + "_from_url.apk" : pkgId + "_Universal_" + version + ".apk");

                boolean mergeOk = false;
                if (useManualUrl && validFiles.size() == 1) {
                    // Single APK from URL, just sign it directly
                    appendToLog("Single APK from URL, signing directly...");
                    copyFile(validFiles.get(0), unsigned);
                    mergeOk = true;
                } else {
                    appendToLog("Running APKEditor merge...");
                    String mergeCmd = String.format("java -jar \"%s\" m -i \"%s\" -o \"%s\"",
                        ensure_my_tools_exist.toolPath(APK_EDITOR_JAR),
                        mergeStaging.getAbsolutePath(), unsigned.getAbsolutePath());
                    appendToLog(mergeCmd);
                    int mergeExit = runCommandWithOutput(mergeCmd);
                    mergeOk = (mergeExit == 0 && unsigned.exists());
                    if (!mergeOk) appendToLog("[ERROR] Merge failed (exit " + mergeExit + ")");
                }

                if (mergeOk) {
                    double mergeMinutes = (System.currentTimeMillis() - globalStart) / 60000.0;
                    appendToLog(String.format("[TIMING] Build + merge phase: %.2f minutes", mergeMinutes));

                    // --- Zipalign ---
                    String zipalignExe = ensure_my_tools_exist.toolPath("zipalign.exe");
                    String alignedInput = unsigned.getAbsolutePath();
                    if (new File(zipalignExe).isFile()) {
                        String alignedPath = unsigned.getAbsolutePath().replace(".apk", "_aligned.apk");
                        appendToLog("Zipaligning...");
                        long alignStart = System.currentTimeMillis();
                        String alignCmd = String.format("\"%s\" -v -p -f 4 \"%s\" \"%s\"", zipalignExe, unsigned.getAbsolutePath(), alignedPath);
                        int alignExit = runCommandWithOutput(alignCmd);
                        appendToLog(String.format("Zipalign took %.1fs", (System.currentTimeMillis() - alignStart) / 1000.0));
                        if (alignExit == 0) {
                            alignedInput = alignedPath;
                        } else {
                            appendToLog("[WARN] Zipalign failed (exit " + alignExit + "), falling back to direct signing.", "warning");
                        }
                    } else {
                        appendToLog("[WARN] zipalign.exe not found, signing without alignment.", "warning");
                    }

                    // --- Sign ---
                    appendToLog("Signing...");
                    bomStatusLabel.setText("Signing...");
                    SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(95); bomProgressBar.setString("Signing..."); });
                    long signStart = System.currentTimeMillis();

                    if (apktool_helper.run_apksigner(getResourcesHome(), alignedInput, signedFinal.getAbsolutePath(), false)) {
                        appendToLog(String.format("Signing took %.1fs", (System.currentTimeMillis() - signStart) / 1000.0));

                        // Cleanup intermediate files
                        if (unsigned.exists()) unsigned.delete();
                        if (!alignedInput.equals(unsigned.getAbsolutePath()) && new File(alignedInput).exists()) {
                            new File(alignedInput).delete();
                        }
                        File idsig = new File(signedFinal.getAbsolutePath() + ".idsig");
                        if (idsig.exists()) idsig.delete();

                        // Validate output
                        if (!validateOutputApk(signedFinal)) {
                            appendToLog("[WARN] Output validation failed, but file may still work.");
                        }

                        // Validate native libs for all selected architectures
                        validateNativeLibs(signedFinal, selectedArchs);

                        deleteRecursive(mergeStaging);
                        local_storage.delete_path(workspace.toString());

                        appendToLog("\n=== PROCESS COMPLETE ===");
                        appendToLog("Universal APK: " + signedFinal.getAbsolutePath());

                        double totalMinutes = (System.currentTimeMillis() - globalStart) / 60000.0;
                        appendToLog(String.format("Total time: %.2f minutes", totalMinutes));

                        SwingUtilities.invokeLater(() -> {
                            bomProgressBar.setValue(100);
                            bomProgressBar.setString("Complete!");
                            bomStatusLabel.setText("Done: " + signedFinal.getName());

                            String[] options = {"Open Folder", "Install & Launch on Device", "Close"};

                            int choice = JOptionPane.showOptionDialog(null, "Universal APK built successfully!\n" + signedFinal.getAbsolutePath(), "BOM Complete", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[2]);

                            if (choice == 0) { try { Desktop.getDesktop().open(bomFolder); } catch (Exception ignored) {} }

                            else if (choice == 1) {
                                new Thread(() -> {
                                    appendToLog("\n--- ADB Install & Launch ---");
                                    SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(95); bomProgressBar.setString("Installing on device..."); });

                                    try {
                                        String adbPath = ensure_my_tools_exist.toolPath("adb.exe");
                                        String deviceId = adb_apk_sender.getFirstConnectedDevice(adbPath);
                                        if (deviceId == null) { appendToLog("No ADB device."); return; }
                                        appendToLog("Device: " + deviceId);

                                        long apkSize = signedFinal.length();
                                        appendToLog("APK size: " + formatBytes(apkSize) + ", checking device storage...");

                                        if (!adb_batch_apk_installer.checkDeviceStorage(apkSize)) {
                                            appendToLog("[FAIL] Device does not have enough free storage for this APK.\n", "error");
                                            bomStatusLabel.setText("Insufficient device storage");
                                            return;
                                        }

                                        bomStatusLabel.setText("Sending to device (RecompiledAdb)...");
                                        appendToLog("Sending APK to device via RecompiledAdb deposit path...");

                                        int installExit = executeAdbInstall(signedFinal, true);
                                        if (installExit == 0) {
                                            appendToLog("Launching " + pkgId + "...");
                                            bomStatusLabel.setText("Launching...");
                                            SwingUtilities.invokeLater(() -> bomProgressBar.setString("Launching..."));
                                            launchInstalledApp(pkgId);
                                            bomStatusLabel.setText("Launched on " + deviceId);
                                            SwingUtilities.invokeLater(() -> { bomProgressBar.setValue(100); bomProgressBar.setString("Launched!"); });
                                        } else {
                                            String msg = installExit == -2 ? "Insufficient storage" : "Install failed (exit " + installExit + ")";
                                            bomStatusLabel.setText(msg);
                                            appendToLog("[ADB] Install operation completed with exit " + installExit + "\n", "error");
                                        }
                                    } catch (Exception ex) {
                                        appendToLog("ADB error: " + ex.getMessage() + "\n", "error");
                                        bomStatusLabel.setText("ADB error");
                                    }
                                }).start();
                            }
                        });
                    } else {
                        appendToLog("[ERROR] Signing failed.");
                        SwingUtilities.invokeLater(() -> { bomStatusLabel.setText("Signing failed"); bomProgressBar.setString("Sign Failed"); });
                    }
                } else {
                    SwingUtilities.invokeLater(() -> { bomStatusLabel.setText("Merge failed"); bomProgressBar.setString("Merge Failed"); });
                }

            } catch (Exception ex) {
                appendToLog("[FATAL] " + ex.getMessage());
                SwingUtilities.invokeLater(() -> { bomStatusLabel.setText("Error"); bomProgressBar.setString("Error"); });
            } finally {
                SwingUtilities.invokeLater(() -> { downloadBtn.setEnabled(true); fetchVersionsBtn.setEnabled(true); });
                apktool_helper.checkHeapUsage();
            }
        }).start();
    }

    private static File downloadFromUrl(String url, File workspace, String pkgId) {
        try {
            if (!workspace.exists()) workspace.mkdirs();
            String fileName = pkgId + "_manual.apk";
            File output = new File(workspace, fileName);

            java.net.URL apkUrl = new java.net.URL(url);
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) apkUrl.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            conn.connect();

            int totalSize = conn.getContentLength();
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(output)) {
                byte[] buf = new byte[8192];
                int n, totalRead = 0;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    totalRead += n;
                    if (totalSize > 0) {
                        final int pct = (int) ((long) totalRead * 100 / totalSize);
                        final int tr = totalRead;
                        SwingUtilities.invokeLater(() -> {
                            bomProgressBar.setValue(pct);
                            bomProgressBar.setString(pct + "% (" + formatBytes(tr) + ")");
                        });
                    }
                }
            }
            conn.disconnect();

            if (output.exists() && output.length() > 1000) {
                appendToLog("[OK] Downloaded: " + formatBytes(output.length()));
                return output;
            }
            return null;
        } catch (Exception e) {
            appendToLog("[FAIL] URL download error: " + e.getMessage());
            return null;
        }
    }

    private static void runApkeepWithRetry(String pkgId, String arch, File archDir, int maxRetries) throws Exception {
        for (int i = 1; i <= maxRetries; i++) {
            archDir.mkdirs();

            // Try each source in order for this arch
            String lastError = null;
            for (String source : APK_SOURCES) {
                if (hasExistingDownloads(archDir)) break;

                appendToLog("Source: " + source + " (attempt " + i + "/" + maxRetries + ")");
                String cmd = String.format("\"%s\" -a %s -d %s -o \"arch=%s\" \"%s\"",
                    ensure_my_tools_exist.toolPath(APK_TOOL + ".exe"),
                    pkgId, source, arch, archDir.getAbsolutePath());

                Process p = Runtime.getRuntime().exec(cmd);
                ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
                scheduler.scheduleAtFixedRate(() -> {
                    long bytes = getDownloadedBytes(archDir);
                    SwingUtilities.invokeLater(() -> bomProgressBar.setString(arch + ": " + formatBytes(bytes)));
                }, 0, 1, TimeUnit.SECONDS);

                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) appendToLog("  " + line);
                }
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                    String line; while ((line = br.readLine()) != null) appendToLog("  [ERR] " + line);
                }
                int exit = p.waitFor();
                scheduler.shutdownNow();

                if (exit == 0 && hasExistingDownloads(archDir)) {
                    // Validate downloaded files are real ZIP/XAPK, not HTML error pages
                    List<File> checkFiles = new ArrayList<>();
                    collectApksAndXapks(archDir, checkFiles);
                    boolean allValid = true;
                    for (File cf : checkFiles) {
                        if (!isZipValid(cf)) {
                            appendToLog("[WARN] Downloaded file not a valid ZIP: " + cf.getName() + " (size " + cf.length() + " B) -- likely an error page", "warning");
                            allValid = false;
                            cf.delete();
                        }
                    }
                    if (allValid) {
                        appendToLog("[OK] " + arch + " from " + source + " downloaded.");
                        return;
                    }
                    appendToLog("[WARN] " + source + " returned invalid files for " + arch + ", trying next source...", "warning");
                }
                lastError = "exit=" + exit;
                appendToLog("[WARN] " + source + " failed (" + lastError + "), trying next source...");
            }

            if (hasExistingDownloads(archDir)) {
                // Might have partial/leftover files from a previous attempt that didn't get cleaned
                List<File> checkFiles = new ArrayList<>();
                collectApksAndXapks(archDir, checkFiles);
                boolean allValid = true;
                for (File cf : checkFiles) {
                    if (!isZipValid(cf)) { allValid = false; cf.delete(); }
                }
                if (allValid) return;
                deleteRecursive(archDir);
            }

            long delay = (long) Math.pow(2, i) * 1000;
            appendToLog("[RETRY] Waiting " + (delay / 1000) + "s before retry " + (i + 1) + "/" + maxRetries + "...");
            Thread.sleep(delay);
            deleteRecursive(archDir);
        }
        throw new RuntimeException("Failed to download " + arch + " after all sources and " + maxRetries + " attempts");
    }

    private static void runFallbackUniversalDownload(String pkgId, File outDir, int maxRetries) throws Exception {
        appendToLog("\n--- Universal APK fallback (no arch filter) ---");
        bomStatusLabel.setText("Trying universal download...");
        for (int i = 1; i <= maxRetries; i++) {
            outDir.mkdirs();
            String lastError = null;
            for (String source : APK_SOURCES) {
                if (hasExistingDownloads(outDir)) break;
                appendToLog("Source: " + source + " (attempt " + i + "/" + maxRetries + ")");
                // Download without -o "arch=..." to get universal version
                String cmd = String.format("\"%s\" -a %s -d %s \"%s\"",
                    ensure_my_tools_exist.toolPath(APK_TOOL + ".exe"),
                    pkgId, source, outDir.getAbsolutePath());
                Process p = Runtime.getRuntime().exec(cmd);
                ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
                scheduler.scheduleAtFixedRate(() -> {
                    long bytes = getDownloadedBytes(outDir);
                    SwingUtilities.invokeLater(() -> bomProgressBar.setString("universal: " + formatBytes(bytes)));
                }, 0, 1, TimeUnit.SECONDS);
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) appendToLog("  " + line);
                }
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                    String line; while ((line = br.readLine()) != null) appendToLog("  [ERR] " + line);
                }
                int exit = p.waitFor();
                scheduler.shutdownNow();
                if (exit == 0 && hasExistingDownloads(outDir)) {
                    List<File> check = new ArrayList<>();
                    collectApksAndXapks(outDir, check);
                    boolean allValid = true;
                    for (File f : check) {
                        if (!isZipValid(f)) { allValid = false; f.delete(); }
                    }
                    if (allValid) {
                        appendToLog("[OK] Universal APK downloaded from " + source);
                        return;
                    }
                    appendToLog("[WARN] " + source + " returned invalid file, trying next...", "warning");
                }
                lastError = "exit=" + exit;
            }
            if (hasExistingDownloads(outDir)) {
                deleteRecursive(outDir);
            }
            long delay = (long) Math.pow(2, i) * 1000;
            Thread.sleep(delay);
        }
        throw new RuntimeException("Universal fallback download failed after " + maxRetries + " attempts");
    }

    // ===================== UTILITIES =====================

    private static void filterStagingArea(File stagingDir, List<String> rejected) {
        File[] files = stagingDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName().toLowerCase();
            for (String arch : rejected) {
                if (name.contains("config." + arch)) { appendToLog("[FILTER] Discarding: " + f.getName()); f.delete(); break; }
            }
        }
    }

    private static void extractXapkWith7Zip(File xapk, File destDir) throws Exception {
        String cmd = String.format("\"%s\" e \"%s\" -o\"%s\" *.apk -y",
            ensure_my_tools_exist.toolPath(SEVEN_ZIP),
            xapk.getAbsolutePath(), destDir.getAbsolutePath());
        Process p = Runtime.getRuntime().exec(cmd);
        p.waitFor();
    }

    private static int runCommandWithOutput(String cmd) throws Exception {
        Process p = Runtime.getRuntime().exec(cmd);
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line; while ((line = br.readLine()) != null) appendToLog("[OUT] " + line);
        }
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
            String line; while ((line = br.readLine()) != null) appendToLog("[ERR] " + line);
        }
        return p.waitFor();
    }

    private static boolean hasExistingDownloads(File dir) {
        if (!dir.exists()) return false;
        File[] files = dir.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.isDirectory() && hasExistingDownloads(f)) return true;
            String name = f.getName().toLowerCase();
            if (name.endsWith(".apk") || name.endsWith(".xapk")) return true;
        }
        return false;
    }

    private static void collectApksAndXapks(File dir, List<File> list) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collectApksAndXapks(f, list);
            else if (f.getName().toLowerCase().endsWith(".apk") || f.getName().toLowerCase().endsWith(".xapk")) list.add(f);
        }
    }

    private static void copyFile(File src, File dest) throws IOException {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static long getDownloadedBytes(File dir) {
        long size = 0;
        File[] files = dir.listFiles();
        if (files == null) return size;
        for (File f : files) size += f.isDirectory() ? getDownloadedBytes(f) : f.length();
        return size;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), "KMGTPE".charAt(exp - 1));
    }

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) { File[] children = file.listFiles(); if (children != null) for (File c : children) deleteRecursive(c); }
        file.delete();
    }

    private static int compareVersions(String a, String b) {
        String[] pa = a.split("\\."), pb = b.split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int na = i < pa.length ? Integer.parseInt(pa[i].replaceAll("\\D", "")) : 0;
            int nb = i < pb.length ? Integer.parseInt(pb[i].replaceAll("\\D", "")) : 0;
            if (na != nb) return na - nb;
        }
        return 0;
    }
}
