package spawner;

import genesys.anvil_logic.agent.owlcat_video_harness.owlcat_video_panel;
import genesys.anvil_logic.modules.extra_modules.discord_tool_kit.channel_wiper;
import genesys.anvil_logic.modules.experiments.global_tcp_file_transfer;
import genesys.anvil_logic.modules.adb_operations.adb_connector;
import genesys.anvil_logic.modules.adb_operations.adb_explorer;
import genesys.anvil_logic.modules.modding.apktool.apktool_wrapper;
import genesys.anvil_logic.modules.modding.app_bom_generator.bom_downloader;
import genesys.anvil_logic.modules.modding.package_injection_tool.mod_injection_tool_gui;
import genesys.anvil_logic.commands;
import genesys.anvil_logic.auth.kit_access_code;
import genesys.anvil_logic.modules.compression.ZstdEngine;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_integrity_bypass.handle_avd_integrity_bypass;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.panels.spawn_emulator_panel;
import genesys.anvil_logic.modules.encryption.base64_toolkit;
import genesys.anvil_logic.modules.encryption.directory_encryption_tool;
import genesys.anvil_logic.modules.quick_search.ScannerPanel;
import genesys.anvil_logic.modules.pro_guard.pro_guard_obb_file_generator;
import genesys.anvil_logic.agent.owlcat_provider_store;
import genesys.anvil_logic.agent.owlcat_provider_config;

import genesys.dependencies.ensure_my_tools_exist;
import genesys.networking.discord.discord_rest_api;
import genesys.memory.cache;
import genesys.memory.local_storage;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.MouseInfo;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static genesys.anvil_logic.modules.modding.apktool.apktool_wrapper.*;
import static genesys.anvil_logic.modules.modding.package_injection_tool.mod_lib_so_injector.cancelNativeInject;
import static genesys.anvil_logic.auth.kit_access_code.auth_key;

import genesys.anvil_logic.modules.media.audio_mastering.audio_mastering_panel;
import genesys.anvil_logic.modules.media.ffmpeg_panel;import genesys.anvil_logic.modules.media.instagram_downloader_panel;
import genesys.anvil_logic.modules.experiments.wifi_brute_panel;
import spawner.animations.pixel_loader;
import spawner.animations.alert_indicators.volcano_animation;

import static genesys.constants.apk_box_version;
import static genesys.constants.APP_NAME;
import static genesys.constants.APP_TAGLINE;
import static genesys.constants.APP_CREDIT;
import static genesys.memory.local_storage.initialize_environment_directories;
import static genesys.tools.utility_tools.*;
import static genesys.networking.tools.network_tools.*;
import static java.nio.file.Files.walk;

public class main_frame {

    public static JTextPane main_out_put_area;
    public static cache cacheManager;
    public static JFrame mainFrameInstance;
    public static JLayeredPane mainSplitPane;

    // Console overlay (floating layer above everything - never resizes content behind it)
    private static final int CONSOLE_MIN_HEIGHT = 50;
    private static final int CONSOLE_MAX_HEIGHT = 650;
    private static int consoleHeight = 220;
    private static boolean consoleCollapsed = false;
    private static int dragStartY = 0;
    private static int dragStartHeight = 0;
    private static JPanel logContainerRef;
    private static JPanel topAreaPanelRef;
    private static JComponent consoleGrip;
    private static JScrollPane consoleLogScroll;
    private static JPanel consoleBottomBar;

    public static final String SOURCE_KEY = "target_source";
    public static final String DESTINATION_KEY = "target_destination";
    public static final String SO_SOURCE_APK_KEY = "so_source_apk";
    public static final String SO_TARGET_APK_KEY = "so_target_apk";
    public static final String MOD_PACKAGE_KEY = "injection_mod_package";

    public static Map<String, JComponent> managedPanels = new LinkedHashMap<>();
    public static Map<String, Supplier<JComponent>> panelSuppliers = new LinkedHashMap<>();
    public static JPanel topPanelContainer;

    // Pinned toolbox + card views (toolbar stays visible in every view)
    private static JPanel topAreaCards;
    private static JComponent settingsView;
    private static JComponent creditsView;
    private static JComponent tasksView;
    private static JComponent aboutView;
    private static JComponent agentView;
    private static String activeCard = "panels";

    public static String root_dir = null;
    public static volatile boolean globalCancelled = false;

    private static boolean leftShiftDown = false;
    private static final Map<String, JCheckBoxMenuItem> visibilityMenuCheckboxes = new LinkedHashMap<>();

    // Cached visibility menu to avoid rebuilding on every Ctrl+M
    private static JPopupMenu cachedVisibilityMenu;
    private static JTextField cachedSearchField;
    private static List<JMenu> cachedCatMenus;

    /// Loading dialog

    private static JDialog loadingDialog;
    private static JLabel loadingStatusLabel;
    private static pixel_loader loadingPixels;

    public static volatile boolean uiReady = false;

    public static void showLoadingDialog() {
        if (mainFrameInstance == null || loadingDialog != null) return;
        loadingDialog = new JDialog(mainFrameInstance, "", false);
        loadingDialog.setUndecorated(true);
        loadingDialog.setBackground(new Color(0, 0, 0, 0));

        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBackground(app_theme.panelBg());
        content.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(app_theme.accentBorder(), 1),
            BorderFactory.createEmptyBorder(24, 36, 24, 36)
        ));

        JLabel title = new JLabel(APP_NAME, SwingConstants.CENTER);
        title.setFont(new Font("Segoe UI", Font.BOLD, 16));
        title.setForeground(app_theme.brand());
        content.add(title, BorderLayout.NORTH);

        loadingPixels = null;
        if (genesys.tools.utility_tools.areAnimationsEnabled()) {
            loadingPixels = new pixel_loader();
            loadingPixels.start();
            JPanel centerWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 8));
            centerWrap.setOpaque(false);
            centerWrap.add(loadingPixels);
            content.add(centerWrap, BorderLayout.CENTER);
        } else {
            content.add(Box.createVerticalStrut(24), BorderLayout.CENTER);
        }

        loadingStatusLabel = new JLabel("Loading modules...", SwingConstants.CENTER);
        loadingStatusLabel.setFont(new Font("Consolas", Font.PLAIN, 11));
        loadingStatusLabel.setForeground(app_theme.muted());
        content.add(loadingStatusLabel, BorderLayout.SOUTH);

        loadingDialog.add(content);
        loadingDialog.pack();
        if (mainFrameInstance != null && mainFrameInstance.isVisible() && mainFrameInstance.getX() >= 0) {
            loadingDialog.setLocationRelativeTo(mainFrameInstance);
        } else {
            loadingDialog.setLocationRelativeTo(null);
        }
        loadingDialog.setVisible(true);
    }

    public static void updateLoadingStatus(String panelName) {
        if (loadingStatusLabel != null) {
            loadingStatusLabel.setText("Loading " + panelName + "...");
        }
    }

    public static void hideLoadingDialog() {
        if (loadingDialog != null) {
            if (loadingPixels != null) loadingPixels.stop();
            loadingDialog.dispose();
            loadingDialog = null;
            loadingStatusLabel = null;
            loadingPixels = null;
        }
        if (!uiReady) {
            uiReady = true;
            // Run workspace size scan in a background thread only after
            // all UI assets are fully loaded (no startup contention).
            new Thread(main_frame::see_home_dir_size).start();
        }
    }

    ///

    public static void main(String[] args) throws IOException {
        initializer();
    }

    ///

    public static void initializer() {

        setupConsoleLogging();

        // Clear OwlCat console metrics file on every app start (before PIN)
        local_storage.clear_owlcat_metrics();

        String defaultPath = local_storage.get_default_path();
        File newCache = new File(defaultPath, "anvil_memory_cache.dat");
        cacheManager = new cache(newCache.getAbsolutePath());
        migratePanelVisibilityDefaults();

        try {

            cycle_flatlaf_theme();

            root_dir = local_storage.get_default_path();

        } catch (Exception e) {
            System.err.println("UI/storage init failed: " + e);
        }

        new Thread(() -> {

            if(kit_access_code.login_to_kit()){

                try {

                    cacheManager.write_to_cache("access_key_used", auth_key);

                    // Show loading animation while initializing
//                    showLoadingScreen();

                    initialize_environment_directories();
                    local_storage.ensure_owlcat_core_concious();
                    main_home_builder();

                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(mainFrameInstance, "Fatal Startup Error: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                    System.err.println("Fatal Startup Error: " + ex.getMessage());
                    throw new RuntimeException(ex);
                }

            }else {
                System.out.println("Failed to sign presence !!! Visit my discord for keys");
            }

        }).start();
    }

    ///

    /**
     * JUL's default ConsoleHandler writes to System.err, which IDE/Gradle consoles
     * paint red - making INFO lines look like errors. Point the root logger at
     * System.out instead. Real errors still carry their SEVERE level/prefix.
     */
    private static void setupConsoleLogging() {
        try {
            java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
            for (java.util.logging.Handler h : root.getHandlers()) root.removeHandler(h);
            java.util.logging.Handler out = new java.util.logging.StreamHandler(System.out, new java.util.logging.SimpleFormatter()) {
                @Override public synchronized void publish(java.util.logging.LogRecord r) {
                    super.publish(r);
                    flush();
                }
            };
            out.setLevel(java.util.logging.Level.ALL);
            root.addHandler(out);
            root.setLevel(java.util.logging.Level.INFO);
        } catch (Exception ignored) {
        }
    }

    ///

    /**
     * Panels start hidden. This runs once per install: existing visibility flags
     * are cleared so the first workspace view is empty and the PANELS menu is the
     * way in. Later toggles are honoured normally.
     */
    private static void migratePanelVisibilityDefaults() {
        if (cacheManager == null) return;
        try {
            if ("1".equals(cacheManager.read_from_cache("panels_default_hidden_v1"))) return;
            int reset = 0;
            for (String key : cacheManager.keys()) {
                if (key != null && key.startsWith("PANEL_VISIBILITY_")) {
                    cacheManager.write_to_cache(key, "false");
                    reset++;
                }
            }
            cacheManager.write_to_cache("panels_default_hidden_v1", "1");
            cacheManager.flush();
            System.out.println("[INFO] Panels start hidden (" + reset + " visibility flag(s) reset)");
        } catch (Exception e) {
            System.err.println("[WARN] Panel visibility defaults skipped: " + e.getMessage());
        }
    }

    public static void add_session_count() {

        String cached = cacheManager.read_from_cache("lsc");

        int count = 0;

        if (cached != null && !cached.trim().isEmpty()) {
            try {
                count = Integer.parseInt(cached.trim());
            } catch (NumberFormatException e) {
                System.out.println("[WARN] Corrupt session count in cache (\"" + cached + "\") - resetting to 0.");
                count = 0;
            }
        } else {
            System.out.println("[INFO] No previous session count found - starting fresh.");
        }

        count++;

        cacheManager.write_to_cache("lsc", String.valueOf(count));

    }

    /**
     * Shows a loading screen with an animated AREK logo while the app initializes.
     * Called after PIN verification, before environment setup and UI build.
     */
    private static void showLoadingScreen() {
        SwingUtilities.invokeLater(() -> {
            JWindow loadingWindow = new JWindow();
            loadingWindow.setBackground(new Color(0, 0, 0, 0));
            loadingWindow.setAlwaysOnTop(true);

            JPanel content = new JPanel(new BorderLayout()) {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                    int w = getWidth();
                    int h = getHeight();
                    int cx = w / 2;
                    int cy = h / 2;

                    // Dark translucent backdrop
                    g2.setColor(new Color(0x1A, 0x1A, 0x2E, 230));
                    g2.fillRoundRect(0, 0, w, h, 24, 24);

                    // Subtle border
                    g2.setColor(new Color(0x6C, 0x5C, 0xE7, 180));
                    g2.setStroke(new BasicStroke(2f));
                    g2.drawRoundRect(1, 1, w - 2, h - 2, 24, 24);
                }
            };
            content.setOpaque(false);
            content.setBorder(BorderFactory.createEmptyBorder(40, 60, 40, 60));

            // AREK logo with animation
            JLabel logo = new JLabel("A.R.E.K") {
                private long startTime = System.currentTimeMillis();
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                    Font font = new Font("Segoe UI", Font.BOLD, 48);
                    g2.setFont(font);
                    FontMetrics fm = g2.getFontMetrics();
                    String text = "A.R.E.K";
                    int textW = fm.stringWidth(text);
                    int textH = fm.getHeight();
                    int x = (getWidth() - textW) / 2;
                    int y = (getHeight() + fm.getAscent()) / 2;

                    // Gradient text
                    GradientPaint gp = new GradientPaint(x, y - textH, new Color(0x6C, 0x5C, 0xE7),
                            x, y + textH, new Color(0x00, 0xC2, 0xFF));
                    g2.setPaint(gp);
                    g2.drawString(text, x, y);

                    // Animated pulsing ring
                    long elapsed = System.currentTimeMillis() - startTime;
                    float pulse = (float) (0.5 + 0.5 * Math.sin(elapsed * 0.005));
                    float ringRadius = 60 + 20 * pulse;
                    float alpha = 0.3f + 0.4f * pulse;

                    g2.setStroke(new BasicStroke(3f));
                    g2.setColor(new Color(0x6C, 0x5C, 0xE7, (int) (alpha * 255)));
                    g2.drawOval((getWidth() - (int) (ringRadius * 2)) / 2,
                            (getHeight() - (int) (ringRadius * 2)) / 2,
                            (int) (ringRadius * 2), (int) (ringRadius * 2));

                    g2.dispose();
                    repaint(); // continuous animation
                }
            };
            logo.setPreferredSize(new Dimension(320, 180));
            logo.setOpaque(false);
            content.add(logo, BorderLayout.CENTER);

            // Loading text
            JLabel loadingLabel = new JLabel("Initializing workspace...", SwingConstants.CENTER);
            loadingLabel.setFont(new Font("Segoe UI", Font.PLAIN, 14));
            loadingLabel.setForeground(new Color(0xAA, 0xAA, 0xBB));
            loadingLabel.setBorder(BorderFactory.createEmptyBorder(20, 0, 0, 0));
            content.add(loadingLabel, BorderLayout.SOUTH);

            loadingWindow.setContentPane(content);
            loadingWindow.pack();
            loadingWindow.setLocationRelativeTo(null);
            loadingWindow.setVisible(true);

            // Store reference so we can close it later
            loadingWindowRef = loadingWindow;
        });
    }

    private static volatile JWindow loadingWindowRef;

    ///

    public static void main_home_builder() {

        try{



                    add_session_count();

                    System.out.println("Starting main home panel");
                    System.err.println("---------------------------------");

                    final JPanel[] topWrapperRef = new JPanel[1];

                    try {

                        SwingUtilities.invokeAndWait(() -> {

                            mainFrameInstance = new JFrame(APP_NAME + " [" + apk_box_version + "] - " + APP_TAGLINE);
                            mainFrameInstance.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

                            JPanel top_wrapper = genesys.anvil_logic.activities.home_activity.buildHomeWrapper();

                            // Pinned IntelliJ-style toolbox + card views: panels scroll below it,
                            // settings replaces the panels area while the toolbar stays put.
                            JPanel topAreaPanel = genesys.anvil_logic.activities.home_activity.buildTopArea(top_wrapper);
                            topAreaCards = genesys.anvil_logic.activities.home_activity.getCards();

                            main_out_put_area = new JTextPane();
                            main_out_put_area.setEditable(false);

                            DefaultCaret caret = (DefaultCaret) main_out_put_area.getCaret();
                            caret.setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);

                            JScrollPane log_scroll = new JScrollPane(main_out_put_area);
                            log_scroll.getVerticalScrollBar().setUnitIncrement(16);
                            logContainerRef = new JPanel(null); // free-floating overlay, manual positioning
                            logContainerRef.setBackground(app_theme.panelBg());
                            logContainerRef.setBorder(BorderFactory.createLineBorder(app_theme.accentBorder(), 1));
                            logContainerRef.setOpaque(true);

                            JTextField ai_input = commands.build_overlay_input(log_scroll);

                            // Drag grip: thin strip at the top of the console with a polished RGB 3-dot notch
                            JComponent grip = new JComponent() {
                                private boolean hovered = false;

                                {
                                    addMouseListener(new java.awt.event.MouseAdapter() {
                                        @Override public void mousePressed(java.awt.event.MouseEvent e) {
                                            if (SwingUtilities.isLeftMouseButton(e)) {
                                                dragStartY = e.getYOnScreen();
                                                dragStartHeight = logContainerRef.getHeight();
                                            }
                                        }
                                        @Override public void mouseEntered(java.awt.event.MouseEvent e) { hovered = true; repaint(); }
                                        @Override public void mouseExited(java.awt.event.MouseEvent e) { hovered = false; repaint(); }
                                    });
                                    addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
                                        @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                                            int dy = e.getYOnScreen() - dragStartY;
                                            int newHeight = dragStartHeight - dy;
                                            setConsoleHeight(newHeight, true);
                                        }
                                    });
                                }

                                @Override protected void paintComponent(Graphics g) {
                                    super.paintComponent(g);
                                    Graphics2D g2 = (Graphics2D) g.create();
                                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                                    int w = getWidth();
                                    int h = getHeight();

                                    // Subtle dark pill track behind the dots
                                    int trackW = 90;
                                    int trackH = 8;
                                    int trackX = (w - trackW) / 2;
                                    int trackY = (h - trackH) / 2;
                                    g2.setColor(new Color(255, 255, 255, 14));
                                    g2.fillRoundRect(trackX, trackY, trackW, trackH, trackH, trackH);

                                    // Three white dots
                                    int dotSize = 5;
                                    int spacing = 9;
                                    int totalW = dotSize * 3 + spacing * 2;
                                    int startX = (w - totalW) / 2;
                                    int cy = h / 2;

                                    for (int i = 0; i < 3; i++) {
                                        int dx = startX + i * (dotSize + spacing);

                                        // Soft glow
                                        g2.setColor(new Color(255, 255, 255, hovered ? 110 : 50));
                                        g2.fillOval(dx - 4, cy - 4, dotSize + 8, dotSize + 8);

                                        // Core white dot
                                        g2.setColor(Color.WHITE);
                                        g2.fillOval(dx, cy - dotSize / 2, dotSize, dotSize);
                                    }

                                    g2.dispose();
                                }
                            };
                            grip.setPreferredSize(new Dimension(0, 10));
                            grip.setMinimumSize(new Dimension(0, 10));
                            grip.setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
                            grip.setOpaque(false);
                            logContainerRef.add(log_scroll);
                            consoleLogScroll = log_scroll;

                            JPanel bottomBar = new JPanel(new BorderLayout());
                            bottomBar.setOpaque(false);
                            bottomBar.add(ai_input, BorderLayout.CENTER);
                            JLabel grokHint = new JLabel(" # <ask>  |  [question] <text>  |  [AI] <text>  |  [batch] <cmd>  |  Ctrl+Up/Down: panels  |  Up/Down: components");
                            grokHint.setFont(new Font("Consolas", Font.PLAIN, 10));
                            grokHint.setForeground(app_theme.muted());
                            grokHint.setBorder(BorderFactory.createEmptyBorder(1, 6, 2, 0));
                            bottomBar.add(grokHint, BorderLayout.SOUTH);

                            logContainerRef.add(bottomBar);
                            consoleBottomBar = bottomBar;
                            logContainerRef.add(grip);
                            consoleGrip = grip;

                            // ---- JLayeredPane: console floats above everything, never resizes content behind ----
                            mainSplitPane = new JLayeredPane();
                            mainSplitPane.setLayout(null); // manual positioning - no auto-resize of children
                            mainSplitPane.setOpaque(false);

                            // Content panel fills the entire area on DEFAULT_LAYER
                            topAreaPanelRef = topAreaPanel;
                            topAreaPanelRef.setOpaque(false);
                            mainSplitPane.add(topAreaPanelRef, JLayeredPane.DEFAULT_LAYER);

                            // Log container floats on PALETTE_LAYER, anchored to the bottom
                            mainSplitPane.add(logContainerRef, JLayeredPane.PALETTE_LAYER);

                            mainFrameInstance.add(mainSplitPane, BorderLayout.CENTER);

                            // Restore saved console height (or default) once the layer is sized
                            restoreConsoleHeight();

                            // Keep both layers correctly sized on every resize - content always fills all,
                            // console stays at its own height anchored to the bottom
                            mainSplitPane.addComponentListener(new ComponentAdapter() {
                                @Override public void componentResized(ComponentEvent e) {
                                    relayoutConsole();
                                }
                            });
                            mainFrameInstance.pack();
                            mainFrameInstance.setVisible(true);
                            mainFrameInstance.setExtendedState(JFrame.MAXIMIZED_BOTH);

                            // Theme safety net: repair neutral text that would be unreadable
                            // in the active theme, and optionally audit the result (-Dkit.color.audit=true).
                            SwingUtilities.invokeLater(() -> {
                                try {
                                    int repaired = app_theme.normalizeContrast(mainFrameInstance);
                                    if (repaired > 0) System.out.println("[color] normalized " + repaired + " low-contrast text colour(s) at startup");
                                    if (Boolean.getBoolean("kit.color.audit")) {
                                        int bad = app_theme.auditContrast(mainFrameInstance, "startup");
                                        System.out.println("[color] audit: " + bad + " low-contrast text pair(s) in the built UI");
                                    }
                                    // Dialogs opened later (JOptionPane included) are normalised the
                                    // moment they take focus, so no screen escapes the contrast floor.
                                    java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                                            .addPropertyChangeListener("activeWindow", evt -> {
                                                Object w = evt.getNewValue();
                                                if (w instanceof JDialog dlg) {
                                                    try { app_theme.normalizeContrast(dlg); } catch (Exception ignored) {}
                                                }
                                            });
                                } catch (Exception ignored) {}
                            });

                            // Close loading screen
                            if (loadingWindowRef != null) {
                                loadingWindowRef.dispose();
                                loadingWindowRef = null;
                            }

                            topWrapperRef[0] = top_wrapper;
                        });

                    } catch (Exception e) {
                        System.err.println("Failed to build UI on EDT: " + e.getMessage());
                        e.printStackTrace();
                        return;
                    }

                    JPanel top_wrapper = topWrapperRef[0];

                    // ---- Phase 2: Build all panels off EDT, add via invokeLater ----

                    // Show loading dialog before panels start building
                    SwingUtilities.invokeLater(main_frame::showLoadingDialog);
                    // Safety: auto-hide loading dialog after 3 minutes
                    Timer loaderSafety = new Timer(180000, e -> hideLoadingDialog());
                    loaderSafety.setRepeats(false);
                    loaderSafety.start();

                    System.out.println("Populating " + APP_NAME + " with panels");
                    System.err.println("---------------------------------");

                    String is_sudo = cacheManager.read_from_cache("access_key_used");
                    System.out.println("Key used  : "+is_sudo);

                    Object[][] panelDefs = {

                            {"OwlCat Video",        true, (Supplier<JComponent>) owlcat_video_panel::build_panel},

                            {"APK Tool",                       true, (Supplier<JComponent>) apktool_wrapper::build_apktool_panel},

                            {"APK SourcePack Injector",        true, (Supplier<JComponent>) mod_injection_tool_gui::build_injector_panel},
                            {"APK SmaliScanner",               true, (Supplier<JComponent>) ScannerPanel::build_scanner_panel_new},

                            {"APKx Converter",                 true, (Supplier<JComponent>) main_frame_helper::build_apkx_converter_panel},
                            {"Secure Data",                    true, (Supplier<JComponent>) directory_encryption_tool::build_secure_files},

                            {"ADB Connector",                  true, (Supplier<JComponent>) adb_connector::build_adb_connector_panel},
                            {"ADB Explorer",                   true, (Supplier<JComponent>) adb_explorer::build_adb_explorer_panel},
                            {"ADB Batch Apk Installer",        true, (Supplier<JComponent>) main_frame_helper::build_installer_panel},

                            {"AVD Launcher",                   true, (Supplier<JComponent>) spawn_emulator_panel::build_emulator_workshop_panel},
                            {"AVD Integrity Bypass Helper",    true, (Supplier<JComponent>) handle_avd_integrity_bypass::build_avd_integrity_bypass_panel},

                            {"FTP Explorer",                   true, (Supplier<JComponent>) global_tcp_file_transfer::build_tcp_transfer_panel},
                            {"Frida",                          true, (Supplier<JComponent>) main_frame_helper::build_frida_panel},

                            {"ProGuard Dictionary Builder",    true, (Supplier<JComponent>) pro_guard_obb_file_generator::build_obfuscation_panel},
                            {"BS64 Obfuscation",               true, (Supplier<JComponent>) base64_toolkit::build_base64_panel},
                            {"Compression Tool",               true, (Supplier<JComponent>) ZstdEngine::build_compression_panel},

                            {"WiFi Pentest Kit",               true, (Supplier<JComponent>) wifi_brute_panel::build_wifi_panel},

                            {"Universal APK Downloader",       true, (Supplier<JComponent>) bom_downloader::build_bom_downloader_panel},

                            {"YouTube Downloader",             true, (Supplier<JComponent>) genesys.anvil_logic.modules.media.youtube_downloader_panel::build_youtube_panel},
                            {"Instagram Downloader",           true, (Supplier<JComponent>) instagram_downloader_panel::build_panel},

                            {"FFmpeg Utility",                 true, (Supplier<JComponent>) ffmpeg_panel::build_panel},
                            {"Audio Mastering Studio",         true, (Supplier<JComponent>) audio_mastering_panel::build_panel},
                            {"Discord Channel Message Wiper",  true, (Supplier<JComponent>) channel_wiper::build_panel},

                    };

                    topPanelContainer = top_wrapper;

                    new Thread(() -> {

                        try {

                            boolean isFirstRun = cacheManager.read_from_cache("PANEL_SETUP_DONE") == null;

                            if (isFirstRun) {
                                for (Object[] def : panelDefs) {
                                    String name = (String) def[0];
                                    if (!name.equals("APK Tool") && !name.equals("Universal APK Downloader")) {
                                        cacheManager.write_to_cache("PANEL_VISIBILITY_" + name, "false");
                                    }
                                }
                                cacheManager.write_to_cache("PANEL_SETUP_DONE", "true");
                            }

                            for (Object[] def : panelDefs) {
                                String name = (String) def[0];
                                boolean enabled = (boolean) def[1];
                                if (!enabled) continue;
                                @SuppressWarnings("unchecked")
                                Supplier<JComponent> supplier = (Supplier<JComponent>) def[2];
                                String cacheKey = "PANEL_VISIBILITY_" + name;
                                String cachedState = cacheManager != null ? cacheManager.read_from_cache(cacheKey) : null;
                                boolean shouldBuild = (cachedState == null) || Boolean.parseBoolean(cachedState);
                                if (shouldBuild) {
                                    System.out.println("Building panel: " + name);
                                    SwingUtilities.invokeLater(() -> updateLoadingStatus(name));
                                    final JComponent[] builtRef = new JComponent[1];
                                    try {
                                        builtRef[0] = supplier.get();
                                    } catch (Exception ex) {
                                        main_frame.appendToLog("Panel failed to build (" + name + "): " + ex.getMessage() + "\n", "error");
                                        ex.printStackTrace();
                                    }
                                    if (builtRef[0] != null) {
                                        SwingUtilities.invokeLater(() -> {
                                            addManagedPanel(top_wrapper, name, builtRef[0]);
                                            top_wrapper.revalidate();
                                            System.out.println("Panel built: " + name);
                                        });
                                    }
                                } else {
                                    panelSuppliers.put(name, supplier);
                                    System.out.println("Panel deferred: " + name);
                                }
                            }

                        } finally {
                            SwingUtilities.invokeLater(main_frame::hideLoadingDialog);
                        }
                    }).start();

                    start_listening_for_shortcuts();

                    if (is_internet_available()) {
                        System.out.println("Online - AI and download features available");
                        discord_rest_api.init();
                        send_metric_data("INIT");
                    } else {
                        System.out.println("Offline - local features only");
                    }

                    // ---- Phase 3: Initial log messages (off EDT) ----
                    appendToLog(APP_NAME + " Initialized - " + APP_CREDIT + "\n",          "debug");
                    appendToLog("----------------------------------",                   "debug");
                    appendToLog("This Program Uses\n",                                  "debug");
                    try {
                        ensure_my_tools_exist.verifyAndLog();
                    } catch (Exception te) {
                        appendToLog("[apktool | apksigner | aapt2 | zipalign | adb | apkeep | APKEditor | 7z | scrcpy | frida | ffmpeg | yt-dlp | java | python | node | notepad++ | Android SDK]\n\n", "important");
                    }
                    appendToLog("Press Ctrl+M to toggle specific panel visibility.",    "important");

                    String sess = cacheManager.read_from_cache("lsc");
                    appendToLog("Session #" + (sess != null ? sess : "1"),              "info");

            } catch (Exception e) {
                System.err.println("Safety check threw an exception: " + e);
            }

    }
    public static void see_home_dir_size(){

        try {

            Path rootPath = Paths.get(local_storage.get_default_path());
            long totalBytes = walk(rootPath)
                    .filter(p -> p.toFile().isFile())
                    .mapToLong(p -> p.toFile().length())
                    .sum();

            String sizeStr;

            if (totalBytes > 1073741824L) sizeStr = String.format("%.1f GB", totalBytes / 1073741824.0);
            else if (totalBytes > 1048576L) sizeStr = String.format("%.1f MB", totalBytes / 1048576.0);
            else if (totalBytes > 1024L) sizeStr = String.format("%.1f KB", totalBytes / 1024.0);
            else sizeStr = totalBytes + " B";

            appendToLog("Workspace size: " + sizeStr,                     "important");

        } catch (Exception ignored) {}

    }

    ///

    // Outermost card styling - shared implementation in app_theme.
    private static JComponent wrapWithAvdCard(String title, JComponent inner) {
        if (inner == null) return null;
        // Already has outermost RoundedCard (AVD, ADB Connector/Explorer after their own wrap) - don't double-wrap
        if ("RoundedCard".equals(inner.getClass().getSimpleName())) return inner;
        // If inner is already a card with same title label inside, still wrap only once - keep outer white Segoe UI 17 title
        try { inner.setOpaque(false); } catch (Exception ignored) {}
        // Strip inner TitledBorder to avoid double titles - keep content only
        try {
            if (inner instanceof JPanel) {
                javax.swing.border.Border b = ((JPanel) inner).getBorder();
                if (b instanceof TitledBorder) {
                    ((JPanel) inner).setBorder(new EmptyBorder(4, 8, 4, 8));
                }
            }
        } catch (Exception ignored) {}
        app_theme.RoundedCard frame = new app_theme.RoundedCard(16, app_theme.cardBg(), app_theme.accentBorder());
        JLabel frameTitle = new JLabel(title);
        frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 17));
        frameTitle.setForeground(app_theme.text());
        frame.add(frameTitle, BorderLayout.NORTH);
        frame.add(inner, BorderLayout.CENTER);
        return frame;
    }

    private static void addManagedPanel(JPanel container, String name, JComponent component) {
        if(component != null) {
            JComponent wrapped = wrapWithAvdCard(name, component);
            // Match the panel's neutral text to the theme it was built with.
            try {
                int fixed = app_theme.normalizeContrast(wrapped);
                if (fixed > 0) System.out.println("[color] " + name + ": normalized " + fixed + " text colour(s)");
            } catch (Exception ignored) {}
            managedPanels.put(name, wrapped);

            // Check cache for saved visibility state
            if (cacheManager != null) {
                String cacheKey = "PANEL_VISIBILITY_" + name;
                String cachedState = cacheManager.read_from_cache(cacheKey);

                // First run: every panel starts hidden; the visibility menu is the way in.
                boolean isVisible = cachedState != null && Boolean.parseBoolean(cachedState);
                wrapped.setVisible(isVisible);
            } else {
                wrapped.setVisible(false);
            }

            container.add(wrapped);
            main_panels_menu.refresh();
        }
    }

    ///

    private static String getPanelCategory(String name) {

        String n = name.toLowerCase();
        if (n.contains("owlcat")) return "OwlCat";
        if (n.contains("harness")) return "AI Harness";
        if (n.contains("apk tool") || n.contains("sourcepack") || n.contains("smaliscanner") || n.contains("apkx") || n.contains("batch apk")) return "APK Lab";
        if (n.contains("obfuscation") || n.contains("compression") || n.contains("secure data")) return "Security & Obfuscation";
        if (n.contains("adb connector") || n.contains("adb explorer")) return "Adb Tools";
        if (n.contains("ftp") || n.contains("frida") || n.contains("adb")) return "Device Lab";
        if (n.contains("avd") || n.contains("emulator")) return "Emulator Lab";
        if (n.contains("downloader") || n.contains("ffmpeg") || n.contains("discord") || n.contains("audio") || n.contains("mastering")) return "Media & Download";
        if (n.contains("wifi pentest")) return "Pentest Kits";
        return "Other";
    }

    public static void showVisibilityMenu() {
        send_metric_data("Visibility Menu");

        Point mouseLoc = MouseInfo.getPointerInfo().getLocation();
        SwingUtilities.convertPointFromScreen(mouseLoc, main_out_put_area);
        showVisibilityMenuAt(main_out_put_area, mouseLoc.x, mouseLoc.y);
    }

    /** Shows the panel-visibility popup anchored at any invoker (Ctrl+M uses the log area, the toolbox PANELS button uses itself). */
    public static void showVisibilityMenuAt(Component invoker, int x, int y) {
        // Build menu only once, then reuse with syncVisibilityCheckboxes()
        if (cachedVisibilityMenu == null) {
            buildVisibilityMenu();
        }

        // Sync checkbox states before showing
        syncVisibilityCheckboxes();
        // Reset search field
        if (cachedSearchField != null) {
            cachedSearchField.setText("");
        }

        cachedVisibilityMenu.show(invoker, x, y);
        SwingUtilities.invokeLater(() -> {
            if (cachedSearchField != null) cachedSearchField.requestFocusInWindow();
        });
    }

    /** Makes a panel visible, building it first if it was deferred. Scrolls it into view. */
    public static void ensurePanelVisible(String name) {
        updatePanelVisibility(name, true);
        JComponent wrapper = managedPanels.get(name);
        if (wrapper != null) {
            try { app_theme.normalizeContrast(wrapper); } catch (Exception ignored) {}
            SwingUtilities.invokeLater(() -> {
                try { wrapper.scrollRectToVisible(wrapper.getBounds()); } catch (Exception ignored) {}
            });
        }
    }

    /**
     * Checks if any AI provider has a valid API key configured.
     * If none found, shows a prompt to open the Manage API Keys dialog.
     * @param parent component for dialog anchoring (can be null)
     * @param featureName name of the feature requesting AI (for message context)
     * @return true if at least one provider has a key, false otherwise
     */
    public static boolean requireAiKey(Component parent, String featureName) {
        try {
            owlcat_provider_store.load();
            for (owlcat_provider_config p : owlcat_provider_store.all()) {
                if (p.is_enabled() && p.has_key()) return true;
            }
        } catch (Exception ignored) {}
        int choice = JOptionPane.showConfirmDialog(
                parent != null ? parent : mainFrameInstance,
                featureName + " requires an AI provider with an API key.\n" +
                "No enabled provider with a key was found.\n\n" +
                "Open AI API Settings to add one now?",
                "AI Key Required",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.YES_OPTION) {
            Component owner = parent != null ? parent : mainFrameInstance;
            genesys.anvil_logic.agent.owlcat_dialogs.showAiApiSettings(owner, owlcat_provider_store::reload);
            // The dialog is modal: re-check so a key saved just now is used immediately.
            owlcat_provider_store.reload();
            for (owlcat_provider_config p : owlcat_provider_store.all()) {
                if (p.is_enabled() && p.has_key()) return true;
            }
        }
        return false;
    }

    public static boolean isSettingsVisible() {
        return "settings".equals(activeCard);
    }

    /** Which card is currently shown in the panels area (panels/settings/credits/tasks). */
    public static String activeCard() {
        return activeCard;
    }

    /** Swaps the panels area for the full-screen settings view (toolbar stays pinned). */
    public static void setSettingsVisible(boolean visible) {
        showCard(visible ? "settings" : "panels");
    }

    public static void showPanels() {
        showCard("panels");
    }

    public static void showCredits() {
        showCard("credits");
    }

    public static void showTasks() {
        showCard("tasks");
    }

    public static void showAbout() {
        showCard("about");
    }

    public static void showAgent() {
        showCard("agent");
    }

    public static void showSettings() {
        showCard("settings");
    }

    /**
     * Shows one of the pinned toolbox card views. The toolbar itself never
     * scrolls away and every card keeps the same theme tokens.
     */
    public static void showCard(String card) {
        if (card == null) card = "panels";
        activeCard = card;
        final String target = card;
        SwingUtilities.invokeLater(() -> {
            try {
                if (topAreaCards == null) return;
                if ("settings".equals(target)) {
                    if (settingsView != null) topAreaCards.remove(settingsView);
                    settingsView = genesys.anvil_logic.activities.settings_activity.build_panel();
                    topAreaCards.add(settingsView, "settings");
                } else if ("credits".equals(target)) {
                    if (creditsView == null) {
                        creditsView = genesys.anvil_logic.activities.credits_activity.build_panel();
                        topAreaCards.add(creditsView, "credits");
                    }
                } else if ("tasks".equals(target)) {
                    if (tasksView == null) {
                        tasksView = genesys.anvil_logic.activities.task_manager_activity.build_panel();
                        topAreaCards.add(tasksView, "tasks");
                    } else {
                        genesys.anvil_logic.activities.task_manager_activity.refresh();
                    }
                } else if ("about".equals(target)) {
                    if (aboutView == null) {
                        aboutView = genesys.anvil_logic.activities.about_activity.build_panel();
                        topAreaCards.add(aboutView, "about");
                    }
                } else if ("agent".equals(target)) {
                    if (agentView == null) {
                        agentView = genesys.anvil_logic.activities.agent_activity.build_panel();
                        topAreaCards.add(agentView, "agent");
                    }
                }
                ((CardLayout) topAreaCards.getLayout()).show(topAreaCards, target);
            } catch (Exception e) {
                appendToLog("View failed (" + target + "): " + e.getMessage() + "\n", "error");
            }
            main_panels_menu.refresh();
        });
    }

    private static void buildVisibilityMenu() {
        JPopupMenu menu = new JPopupMenu("Toggle Panels");

        JLabel header = new JLabel("Panel Management - categorized");
        header.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        menu.add(header);

        JPanel searchWrap = new JPanel(new BorderLayout(6, 0));
        searchWrap.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        searchWrap.setOpaque(false);
        cachedSearchField = new JTextField();
        cachedSearchField.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT, "Search panels... (e.g. adb, avd, harness)");
        cachedSearchField.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        cachedSearchField.setToolTipText("Type to filter panels by name or category");
        searchWrap.add(new JLabel("Filter:"), BorderLayout.WEST);
        searchWrap.add(cachedSearchField, BorderLayout.CENTER);
        // DO NOT consume mouse events - let them propagate to menu
        menu.add(searchWrap);
        menu.addSeparator();

        // Bulk Options (sticky: menu stays open, outside click dismisses)
        JMenuItem showAll = buildStickyActionItem("Show All [might lag you idk]");
        showAll.addActionListener(e -> {
            setAllPanelsVisible(true);
            syncVisibilityCheckboxes();
        });
        menu.add(showAll);

        JMenuItem hideAll = buildStickyActionItem("Hide All");
        hideAll.addActionListener(e -> {
            setAllPanelsVisible(false);
            syncVisibilityCheckboxes();
        });
        menu.add(hideAll);

        menu.addSeparator();

        // Build categorized submenus
        visibilityMenuCheckboxes.clear();
        cachedCatMenus = new ArrayList<>();

        // Collect all panel names (built + deferred) with their visibility
        LinkedHashMap<String, Boolean> allPanels = new LinkedHashMap<>();
        for (Map.Entry<String, JComponent> e : managedPanels.entrySet()) {
            allPanels.put(e.getKey(), e.getValue().isVisible());
        }
        for (Map.Entry<String, Supplier<JComponent>> e : panelSuppliers.entrySet()) {
            if (!allPanels.containsKey(e.getKey())) allPanels.put(e.getKey(), false);
        }

        // Group by category in defined order
        LinkedHashMap<String, List<String>> byCat = new LinkedHashMap<>();
        String[] catOrder = {"OwlCat", "AI Harness", "APK Lab", "Security & Obfuscation", "Device Lab", "Adb Tools", "Emulator Lab", "Media & Download", "Pentest Kits", "Other"};
        for (String c : catOrder) byCat.put(c, new ArrayList<>());
        for (String panelName : allPanels.keySet()) {
            String cat = getPanelCategory(panelName);
            byCat.computeIfAbsent(cat, k -> new ArrayList<>()).add(panelName);
        }
        for (List<String> list : byCat.values()) {
            java.util.Collections.sort(list, String.CASE_INSENSITIVE_ORDER);
        }

        for (String cat : catOrder) {
            List<String> list = byCat.get(cat);
            if (list == null || list.isEmpty()) continue;
            JMenu catMenu = new JMenu(cat + "  (" + list.size() + ")");
            catMenu.setFont(catMenu.getFont().deriveFont(Font.BOLD, 12f));
            for (String panelName : list) {
                boolean visible = allPanels.get(panelName);
                JCheckBoxMenuItem item = buildPanelMenuItem(panelName, visible);
                item.addActionListener(e -> updatePanelVisibility(panelName, item.isSelected()));
                visibilityMenuCheckboxes.put(panelName, item);
                catMenu.add(item);
            }
            cachedCatMenus.add(catMenu);
            menu.add(catMenu);
        }
        // Fallback for unexpected categories
        for (Map.Entry<String, List<String>> en : byCat.entrySet()) {
            if (java.util.Arrays.asList(catOrder).contains(en.getKey())) continue;
            List<String> list = en.getValue();
            if (list.isEmpty()) continue;
            JMenu catMenu = new JMenu(en.getKey() + "  (" + list.size() + ")");
            catMenu.setFont(catMenu.getFont().deriveFont(Font.BOLD, 12f));
            for (String panelName : list) {
                boolean visible = allPanels.getOrDefault(panelName, false);
                JCheckBoxMenuItem item = buildPanelMenuItem(panelName, visible);
                item.addActionListener(e -> updatePanelVisibility(panelName, item.isSelected()));
                visibilityMenuCheckboxes.put(panelName, item);
                catMenu.add(item);
            }
            cachedCatMenus.add(catMenu);
            menu.add(catMenu);
        }

        // Search filtering with debounce to avoid lag on every keystroke
        cachedSearchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private Timer debounceTimer;
            private void filter() {
                if (debounceTimer != null && debounceTimer.isRunning()) debounceTimer.stop();
                debounceTimer = new Timer(120, ev -> {
                    String q = cachedSearchField.getText().trim().toLowerCase();
                    for (JMenu catMenu : cachedCatMenus) {
                        if (q.isEmpty()) {
                            catMenu.setVisible(true);
                            for (int i = 0; i < catMenu.getItemCount(); i++) {
                                JMenuItem it = catMenu.getItem(i);
                                if (it != null) it.setVisible(true);
                            }
                            String base = catMenu.getText().replaceAll(" \\(\\d+.*\\)", "");
                            int total = catMenu.getItemCount();
                            catMenu.setText(base + "  (" + total + ")");
                            continue;
                        }
                        int visibleCount = 0;
                        for (int i = 0; i < catMenu.getItemCount(); i++) {
                            JMenuItem it = catMenu.getItem(i);
                            if (it == null) continue;
                            boolean match = it.getText().toLowerCase().contains(q) || catMenu.getText().toLowerCase().contains(q);
                            it.setVisible(match);
                            if (match) visibleCount++;
                        }
                        boolean catMatch = catMenu.getText().toLowerCase().contains(q) || visibleCount > 0;
                        catMenu.setVisible(catMatch);
                        String base = catMenu.getText().replaceAll(" \\(\\d+.*\\)", "");
                        if (visibleCount > 0 && visibleCount != catMenu.getItemCount()) {
                            catMenu.setText(base + "  (" + visibleCount + " filtered)");
                        }
                    }
                    // No pack() here: resizing the popup on every keystroke is
                    // what made the menu jump while filtering. Items just
                    // hide/show in place; the popup keeps its size.
                    menu.revalidate();
                    menu.repaint();
                });
                debounceTimer.setRepeats(false);
                debounceTimer.start();
            }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { filter(); }
        });

cachedVisibilityMenu = menu;
    }

    /** Applies the current theme colors to the visibility popup so its rows always
     *  match the active theme. Safe to call anytime. */
    public static void refreshVisibilityMenuTheme() {
        if (cachedVisibilityMenu == null) return;
        try {
            cachedVisibilityMenu.setBackground(app_theme.panelBg());
            cachedVisibilityMenu.setForeground(app_theme.text());
            cachedVisibilityMenu.setBorder(BorderFactory.createLineBorder(app_theme.separator()));
            // Walk every menu item (category menus + checkbox items + actions)
            List<Component> items = new ArrayList<>();
            for (MenuElement el : cachedVisibilityMenu.getSubElements()) {
                Component c = el.getComponent();
                if (c == null) continue;
                items.add(c);
                if (c instanceof JMenu cat) {
                    cat.setBackground(app_theme.panelBg());
                    cat.setForeground(app_theme.text());
                    for (int i = 0; i < cat.getItemCount(); i++) {
                        items.add(cat.getItem(i));
                    }
                }
            }
            for (Component c : items) {
                if (c == null) continue;
                if (c instanceof JMenuItem mi) {
                    mi.setForeground(app_theme.text());
                    mi.setBackground(app_theme.panelBg());
                    mi.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
                    if (mi instanceof JCheckBoxMenuItem cmi) {
                        cmi.setForeground(app_theme.text());
                        cmi.setBackground(app_theme.panelBg());
                        // selected state uses accent
                        if (cmi.isSelected()) {
                            cmi.setBackground(app_theme.accent());
                            cmi.setForeground(app_theme.text());
                        }
                    }
                    mi.repaint();
                } else if (c instanceof JSeparator) {
                    ((JSeparator) c).setForeground(app_theme.separator());
                }
            }
            if (cachedSearchField != null) {
                cachedSearchField.setForeground(app_theme.text());
                cachedSearchField.setCaretColor(app_theme.text());
                cachedSearchField.repaint();
            }
            cachedVisibilityMenu.revalidate();
            cachedVisibilityMenu.repaint();
        } catch (Exception ignored) {}
    }

    private static void syncVisibilityCheckboxes() {
        for (Map.Entry<String, JCheckBoxMenuItem> entry : visibilityMenuCheckboxes.entrySet()) {
            String name = entry.getKey();
            JCheckBoxMenuItem item = entry.getValue();
            JComponent wrapper = managedPanels.get(name);
            // Unbuilt deferred panels are not visible, so they uncheck too
            item.setSelected(wrapper != null && wrapper.isVisible());
        }
    }

    /**
     * Sticky checkbox item: a mouse click toggles state and notifies
     * listeners WITHOUT closing the popup. The close path lives in
     * BasicMenuItemUI's mouseReleased (clearSelectedPath), so we swallow
     * MOUSE_RELEASED over the item and fire exactly once ourselves.
     * Press/enter/exit still go to super, keeping arm/highlight visuals.
     * Result: toggling panels never hides, moves, or rebuilds the menu -
     * only an outside click dismisses it.
     */
    private static JCheckBoxMenuItem buildPanelMenuItem(String name, boolean selected) {
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(name, selected) {
            @Override protected void processMouseEvent(MouseEvent e) {
                if (e.getID() == MouseEvent.MOUSE_RELEASED && contains(e.getPoint())) {
                    setSelected(!isSelected());
                    fireActionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED,
                            getActionCommand(), e.getWhen(), e.getModifiersEx()));
                    e.consume();
                    return;
                }
                super.processMouseEvent(e);
            }
        };
        return item;
    }

    /** Same stay-open contract for plain action items (Show All / Hide All). */
    private static JMenuItem buildStickyActionItem(String text) {
        JMenuItem item = new JMenuItem(text) {
            @Override protected void processMouseEvent(MouseEvent e) {
                if (e.getID() == MouseEvent.MOUSE_RELEASED && contains(e.getPoint())) {
                    fireActionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED,
                            getActionCommand(), e.getWhen(), e.getModifiersEx()));
                    e.consume();
                    return;
                }
                super.processMouseEvent(e);
            }
        };
        return item;
    }
    private static void updatePanelVisibility(String name, boolean visible) {
        JComponent wrapper = managedPanels.get(name);
        if (wrapper == null && panelSuppliers.containsKey(name)) {
            if (!visible) {
                // Unchecking a never-built panel: nothing to hide, just persist.
                if (cacheManager != null) cacheManager.write_to_cache("PANEL_VISIBILITY_" + name, "false");
                return;
            }
            try {
                Supplier<JComponent> supplier = panelSuppliers.get(name);
                JComponent component = supplier.get();
                if (component == null) throw new IllegalStateException("panel supplier returned null");
                panelSuppliers.remove(name);
                addManagedPanel(topPanelContainer, name, component);
                // addManagedPanel stores the WRAPPED card (and applies cached visibility);
                // re-fetch it so the wrapper is the component being shown.
                wrapper = managedPanels.get(name);
                visible = true; // User explicitly enabling a deferred panel
                if (topPanelContainer != null) {
                    topPanelContainer.revalidate();
                    topPanelContainer.repaint();
                }
                appendToLog("Panel loaded: " + name + "\n", "debug");
            } catch (Exception ex) {
                appendToLog("Panel failed to load (" + name + "): " + ex.getMessage() + "\n", "error");
                syncVisibilityCheckboxes();
                return;
            }
        }
        if (wrapper != null) {
            wrapper.setVisible(visible);
        }
        if (cacheManager != null) {
            cacheManager.write_to_cache("PANEL_VISIBILITY_" + name, String.valueOf(visible));
        }
        if (wrapper != null && wrapper.getParent() != null) {
            wrapper.getParent().revalidate();
            wrapper.getParent().repaint();
        }
        main_panels_menu.refresh();
    }
    private static void setAllPanelsVisible(boolean visible) {
        for (Map.Entry<String, JComponent> entry : managedPanels.entrySet()) {
            updatePanelVisibility(entry.getKey(), visible);
        }
        // Also expand any deferred panels
        if (visible) {
            List<String> deferred = new ArrayList<>(panelSuppliers.keySet());
            for (String name : deferred) {
                updatePanelVisibility(name, true);
            }
        }
    }

    ///

    public static void appendToLog(String text, String mode) {
        SwingUtilities.invokeLater(() -> {

            if (main_out_put_area == null){
                // Still write to metrics file even if UI not ready
                writeToMetricsFile(text, mode);
                return;
            }

            String inc = text;

            try {

                String header = "";
                Color color = app_theme.logDebug();
                boolean bold = false;

                switch (mode == null ? "info" : mode.toLowerCase()) {
                    case "debug":
                        header = "[D] ";
                        color = app_theme.logDebug();
                        break;
                    case "important":
                        header = "[!] ";
                        color = app_theme.logImportant();
                        bold = true;
                        break;
                    case "result":
                        header = "[OK] ";
                        color = app_theme.logResult();
                        break;
                    case "warning":
                        header = "[WARN] ";
                        color = app_theme.logWarning();
                        bold = true;
                        break;
                    case "ignore":
                        header = "[NOTE] ";
                        color = app_theme.logNote();
                        bold = true;
                        break;
                    case "error":
                        header = "[ERR] ";
                        color = app_theme.logError();
                        bold = true;
                        break;
                    case "ai":
                        header = "[AI] ";
                        color = app_theme.logAi();
                        bold = true;
                        break;
                    case "info":
                    default:
                        header = "[i] ";
                        color = app_theme.logInfo();
                        break;
                }

                StyledDocument doc = main_out_put_area.getStyledDocument();
                SimpleAttributeSet attrSet = new SimpleAttributeSet();
                StyleConstants.setForeground(attrSet, color);
                StyleConstants.setFontFamily(attrSet, "Consolas");
                StyleConstants.setFontSize(attrSet, 12);
                StyleConstants.setBold(attrSet, bold);

                java.util.Date now = new java.util.Date();
                String timestamp = String.format("[%tH:%tM:%tS]", now, now, now);

                String formattedText = timestamp + " " + header + inc + "\n";
                doc.insertString(doc.getLength(), formattedText, attrSet);

                main_out_put_area.setCaretPosition(doc.getLength());

            } catch (Exception e) {
                e.printStackTrace();
            }

            // Also write to OwlCat console metrics file for agent tracking
            writeToMetricsFile(text, mode);
        });
    }

    /**
     * Writes log entry to OwlCat console metrics file.
     * File: ApkBox_Environment/OwlCat/anvil_console_metrics.txt
     * This is for agent usage tracking - contains only app logs, not AI transcripts.
     */
    private static void writeToMetricsFile(String text, String mode) {
        try {
            String header = "";
            switch (mode == null ? "info" : mode.toLowerCase()) {
                case "debug": header = "[D] "; break;
                case "important": header = "[!] "; break;
                case "result": header = "[OK] "; break;
                case "warning": header = "[WARN] "; break;
                case "ignore": header = "[NOTE] "; break;
                case "error": header = "[ERR] "; break;
                case "ai": header = "[AI] "; break;
                case "info": default: header = "[i] "; break;
            }
            java.util.Date now = new java.util.Date();
            String timestamp = String.format("[%tH:%tM:%tS]", now, now, now);
            String line = timestamp + " " + header + text + "\n";

            File metricsFile = local_storage.get_owlcat_metrics_file();
            // Append without locking issues
            java.nio.file.Files.write(
                metricsFile.toPath(),
                line.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND
            );
        } catch (Exception ignored) {
            // Silent fail - metrics file is best effort
        }
    }

    public static void appendToLog(String text) {
        appendToLog(text, "debug");
    }

    /**
     * Sets the floating console height and relayouts. Height 0 = fully collapsed (hidden).
     * Never affects the content panel behind - only the overlay layer changes.
     */
    public static void setConsoleHeight(int height, boolean persist) {
        if (logContainerRef == null || mainSplitPane == null) return;
        height = Math.max(CONSOLE_MIN_HEIGHT, Math.min(CONSOLE_MAX_HEIGHT, height));
        consoleHeight = height;
        consoleCollapsed = (height <= CONSOLE_MIN_HEIGHT);
        if (persist && cacheManager != null) {
            cacheManager.write_to_cache("SPLIT_DIVIDER_LOCATION", String.valueOf(consoleHeight));
        }
        int parentH = mainSplitPane.getHeight();
        if (parentH <= 0) {
            // Defer layout until the layer is sized
            SwingUtilities.invokeLater(() -> relayoutConsole());
            return;
        }
        relayoutConsole();
    }

    /** Positions the content panel to fill everything, and the console at its own height anchored bottom. */
    private static void relayoutConsole() {
        if (mainSplitPane == null || logContainerRef == null || topAreaPanelRef == null) return;
        int w = mainSplitPane.getWidth();
        int h = mainSplitPane.getHeight();
        if (w <= 0 || h <= 0) return;

        // Console: bottom-anchored, its own independent height (min CONSOLE_MIN_HEIGHT so it never disappears)
        int consoleH = consoleHeight;
        int consoleY = h - consoleH;

        // Content panel: stop above the console so panels/activities are never
        // clipped or hidden behind the command input + hints bar at the bottom.
        // Keeps a visible gap so the bottom of panels stays clear of the console.
        int gap = 16;
        int contentBottom = consoleY - gap;
        if (contentBottom < 0) contentBottom = 0;
        topAreaPanelRef.setBounds(0, 0, w, contentBottom);

        logContainerRef.setBounds(0, consoleY, w, consoleH);

        // Re-lay out inner children (log_scroll fills most, bottomBar at bottom, grip at top)
        if (consoleH > 0) {
            int gripH = 8;
            int bottomBarH = 34;
            int logH = consoleH - gripH - bottomBarH;
            if (logH < 0) logH = 0;
            if (consoleGrip != null) consoleGrip.setBounds(0, 0, w, gripH);
            if (consoleLogScroll != null) consoleLogScroll.setBounds(0, gripH, w, logH);
            if (consoleBottomBar != null) consoleBottomBar.setBounds(0, consoleH - bottomBarH, w, bottomBarH);
        }
        logContainerRef.revalidate();
        logContainerRef.repaint();
    }

    /** Restore saved console height from cache, or use default. */
    private static void restoreConsoleHeight() {
        int h = consoleHeight; // default
        if (cacheManager != null) {
            String locStr = cacheManager.read_from_cache("SPLIT_DIVIDER_LOCATION");
            if (locStr != null && !locStr.isEmpty()) {
                try { h = Integer.parseInt(locStr); } catch (NumberFormatException ignored) {}
            }
        }
        // Defer to first resize so we know the parent height
        final int height = h;
        SwingUtilities.invokeLater(() -> setConsoleHeight(height, false));
    }

    /** Persist the current console height. */
    private static void saveConsoleHeight() {
        if (cacheManager != null) {
            cacheManager.write_to_cache("SPLIT_DIVIDER_LOCATION", String.valueOf(consoleHeight));
        }
    }

    /** Toggle console collapsed/expanded (Ctrl+-). Does not touch content behind. */
    public static void toggleLog() {
        if (logContainerRef == null || mainSplitPane == null) return;
        if (consoleCollapsed) {
            // Restore to last expanded height (or default 220)
            int restored = consoleHeight > CONSOLE_MIN_HEIGHT ? consoleHeight : 220;
            setConsoleHeight(restored, true);
        } else {
            setConsoleHeight(CONSOLE_MIN_HEIGHT, true);
        }
    }

    /**
     * Gritty cancel animation: pulses the log area background red a few times
     * so the user gets an immediate, unmistakable visual that Ctrl+X fired.
     * Only runs when animations are enabled in Settings.
     */
    public static void flashCancelAnimation() {
        if (main_out_put_area == null) return;
        if (!genesys.tools.utility_tools.areAnimationsEnabled()) return;
        Color original = main_out_put_area.getBackground();
        Color flash = app_theme.bad();
        final int[] flashes = {0};
        final Timer[] ft = {null};
        ft[0] = new Timer(60, e -> {
            flashes[0]++;
            boolean on = (flashes[0] % 2) == 1;
            main_out_put_area.setBackground(on ? flash : original);
            main_out_put_area.repaint();
            if (flashes[0] >= 8) {
                ft[0].stop();
                main_out_put_area.setBackground(original);
                main_out_put_area.repaint();
            }
        });
        ft[0].setRepeats(true);
        ft[0].start();
    }

    /**
     * Gritty volcano eruption dialog shown when the JVM heap goes critical.
     * Pops up over the main frame so the user can't miss it.
     */
    public static void showVolcanoAnimation() {
        if (!genesys.tools.utility_tools.areAnimationsEnabled()) return;
        SwingUtilities.invokeLater(() -> {
            JDialog d = new JDialog(mainFrameInstance, "CRITICAL HEAP", true);
            d.setUndecorated(true);
            d.getContentPane().setBackground(new Color(0, 0, 0, 0));
            volcano_animation volcano = new volcano_animation();
            volcano.start();
            d.getContentPane().add(volcano, BorderLayout.CENTER);
            d.pack();
            d.setLocationRelativeTo(mainFrameInstance);
            d.setVisible(true);
            // Auto-close after 6 seconds
            new Timer(6000, ev -> {
                volcano.stop();
                d.dispose();
            }).start();
        });
    }
    ///

    private static void collectFocusableComponents(Container container, List<Component> list) {
        for (Component c : container.getComponents()) {
            if (!c.isVisible()) continue;
            if (c.isFocusable() && c.isEnabled()) {
                list.add(c);
            }
            if (c instanceof Container) {
                collectFocusableComponents((Container) c, list);
            }
        }
    }

    public static void start_listening_for_shortcuts() {

        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(event -> {

            // Track left Shift state for Ctrl+Shift+C shortcut
            if (event.getKeyCode() == KeyEvent.VK_SHIFT) {
                if (event.getID() == KeyEvent.KEY_PRESSED && event.getKeyLocation() == KeyEvent.KEY_LOCATION_LEFT) {
                    leftShiftDown = true;
                } else if (event.getID() == KeyEvent.KEY_RELEASED && event.getKeyLocation() == KeyEvent.KEY_LOCATION_LEFT) {
                    leftShiftDown = false;
                }
            }

            if (event.getID() == KeyEvent.KEY_PRESSED) {

                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0 && event.getKeyCode() == KeyEvent.VK_X) {

                    globalCancelled = true;
                    apktool_wrapper.scanCancelled = true;
                    cancelNativeInject();

                    if (currentProcess != null) {
                        currentProcess.destroyForcibly();
                        currentProcess = null;
                    }

                    // Kill any process inherited from apktool_wrapper
                    if (apktool_wrapper.currentProcess != null) {
                        apktool_wrapper.currentProcess.destroyForcibly();
                        apktool_wrapper.currentProcess = null;
                    }

                    SwingUtilities.invokeLater(() -> {
                        appendToLog("EMERGENCY STOP (Ctrl+X): All processes cancelled\n","important");
                        // Re-enable the scan button together with the cancelled processes.
                        if (apktool_wrapper.scanBtn != null) {
                            apktool_wrapper.scanBtn.setEnabled(true);
                        }
                        // Gritty cancel animation: flash the log area red
                        flashCancelAnimation();
                        genesys.tools.utility_tools.play_error_sound();
                    });

                    buttonToggle.accept(true);

                    // Reset cancellation flag after a short delay
                    new Thread(() -> {
                        try { Thread.sleep(500); } catch (InterruptedException ignored) {}
                        globalCancelled = false;
                        apktool_wrapper.scanCancelled = false;
                    }).start();
                }

                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0 && event.getKeyCode() == KeyEvent.VK_M) {
                    showVisibilityMenu();
                }

                // Ctrl+Minus: Toggle log console collapsed/expanded (floating overlay, does not affect content behind)
                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0 && event.getKeyCode() == KeyEvent.VK_MINUS) {
                    toggleLog();
                }

                // Arrow Down: Move focus to next component within panel (skip text components for cursor nav)
                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) == 0 && event.getKeyCode() == KeyEvent.VK_DOWN) {
                    Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                    if (focusOwner != null && focusOwner.getParent() != null
                            && !(focusOwner instanceof JTextComponent) && !(focusOwner instanceof JTextPane)) {
                        Container panel = SwingUtilities.getAncestorOfClass(JPanel.class, focusOwner);
                        if (panel != null) {
                            List<Component> focusable = new ArrayList<>();
                            collectFocusableComponents(panel, focusable);
                            int curIdx = focusable.indexOf(focusOwner);
                            if (curIdx >= 0 && curIdx + 1 < focusable.size()) {
                                focusable.get(curIdx + 1).requestFocusInWindow();
                                event.consume();
                            }
                        }
                    }
                }

                // Arrow Up: Move focus to previous component within panel (skip text components for cursor nav)
                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) == 0 && event.getKeyCode() == KeyEvent.VK_UP) {
                    Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                    if (focusOwner != null && focusOwner.getParent() != null
                            && !(focusOwner instanceof JTextComponent) && !(focusOwner instanceof JTextPane)) {
                        Container panel = SwingUtilities.getAncestorOfClass(JPanel.class, focusOwner);
                        if (panel != null) {
                            List<Component> focusable = new ArrayList<>();
                            collectFocusableComponents(panel, focusable);
                            int curIdx = focusable.indexOf(focusOwner);
                            if (curIdx > 0) {
                                focusable.get(curIdx - 1).requestFocusInWindow();
                                event.consume();
                            }
                        }
                    }
                }

                // Ctrl+Down: Move focus to next panel
                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0 && event.getKeyCode() == KeyEvent.VK_DOWN) {
                    if (!managedPanels.isEmpty()) {
                        List<JComponent> panels = new ArrayList<>(managedPanels.values());
                        Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                        int curIdx = panels.size() - 1;
                        if (focusOwner != null) {
                            for (int i = 0; i < panels.size(); i++) {
                                if (panels.get(i) == focusOwner || SwingUtilities.isDescendingFrom(focusOwner, panels.get(i))) {
                                    curIdx = i;
                                    break;
                                }
                            }
                        }
                        int nextIdx = (curIdx + 1) % panels.size();
                        // Find first focusable component in target panel
                        JComponent nextPanel = panels.get(nextIdx);
                        List<Component> focusable = new ArrayList<>();
                        collectFocusableComponents(nextPanel, focusable);
                        if (!focusable.isEmpty()) {
                            focusable.get(0).requestFocusInWindow();
                        } else {
                            nextPanel.requestFocusInWindow();
                        }
                        event.consume();
                    }
                }

                // Ctrl+Up: Move focus to previous panel
                if ((event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0 && event.getKeyCode() == KeyEvent.VK_UP) {
                    if (!managedPanels.isEmpty()) {
                        List<JComponent> panels = new ArrayList<>(managedPanels.values());
                        Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                        int curIdx = 0;
                        if (focusOwner != null) {
                            for (int i = 0; i < panels.size(); i++) {
                                if (panels.get(i) == focusOwner || SwingUtilities.isDescendingFrom(focusOwner, panels.get(i))) {
                                    curIdx = i;
                                    break;
                                }
                            }
                        }
                        int prevIdx = (curIdx - 1 + panels.size()) % panels.size();
                        // Find last focusable component in target panel
                        JComponent prevPanel = panels.get(prevIdx);
                        List<Component> focusable = new ArrayList<>();
                        collectFocusableComponents(prevPanel, focusable);
                        if (!focusable.isEmpty()) {
                            focusable.get(focusable.size() - 1).requestFocusInWindow();
                        } else {
                            prevPanel.requestFocusInWindow();
                        }
                        event.consume();
                    }
                }

                // Ctrl+LeftShift+C: Clear log window
                if (leftShiftDown && (event.getModifiersEx() & KeyEvent.CTRL_DOWN_MASK) != 0 && event.getKeyCode() == KeyEvent.VK_C) {
                    if (main_out_put_area != null) {
                        SwingUtilities.invokeLater(() -> {
                            main_out_put_area.setText("");
                            appendToLog("Log cleared (Ctrl+Shift+C)\n", "debug");
                        });
                    }
                }

            }

            return false;
        });
    }
}