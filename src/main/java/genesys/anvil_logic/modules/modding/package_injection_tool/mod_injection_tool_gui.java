package genesys.anvil_logic.modules.modding.package_injection_tool;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.modding.apktool.apktool_wrapper;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static genesys.memory.local_storage.get_default_path;
import static spawner.main_frame.*;
import static spawner.main_frame_helper.*;

public class mod_injection_tool_gui {

    public static JCheckBox buildAfterInjectCheckbox = new JCheckBox("Build APK after injection");
    public static JCheckBox sendOverAdbCheckbox = new JCheckBox("Send over ADB");
    public static JCheckBox installAfterSendCheckbox = new JCheckBox("Install after sending");

    public static JTextField modPackageField;
    private static final String DEFAULT_MOD_PACKAGE = "anvil/genesis";

    // Card styling lives in spawner.app_theme (single source of truth).
    private static JComponent wrapCard(String title, JComponent inner) {
        try { inner.setOpaque(false); } catch (Exception ignored) {}
        if (inner instanceof JPanel) {
            javax.swing.border.Border b = ((JPanel) inner).getBorder();
            if (b instanceof TitledBorder) ((JPanel) inner).setBorder(new EmptyBorder(4, 8, 4, 8));
        }
        spawner.app_theme.RoundedCard card = new spawner.app_theme.RoundedCard(16, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder());
        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 17));
        titleLabel.setForeground(spawner.app_theme.text());
        card.add(titleLabel, BorderLayout.NORTH);
        card.add(inner, BorderLayout.CENTER);
        return card;
    }

    public static JPanel build_injector_panel() {
        JPanel input_panel = new JPanel(new GridBagLayout());
        input_panel.setBorder(new EmptyBorder(6, 6, 6, 6));
        input_panel.setOpaque(false);
        input_panel.setToolTipText("Inject smali/JNI mods into multiple decompiled APK targets. Source provides the mod files, targets receive them");

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 4, 6, 4);

        // --- SOURCE PATH ---
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0;
        JLabel sourceLabel = new JLabel("Source (Decompiled):");
        sourceLabel.setToolTipText("Path to the decompiled APK folder containing the smali/JNI mod files you want to inject into targets");
        input_panel.add(sourceLabel, gbc);

        sourcePathField = new JTextField(cacheManager.read_from_cache(SOURCE_KEY), 40);
        sourcePathField.setToolTipText("Select the decompiled mod source folder. This APK was decompiled and contains the smali/JNI payload to inject");
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0;
        input_panel.add(sourcePathField, gbc);

        JButton src_btn = new JButton("Select");
        src_btn.setPreferredSize(new Dimension(150, 34));
        src_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        src_btn.setToolTipText("Browse for a decompiled APK source folder containing the mod files to inject");
        src_btn.addActionListener(e -> selectAndValidateDecompiledPath(input_panel, sourcePathField, "Select source", SOURCE_KEY));
        gbc.gridx = 2; gbc.gridy = 0; gbc.weightx = 0.0;
        input_panel.add(src_btn, gbc);

        // --- MOD PACKAGE CONFIG ---
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0; gbc.gridwidth = 1;
        JLabel modPackageLabel = new JLabel("Mod Package:");
        modPackageLabel.setToolTipText("Smali package destination inside the target (e.g. anvil/genesis). Changing this moves payload to a different package path");
        input_panel.add(modPackageLabel, gbc);

        String cachedModPkgRaw = cacheManager.read_from_cache(MOD_PACKAGE_KEY);
        String cachedModPkg = cachedModPkgRaw;
        if (cachedModPkg == null || cachedModPkg.isBlank()) cachedModPkg = DEFAULT_MOD_PACKAGE;
        else cachedModPkg = normalizeModPackage(cachedModPkg);
        if (cachedModPkgRaw == null || cachedModPkgRaw.isBlank() || !cachedModPkgRaw.equals(cachedModPkg)) {
            cacheManager.write_to_cache(MOD_PACKAGE_KEY, cachedModPkg);
        }
        modPackageField = new JTextField(cachedModPkg, 40);
        modPackageField.setToolTipText("Package path for injected smali - default anvil/genesis. Use slash form (anvil/genesis) or dot form (anvil.genesis). Saved automatically");
        modPackageField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) {
                String v = normalizeModPackage(modPackageField.getText());
                modPackageField.setText(v);
                cacheManager.write_to_cache(MOD_PACKAGE_KEY, v);
                appendToLog("[CACHE] Mod Package saved: " + v, "debug");
            }
        });
        modPackageField.addActionListener(e -> {
            String v = normalizeModPackage(modPackageField.getText());
            modPackageField.setText(v);
            cacheManager.write_to_cache(MOD_PACKAGE_KEY, v);
            appendToLog("[CACHE] Mod Package saved: " + v, "debug");
        });
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        input_panel.add(modPackageField, gbc);

        JLabel modPackageHint = new JLabel("e.g. anvil/genesis");
        modPackageHint.setFont(modPackageHint.getFont().deriveFont(Font.ITALIC, 10f));
        modPackageHint.setForeground(new Color(130, 130, 140));
        gbc.gridx = 2; gbc.gridy = 1; gbc.weightx = 0.0;
        input_panel.add(modPackageHint, gbc);

        // --- TARGET LIST ---
        gbc.gridx = 0; gbc.gridy = 2;
        JLabel targetsLabel = new JLabel("Targets:");
        targetsLabel.setToolTipText("List of decompiled APK folders that will receive the injected mod. Add multiple targets for batch injection");
        input_panel.add(targetsLabel, gbc);

        DefaultListModel<String> targetListModel = new DefaultListModel<>();
        String cached = cacheManager.read_from_cache(DESTINATION_KEY);
        if (cached != null) {
            for (String s : cached.split("\n")) if (!s.isBlank()) targetListModel.addElement(s);
        }

        JList<String> targetList = new JList<>(targetListModel);
        targetList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        JScrollPane listScroll = new JScrollPane(targetList);
        listScroll.setPreferredSize(new Dimension(400, 80));

        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        input_panel.add(listScroll, gbc);

        JPanel listControlPanel = new JPanel(new GridLayout(2, 1, 0, 5));
        JButton addBtn = new JButton("+");
        addBtn.setPreferredSize(new Dimension(150, 34));
        addBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        addBtn.setToolTipText("Add a decompiled APK target folder to the injection list");
        JButton remBtn = new JButton("-");
        remBtn.setPreferredSize(new Dimension(150, 34));
        remBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        remBtn.setToolTipText("Remove selected target folders from the injection list");

        addBtn.addActionListener(e -> {

            try {

                JFileChooser chooser = new JFileChooser();
                String last = targetList.getSelectedValue();
                File defaultDir = last != null && !last.trim().isEmpty()
                        ? genesys.memory.local_storage.startDirFor(last)
                        : new File(get_default_path());
                chooser.setCurrentDirectory(defaultDir);
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);

                if (chooser.showOpenDialog(input_panel) == JFileChooser.APPROVE_OPTION) {
                    String path = chooser.getSelectedFile().getAbsolutePath();
                    if (!targetListModel.contains(path)) {
                        targetListModel.addElement(path);
                        persistTargets(targetListModel);
                    }
                }

            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });

        remBtn.addActionListener(e -> {
            int[] indices = targetList.getSelectedIndices();
            for (int i = indices.length - 1; i >= 0; i--) {
                targetListModel.remove(indices[i]);
            }
            persistTargets(targetListModel);
        });

        listControlPanel.add(addBtn);
        listControlPanel.add(remBtn);

        gbc.gridx = 2; gbc.gridy = 2; gbc.weightx = 0.0;
        input_panel.add(listControlPanel, gbc);

        // --- ACTIONS ---
        JPanel action_panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 0));

        JButton inject_btn = new JButton("Inject All Targets");
        inject_btn.setPreferredSize(new Dimension(150, 34));

        inject_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        inject_btn.setToolTipText("Inject the source mod (smali/JNI) into all listed target APK folders. Files are merged and conflicts are resolved automatically");
        inject_btn.addActionListener(e -> {

            List<String> targets = new ArrayList<>();
            for (int i = 0; i < targetListModel.size(); i++) {
                targets.add(targetListModel.get(i));
            }
            // ensure latest list is persisted before injecting
            persistTargets(targetListModel);
            // persist mod package as well if user edited but never left focus
            if (modPackageField != null) {
                String v = normalizeModPackage(modPackageField.getText());
                modPackageField.setText(v);
                cacheManager.write_to_cache(MOD_PACKAGE_KEY, v);
            }

            executeInjection(InjectionMode.SMALI_JNI, targets);

        });

        action_panel.add(inject_btn);

        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 3;
        input_panel.add(action_panel, gbc);

        // --- EMBED EXPRESS INJECTION PANEL (wrapped as RoundedCard) ---
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3; gbc.weightx = 1.0; gbc.fill = GridBagConstraints.HORIZONTAL;
        JComponent expressInner = mod_express_injector.build_express_panel();
        JComponent expressCard = wrapCard("Express Injection", expressInner);
        input_panel.add(expressCard, gbc);

        // --- EMBED .SO INJECTION PANEL (wrapped as RoundedCard) ---
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3; gbc.weightx = 1.0; gbc.fill = GridBagConstraints.HORIZONTAL;
        JComponent soInner = mod_lib_so_injector.build_so_injector_panel();
        JComponent soCard = wrapCard(".So Extract Injection", soInner);
        input_panel.add(soCard, gbc);

        return (JPanel) wrapCard("Injection Module", input_panel);
    }

    ///

    private static void selectAndValidateDecompiledPath(JPanel panel, JTextComponent field, String title, String cacheKey) {

        try {

            JFileChooser fileChooser = new JFileChooser();
            fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fileChooser.setDialogTitle(title);
            genesys.memory.local_storage.applyStartDir(fileChooser, field == null ? null : field.getText());

            int result = fileChooser.showOpenDialog(panel);

            if (result == JFileChooser.APPROVE_OPTION) {
                String path = fileChooser.getSelectedFile().getAbsolutePath();

                    int confirm = JOptionPane.showConfirmDialog(panel, "This folder doesn't appear to be a valid decompiled APK (no smali folders found).\n" + "Are you sure you want to use this path?", "Invalid Decompiled Folder", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                    if (confirm != JOptionPane.YES_OPTION) {
                        return;
                    }


                cacheManager.write_to_cache(cacheKey, path);
                field.setText(path);
                appendToLog("[CACHE] Selected path saved for " + cacheKey + ": " + path, "debug");
            }

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static void selectAndSetPath(JPanel apktool_panel, JTextComponent field, String title, String cacheKey) {
        appendToLog("-------------------------------------------", "debug");
        appendToLog("Select and set path accessed", "debug");

        try {
            String currentPath = field.getText() == null ? "" : field.getText().trim();
            JFileChooser fileChooser = genesys.memory.local_storage.chooser(currentPath, JFileChooser.FILES_ONLY, title);
            fileChooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("APK files (*.apk)", "apk"));
            if (currentPath.isEmpty()) {
                appendToLog("Input field is empty - opening workspace", "debug");
            } else {
                appendToLog("Resuming from last path: " + currentPath, "debug");
            }

            int result = fileChooser.showOpenDialog(apktool_panel);
            if (result == JFileChooser.APPROVE_OPTION) {
                String path = fileChooser.getSelectedFile().getAbsolutePath();
                cacheManager.write_to_cache(cacheKey, path);
                field.setText(path);
                appendToLog("[CACHE] Selected path saved for " + cacheKey + ": " + path, "debug");
            }

        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    ///

    public enum InjectionMode {
        SMALI_JNI,
        SMALI_ONLY,
        JNI_ONLY
    }

    ///

    public static void executeInjection(InjectionMode mode, List<String> targets) {
        new Thread(() -> {
            String source = sourcePathField.getText();
            String modeString = mode.toString().replace("_", " + ");

            if (source == null || source.isEmpty()) {
                JOptionPane.showMessageDialog(mainFrameInstance, "Source path must be set.", "Injection Error", JOptionPane.ERROR_MESSAGE);
                return;
            }

            if (targets == null || targets.isEmpty()) {
                JOptionPane.showMessageDialog(mainFrameInstance, "No target folders selected.", "Injection Error", JOptionPane.ERROR_MESSAGE);
                return;
            }

            cacheManager.write_to_cache(SOURCE_KEY, source);

            appendToLog("\n--- Starting Injection (" + modeString + ") ---\n", "debug");
            appendToLog("Source: " + source, "debug");

            int successCount = 0;
            int failCount = 0;

            for (String destination : targets) {

                File destFile = new File(destination);

                if (!destFile.exists()) {
                    appendToLog("ERROR: Path does not exist: " + destination, "error");
                    failCount++;
                    continue;
                }

                appendToLog("Injecting: " + destination, "debug");

                try {
                    switch (mode) {
                        case SMALI_JNI:
                            execute_smali_logic(source, destination, true);
                            break;
                        case SMALI_ONLY:
                            execute_smali_logic(source, destination, false);
                            break;
                        case JNI_ONLY:
                            execute_jni_logic(source, destination);
                            break;
                    }

                    successCount++;

                    if (buildAfterInjectCheckbox.isSelected()) {
                        appendToLog("Building APK: " + destination, "debug");
                        apktool_wrapper.payload_run_apktool_recompile(destination, true);
                    }

                } catch (Exception ex) {
                    appendToLog("FATAL ERROR (" + destination + "): " + ex.getMessage(), "error");
                    failCount++;
                }
            }

            appendToLog("Success: " + successCount + " | Failed: " + failCount, "result");

        }).start();
    }

    ///

    static void execute_smali_logic(String target_source, String target_destination, boolean includeJni) throws IOException {

        String targetSmaliFolder = determineTargetSmaliFolder(target_destination);

        if (targetSmaliFolder == null) {
            throw new IOException("Target application has no 'smali' folders. Cannot inject.");
        }

        appendToLog("[INFO] Detected last smali directory: " + targetSmaliFolder, "debug");

        String modPackageSlash = getModPackageSlash();
        String modPackagePath = modPackageSlash.replace("/", File.separator);
        appendToLog("[INFO] Mod Package: " + modPackageSlash, "debug");

        String newFolderRel = File.separator + "New folder" + File.separator;
        String genesisRel = "smali" + File.separator + modPackagePath;

        String sourceNewFolder = target_source + newFolderRel;
        String sourceGenesis = sourceNewFolder + genesisRel;
        String targetGenesis = target_destination + File.separator + targetSmaliFolder + File.separator + modPackagePath;

        appendToLog("[INFO] Preparing merger in: " + sourceNewFolder, "debug");
        mod_packaging_tool.prep_merger(target_source, newFolderRel);

        appendToLog("[INFO] Merging subdirectories", "debug");
        mod_packaging_tool.mergeSubdirectories(Paths.get(sourceNewFolder), Paths.get(sourceNewFolder + "smali"));

        Path sourceGenesisPath = Paths.get(sourceGenesis);
        if (!Files.exists(sourceGenesisPath)) {
            appendToLog("[WARNING] Source genesis path does not exist: " + sourceGenesis, "warning");
            appendToLog("[INFO] Creating directory structure...\n", "debug");
            Files.createDirectories(sourceGenesisPath);
        }

        appendToLog("[INFO] Moving smali classes (genesis) to " + targetSmaliFolder, "debug");
        mod_packaging_tool.move_folder_and_subdirs(sourceGenesis, targetGenesis);

        if (includeJni) {
            execute_jni_logic(target_source, target_destination);
        } else {
            appendToLog("[INFO] Smali injection finished. Skipping JNI.\n", "debug");
            appendToLog("[INFO] Ready for apk build :)\n", "debug");
        }
    }

    private static String determineTargetSmaliFolder(String path) {
        File directory = new File(path);
        if (!directory.exists() || !directory.isDirectory()) return null;

        File[] files = directory.listFiles();
        if (files == null) return null;

        int maxIndex = -1;
        boolean foundBaseSmali = false;

        for (File file : files) {
            if (file.isDirectory()) {
                String name = file.getName();
                if (name.equals("smali")) {
                    foundBaseSmali = true;
                    if (maxIndex < 1) maxIndex = 1;
                } else if (name.startsWith("smali_classes")) {
                    try {
                        int index = Integer.parseInt(name.substring("smali_classes".length()));
                        if (index > maxIndex) maxIndex = index;
                    } catch (NumberFormatException e) {
                    }
                }
            }
        }

        if (maxIndex == -1) return null;
        if (maxIndex == 1) return "smali";
        return "smali_classes" + maxIndex;
    }

    private static void execute_jni_logic(String target_source, String target_destination) throws IOException {

        appendToLog("///////////////////////////////////////////////", "important");
        appendToLog("Updating .so native libs\n",                      "important");

        String[][] archs = {
                {"arm64-v8a",   "libabstract-lib.so"},
                {"armeabi-v7a", "libabstract-lib.so"},
                {"x86_64",      "libabstract-lib.so"},
                {"x86",         "libabstract-lib.so"}
        };

        int injectedCount = 0;

        for (String[] arch : archs) {
            String src = target_source + File.separator + "lib" + File.separator + arch[0] + File.separator + arch[1];
            String dst = target_destination + File.separator + "lib" + File.separator + arch[0] + File.separator + arch[1];

            Path srcPath = Paths.get(src);
            if (Files.exists(srcPath)) {
                Path dstDir = Paths.get(dst).getParent();
                if (!Files.exists(dstDir)) {
                    Files.createDirectories(dstDir);
                    appendToLog("[INFO] Created directory: " + dstDir, "debug");
                }
                mod_packaging_tool.move_folder_and_subdirs(src, dst);
                injectedCount++;
                appendToLog("[INJECTED] " + arch[0] + " [OK]\n", "result");
            } else {
                appendToLog("[SKIP] " + arch[0] + " not found in source, skipping\n", "debug");
            }
        }

        appendToLog("Finished native injection - Injected " + injectedCount + " architecture(s)\n", "result");
        appendToLog("Ready for apk build :) \n", "result");
    }

    // --- helpers for mod package + target memory ---

    private static String normalizeModPackage(String raw) {
        if (raw == null || raw.isBlank()) return DEFAULT_MOD_PACKAGE;
        raw = raw.trim().replace('\\', '/').replace('.', '/');
        raw = raw.replaceAll("/+", "/");
        raw = raw.replaceAll("^/+|/+$", "");
        if (raw.isEmpty()) return DEFAULT_MOD_PACKAGE;
        return raw;
    }

    public static String getModPackageSlash() {
        String raw = null;
        if (modPackageField != null) {
            try { raw = modPackageField.getText(); } catch (Exception ignored) {}
        }
        if (raw == null || raw.isBlank()) {
            try { raw = cacheManager.read_from_cache(MOD_PACKAGE_KEY); } catch (Exception ignored) {}
        }
        return normalizeModPackage(raw);
    }

    public static String getModPackagePath() {
        return getModPackageSlash().replace("/", File.separator);
    }

    private static void persistTargets(DefaultListModel<String> model) {
        if (model == null || cacheManager == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < model.size(); i++) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(model.get(i));
        }
        cacheManager.write_to_cache(DESTINATION_KEY, sb.toString());
        appendToLog("[CACHE] Targets persisted: " + model.size() + " entries", "debug");
    }
}
