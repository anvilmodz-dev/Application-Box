package genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.panels;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.avd_integrity_config;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.emulator_controller;
import spawner.main_frame;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static genesys.memory.local_storage.selectDirectory;
import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;
import static spawner.main_frame_helper.styleBtn;

/**
 * Constructs and manages the Emulator Workshop UI panel.
 * Enterprise-grade dark layout matching handle_avd_integrity_bypass styling.
 */
public class spawn_emulator_panel {

    // =========================================
    // Constants & Enterprise Palette
    // =========================================
    private static final String PANEL_TITLE = "Emulator Workshop";

    private static final String CACHE_SDK = "EMU_WS_SDK";
    private static final String CACHE_EMULATOR = "EMU_WS_EMULATOR";
    private static final String CACHE_AVD = "EMU_WS_AVD";
    private static final String CACHE_ARGS = "EMU_WS_ARGS";
    private static final String CACHE_REDUCE_RES = "EMU_WS_REDUCE_RES";
    private static final String CACHE_GPU = "EMU_WS_GPU";
    private static final String CACHE_NO_WINDOW = "EMU_WS_NO_WINDOW";
    private static final String CACHE_FAST_BOOT = "EMU_WS_FAST_BOOT";
    private static final String CACHE_LITE = "EMU_WS_LITE";
    private static final String CACHE_VULKAN = "EMU_WS_VULKAN";
    private static final String CACHE_BOOST = "EMU_WS_BOOST";
    private static final String CACHE_RAM = "EMU_WS_RAM";
    private static final String CACHE_CORES = "EMU_WS_CORES";

    private static final String RAM_DEFAULT = "Config value";
    private static final String[] RAM_OPTIONS = {
            RAM_DEFAULT, "1024 MB", "1536 MB", "2048 MB", "3072 MB", "4096 MB", "6144 MB", "8192 MB"
    };

    private static final String CORES_DEFAULT = "Config value";
    private static final String[] CORES_OPTIONS = {
            CORES_DEFAULT, "1", "2", "3", "4", "6", "8"
    };

    private static final String[] GPU_MODES = {
            "host", "auto", "swiftshader_indirect", "angle_indirect"
    };

    // UI Typography
    private static final Font UI_FONT = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font UI_FONT_BOLD = new Font("Segoe UI", Font.BOLD, 12);
    private static final Font CONSOLE_FONT = new Font("Consolas", Font.PLAIN, 12);

    // Modern Palette synchronized with handle_avd_integrity_bypass
    private static final Color ACCENT = new Color(0x7367F0);   // Vibrant Modern Purple
    private static final Color ACCENT2 = new Color(0x00CFE8);  // Vibrant Cyan
    private static final Color GOOD = new Color(0x28C76F);     // Material Success Green
    private static final Color WARN = new Color(0xFF9F43);     // Material Warning Amber
    private static final Color BAD = new Color(0xEA5455);      // Material Danger Red
    private static final Color DIM = new Color(0xA8B1C2);      // Subtle Gray Text
    private static final Color CARD_BG = new Color(30, 33, 44); // fallback base (theme-resolved via cardBg())
    private static final Color CONSOLE_FG = new Color(220, 225, 230);

    // =========================================
    // State & Controllers
    // =========================================
    private static avd_integrity_config cfg;
    private static emulator_controller controller;

    private static volatile boolean emuActionRunning = false;

    // =========================================
    // UI Components
    // =========================================
    private static JTextField sdkField;
    private static JTextField emulatorField;
    private static JComboBox<String> avdCombo;
    private static JTextField extraArgsField;

    private static JCheckBox reduceResCheck;
    private static JCheckBox noWindowCheck;
    private static JCheckBox fastBootCheck;
    private static JCheckBox liteModeCheck;
    private static JCheckBox vulkanCheck;
    private static JCheckBox boostPrioCheck;

    private static JComboBox<String> gpuCombo;
    private static JComboBox<String> ramCombo;
    private static JComboBox<String> coresCombo;

    private static JLabel launchPreviewLabel;
    private static JLabel specsLabel;

    private static JTextArea recommendedArea;

    private static JButton startBtn;
    private static JButton stopBtn;
    private static JButton restartBtn;
    private static JButton autoTuneBtn;

    /**
     * Builds and returns the main Emulator Workshop panel wrapped in a smooth scroll view.
     *
     * @return JPanel containing the fully assembled enterprise interface.
     */
    public static JPanel build_emulator_workshop_panel() {
        cfg = new avd_integrity_config(cacheManager);

        JPanel mainContent = new TrackWidthPanel(new GridBagLayout());
        mainContent.setOpaque(false);
        mainContent.setBorder(new EmptyBorder(12, 14, 12, 14));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 0, 6, 0);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;

        // 1. Header
        gbc.gridy = 0;
        mainContent.add(buildHeader(), gbc);

        // 2. Environment Setup
        gbc.gridy = 1;
        mainContent.add(buildEnvironmentSection(), gbc);

        // 3. Hardware Tuning
        gbc.gridy = 2;
        mainContent.add(buildSpecsSection(), gbc);

        // 4. Launch Options
        gbc.gridy = 3;
        mainContent.add(buildLaunchSection(), gbc);

        // 5. Emulator Controls
        gbc.gridy = 4;
        mainContent.add(buildControlsSection(), gbc);

        loadSavedFields();
        // Slow-PC gate: check hardware acceleration in the background at panel open.
        // Missing HAXM/WHPX is the #1 cause of "emulator is unusably slow".
        runAccelCheckSilent();

        // Outer Root Panel with ScrollPane for modern high-density layout support
        JPanel outerPanel = new JPanel(new BorderLayout());
        outerPanel.setOpaque(false);

        JScrollPane rootScroll = new JScrollPane(mainContent);
        rootScroll.setBorder(BorderFactory.createEmptyBorder());
        rootScroll.setOpaque(false);
        rootScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        rootScroll.getViewport().setOpaque(false);
        rootScroll.getVerticalScrollBar().setUnitIncrement(18);

        outerPanel.add(rootScroll, BorderLayout.CENTER);

        spawner.app_theme.RoundedCard frame = new spawner.app_theme.RoundedCard(16, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder());
        JLabel frameTitle = new JLabel("AVD Emulator Launcher");
        frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 17));
        frameTitle.setForeground(spawner.app_theme.text());
        frame.add(frameTitle, BorderLayout.NORTH);
        frame.add(outerPanel, BorderLayout.CENTER);
        return frame;
    }

    // =========================================
    // UI Panel Builders & Stylers
    // =========================================

    private static String cHex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static JPanel cardBg(String title) {
        spawner.app_theme.RoundedCard card = new spawner.app_theme.RoundedCard(14, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder());
        if (title != null) {
            JLabel t = new JLabel(title);
            t.setFont(t.getFont().deriveFont(Font.BOLD, 15f));
            t.setForeground(spawner.app_theme.text());
            card.add(t, BorderLayout.NORTH);
        }
        return card;
    }

    private static void styleTextArea(JTextArea area) {
        area.setEditable(false);
        area.setFont(CONSOLE_FONT);
        area.setBackground(logBg());
        area.setForeground(CONSOLE_FG);
        area.setBorder(BorderFactory.createEmptyBorder());
        area.putClientProperty(FlatClientProperties.STYLE, "margin: 10,12,10,12;");
    }

    private static void styleLogScroll(JScrollPane sc) {
        sc.setBorder(BorderFactory.createEmptyBorder());
        sc.setOpaque(false);
        sc.getViewport().setOpaque(false);
    }

    private static Color slideBg() {
        Color base = UIManager.getColor("Panel.background");
        return base == null ? new Color(24, 26, 36) : spawner.app_theme.blend(base, new Color(18, 20, 30), 0.25f);
    }

    private static Color logBg() {
        return spawner.app_theme.blend(spawner.app_theme.cardBg(), Color.BLACK, 0.15f);
    }

    // (cardBg()/uiText()/blend() moved to spawner.app_theme)

    private static class TrackWidthPanel extends JPanel implements Scrollable {
        TrackWidthPanel(LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 18;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 80;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static void styleInputComp(JComponent comp) {
        comp.setFont(UI_FONT);
        if (comp instanceof JComboBox) {
            comp.putClientProperty(FlatClientProperties.STYLE, "arc: 10;");
        } else {
            comp.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,12,6,12; focusWidth: 2;");
        }
    }

    private static void styleModernBtn(JButton btn, Color bg, Color fg, boolean bold) {
        styleBtn(btn);
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btn.setFont(bold ? UI_FONT_BOLD : UI_FONT);
        btn.setFocusPainted(false);
        if (bg != null) {
            Color fore = fg != null ? fg : Color.WHITE;
            btn.putClientProperty(FlatClientProperties.STYLE,
                    "arc: 12;" +
                            "margin: 8,24,8,24;" +
                            "focusWidth: 0;" +
                            "background: " + cHex(bg) + ";" +
                            "foreground: " + cHex(fore) + ";" +
                            "hoverBackground: " + cHex(spawner.app_theme.blend(bg, Color.WHITE, 0.15f)) + ";" +
                            "pressedBackground: " + cHex(spawner.app_theme.blend(bg, Color.BLACK, 0.15f)) + ";" +
                            "borderColor: " + cHex(bg) + ";" +
                            "borderWidth: 0");
        } else {
            btn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 4,16,4,16; focusWidth: 0;");
        }
    }

    private static JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(8, 4));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(0, 4, 8, 4));

        JLabel title = new JLabel("Stand-Alone AVD Spawner");
        title.setFont(new Font("Segoe UI", Font.BOLD, 20));
        title.setForeground(UIManager.getColor("Label.foreground"));

        JLabel hint = new JLabel("Target your Android SDK, configure AVD instances, and tune hardware allocations.");
        hint.setFont(UI_FONT);
        hint.setForeground(spawner.app_theme.muted());

        header.add(title, BorderLayout.NORTH);
        header.add(hint, BorderLayout.SOUTH);

        return header;
    }

    private static JPanel buildEnvironmentSection() {
        JPanel box = cardBg("1. Environment Initialization");

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6, 6, 6, 8);
        g.fill = GridBagConstraints.HORIZONTAL;

        sdkField = new JTextField(30);
        styleInputComp(sdkField);
        enablePathDrop(sdkField, v -> {
            cfg.setSdkPath(v);
            cacheManager.write_to_cache(CACHE_SDK, v);
            onSdkSet(v);
        });
        emulatorField = new JTextField(30);
        styleInputComp(emulatorField);
        enablePathDrop(emulatorField, v -> {
            cacheManager.write_to_cache(CACHE_EMULATOR, v);
            String derived = deriveSdkFromEmulator(v);
            if (!derived.equals(v)) {
                cfg.setSdkPath(derived);
                cacheManager.write_to_cache(CACHE_SDK, derived);
                controller = null;
            }
            persistFields();
        });
        avdCombo = new JComboBox<>();
        avdCombo.setEditable(true);
        styleInputComp(avdCombo);

        int row = 0;

        // SDK Row
        g.gridy = row++;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        g.weightx = 0;
        grid.add(new JLabel("SDK Root:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        g.weightx = 1.0;
        grid.add(sdkField, g);
        g.weightx = 0;
        g.gridx = 2;
        grid.add(browseDir("Select Android SDK root", sdkField, v -> {
            cfg.setSdkPath(v);
            onSdkSet(v);
        }), g);
        g.gridx = 3;

        JButton detectSdkBtn = new JButton("Auto-Detect");
        styleModernBtn(detectSdkBtn, ACCENT, Color.WHITE, false);
        detectSdkBtn.addActionListener(e -> {
            String sdk = avd_integrity_config.autoDetectSdk();
            if (sdk != null) {
                sdkField.setText(sdk);
                cfg.setSdkPath(sdk);
                onSdkSet(sdk);
                panelLog("SDK auto-detected: " + sdk, "result");
            } else {
                panelLog("SDK auto-detect failed - set it manually.", "error");
            }
        });
        grid.add(detectSdkBtn, g);

        // Emulator Row
        g.gridy = row++;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("Emulator Executable:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        g.weightx = 1.0;
        grid.add(emulatorField, g);
        g.weightx = 0;
        g.gridx = 2;
        grid.add(browseFile("Select emulator.exe", emulatorField, v -> {
            cfg.setSdkPath(deriveSdkFromEmulator(v));
            onSdkSet(cfg.sdkPath());
        }), g);

        // AVD Row
        g.gridy = row++;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("Target AVD:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        g.weightx = 1.0;
        grid.add(avdCombo, g);
        g.weightx = 0;
        g.gridx = 2;

        JButton refreshAvdBtn = new JButton("Refresh AVDs");
        styleModernBtn(refreshAvdBtn, null, null, false);
        refreshAvdBtn.addActionListener(e -> reloadAvdList());
        grid.add(refreshAvdBtn, g);

        box.add(grid, BorderLayout.CENTER);
        return box;
    }

    private static JPanel buildSpecsSection() {
        JPanel box = cardBg("2. Host Specifications & Auto-Tuning");

        specsLabel = new JLabel("<html><div style='padding:5px;'><i>Run a spec scan to evaluate machine capabilities.</i></div></html>");
        specsLabel.setFont(UI_FONT);
        specsLabel.setVerticalAlignment(JLabel.TOP);
        specsLabel.setPreferredSize(new Dimension(320, 100));

        recommendedArea = new JTextArea(5, 1);
        styleTextArea(recommendedArea);
        recommendedArea.setText("(Auto-tune configuration recommendations will appear here)");

        JScrollPane scrollPane = new JScrollPane(recommendedArea);
        styleLogScroll(scrollPane);

        JPanel center = new JPanel(new BorderLayout(15, 0));
        center.setOpaque(false);
        center.add(specsLabel, BorderLayout.WEST);
        center.add(scrollPane, BorderLayout.CENTER);

        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        south.setOpaque(false);

        JButton detectBtn = new JButton("Scan Host Specs");
        styleModernBtn(detectBtn, null, null, false);

        autoTuneBtn = new JButton("Auto-Tune Config.ini");
        styleModernBtn(autoTuneBtn, ACCENT, Color.WHITE, true);

        reduceResCheck = new JCheckBox("Enforce reduced resolution (720x1280) for performance");
        reduceResCheck.setFont(UI_FONT);
        reduceResCheck.setOpaque(false);

        south.add(detectBtn);
        south.add(autoTuneBtn);
        south.add(reduceResCheck);

        box.add(center, BorderLayout.CENTER);
        box.add(south, BorderLayout.SOUTH);

        detectBtn.addActionListener(e -> runDetectSpecs());
        autoTuneBtn.addActionListener(e -> runAutoTune());

        return box;
    }

    private static JPanel buildLaunchSection() {
        JPanel box = cardBg("3. Execution Parameters");

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6, 6, 6, 12);
        g.fill = GridBagConstraints.HORIZONTAL;

        gpuCombo = new JComboBox<>(GPU_MODES);
        styleInputComp(gpuCombo);
        extraArgsField = new JTextField(26);
        extraArgsField.setFont(CONSOLE_FONT);
        extraArgsField.putClientProperty(FlatClientProperties.STYLE, "arc: 8; focusWidth: 1;");

        noWindowCheck = new JCheckBox("Headless Mode (-no-window)");
        noWindowCheck.setFont(UI_FONT);
        noWindowCheck.setOpaque(false);

        fastBootCheck = new JCheckBox("Enable Quick-Boot Snapshot");
        fastBootCheck.setFont(UI_FONT);
        fastBootCheck.setOpaque(false);

        ramCombo = new JComboBox<>(RAM_OPTIONS);
        styleInputComp(ramCombo);
        coresCombo = new JComboBox<>(CORES_OPTIONS);
        styleInputComp(coresCombo);

        // Row 0
        g.gridy = 0;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("GPU Mode:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        g.weightx = 1.0;
        grid.add(gpuCombo, g);
        g.weightx = 0;
        g.gridx = 2;
        grid.add(noWindowCheck, g);

        // Row 1
        g.gridy = 1;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("Extra Arguments:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        g.gridwidth = 2;
        g.weightx = 1.0;
        grid.add(extraArgsField, g);
        g.gridwidth = 1;

        // Row 2
        g.gridy = 2;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("Boot Mode:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        g.gridwidth = 2;
        grid.add(fastBootCheck, g);
        g.gridwidth = 1;

        // Row 3
        g.gridy = 3;
        g.gridx = 0;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("Allocated RAM:"), g);
        g.gridx = 1;
        g.anchor = GridBagConstraints.WEST;
        grid.add(ramCombo, g);
        g.gridx = 2;
        g.anchor = GridBagConstraints.EAST;
        grid.add(new JLabel("CPU Cores:"), g);
        g.gridx = 3;
        g.anchor = GridBagConstraints.WEST;
        grid.add(coresCombo, g);

        liteModeCheck = new JCheckBox("Lite mode (cold boot, no snapshot)");
        liteModeCheck.setFont(UI_FONT);
        liteModeCheck.setOpaque(false);
        liteModeCheck.setToolTipText("Force a fresh cold boot every launch and disable snapshot load/save.");

        vulkanCheck = new JCheckBox("Vulkan offload (-feature Vulkan,GLDirectMem)");
        vulkanCheck.setFont(UI_FONT);
        vulkanCheck.setOpaque(false);
        vulkanCheck.setToolTipText("Let guest render via Vulkan on discrete GPU.");

        boostPrioCheck = new JCheckBox("Boost priority (High) after boot");
        boostPrioCheck.setFont(UI_FONT);
        boostPrioCheck.setOpaque(false);
        boostPrioCheck.setToolTipText("Raise qemu-system process priority to High.");

        // Row 4 - Performance options
        g.gridy = 4;
        g.gridx = 0;
        g.anchor = GridBagConstraints.WEST;
        grid.add(liteModeCheck, g);
        g.gridx = 1;
        grid.add(vulkanCheck, g);
        g.gridx = 2;
        grid.add(boostPrioCheck, g);

        launchPreviewLabel = new JLabel(" ");
        launchPreviewLabel.setFont(CONSOLE_FONT);
        launchPreviewLabel.setForeground(spawner.app_theme.muted());
        launchPreviewLabel.setBorder(BorderFactory.createEmptyBorder(10, 5, 0, 5));

        box.add(grid, BorderLayout.CENTER);
        box.add(launchPreviewLabel, BorderLayout.SOUTH);

        return box;
    }

    private static JPanel buildControlsSection() {
        JPanel box = cardBg("4. Lifecycle Controls");

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        row.setOpaque(false);

        startBtn = new JButton("START");
        styleModernBtn(startBtn, GOOD, Color.WHITE, true);

        stopBtn = new JButton("STOP");
        styleModernBtn(stopBtn, BAD, Color.WHITE, true);

        restartBtn = new JButton("RESTART");
        styleModernBtn(restartBtn, WARN, Color.WHITE, true);

        JButton detectBtn = new JButton("DETECT DEVICE");
        styleModernBtn(detectBtn, null, null, false);

        JButton accelBtn = new JButton("ACCEL CHECK");
        styleModernBtn(accelBtn, null, null, false);
        accelBtn.setToolTipText("Run 'emulator -accel-check' to confirm hardware acceleration.");

        JButton openAvdBtn = new JButton("Open AVD Folder");
        styleModernBtn(openAvdBtn, null, null, false);

        row.add(startBtn);
        row.add(stopBtn);
        row.add(restartBtn);
        row.add(new JLabel("   |   "));
        row.add(detectBtn);
        row.add(accelBtn);
        row.add(openAvdBtn);
        box.add(row, BorderLayout.CENTER);

        startBtn.addActionListener(e -> runEmulatorAction("start"));
        stopBtn.addActionListener(e -> runEmulatorAction("stop"));
        restartBtn.addActionListener(e -> runEmulatorAction("restart"));
        detectBtn.addActionListener(e -> runDeviceDetect());
        accelBtn.addActionListener(e -> runAccelCheck());
        openAvdBtn.addActionListener(e -> openAvdFolder());

        return box;
    }

    // =========================================
    // Host Spec Detection
    // =========================================

    private static class Specs {
        int cores;
        String cpuName = "unknown";
        long totalRam;
        long freeRam;
        String gpu = "unknown";
        long diskFree;
        String diskLabel = "unknown";
    }

    private static Specs detectHostSpecs() {
        Specs s = new Specs();
        s.cores = Runtime.getRuntime().availableProcessors();

        String pid = System.getenv("PROCESSOR_IDENTIFIER");
        if (pid != null && !pid.trim().isEmpty()) {
            s.cpuName = pid.trim();
        }

        s.totalRam = readMemory("getTotalMemorySize");
        s.freeRam = readMemory("getFreeMemorySize");
        s.gpu = detectGpu();

        File diskProbe = localDiskProbe();
        if (diskProbe != null) {
            s.diskFree = diskProbe.getUsableSpace();
            s.diskLabel = diskProbe.getAbsolutePath();
        }
        return s;
    }

    private static File localDiskProbe() {
        if (emulatorField.getText() != null && !emulatorField.getText().trim().isEmpty()) {
            File f = new File(emulatorField.getText().trim());
            if (f.getParentFile() != null && f.getParentFile().exists()) {
                return f.getParentFile();
            }
        }
        String home = System.getProperty("user.home");
        if (home != null && new File(home).exists()) {
            return new File(home);
        }
        return new File(".");
    }

    private static long readMemory(String method) {
        try {
            Class<?> c = Class.forName("com.sun.management.OperatingSystemMXBean");
            Object bean = ManagementFactory.getOperatingSystemMXBean();
            if (c.isInstance(bean)) {
                Object v = c.getMethod(method).invoke(bean);
                if (v instanceof Number) return ((Number) v).longValue();
            }
        } catch (Exception ignored) {
            // Ignored, fallback to 0
        }
        return 0;
    }

    private static String detectGpu() {
        String out = runCapture(List.of("wmic", "path", "win32_VideoController", "get", "name"), 20);
        if (out != null && !out.trim().isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (String line : out.split("\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.equalsIgnoreCase("Name")) continue;
                if (names.length() > 0) names.append(" | ");
                names.append(t);
            }
            if (names.length() > 0) return names.toString();
        }

        String pw = runCapture(List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-Command", "(Get-CimInstance Win32_VideoController).Name"), 30);
        if (pw != null && !pw.trim().isEmpty()) return pw.trim();

        return "unknown";
    }

    private static String runCapture(List<String> cmd, long timeoutSec) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder sb = new StringBuilder();

            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append("\n");
                }
            }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static void renderSpecs(Specs s) {
        StringBuilder html = new StringBuilder("<html><div style='font-family:Consolas, monospace; font-size:11px; padding:5px; line-height:1.4;'>");
        html.append("<b>CPU:</b>        ").append(esc(s.cores + " logical cores (" + s.cpuName + ")")).append("<br>");
        html.append("<b>RAM Total:</b>  ").append(esc(formatMb(s.totalRam))).append("<br>");
        html.append("<b>RAM Free:</b>   ").append(esc(formatMb(s.freeRam))).append("<br>");
        html.append("<b>GPU:</b>        ").append(esc(s.gpu)).append("<br>");
        html.append("<b>Disk Free:</b>  ").append(esc(formatBytes(s.diskFree))).append(" on ").append(esc(s.diskLabel));
        html.append("</div></html>");
        specsLabel.setText(html.toString());
    }

    private static String esc(String v) {
        if (v == null) return "";
        return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // =========================================
    // Auto Tune
    // =========================================

    private static Map<String, String> computeTune(Specs s) {
        Map<String, String> out = new LinkedHashMap<>();

        // Explicit Execution Parameters dropdown picks always win: auto-tune must
        // never overwrite a cores/RAM count the user set by hand. Null = the
        // "Config value" placeholder = no explicit pick = auto-compute.
        Integer pickedCores = selectedCores();
        int cores;
        if (pickedCores != null) cores = pickedCores;
        else if (s.cores >= 8) cores = 4;
        else if (s.cores >= 6) cores = 3;
        else if (s.cores >= 4) cores = 2;
        else cores = 1;
        out.put("hw.cpu.ncore", String.valueOf(cores));

        long totalGB = s.totalRam > 0 ? s.totalRam / (1024L * 1024L * 1024L) : 0;
        Integer pickedRam = selectedRamMb();
        int ramMB;

        if (pickedRam != null) ramMB = pickedRam;
        else if (totalGB >= 24) ramMB = 4096;
        else if (totalGB >= 12) ramMB = 3072;
        else if (totalGB >= 8) ramMB = 2048;
        else if (totalGB >= 4) ramMB = 1536;
        else ramMB = 1024;
        out.put("hw.ramSize", String.valueOf(ramMB));

        boolean weak = s.cores <= 4 || (totalGB > 0 && totalGB <= 8) || "unknown".equals(s.gpu);
        String gpuSel = gpuCombo.getSelectedItem() == null ? "auto" : gpuCombo.getSelectedItem().toString();
        boolean vulkanOn = vulkanCheck != null && vulkanCheck.isSelected();

        out.put("hw.gpu.enabled", "yes");
        // Keep config.ini consistent with the launch CLI: explicit Vulkan opt-in forces
        // host, otherwise a weak host always gets auto (never forced host).
        out.put("hw.gpu.mode", vulkanOn ? "host" : (weak ? "auto" : gpuSel));

        if (reduceResCheck.isSelected()) {
            out.put("hw.lcd.width", "720");
            out.put("hw.lcd.height", "1280");
            out.put("hw.lcd.density", "320");
        }

        out.put("hw.keyboard", "yes");
        out.put("hw.mainKeys", "no");

        // Slow-PC CPU savers: emulated cameras / audio / GPS each burn guest CPU
        // even when idle. Safe to disable for Play Store AVDs (Play still works).
        out.put("hw.audioInput", "no");
        out.put("hw.audioOutput", "no");
        out.put("hw.camera.back", "none");
        out.put("hw.camera.front", "none");
        out.put("hw.gps", "no");
        // Smaller Dalvik heap on small-RAM AVDs saves host RAM; keep 512 on large
        // AVDs so Play Store / GMS do not OOM.
        out.put("vm.heapSize", ramMB <= 1536 ? "256" : "512");

        return out;
    }

    private static void runDetectSpecs() {
        new Thread(() -> {
            long start = System.currentTimeMillis();
            panelLog("Executing host hardware telemetry scan...", "info");
            Specs s = detectHostSpecs();
            long elapsed = System.currentTimeMillis() - start;

            SwingUtilities.invokeLater(() -> {
                renderSpecs(s);
                Map<String, String> tune = computeTune(s);
                StringBuilder sb = new StringBuilder();
                for (Map.Entry<String, String> e : tune.entrySet()) {
                    sb.append(e.getKey()).append(" = ").append(e.getValue()).append("\n");
                }
                recommendedArea.setText(sb.toString());
                panelLog("Host telemetry generated in " + elapsed + "ms.", "result");
                panelLog("Optimization profile ready. Execute 'Auto-Tune' to apply.", "info");
                checkHeap();
            });
        }, "emu-ws-detect").start();
    }

    private static void runAutoTune() {
        String avdName = selectedAvd();
        if (avdName == null || avdName.trim().isEmpty()) {
            panelLog("Invalid execution: Select target AVD before tuning.", "warning");
            return;
        }

        File configFile = avdConfigFile(avdName.trim());
        if (configFile == null || !configFile.isFile()) {
            panelLog("Configuration fault: config.ini missing for AVD '" + avdName + "' (" + configFile + ").", "error");
            return;
        }

        new Thread(() -> {
            long start = System.currentTimeMillis();
            Specs s = detectHostSpecs();
            Map<String, String> tune = computeTune(s);

            try {
                File bak = new File(configFile.getParentFile(), "config.ini.pre_tune.bak");
                if (!bak.exists()) {
                    Files.copy(configFile.toPath(), bak.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                    panelLog("Configuration backup created: " + bak.getName(), "info");
                }

                List<String> changed = applyConfigChanges(configFile, tune);
                long elapsed = System.currentTimeMillis() - start;

                SwingUtilities.invokeLater(() -> {
                    for (String c : changed) panelLog("  " + c, "info");
                    panelLog("Optimization applied in " + elapsed + "ms. Cold boot required to hook new parameters.", "result");
                    checkHeap();
                });
            } catch (Exception ex) {
                panelLog("Auto-tune exception: " + ex.getMessage(), "error");
            }
        }, "emu-ws-tune").start();
    }

    private static List<String> applyConfigChanges(File configFile, Map<String, String> updates) throws Exception {
        List<String> lines = Files.readAllLines(configFile.toPath(), StandardCharsets.UTF_8);
        Map<String, String> current = new HashMap<>();

        for (String line : lines) {
            int idx = line.indexOf('=');
            if (idx > 0) current.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
        }

        List<String> out = new ArrayList<>();
        Set<String> applied = new HashSet<>();

        for (String line : lines) {
            int idx = line.indexOf('=');
            if (idx <= 0) {
                out.add(line);
                continue;
            }
            String key = line.substring(0, idx).trim();
            if (updates.containsKey(key)) {
                out.add(key + " = " + updates.get(key));
                applied.add(key);
            } else {
                out.add(line);
            }
        }

        for (Map.Entry<String, String> e : updates.entrySet()) {
            if (!applied.contains(e.getKey())) out.add(e.getKey() + " = " + e.getValue());
        }
        Files.write(configFile.toPath(), out, StandardCharsets.UTF_8);

        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String old = current.get(e.getKey());
            String v = e.getValue();
            if (old == null) {
                changed.add("INJECTED " + e.getKey() + " = " + v);
            } else if (!old.equals(v)) {
                changed.add("MUTATED  " + e.getKey() + ": " + old + " -> " + v);
            } else {
                changed.add("STABLE   " + e.getKey() + " = " + v);
            }
        }
        return changed;
    }

    // =========================================
    // Emulator Control
    // =========================================

    private static void runEmulatorAction(String action) {
        String avdName = selectedAvd();
        if (avdName == null || avdName.trim().isEmpty()) {
            panelLog("Invalid execution: Target AVD not defined.", "warning");
            return;
        }
        if (emuActionRunning) {
            panelLog("Process lock active: Wait for current lifecycle task to yield.", "warning");
            return;
        }

        persistFields();
        emuActionRunning = true;
        setControlButtonsEnabled(false);
        boolean lite = liteModeCheck != null && liteModeCheck.isSelected();
        boolean fastBoot = fastBootCheck.isSelected() && !lite;
        // Snapshot dropdown state on the EDT for the launch-config log below.
        final String uiCores = String.valueOf(coresCombo.getSelectedItem());
        final String uiRam = String.valueOf(ramCombo.getSelectedItem());
        final String uiGpu = String.valueOf(gpuCombo.getSelectedItem());

        new Thread(() -> {
            boolean ok;
            long start = System.currentTimeMillis();
            try {
                emulator_controller emu = controller();
                ok = switch (action) {
                    case "start" -> {
                        logEffectiveLaunchConfig(emu, avdName, fastBoot, uiCores, uiRam, uiGpu);
                        // 10-min boot timeout: slow HDD boots regularly exceed 5 min.
                        boolean booted = emu.launchEmulator(false, 600000, fastBoot);
                        if (booted && boostPrioCheck != null && boostPrioCheck.isSelected()) {
                            boostQemuPriority();
                        }
                        yield booted;
                    }
                    case "stop" -> {
                        emu.killEmulator();
                        yield true;
                    }
                    case "restart" -> {
                        logEffectiveLaunchConfig(emu, avdName, fastBoot, uiCores, uiRam, uiGpu);
                        yield emu.relaunchAndWaitBoot(600000, fastBoot);
                    }
                    default -> false;
                };
            } catch (Exception ex) {
                panelLog(action.toUpperCase() + " exception: " + ex.getMessage(), "error");
                ok = false;
            }

            final boolean fok = ok;
            final String act = action;
            long elapsed = System.currentTimeMillis() - start;

            SwingUtilities.invokeLater(() -> {
                panelLog(act.toUpperCase() + " sequence concluded: " + (fok ? "OK" : "FAULTED") + " [" + elapsed + "ms]", fok ? "result" : "error");
                emuActionRunning = false;
                setControlButtonsEnabled(true);
                checkHeap();
            });
        }, "emu-ws-control").start();
    }

    /**
     * Logs the exact configuration a START/RESTART is about to launch with, via
     * appendToLog (panelLog): boot mode, resolved CLI args from the persisted
     * Execution Parameters, and the config.ini ground truth. The full command
     * line itself is logged by emulator_controller.launchEmulator at
     * "important" level right after this block. Reads only cfg + files here
     * (no Swing) so it is safe to call from the worker thread.
     */
    private static void logEffectiveLaunchConfig(emulator_controller emu, String avd,
            boolean fastBoot, String uiCores, String uiRam, String uiGpu) {
        try {
            String args = cfg.extraArgs();
            if (args == null) args = "";
            String mode = emu.resolveBootMode(false, fastBoot);
            String modeNote = switch (mode) {
                case "cold" -> "COLD BOOT (no snapshot load/save)";
                case "coldSave" -> "FRESH BOOT (snapshot re-saved on exit)";
                default -> "QUICK BOOT (snapshot)";
            };
            panelLog("Launch config for '" + avd + "' [" + modeNote + "]", "important");
            panelLog("  UI dropdowns: cores=" + uiCores + " ram=" + uiRam + " gpu=" + uiGpu, "info");
            panelLog("  Effective args: " + (args.isEmpty() ? "(none)" : args), "info");
            File ini = avdConfigFile(avd.trim());
            if (ini != null && ini.isFile()) {
                Map<String, String> kv = new HashMap<>();
                for (String line : Files.readAllLines(ini.toPath(), StandardCharsets.UTF_8)) {
                    int idx = line.indexOf('=');
                    if (idx > 0) kv.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
                }
                panelLog("  config.ini: hw.cpu.ncore=" + kv.getOrDefault("hw.cpu.ncore", "?")
                        + " hw.ramSize=" + kv.getOrDefault("hw.ramSize", "?")
                        + " hw.gpu.mode=" + kv.getOrDefault("hw.gpu.mode", "?")
                        + " vm.heapSize=" + kv.getOrDefault("vm.heapSize", "?"), "info");
            } else {
                panelLog("  config.ini: not found (CLI args carry RAM/cores instead)", "warning");
            }
        } catch (Exception e) {
            panelLog("Launch config log failed: " + e.getMessage(), "warning");
        }
    }

    private static emulator_controller controller() {
        if (controller == null) {
            controller = new emulator_controller(cfg);
        }
        return controller;
    }

    private static void runDeviceDetect() {
        if (emuActionRunning) {
            panelLog("Process lock active: Wait for boot sequence to finish before scanning.", "warning");
            return;
        }
        new Thread(() -> {
            long start = System.currentTimeMillis();
            emulator_controller emu = controller();
            // One `adb devices` shared by both probes (slow-PC: fewer spawns).
            String serial = emu.deviceSerial();
            String ver = emu.androidVersion(serial);
            String root = emu.rootStatus(serial);
            long elapsed = System.currentTimeMillis() - start;

            SwingUtilities.invokeLater(() -> {
                panelLog("Android Core Version : " + ver, "info");
                panelLog("Root Access Status   : " + root, root.startsWith("ROOTED") ? "result" : "warning");
                panelLog("Query completed in " + elapsed + "ms.", "debug");
            });
        }, "emu-ws-detection").start();
    }

    private static void runAccelCheck() {
        new Thread(() -> {
            long start = System.currentTimeMillis();
            panelLog("Running 'emulator -accel-check'...", "info");
            try {
                String out = runCapture(List.of(controller().emulatorPath(), "-accel-check"), 30);
                if (out == null || out.trim().isEmpty()) {
                    panelLog("Accel check produced no output (is the emulator binary reachable?).", "warning");
                } else {
                    panelLog("Accel check [" + (System.currentTimeMillis() - start) + "ms]:", "result");
                    for (String line : out.trim().split("\n")) {
                        String t = line.trim();
                        if (!t.isEmpty()) panelLog("  " + t, "info");
                    }
                }
            } catch (Exception ex) {
                panelLog("Accel check failed: " + ex.getMessage(), "error");
            } finally {
                checkHeap();
            }
        }, "emu-ws-accel").start();
    }

    /**
     * Silent background accel check at panel open. Warns once if hardware
     * acceleration (HAXM / WHPX / AEHD) is missing - the top slow-PC killer.
     * Manual ACCEL CHECK button remains for on-demand re-runs.
     */
    private static void runAccelCheckSilent() {
        new Thread(() -> {
            try {
                String emuPath;
                try {
                    emuPath = controller().emulatorPath();
                } catch (Exception e) {
                    return;
                }
                String out = runCapture(List.of(emuPath, "-accel-check"), 30);
                if (out == null || out.trim().isEmpty()) return;
                String low = out.toLowerCase();
                boolean usable = low.contains("usable") && !low.contains("not usable");
                if (usable) {
                    panelLog("Hardware acceleration OK (HAXM/WHPX/AEHD usable).", "result");
                } else {
                    panelLog("ACCEL WARNING: no usable hardware acceleration detected - emulator will run "
                            + "in slow full-emulation mode. Enable VT-x in BIOS, turn on 'Windows Hypervisor Platform' "
                            + "(Windows Features), or install Intel HAXM / Android Emulator Hypervisor Driver via SDK Manager. "
                            + "Launch now forces '-accel on' so it fails fast instead of crawling.", "warning");
                    panelLog("  accel-check | " + out.trim().split("\n")[0].trim(), "info");
                }
            } catch (Exception ignored) {
            }
        }, "emu-ws-accel-silent").start();
    }

    private static void boostQemuPriority() {
        try {
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-Command", "(Get-Process qemu-system-x86_64 -ErrorAction SilentlyContinue) | ForEach-Object { $_.PriorityClass = 'High' }");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            if (!p.waitFor(20, TimeUnit.SECONDS)) p.destroyForcibly();
            panelLog("QEMU process priority boosted to High (less OS preemption = smoother guest).", "result");
        } catch (Exception e) {
            panelLog("Could not boost emulator priority: " + e.getMessage(), "warning");
        }
    }

    private static void openAvdFolder() {
        String avdName = selectedAvd();
        if (avdName == null || avdName.trim().isEmpty()) {
            panelLog("Invalid execution: Target AVD not defined.", "warning");
            return;
        }
        try {
            File dir = new File(avdHomeDir(), avdName.trim() + ".avd");
            if (!dir.isDirectory()) {
                panelLog("Directory lookup failed: " + dir, "warning");
                return;
            }
            java.awt.Desktop.getDesktop().open(dir);
        } catch (Exception e) {
            panelLog("IO exception opening directory: " + e.getMessage(), "error");
        }
    }

    private static void setControlButtonsEnabled(boolean enabled) {
        startBtn.setEnabled(enabled);
        stopBtn.setEnabled(enabled);
        restartBtn.setEnabled(enabled);
        autoTuneBtn.setEnabled(enabled);
    }

    // =========================================
    // AVD & Config Helpers
    // =========================================

    private static String selectedAvd() {
        Object sel = avdCombo.getSelectedItem();
        if (sel == null) return null;
        String t = sel.toString().trim();
        if (t.isEmpty() || "(none detected)".equals(t)) return null;
        return t;
    }

    private static void onSdkSet(String sdk) {
        if (sdk == null) return;
        controller = null;
        String emu = new File(sdk, "emulator/emulator.exe").getAbsolutePath();
        if (new File(emu).isFile()) {
            emulatorField.setText(emu);
            cfg.setSdkPath(sdk);
            reloadAvdList();
        }
    }

    private static String deriveSdkFromEmulator(String emuPath) {
        File emu = new File(emuPath);
        if (emu.isFile()) {
            File parent = emu.getParentFile();
            if (parent != null && "emulator".equalsIgnoreCase(parent.getName())) {
                File sdk = parent.getParentFile();
                if (sdk != null && sdk.isDirectory()) {
                    sdkField.setText(sdk.getAbsolutePath());
                    return sdk.getAbsolutePath();
                }
            }
        }
        return emuPath;
    }

    private static void reloadAvdList() {
        String current = selectedAvd();
        avdCombo.removeAllItems();
        List<String> avds = new ArrayList<>();

        try {
            emulator_controller emu = controller();
            avds = emu.listAvds();
        } catch (Exception e) {
            panelLog("AVD list query exception: " + e.getMessage(), "warning");
        }

        if (avds.isEmpty()) {
            File dir = avdHomeDir();
            if (dir.isDirectory()) {
                File[] entries = dir.listFiles();
                if (entries != null) {
                    for (File f : entries) {
                        if (f.isDirectory() && f.getName().endsWith(".avd")) {
                            avds.add(f.getName().substring(0, f.getName().length() - 4));
                        }
                    }
                }
            }
        }

        if (avds.isEmpty()) {
            avdCombo.addItem("(none detected)");
        } else {
            avds.sort(String.CASE_INSENSITIVE_ORDER);
            for (String a : avds) avdCombo.addItem(a);
            if (current != null && avds.contains(current)) {
                avdCombo.setSelectedItem(current);
            }
        }
    }

    private static File avdHomeDir() {
        String home = System.getenv("ANDROID_AVD_HOME");
        if (home != null && !home.trim().isEmpty()) return new File(home.trim());
        return new File(System.getProperty("user.home"), ".android/avd");
    }

    private static File avdConfigFile(String avdName) {
        return new File(new File(avdHomeDir(), avdName + ".avd"), "config.ini");
    }

    // =========================================
    // Persistence
    // =========================================

    private static void loadSavedFields() {
        String sdk = cacheManager.read_from_cache(CACHE_SDK);
        String emu = cacheManager.read_from_cache(CACHE_EMULATOR);
        String avd = cacheManager.read_from_cache(CACHE_AVD);
        String args = cacheManager.read_from_cache(CACHE_ARGS);
        String gpu = cacheManager.read_from_cache(CACHE_GPU);
        String noWin = cacheManager.read_from_cache(CACHE_NO_WINDOW);
        String redRes = cacheManager.read_from_cache(CACHE_REDUCE_RES);
        String fastBoot = cacheManager.read_from_cache(CACHE_FAST_BOOT);
        String lite = cacheManager.read_from_cache(CACHE_LITE);
        String vulkan = cacheManager.read_from_cache(CACHE_VULKAN);
        String boost = cacheManager.read_from_cache(CACHE_BOOST);
        String ram = cacheManager.read_from_cache(CACHE_RAM);
        String cores = cacheManager.read_from_cache(CACHE_CORES);

        sdkField.setText(sdk == null ? "" : sdk);
        emulatorField.setText(emu == null ? "" : emu);
        extraArgsField.setText(cleanExtraArgsLegacy(args));

        if (gpu != null) {
            for (String m : GPU_MODES) if (m.equals(gpu)) gpuCombo.setSelectedItem(m);
        } else {
            // Slow-PC safe default: auto lets the emulator pick host vs swiftshader.
            // "host" (index 0) black-screens or falls back with overhead on weak iGPUs.
            gpuCombo.setSelectedItem("auto");
        }
        if (ram != null) {
            for (String m : RAM_OPTIONS) if (m.equals(ram)) ramCombo.setSelectedItem(m);
        }
        if (cores != null) {
            for (String m : CORES_OPTIONS) if (m.equals(cores)) coresCombo.setSelectedItem(m);
        }

        noWindowCheck.setSelected(noWin != null && Boolean.parseBoolean(noWin));
        reduceResCheck.setSelected(redRes == null || Boolean.parseBoolean(redRes));
        // Slow-PC default: Quick-Boot ON (snapshot resume is ~10-20s vs minutes cold).
        // Cold boot stays available via Lite mode checkbox (mutually exclusive, see listeners below).
        liteModeCheck.setSelected(lite != null && Boolean.parseBoolean(lite));
        boolean fastDefault = fastBoot == null || Boolean.parseBoolean(fastBoot);
        if (liteModeCheck.isSelected()) fastDefault = false;
        fastBootCheck.setSelected(fastDefault);
        vulkanCheck.setSelected(vulkan != null && Boolean.parseBoolean(vulkan));
        boostPrioCheck.setSelected(boost != null && Boolean.parseBoolean(boost));

        cfg.setSdkPath(sdk == null ? "" : sdk);
        cfg.setAvdName(avd == null ? "" : avd);

        // Event Listeners
        persistOnFocus(sdkField, v -> {
            cfg.setSdkPath(v);
            cacheManager.write_to_cache(CACHE_SDK, v);
            onSdkSet(v);
        });

        persistOnFocus(emulatorField, v -> {
            cacheManager.write_to_cache(CACHE_EMULATOR, v);
            String derived = deriveSdkFromEmulator(v);
            if (!derived.equals(v)) {
                cfg.setSdkPath(derived);
                cacheManager.write_to_cache(CACHE_SDK, derived);
                controller = null;
            }
        });

        persistOnFocus(extraArgsField, v -> {
            cacheManager.write_to_cache(CACHE_ARGS, v);
            refreshLaunchPreview();
        });

        avdCombo.addActionListener(e -> {
            String v = selectedAvd();
            if (v != null) {
                cfg.setAvdName(v);
                cacheManager.write_to_cache(CACHE_AVD, v);
                refreshLaunchPreview();
                preselectTuningFromConfig();
            }
        });

        gpuCombo.addActionListener(e -> {
            Object sel = gpuCombo.getSelectedItem();
            if (sel != null) {
                cacheManager.write_to_cache(CACHE_GPU, sel.toString());
                persistFields();
            }
        });

        ramCombo.addActionListener(e -> {
            Object sel = ramCombo.getSelectedItem();
            if (sel != null) {
                cacheManager.write_to_cache(CACHE_RAM, sel.toString());
                Integer ramMb = selectedRamMb();
                if (ramMb != null && ramMb >= 4096) {
                    long hostGb = hostTotalRamGb();
                    if (hostGb > 0 && hostGb <= 12) {
                        panelLog("RAM GUARD: " + ramMb + " MB AVD RAM on a " + hostGb + " GB host can cause heavy paging.", "warning");
                    } else if (ramMb > 4096) {
                        panelLog("ALLOCATION WARNING: " + ramMb + " MB AVD RAM assigned.", "warning");
                    }
                }
                persistFields();
                applyLaunchTuning();
            }
        });

        coresCombo.addActionListener(e -> {
            Object sel = coresCombo.getSelectedItem();
            if (sel != null) {
                cacheManager.write_to_cache(CACHE_CORES, sel.toString());
                persistFields();
                applyLaunchTuning();
            }
        });

        noWindowCheck.addActionListener(e -> {
            cacheManager.write_to_cache(CACHE_NO_WINDOW, String.valueOf(noWindowCheck.isSelected()));
            persistFields();
        });

        fastBootCheck.addActionListener(e -> {
            if (fastBootCheck.isSelected() && liteModeCheck.isSelected()) {
                liteModeCheck.setSelected(false);
            }
            cacheManager.write_to_cache(CACHE_FAST_BOOT, String.valueOf(fastBootCheck.isSelected()));
            persistFields();
        });

        liteModeCheck.addActionListener(e -> {
            if (liteModeCheck.isSelected() && fastBootCheck.isSelected()) {
                fastBootCheck.setSelected(false);
            }
            cacheManager.write_to_cache(CACHE_LITE, String.valueOf(liteModeCheck.isSelected()));
            persistFields();
        });

        vulkanCheck.addActionListener(e -> {
            cacheManager.write_to_cache(CACHE_VULKAN, String.valueOf(vulkanCheck.isSelected()));
            if (vulkanCheck.isSelected() && isWeakHostForLaunch()) {
                panelLog("VULKAN GUARD: enabled on a weak host (<=4 cores or <=8GB RAM). "
                        + "Needs a discrete GPU - on iGPU-only machines this is SLOWER. Uncheck if you see black screen or lag.", "warning");
            }
            persistFields();
            refreshLaunchPreview();
        });

        boostPrioCheck.addActionListener(e -> {
            cacheManager.write_to_cache(CACHE_BOOST, String.valueOf(boostPrioCheck.isSelected()));
            persistFields();
        });

        reduceResCheck.addActionListener(e ->
                cacheManager.write_to_cache(CACHE_REDUCE_RES, String.valueOf(reduceResCheck.isSelected())));

        reloadAvdList();

        if (avd != null && !avd.isEmpty()) {
            for (int i = 0; i < avdCombo.getItemCount(); i++) {
                if (avd.equals(avdCombo.getItemAt(i))) {
                    avdCombo.setSelectedIndex(i);
                    break;
                }
            }
        }

        preselectTuningFromConfig();
        persistFields();
    }

    private static void persistFields() {
        if (cfg == null) return;
        String emu = emulatorField.getText().trim();

        if (!emu.isEmpty()) {
            String derived = deriveSdkFromEmulator(emu);
            if (!derived.equals(emu)) {
                cfg.setSdkPath(derived);
                sdkField.setText(derived);
            }
        }

        String sdk = sdkField.getText().trim();
        if (!sdk.isEmpty()) cfg.setSdkPath(sdk);

        cfg.setExtraArgs(buildLaunchArgs());
        String avd = selectedAvd();
        cfg.setAvdName(avd == null ? "" : avd);

        cacheManager.write_to_cache(CACHE_SDK, cfg.sdkPath() == null ? "" : cfg.sdkPath());
        cacheManager.write_to_cache(CACHE_EMULATOR, emu);
        cacheManager.write_to_cache(CACHE_ARGS, extraArgsField.getText().trim());

        refreshLaunchPreview();
    }

    private static void refreshLaunchPreview() {
        if (launchPreviewLabel == null) return;
        try {
            String args = buildLaunchArgs();
            emulator_controller emu = controller();
            List<String> cmd = emu.buildLaunchCommand(false, fastBootCheck.isSelected(), args);
            String mode = emu.resolveBootMode(false, fastBootCheck.isSelected());

            String note = switch (mode) {
                case "cold" -> " [COLD BOOT]";
                case "coldSave" -> " [FRESH BOOT - SNAPSHOT RE-SAVED]";
                default -> " [QUICK BOOT]";
            };

            launchPreviewLabel.setText("<html><font color='#A8B1C2'>Execution Command: </font><font color='#00CFE8'>"
                    + esc(String.join(" ", cmd)) + "</font><font color='#FF9F43'>" + esc(note) + "</font></html>");
        } catch (Exception e) {
            launchPreviewLabel.setText(" ");
        }
    }

    /**
     * Cheap weak-host check for the launch path (no slow GPU probe here).
     * Mirrors computeTune(): <=4 cores or <=8GB RAM = weak.
     */
    private static boolean isWeakHostForLaunch() {
        int cores = Runtime.getRuntime().availableProcessors();
        long hostGb = hostTotalRamGb();
        return cores <= 4 || (hostGb > 0 && hostGb <= 8);
    }

    private static String buildLaunchArgs() {
        StringBuilder sb = new StringBuilder();
        Object gpu = gpuCombo.getSelectedItem();
        boolean vulkan = vulkanCheck != null && vulkanCheck.isSelected();

        if (vulkan) {
            // Explicit opt-in: respect it (needs discrete GPU), guard warning is logged
            // in the checkbox listener + launch preview so weak hosts are not surprised.
            sb.append("-gpu host ");
            sb.append("-feature Vulkan,GLDirectMem ");
        } else if (gpu != null && !gpu.toString().trim().isEmpty()) {
            String g = gpu.toString().trim();
            // Consistency fix: never force "-gpu host" on a weak host; config.ini tune
            // writes auto there, so the CLI must match instead of overriding it.
            if ("host".equals(g) && isWeakHostForLaunch()) g = "auto";
            sb.append("-gpu ").append(g).append(" ");
        }

        Integer ram = selectedRamMb();
        if (ram != null) sb.append("-memory ").append(ram).append(" ");

        Integer cores = selectedCores();
        if (cores != null) sb.append("-cores ").append(cores).append(" ");

        if (noWindowCheck.isSelected()) sb.append("-no-window ");

        String extra = extraArgsField.getText().trim();
        if (!extra.isEmpty()) sb.append(extra);

        return sb.toString().trim();
    }

    /**
     * Migrates a legacy compiled args string (combos + extra text, previously persisted whole
     * into the cache) back into clean raw user text: managed flags are applied onto the
     * combos/checkboxes once (first occurrence wins) and every managed group is stripped from
     * the returned value so it no longer re-appends on the next build.
     */
    private static String cleanExtraArgsLegacy(String saved) {
        if (saved == null || saved.trim().isEmpty()) return "";
        String[] tokens = saved.trim().split("\\s+");
        List<String> kept = new ArrayList<>();
        boolean gpuSet = false;
        boolean featureSet = false;
        boolean memorySet = false;
        boolean coresSet = false;
        boolean noWinSet = false;

        for (int i = 0; i < tokens.length; i++) {
            String t = tokens[i];
            switch (t) {
                case "-gpu":
                    if (i + 1 < tokens.length) {
                        String val = tokens[i + 1];
                        if (!gpuSet) {
                            for (String m : GPU_MODES) {
                                if (m.equals(val)) {
                                    gpuCombo.setSelectedItem(m);
                                    break;
                                }
                            }
                            gpuSet = true;
                        }
                        i++;
                    }
                    break;
                case "-feature":
                    if (i + 1 < tokens.length) {
                        String val = tokens[i + 1];
                        if (!featureSet && "Vulkan,GLDirectMem".equals(val)) {
                            vulkanCheck.setSelected(true);
                            featureSet = true;
                        }
                        i++;
                    }
                    break;
                case "-memory":
                    if (i + 1 < tokens.length) {
                        String val = tokens[i + 1];
                        if (!memorySet) {
                            for (String m : RAM_OPTIONS) {
                                if (!RAM_DEFAULT.equals(m) && m.startsWith(val)) {
                                    ramCombo.setSelectedItem(m);
                                    break;
                                }
                            }
                            memorySet = true;
                        }
                        i++;
                    }
                    break;
                case "-cores":
                    if (i + 1 < tokens.length) {
                        String val = tokens[i + 1];
                        if (!coresSet) {
                            for (String m : CORES_OPTIONS) {
                                if (!CORES_DEFAULT.equals(m) && m.equals(val)) {
                                    coresCombo.setSelectedItem(m);
                                    break;
                                }
                            }
                            coresSet = true;
                        }
                        i++;
                    }
                    break;
                case "-no-window":
                    if (!noWinSet) {
                        noWindowCheck.setSelected(true);
                        noWinSet = true;
                    }
                    break;
                default:
                    kept.add(t);
            }
        }
        return String.join(" ", kept);
    }

    private static Integer selectedRamMb() {
        Object sel = ramCombo == null ? null : ramCombo.getSelectedItem();
        if (sel == null || RAM_DEFAULT.equals(sel)) return null;
        try {
            return Integer.parseInt(sel.toString().replace(" MB", "").trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static Integer selectedCores() {
        Object sel = coresCombo == null ? null : coresCombo.getSelectedItem();
        if (sel == null || CORES_DEFAULT.equals(sel)) return null;
        try {
            return Integer.parseInt(sel.toString().trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static long hostTotalRamGb() {
        try {
            com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            long bytes = os.getTotalMemorySize();
            return bytes > 0 ? bytes / (1024L * 1024L * 1024L) : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    private static void applyLaunchTuning() {
        String avd = selectedAvd();
        if (avd == null || avd.trim().isEmpty()) return;

        File configFile = avdConfigFile(avd.trim());
        Map<String, String> updates = new HashMap<>();

        Integer ram = selectedRamMb();
        if (ram != null) updates.put("hw.ramSize", String.valueOf(ram));

        Integer cores = selectedCores();
        if (cores != null) updates.put("hw.cpu.ncore", String.valueOf(cores));

        if (updates.isEmpty()) {
            return;
        }

        if (configFile == null || !configFile.isFile()) {
            panelLog("Config link faulted: RAM/Core parameters will be injected dynamically via runtime arguments.", "warning");
            return;
        }

        new Thread(() -> {
            try {
                List<String> changed = applyConfigChanges(configFile, updates);
                SwingUtilities.invokeLater(() -> {
                    for (String c : changed) panelLog("  " + c, "info");
                    panelLog("Target configuration updated successfully. Cold boot required to apply adjustments.", "result");
                });
            } catch (Exception ex) {
                panelLog("IO exception during configuration write: " + ex.getMessage(), "error");
            }
        }, "emu-ws-tuning").start();
    }

    private static void preselectTuningFromConfig() {
        String avd = selectedAvd();
        if (avd == null || avd.trim().isEmpty()) return;

        File f = avdConfigFile(avd.trim());
        if (f == null || !f.isFile()) return;

        Map<String, String> kv = new HashMap<>();
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                int idx = line.indexOf('=');
                if (idx > 0) kv.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
            }
        } catch (Exception ignored) {
            return;
        }

        String ramId = String.valueOf(kv.getOrDefault("hw.ramSize", "")).trim();
        if (!ramId.isEmpty() && RAM_DEFAULT.equals(ramCombo.getSelectedItem())) {
            for (String opt : RAM_OPTIONS) {
                if (!RAM_DEFAULT.equals(opt) && ramId.equals(opt.substring(0, opt.indexOf(" MB")))) {
                    ramCombo.setSelectedItem(opt);
                    break;
                }
            }
        }

        String coresId = String.valueOf(kv.getOrDefault("hw.cpu.ncore", "")).trim();
        if (!coresId.isEmpty() && CORES_DEFAULT.equals(coresCombo.getSelectedItem())) {
            for (String opt : CORES_OPTIONS) {
                if (!CORES_DEFAULT.equals(opt) && opt.equals(coresId)) {
                    coresCombo.setSelectedItem(opt);
                    break;
                }
            }
        }
    }

    // =========================================
    // Utilities
    // =========================================

    private static void persistOnFocus(JTextField field, Consumer<String> setter) {
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                setter.accept(field.getText().trim());
            }
        });
    }

    private static void enablePathDrop(JTextField field, Consumer<String> onDrop) {
        field.setToolTipText("Type, Browse, or drop a file/folder here");
        field.setDropTarget(new DropTarget(field, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent dtde) {
                try {
                    dtde.acceptDrop(DnDConstants.ACTION_COPY);
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) dtde.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (files != null && !files.isEmpty()) {
                        String path = files.get(0).getAbsolutePath();
                        field.setText(path);
                        if (onDrop != null) onDrop.accept(path);
                        dtde.dropComplete(true);
                        return;
                    }
                } catch (Exception ignored) {
                }
                dtde.dropComplete(false);
            }
        }));
    }

    private static JButton browseDir(String title, JTextField field, Consumer<String> setter) {
        JButton b = new JButton("Browse");
        styleModernBtn(b, null, null, false);
        b.addActionListener(e -> {
            File f = selectDirectory(main_frame.mainFrameInstance, title);
            if (f != null) {
                field.setText(f.getAbsolutePath());
                setter.accept(f.getAbsolutePath());
            }
        });
        return b;
    }

    private static JButton browseFile(String title, JTextField field, Consumer<String> setter) {
        JButton b = new JButton("Browse");
        styleModernBtn(b, null, null, false);
        b.addActionListener(e -> {
            JFileChooser fc = genesys.memory.local_storage.chooser(field.getText(),
                    JFileChooser.FILES_AND_DIRECTORIES, title);
            if (fc.showOpenDialog(main_frame.mainFrameInstance) == JFileChooser.APPROVE_OPTION) {
                String p = fc.getSelectedFile().getAbsolutePath();
                field.setText(p);
                setter.accept(p);
            }
        });
        return b;
    }

    private static void panelLog(String message, String mode) {
        appendToLog("Emulator Workshop: " + message, mode);
    }

    private static void checkHeap() {
        Runtime rt = Runtime.getRuntime();
        long used = rt.totalMemory() - rt.freeMemory();
        long max = rt.maxMemory();
        if (max > 0 && used > max * 0.9) {
            panelLog("CRITICAL RESOURCE WARNING: JVM heap utilization at " + (used * 100 / max) + "%.", "warning");
        }
    }

    private static String formatMb(long bytes) {
        if (bytes <= 0) return "Unknown";
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1) return String.format("%.1f GB", gb);
        return String.format("%.0f MB", bytes / (1024.0 * 1024.0));
    }

    private static String formatBytes(long bytes) {
        if (bytes <= 0) return "Unknown";
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1) return String.format("%.1f GB", gb);
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1) return String.format("%.0f MB", mb);
        return bytes + " B";
    }
}