package spawner;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static genesys.anvil_logic.modules.adb_operations.adb_batch_apk_installer.executeAdbInstall;
import static genesys.anvil_logic.modules.adb_operations.adb_batch_apk_installer.getApkFiles;

import static genesys.anvil_logic.modules.frida.frida_module.*;
import static genesys.memory.local_storage.enable_drag_drop_file;
import static genesys.memory.local_storage.selectDirectory;
import static spawner.main_frame.*;

public class main_frame_helper {

    public static JTextField sourcePathField;
    public static JLabel pid_label;
    ///

    public static String get_apk_name(String apkPath) {
        if (apkPath == null || apkPath.isEmpty()) return null;

        File apkFile = new File(apkPath);
        return apkFile.getName();
    }

    ///
    
    private static final Dimension BUTTON_SIZE = new Dimension(150, 34);

    public static void styleBtn(JButton btn) {
        btn.setPreferredSize(BUTTON_SIZE);
        btn.putClientProperty(FlatClientProperties.STYLE, 
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
    }

    private static void populateScriptDropdown(String dirPath, JComboBox<String> dropdown) {
        dropdown.removeAllItems();
        File dir = new File(dirPath);
        if (!dir.isDirectory()) return;
        try {
            List<File> scripts = new ArrayList<>();
            Files.walk(dir.toPath())
                .filter(p -> {
                    String name = p.toString().toLowerCase();
                    return name.endsWith(".js") || name.endsWith(".txt");
                })
                .sorted()
                .forEach(p -> {
                    String relative = dir.toPath().relativize(p).toString();
                    dropdown.addItem(relative);
                });
        } catch (IOException e) {
            appendToLog("Error scanning scripts directory: " + e.getMessage(), "error");
        }
        if (dropdown.getItemCount() == 0) {
            dropdown.addItem("(no scripts found)");
        }
    }
    
    public static JPanel build_apkx_converter_panel() {

        JPanel converter_panel = new JPanel(new GridBagLayout());
        converter_panel.setBorder(BorderFactory.createTitledBorder(
                null, "APKX/APKM Converter",
                TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION,
                new Font("SansSerif", Font.BOLD, 14)));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.weightx = 1;

        // Reset gbc for the rest of the layout
        gbc.gridwidth = 1;

        // --- Row 1: APKX file selection ---
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        converter_panel.add(new JLabel("APKX/APKM File:"), gbc);

        JTextField apkxField = new JTextField();
        enable_drag_drop_file(apkxField, false);

        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        converter_panel.add(apkxField, gbc);

        JButton browseButton = new JButton("Browse");
        styleBtn(browseButton);
        gbc.gridx = 2; gbc.gridy = 1; gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        converter_panel.add(browseButton, gbc);

        // --- Row 2: Output location ---
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0;
        converter_panel.add(new JLabel("Output Location:"), gbc);

        JTextField outputPathField = new JTextField();
        enable_drag_drop_file(outputPathField, true);
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        converter_panel.add(outputPathField, gbc);

        JButton browseOutputButton = new JButton("Browse");
        styleBtn(browseOutputButton);
        gbc.gridx = 2; gbc.gridy = 2; gbc.weightx = 0.0;
        gbc.fill = GridBagConstraints.NONE;
        converter_panel.add(browseOutputButton, gbc);

        // --- Row 3: Convert button ---
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.NONE; // Center the button
        gbc.anchor = GridBagConstraints.CENTER;

        JButton convertButton = new JButton("Convert APKX/APKM to APK");
        styleBtn(convertButton);
        convertButton.putClientProperty(FlatClientProperties.STYLE_CLASS, "button.default"); // FlatLaf styling for the primary action button
        converter_panel.add(convertButton, gbc);

        // --- Row 4: Status display (Log Area) ---
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.BOTH; // 5. IMPROVEMENT: Fills in both directions
        gbc.weightx = 1.0; gbc.weighty = 1.0; // 6. IMPROVEMENT: Crucial for vertical resizing

        // --- Row 5: Status info ---
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weighty = 0.0; // Set back to 0 so it doesn't expand
        gbc.anchor = GridBagConstraints.WEST;

        JLabel statusInfo = new JLabel("Status: Ready");
        // 7. IMPROVEMENT: Use FlatLaf colors for a theme-aware look
        statusInfo.setForeground(UIManager.getColor("Label.disabledForeground")); // Use a disabled/faded color for initial status
        converter_panel.add(statusInfo, gbc);

        // ... (Add event handlers below this line, no changes needed for logic) ...
        // Note: In the event handlers, you're still using hardcoded Colors (RED, BLUE, GREEN).
        // For full FlatLaf compliance, you should use UIManager.getColor("Component.error.foreground")
        // or similar keys, but using hardcoded Colors is acceptable for status feedback.

        // Add event handlers
        // ... (Your event handlers) ...
        browseButton.addActionListener(e -> { /* ... */ });
        browseOutputButton.addActionListener(e -> { /* ... */ });
        convertButton.addActionListener(e -> { /* ... */ });

        return converter_panel;
    }

    ///

    public static JPanel build_frida_panel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder(
                null, "Frida Step-by-Step Guide",
                TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION,
                new Font("SansSerif", Font.BOLD, 14)));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.weightx = 1.0;

        // --- Row 0: Frida Availability Status ---
        JLabel status_label = new JLabel("Frida Availability Status:");
        JLabel status_dot = new JLabel("*");
        status_dot.setFont(new Font("SansSerif", Font.BOLD, 10));
        status_dot.setForeground(Color.GRAY);

        new Thread(() -> {
            // Do not auto-run while the app is still loading UI assets
            while (!uiReady) {
                try { Thread.sleep(100); } catch (InterruptedException ex) { return; }
            }
            boolean fridaFound = false;
            try {
                ProcessBuilder pb = new ProcessBuilder("frida", "--version");
                Process p = pb.start();
                if (p.waitFor() == 0) fridaFound = true;
            } catch (Exception ignored) {}
            final boolean isFound = fridaFound;
            SwingUtilities.invokeLater(() -> {
                if (isFound) {
                    status_dot.setForeground(app_theme.good());
                    status_dot.setToolTipText("Frida found in PATH.");
                } else {
                    status_dot.setForeground(Color.RED);
                    status_dot.setToolTipText("Frida not found.");
                }
            });
        }).start();

        JPanel status_row = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        status_row.add(status_label);
        status_row.add(status_dot);

        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 3;
        gbc.weightx = 1.0; gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.WEST;
        panel.add(status_row, gbc);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.CENTER;

        // --- Row 1: Step-by-Step Guide ---
        JTextPane guidePane = new JTextPane();
        guidePane.setContentType("text/html");
        guidePane.setEditable(false);
        guidePane.setBackground(UIManager.getColor("Panel.background"));
        guidePane.setText(
            "<html><body style='font-family: SansSerif; font-size: 11px; padding: 5px;'>" +
            "<h3>Frida Setup Guide - Choose Your Approach</h3>" +
            "<hr>" +
            "<h4>Approach A: Frida Gadget (No Root)</h4>" +
            "<ol>" +
            "<li>Download <b>frida-gadget-&lt;arch&gt;.so</b> from GitHub releases</li>" +
            "<li>Extract the .so and inject into the APK's lib/<i>arch</i>/ directory</li>" +
            "<li>Add <code>&lt;meta-data android:name=\"frida:gadget\" android:value=\"true\"/&gt;</code> to AndroidManifest.xml</li>" +
            "<li>Rebuild and sign the APK. Install on device</li>" +
            "<li>Run the app - Frida Gadget loads automatically</li>" +
            "</ol>" +
            "<h4>Approach B: Frida Server (Root Required)</h4>" +
            "<ol>" +
            "<li>Download <b>frida-server-&lt;version&gt;-android-&lt;arch&gt;.xz</b> from GitHub releases</li>" +
            "<li>Extract: <code>xz -d frida-server-*.xz</code></li>" +
            "<li>Push to device: <code>adb push frida-server-* /data/local/tmp/frida-server</code></li>" +
            "<li>Make executable: <code>adb shell chmod 755 /data/local/tmp/frida-server</code></li>" +
            "<li>Run: <code>adb shell su -c '/data/local/tmp/frida-server &'</code></li>" +
            "<li>Verify: <code>frida-ps -U</code> on your PC</li>" +
            "</ol>" +
            "<h4>Step 4: Connect Frida</h4>" +
            "<ol>" +
            "<li>Enter the target package name (e.g., com.example.app) in the field below</li>" +
            "<li>Select connection mode (USB, Remote Host, or Device ID)</li>" +
            "<li>Click 'Scan PID' to verify the app process is running</li>" +
            "<li>Choose Spawn (restart app) or Attach (existing process)</li>" +
            "<li>Load or paste your Frida script (JavaScript)</li>" +
            "<li>Click 'Execute Script' to inject</li>" +
            "</ol>" +
            "</body></html>"
        );
        guidePane.setPreferredSize(new Dimension(550, 200));
        JScrollPane guideScroll = new JScrollPane(guidePane);

        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 3;
        gbc.weighty = 0.3; gbc.fill = GridBagConstraints.BOTH;
        panel.add(guideScroll, gbc);
        gbc.weighty = 0; gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- Row 2: Scripts Directory + Dropdown ---
        JPanel scriptsDirPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JLabel scriptsDirLabel = new JLabel("Scripts Dir:");
        scriptsDirLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        scriptsDirPanel.add(scriptsDirLabel);

        JTextField scriptsDirField = new JTextField(20);
        scriptsDirField.setToolTipText("Select directory containing .js or .txt scripts");
        scriptsDirPanel.add(scriptsDirField);

        JButton browseScriptsDirBtn = new JButton("Browse");
        styleBtn(browseScriptsDirBtn);
        scriptsDirPanel.add(browseScriptsDirBtn);

        JComboBox<String> scriptDropdown = new JComboBox<>();
        scriptDropdown.setPreferredSize(new Dimension(200, 30));
        scriptDropdown.setToolTipText("Available scripts in selected directory");
        scriptsDirPanel.add(scriptDropdown);

        JButton loadSelectedBtn = new JButton("Load");
        styleBtn(loadSelectedBtn);
        scriptsDirPanel.add(loadSelectedBtn);

        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3;
        panel.add(scriptsDirPanel, gbc);

        // Browse scripts directory
        browseScriptsDirBtn.addActionListener(e -> {
            JFileChooser fc = genesys.memory.local_storage.chooser(scriptsDirField.getText(),
                    JFileChooser.DIRECTORIES_ONLY, "Select Frida scripts folder");
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                String dirPath = fc.getSelectedFile().getAbsolutePath();
                scriptsDirField.setText(dirPath);
                populateScriptDropdown(dirPath, scriptDropdown);
            }
        });

        scriptsDirField.addActionListener(e -> {
            String dir = scriptsDirField.getText().trim();
            if (!dir.isEmpty()) populateScriptDropdown(dir, scriptDropdown);
        });

        // --- Row 3: APK Path / Pkg ---
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 1; gbc.weightx = 0;
        panel.add(new JLabel("APK Path / Pkg:"), gbc);

        JTextField apk_input = new JTextField(28);
        apk_input.setToolTipText("Enter Package Name (com.example.app) or select an APK file.");
        gbc.gridx = 1; gbc.weightx = 1.0;
        panel.add(apk_input, gbc);

        JButton browse_apk_btn = new JButton("Select");
        styleBtn(browse_apk_btn);
        gbc.gridx = 2; gbc.weightx = 0;
        panel.add(browse_apk_btn, gbc);

        browse_apk_btn.addActionListener(e -> {
            JFileChooser fc = genesys.memory.local_storage.chooser(apk_input.getText(),
                    JFileChooser.FILES_ONLY, "Select APK / JS / Text");
            fc.setFileFilter(new FileNameExtensionFilter("APK / JS / Text", "apk", "js", "txt"));
            int res = fc.showOpenDialog(panel);
            if (res == JFileChooser.APPROVE_OPTION) {
                apk_input.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });

        // --- Row 4: Process & Device Controls ---
        JPanel process_row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));

        JComboBox<String> device_selector = new JComboBox<>(new String[] {
                "USB Device  (-U)",
                "Remote Host (-H)",
                "Device ID   (-D)"
        });
        device_selector.setToolTipText("Select connection mode: USB, IP:Port, or Specific Device ID.");

        JTextField device_input = new JTextField(10);
        device_input.setEnabled(false);
        device_input.setToolTipText("No input required for USB device.");

        device_selector.addActionListener(e -> {
            String selected = (String) device_selector.getSelectedItem();
            if (selected.contains("USB")) {
                device_input.setEnabled(false);
                device_input.setText("");
                device_input.setToolTipText("No input required for USB device.");
            } else if (selected.contains("Remote")) {
                device_input.setEnabled(true);
                device_input.setToolTipText("Enter HOST:PORT (e.g., 192.168.1.10:27042)");
                device_input.setText("127.0.0.1:27042");
            } else if (selected.contains("ID")) {
                device_input.setEnabled(true);
                device_input.setToolTipText("Enter the device identifier string (e.g., 'emulator-5554').");
                device_input.setText("");
            }
        });

        JButton scan_pid_btn = new JButton("Scan PID");
        styleBtn(scan_pid_btn);

        pid_label = new JLabel(" PID : - ");
        pid_label.setFont(new Font("Monospaced", Font.BOLD, 12));
        pid_label.setForeground(app_theme.brand2());
        pid_label.setBorder(BorderFactory.createLineBorder(Color.LIGHT_GRAY));
        pid_label.setOpaque(true);
        pid_label.setBackground(app_theme.cardBg());

        JButton exit_frida_btn = app_theme.dangerButton("Exit");
        exit_frida_btn.setPreferredSize(new Dimension(80, 30));
        exit_frida_btn.setMargin(new Insets(2, 6, 2, 6));
        exit_frida_btn.setFocusPainted(false);
        exit_frida_btn.setFont(exit_frida_btn.getFont().deriveFont(Font.BOLD));

        process_row.add(device_selector);
        process_row.add(device_input);
        process_row.add(Box.createHorizontalStrut(15));
        process_row.add(scan_pid_btn);
        process_row.add(pid_label);
        process_row.add(Box.createHorizontalStrut(15));
        process_row.add(exit_frida_btn);

        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3;
        panel.add(process_row, gbc);

        java.util.function.Supplier<String> getMode = () -> {
            String full = (String) device_selector.getSelectedItem();
            return full.substring(full.indexOf("(") + 1, full.indexOf(")"));
        };

        // --- Row 5: Options Panel ---
        JPanel options_panel = new JPanel(new GridLayout(1, 2, 10, 0));
        options_panel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

        JPanel spawn_group = new JPanel(new BorderLayout());
        JCheckBox spawn_check = new JCheckBox("Spawn Process (-f)");
        spawn_check.setSelected(cacheManager.loadCheckbox("spawn_check", false));
        spawn_check.addItemListener(e -> cacheManager.saveCheckbox("spawn_check", spawn_check));
        spawn_check.setFont(spawn_check.getFont().deriveFont(Font.BOLD));

        JLabel spawn_desc = new JLabel("<html><body style='width: 300px; color: #555555; font-size: 9px;'>" +
                "Restarts the app from scratch. <b>Required</b> for early hooking (onCreate) " +
                "and bypassing startup checks (Root/SSL Pinning).</body></html>");
        spawn_group.add(spawn_check, BorderLayout.NORTH);
        spawn_group.add(spawn_desc, BorderLayout.CENTER);

        JPanel pause_group = new JPanel(new BorderLayout());
        JCheckBox no_pause_check = new JCheckBox("No Pause (--no-pause)");
        no_pause_check.setSelected(cacheManager.loadCheckbox("no_pause_check", true));
        no_pause_check.addItemListener(e -> cacheManager.saveCheckbox("no_pause_check", no_pause_check));
        no_pause_check.setFont(no_pause_check.getFont().deriveFont(Font.BOLD));

        JLabel pause_desc = new JLabel("<html><body style='width: 300px; color: #555555; font-size: 9px;'>" +
                "Resumes execution immediately after injection. " +
                "Uncheck only if you need to manually type commands before the app starts.</body></html>");
        pause_group.add(no_pause_check, BorderLayout.NORTH);
        pause_group.add(pause_desc, BorderLayout.CENTER);

        options_panel.add(spawn_group);
        options_panel.add(pause_group);
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3;
        panel.add(options_panel, gbc);

        // --- Row 6: Script Label ---
        gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 3;
        panel.add(new JLabel("Frida Script Source (Drag file or paste code):"), gbc);

        // --- Row 7: Script Area ---
        JTextArea script_area = new JTextArea(10, 72);
        script_area.setLineWrap(true);
        script_area.setWrapStyleWord(true);
        script_area.setToolTipText("Paste your JavaScript script here or drag a .js file onto the box.");

        JScrollPane script_scroll = new JScrollPane(script_area);
        script_scroll.getVerticalScrollBar().setUnitIncrement(16);

        script_area.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor) ||
                        support.isDataFlavorSupported(DataFlavor.stringFlavor);
            }
            @Override
            public boolean importData(TransferSupport support) {
                try {
                    if (support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        List<?> files = (List<?>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                        if (!files.isEmpty()) {
                            File file = (File) files.get(0);
                            byte[] content = Files.readAllBytes(file.toPath());
                            script_area.setText(new String(content, StandardCharsets.UTF_8));
                            appendToLog("Loaded script: " + file.getName() + "\n","info");
                            return true;
                        }
                    } else if (support.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                        script_area.append((String) support.getTransferable().getTransferData(DataFlavor.stringFlavor));
                        return true;
                    }
                } catch (Exception ex) { appendToLog("Drop Error: " + ex.getMessage() + "\n","info"); }
                return false;
            }
        });

        gbc.gridx = 0; gbc.gridy = 7; gbc.gridwidth = 3;
        gbc.weighty = 1.0; gbc.fill = GridBagConstraints.BOTH;
        panel.add(script_scroll, gbc);
        gbc.weighty = 0; gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- loadSelectedBtn action (must be after script_area) ---
        loadSelectedBtn.addActionListener(e -> {
            String selected = (String) scriptDropdown.getSelectedItem();
            String dir = scriptsDirField.getText().trim();
            if (selected == null || selected.isEmpty() || dir.isEmpty()) return;
            if (selected.equals("(no scripts found)")) return;
            File scriptFile = new File(dir, selected);
            if (scriptFile.isFile()) {
                try {
                    byte[] content = Files.readAllBytes(scriptFile.toPath());
                    script_area.setText(new String(content, StandardCharsets.UTF_8));
                    appendToLog("Loaded script: " + selected + "\n", "info");
                } catch (IOException ex) {
                    appendToLog("Error loading script: " + ex.getMessage(), "error");
                }
            }
        });

        // --- Row 8: Actions Row ---
        JPanel actions_row = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 0));
        JButton load_script_btn = new JButton("Load .js");
        styleBtn(load_script_btn);
        JButton clear_btn = new JButton("Clear");
        styleBtn(clear_btn);
        JButton execute_btn = new JButton("Execute Script");
        styleBtn(execute_btn);
        execute_btn.setFont(execute_btn.getFont().deriveFont(Font.BOLD));
        actions_row.add(load_script_btn);
        actions_row.add(clear_btn);
        actions_row.add(execute_btn);

        // Action Listeners
        scan_pid_btn.addActionListener(e -> {
            pid_label.setText(" Scanning... ");
            scan_pid_for_apk(
                    apk_input.getText().trim(),
                    no_pause_check.isSelected(),
                    getMode.get(),
                    device_input.getText().trim()
            );
        });

        exit_frida_btn.addActionListener(e -> {
            exit_frida();
            pid_label.setText(" PID : - ");
        });

        execute_btn.addActionListener(e ->
                execute_frida_script(
                        script_area.getText(),
                        no_pause_check.isSelected(),
                        spawn_check.isSelected(),
                        getMode.get(),
                        device_input.getText().trim()
                )
        );

        load_script_btn.addActionListener(e -> {
            JFileChooser fc = genesys.memory.local_storage.chooser(
                    scriptsDirField.getText(), JFileChooser.FILES_ONLY, "Select Frida script");
            fc.setFileFilter(new FileNameExtensionFilter("JavaScript Files", "js"));
            int res = fc.showOpenDialog(panel);
            if (res == JFileChooser.APPROVE_OPTION) {
                File file = fc.getSelectedFile();
                try {
                    byte[] content = Files.readAllBytes(file.toPath());
                    script_area.setText(new String(content, StandardCharsets.UTF_8));
                    appendToLog("Loaded script: " + file.getName() + "\n" ,"info");
                } catch (IOException ex) {
                    appendToLog("Error loading script: " + ex.getMessage(),"info");
                }
            }
        });

        clear_btn.addActionListener(e -> {
            script_area.setText("");
            appendToLog("Script area cleared.\n","info");
        });

        gbc.gridx = 0; gbc.gridy = 8; gbc.gridwidth = 3;
        panel.add(actions_row, gbc);

        return panel;
    }

    ///

    public static JPanel build_installer_panel() {
        // Create main panel with proper border
        JPanel mainPanel = new JPanel(new BorderLayout(10, 10));
        mainPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(5, 5, 5, 5),
                BorderFactory.createTitledBorder(
                        BorderFactory.createLineBorder(app_theme.separator()),
                        "ADB Batch Installer",
                        TitledBorder.LEFT,
                        TitledBorder.TOP,
                        new Font("Segoe UI", Font.BOLD, 12),
                        app_theme.muted()
                )
        ));

        // Content panel for all controls
        JPanel contentPanel = new JPanel(new GridBagLayout());
        contentPanel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(8, 8, 8, 8);

        // Title and description
        JLabel titleLabel = new JLabel("Batch APK Installation");
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        titleLabel.setForeground(app_theme.brand2());
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 3;
        contentPanel.add(titleLabel, gbc);

        JLabel descLabel = new JLabel("Install multiple APK files to connected Android device");
        descLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        descLabel.setForeground(Color.DARK_GRAY);
        gbc.gridy = 1; gbc.insets = new Insets(0, 8, 15, 8);
        contentPanel.add(descLabel, gbc);

        gbc.insets = new Insets(8, 8, 8, 8);

        // --- Directory Selection Section ---
        JPanel dirPanel = new JPanel(new BorderLayout(5, 0));
        dirPanel.setBorder(BorderFactory.createTitledBorder("APK Directory"));

        JTextField directoryField = new JTextField();
        directoryField.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        directoryField.setEditable(false);
        directoryField.setText("No directory selected");
        directoryField.setToolTipText("Directory containing APK files for batch installation");
        enable_drag_drop_file(directoryField, false);

        JButton selectDirBtn = new JButton("Browse...");
        styleBtn(selectDirBtn);
        selectDirBtn.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        selectDirBtn.setToolTipText("Select folder containing APK files");

        dirPanel.add(directoryField, BorderLayout.CENTER);
        dirPanel.add(selectDirBtn, BorderLayout.EAST);

        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3; gbc.weightx = 1.0;
        contentPanel.add(dirPanel, gbc);

        // --- Statistics Panel ---
        JPanel statsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 5));
        statsPanel.setBorder(BorderFactory.createTitledBorder("Statistics"));

        JLabel fileCountLabel = new JLabel("Files Found: 0");
        fileCountLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        fileCountLabel.setForeground(app_theme.muted());

        JLabel statusLabel = new JLabel("Status: Ready");
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        statusLabel.setForeground(app_theme.muted());

        statsPanel.add(fileCountLabel);
        statsPanel.add(statusLabel);

        gbc.gridy = 3; gbc.insets = new Insets(5, 8, 8, 8);
        contentPanel.add(statsPanel, gbc);

        // --- Progress Section ---
        JPanel progressPanel = new JPanel(new BorderLayout(5, 5));
        progressPanel.setBorder(BorderFactory.createTitledBorder("Installation Progress"));

        JProgressBar progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setValue(0);
        progressBar.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        progressBar.setForeground(app_theme.accent());
        progressBar.setString("0%");

        progressPanel.add(progressBar, BorderLayout.CENTER);

        gbc.gridy = 4; gbc.insets = new Insets(8, 8, 8, 8);
        contentPanel.add(progressPanel, gbc);

        // --- Control Buttons ---
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 0));
        buttonPanel.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));

        JButton installBtn = app_theme.primaryButton("Start Installation");
        installBtn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        installBtn.setEnabled(false);
        installBtn.setToolTipText("Start batch installation of APK files");

        JButton stopBtn = new JButton("Stop");
        styleBtn(stopBtn);
        stopBtn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        stopBtn.setEnabled(false);
        stopBtn.setToolTipText("Stop current installation process");

        buttonPanel.add(installBtn);
        buttonPanel.add(stopBtn);

        gbc.gridy = 5; gbc.anchor = GridBagConstraints.CENTER;
        contentPanel.add(buttonPanel, gbc);

        // --- Variables ---
        final File[] selectedDirectory = {null};
        // Use an array to work around the "effectively final" constraint for lambda
        final SwingWorker<Void, Integer>[] currentWorker = new SwingWorker[1];

        // --- Helper Methods ---
        Runnable updateFileCount = () -> {
            if (selectedDirectory[0] != null) {
                List<File> apkFiles = getApkFiles(selectedDirectory[0]);
                fileCountLabel.setText("Files Found: " + apkFiles.size());
                fileCountLabel.setForeground(apkFiles.isEmpty() ? app_theme.bad() : app_theme.good());
            } else {
                fileCountLabel.setText("Files Found: 0");
                fileCountLabel.setForeground(app_theme.muted());
            }
        };

        // --- Event Handlers ---

        // Directory selection
        selectDirBtn.addActionListener(e -> {
            File dir = selectDirectory("Select folder containing APK files");
            if (dir != null) {
                selectedDirectory[0] = dir;
                directoryField.setText(dir.getAbsolutePath());

                // Update file count
                List<File> apkFiles = getApkFiles(dir);
                updateFileCount.run();

                // Enable/disable install button based on APK files
                installBtn.setEnabled(!apkFiles.isEmpty());
                installBtn.setBackground(apkFiles.isEmpty() ? app_theme.muted() : app_theme.accent());

                statusLabel.setText(apkFiles.isEmpty() ? "Status: No APK files found" : "Status: Ready to install");
                statusLabel.setForeground(apkFiles.isEmpty() ? app_theme.bad() : app_theme.good());

                // Log the selection
                appendToLog("Selected APK directory: " + dir.getAbsolutePath(), "info");
                appendToLog("Found " + apkFiles.size() + " APK files", apkFiles.isEmpty() ? "warning" : "debug");
            }
        });

        // Start installation
        installBtn.addActionListener(e -> {
            if (selectedDirectory[0] == null) {
                JOptionPane.showMessageDialog(mainPanel,
                        "Please select a directory first.",
                        "No Directory Selected",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }

            File directory = selectedDirectory[0];
            List<File> apkFiles = getApkFiles(directory);

            if (apkFiles.isEmpty()) {
                JOptionPane.showMessageDialog(mainPanel,
                        "No .apk files found in the selected directory.",
                        "No APK Files",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }

            // Confirmation dialog
            int confirm = JOptionPane.showConfirmDialog(mainPanel,
                    "Install " + apkFiles.size() + " APK files to connected device?\n" +
                            "Directory: " + directory.getName(),
                    "Confirm Batch Installation",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);

            if (confirm != JOptionPane.YES_OPTION) {
                return;
            }

            // Disable controls
            installBtn.setEnabled(false);
            selectDirBtn.setEnabled(false);
            stopBtn.setEnabled(true);
            installBtn.setText("Installing...");
            installBtn.setBackground(app_theme.warn());

            statusLabel.setText("Status: Installing...");
            statusLabel.setForeground(app_theme.warn());

            progressBar.setValue(0);
            progressBar.setString("0%");

            appendToLog("Starting batch installation of " + apkFiles.size() + " APK files", "info");

            // Create and execute worker
            currentWorker[0] = new SwingWorker<Void, Integer>() {
                private int successCount = 0;
                private int failCount = 0;

                @Override
                protected Void doInBackground() throws Exception {
                    int totalFiles = apkFiles.size();

                    for (int i = 0; i < totalFiles; i++) {
                        File apk = apkFiles.get(i);

                        // Check if cancelled
                        if (isCancelled()) {
                            break;
                        }

                        // Update current file status
                        final String currentFile = apk.getName();
                        SwingUtilities.invokeLater(() -> {
                            statusLabel.setText("Installing: " + currentFile);
                            appendToLog("Installing: " + currentFile, "debug");
                        });

                        // Execute ADB install
                        int exitCode = executeAdbInstall(apk);

                        if (exitCode == 0) {
                            successCount++;
                            appendToLog("[OK] " + currentFile + " installed successfully", "result");
                        } else {
                            failCount++;
                            appendToLog("[FAIL] " + currentFile + " failed (Code: " + exitCode + ")", "error");
                        }

                        // Update progress
                        int progress = (int) (((i + 1.0) / totalFiles) * 100);
                        publish(progress);
                    }

                    return null;
                }

                @Override
                protected void process(List<Integer> chunks) {
                    if (!chunks.isEmpty()) {
                        int progress = chunks.get(chunks.size() - 1);
                        progressBar.setValue(progress);
                        progressBar.setString(progress + "%");
                    }
                }

                @Override
                protected void done() {
                    try {
                        if (!isCancelled()) {
                            get(); // Check for exceptions

                            // Final status
                            statusLabel.setText("Status: Installation completed");
                            statusLabel.setForeground(app_theme.good());

                            progressBar.setValue(100);
                            progressBar.setString("100%");

                            // Show summary
                            String summary = String.format(
                                    "Batch installation completed:\n" +
                                            "* Successful: %d\n" +
                                            "* Failed: %d\n" +
                                            "* Total: %d",
                                    successCount, failCount, successCount + failCount
                            );

                            JOptionPane.showMessageDialog(mainPanel,
                                    summary,
                                    "Installation Complete",
                                    JOptionPane.INFORMATION_MESSAGE);

                            appendToLog("Batch installation completed: " +
                                    successCount + " successful, " + failCount + " failed", "result");
                        } else {
                            statusLabel.setText("Status: Installation stopped");
                            statusLabel.setForeground(Color.RED);
                            appendToLog("Batch installation stopped by user", "warning");
                        }
                    } catch (ExecutionException ex) {
                        statusLabel.setText("Status: Installation failed");
                        statusLabel.setForeground(Color.RED);
                        appendToLog("Fatal error during installation: " +
                                ex.getCause().getMessage(), "error");
                        JOptionPane.showMessageDialog(mainPanel,
                                "Installation failed: " + ex.getCause().getMessage(),
                                "Error",
                                JOptionPane.ERROR_MESSAGE);
                    } catch (InterruptedException ex) {
                        statusLabel.setText("Status: Installation interrupted");
                        statusLabel.setForeground(Color.ORANGE);
                        appendToLog("Installation interrupted", "warning");
                    } finally {
                        // Reset UI
                        installBtn.setEnabled(true);
                        selectDirBtn.setEnabled(true);
                        stopBtn.setEnabled(false);
                        installBtn.setText("Start Installation");
                        installBtn.setBackground(app_theme.accent());
                        currentWorker[0] = null; // Clear the worker reference
                    }
                }
            };

            currentWorker[0].execute();
        });

        // Stop button
        stopBtn.addActionListener(e -> {
            if (currentWorker[0] != null && !currentWorker[0].isDone()) {
                int confirm = JOptionPane.showConfirmDialog(mainPanel,
                        "Stop the current installation process?",
                        "Confirm Stop",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE);

                if (confirm == JOptionPane.YES_OPTION) {
                    currentWorker[0].cancel(true);
                    stopBtn.setEnabled(false);
                }
            }
        });

        // Add content to main panel
        mainPanel.add(contentPanel, BorderLayout.CENTER);

        // Load last used directory from cache
        if (cacheManager != null) {
            String lastDir = cacheManager.read_from_cache("ADB_INSTALLER_LAST_DIR");
            if (lastDir != null && !lastDir.isEmpty()) {
                File dir = new File(lastDir);
                if (dir.exists() && dir.isDirectory()) {
                    selectedDirectory[0] = dir;
                    directoryField.setText(dir.getAbsolutePath());
                    updateFileCount.run();

                    List<File> apkFiles = getApkFiles(dir);
                    installBtn.setEnabled(!apkFiles.isEmpty());
                    installBtn.setBackground(apkFiles.isEmpty() ? app_theme.muted() : app_theme.accent());
                }
            }
        }

        // Save directory when changed
        directoryField.addPropertyChangeListener("text", evt -> {
            if (selectedDirectory[0] != null && cacheManager != null) {
                cacheManager.write_to_cache("ADB_INSTALLER_LAST_DIR", selectedDirectory[0].getAbsolutePath());
            }
        });

        return mainPanel;
    }

    ///

    private static JLabel createStatusDot(boolean available) {

        Color color = available ? Color.GREEN.darker() : Color.RED;

        Icon dotIcon = new Icon() {
            private final int SIZE = 10;
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                g.setColor(color);
                g.fillOval(x, y + (getIconHeight() - SIZE) / 2, SIZE, SIZE); // Center vertically
            }

            @Override
            public int getIconWidth() {
                return SIZE + 5; // Extra space
            }

            @Override
            public int getIconHeight() {
                return 16; // Standard line height
            }
        };

        JLabel label = new JLabel(dotIcon, SwingConstants.LEFT);
        return label;
    }
    private static JLabel make_section_label(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD));
        lbl.setBorder(BorderFactory.createEmptyBorder(8, 0, 4, 0));
        return lbl;
    }

    ///

    public static JLabel createStatusDot() {
        JLabel dot = new JLabel("\u2022"); // Unicode bullet
        dot.setFont(new Font("SansSerif", Font.BOLD, 24));
        dot.setForeground(Color.GRAY);
        dot.setOpaque(false);
        return dot;
    }

}

