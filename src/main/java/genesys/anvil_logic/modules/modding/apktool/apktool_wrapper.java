package genesys.anvil_logic.modules.modding.apktool;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.adb_operations.adb_apk_sender;
import genesys.anvil_logic.modules.quick_search.sauron_scanner;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;
import genesys.networking.tools.network_tools;

import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

import genesys.task_registry;
import genesys.notifications.NotificationManager;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import spawner.main_frame;
import spawner.main_frame_helper;
import spawner.app_theme;
import spawner.animations.fire.FireButton;
import spawner.animations.ice.IceButton;
import spawner.buttonry.gritty_press;


import static genesys.anvil_logic.modules.modding.apktool.ai_helpers.*;

public class apktool_wrapper {

    public static Consumer<Boolean> buttonToggle;
    public static JLabel il2cppStatusLabel;
    public static JLabel apkIconPreviewLabel;
    public static JButton openManifestBtn;
    public static JButton openLibsBtn;
    private static JButton openMainActivityBtn;
    public static JTextField what_to_recompile;
    public static JTextField apkPathField;
    public static JCheckBox zipalignSignCheckbox;
    public static JCheckBox customKeystoreCheckbox;
    public static JTextField keystorePathField;

    public static JButton scanBtn;
    private static JButton toggleDebugBtn;
    private static JButton findAdsBtn;
    private static JButton patchAdsBtn;
    private static JButton findSmaliBtn;
    private static JButton openSmaliBtn;
    private static JButton updateAllBtn;
    private static JButton refreshBtn;
    private static JButton addPermBtn;
    private static JButton editPermBtn;
    private static JButton removePermBtn;
    private static JButton savePermBtn;
    private static JButton iconBrowseBtn;
    private static JLabel debugStatusLabel;
    private static JLabel adsStatusLabel;
    private static JLabel smaliStatusLabel;
    private static JLabel rootActivityNameLabel;
    private static JLabel lifecycleCreateLabel;
    private static JLabel lifecycleResumeLabel;
    private static JLabel lifecyclePauseLabel;
    private static JLabel lifecycleDestroyLabel;
    // Retained as headless state holders (no visible panel since scan UI moved to
    // app_scanner_panel): initialized so SCAN-phase setText() calls can never NPE.
    private static JTextField scanPkgField = new JTextField();
    private static JTextField scanVerField = new JTextField();
    private static JTextField scanVerCodeField = new JTextField();
    private static JTextField pkgField;
    private static JTextField verField;
    private static JTextField verCodeField;
    private static JTextField apkNameField;
    private static JTextField iconField;
    private static DefaultTableModel permTableModel;
    private static JCheckBox include_res_checkbox;
    private static FireButton decompileBtn;
    private static IceButton recompileBtn;
    private static DefaultListModel<String> recompileTargets;
    private static DefaultListModel<String> decompileTargets;
    private static JButton openDecompiledBtn;
    private static JButton openCompiledBtn;
    private static JTable permTable;
    private static JPanel bypassesPanel;
    private static JPanel scanPatchPanel;
    // Row 8 section toggles: unchecking hides the matching card to conserve space
    public static JCheckBox showModifyApkCheckbox;
    public static JCheckBox showPermissionsCheckbox;
    public static JCheckBox showScanCheckbox;
    private static JComponent modifyApkCard;
    private static JComponent permissionCard;
    public static JComboBox<String> debuggableCombo;
    public static JLabel iconPreviewLabel;
    private static String lastPreloadedModifyPath = null;
    public static volatile Process currentProcess = null;
    public static volatile boolean scanCancelled = false;
    public static volatile boolean scanPaused = false;
    public static volatile boolean scanRunning = false;
    private static final Object scanLock = new Object();
    private static volatile Thread scanWorkerThread = null;

    // Pause gate without busy-spin: resume/cancel paths already notifyAll on scanLock.
    private static void awaitScanUnpaused() throws InterruptedException {
        synchronized (scanLock) {
            while (scanPaused && !scanCancelled) scanLock.wait(200);
        }
    }

    public static final String separator = "---------------------------------------";

    /** Resolves a bundled tool by name across the Resources category folders. */
    public static String tool(String name) {
        return ensure_my_tools_exist.toolPath(name);
    }

    /** Absolute path to the Resources root (with trailing separator). */
    public static String resourcesRoot() {
        return ensure_my_tools_exist.resourcesHome();
    }

    // Card styling lives in spawner.app_theme (single source of truth).
    private static JComponent wrapCard(String title, JComponent inner) {
        try { inner.setOpaque(false); } catch (Exception ignored) {}
        app_theme.RoundedCard card = new app_theme.RoundedCard(16, app_theme.cardBg(), app_theme.accentBorder());
        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 17));
        titleLabel.setForeground(app_theme.text());
        card.add(titleLabel, BorderLayout.NORTH);
        card.add(inner, BorderLayout.CENTER);
        return card;
    }
    // App icon header title for Modify APK (set by tryPreloadModifySection / loadIconPreview)
    private static JLabel appTitleLabel;

    public static JPanel build_apktool_panel() {
        String x = main_frame.cacheManager.read_from_cache("apk_to_decompile");
        String xx = main_frame.cacheManager.read_from_cache("apk_to_recompile");
        JPanel apktool_panel = new JPanel(new GridBagLayout());
        apktool_panel.setBorder(new EmptyBorder(6, 6, 6, 6));
        apktool_panel.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = 2;
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.weightx = 1.0d;
        addApkToolSection(apktool_panel, gbc, x, xx);
        addExtrasContainer(apktool_panel, gbc);
        // Sync fields that were moved to app_scanner_panel - keep old references for updateEnablement
        try {
            if (openManifestBtn == null) openManifestBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.openManifestBtn;
            if (openLibsBtn == null) openLibsBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.openLibsBtn;
            if (openMainActivityBtn == null) openMainActivityBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.openMainActivityBtn;
            if (scanBtn == null || scanBtn != genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.scanBtn) scanBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.scanBtn;
            if (toggleDebugBtn == null) toggleDebugBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.toggleDebugBtn;
            if (findAdsBtn == null) findAdsBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.findAdsBtn;
            if (patchAdsBtn == null) patchAdsBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.patchAdsBtn;
            if (findSmaliBtn == null) findSmaliBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.findSmaliBtn;
            if (openSmaliBtn == null) openSmaliBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.openSmaliBtn;
            if (debugStatusLabel == null) debugStatusLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.debugStatusLabel;
            if (adsStatusLabel == null) adsStatusLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.adsStatusLabel;
            if (smaliStatusLabel == null) smaliStatusLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.smaliStatusLabel;
            if (il2cppStatusLabel == null) il2cppStatusLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.il2cppStatusLabel;
            if (rootActivityNameLabel == null) rootActivityNameLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.rootActivityNameLabel;
            if (lifecycleCreateLabel == null) lifecycleCreateLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.lifecycleCreateLabel;
            if (lifecycleResumeLabel == null) lifecycleResumeLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.lifecycleResumeLabel;
            if (lifecyclePauseLabel == null) lifecyclePauseLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.lifecyclePauseLabel;
            if (lifecycleDestroyLabel == null) lifecycleDestroyLabel = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.lifecycleDestroyLabel;
        } catch (Exception ignored) {}
        List<JComponent> allComponents = new ArrayList<>(Arrays.asList(openManifestBtn, openLibsBtn, openMainActivityBtn, scanBtn, toggleDebugBtn, findAdsBtn, patchAdsBtn, findSmaliBtn, openSmaliBtn, pkgField, verField, verCodeField, apkNameField, iconField, iconBrowseBtn, updateAllBtn, refreshBtn, addPermBtn, editPermBtn, removePermBtn, savePermBtn));
        allComponents.removeIf(java.util.Objects::isNull);
        boolean[] scanCompleted = {false};

        final Runnable updateEnablement = () -> {

            boolean hasPath = !what_to_recompile.getText().trim().isEmpty();
            boolean scanned = scanCompleted[0];

            Iterator it = allComponents.iterator();
            while (it.hasNext()) {
                Object o = it.next();
                if (o instanceof JComponent) {
                    JComponent comp = (JComponent) o;
                    if (comp != null) comp.setEnabled(hasPath);
                }
            }
            boolean post = hasPath && scanned;
            if (toggleDebugBtn != null) toggleDebugBtn.setEnabled(post);
            if (findAdsBtn != null) findAdsBtn.setEnabled(post);
            if (patchAdsBtn != null) patchAdsBtn.setEnabled(post);
            if (findSmaliBtn != null) findSmaliBtn.setEnabled(post);
            if (openSmaliBtn != null) openSmaliBtn.setEnabled(post);
            if (openManifestBtn != null) openManifestBtn.setEnabled(post);
            if (openLibsBtn != null) openLibsBtn.setEnabled(post);
            if (pkgField != null) pkgField.setEnabled(post);
            if (verField != null) verField.setEnabled(post);
            if (verCodeField != null) verCodeField.setEnabled(post);
            if (apkNameField != null) apkNameField.setEnabled(post);
            if (iconField != null) iconField.setEnabled(post);
            if (iconBrowseBtn != null) iconBrowseBtn.setEnabled(post);
            if (updateAllBtn != null) updateAllBtn.setEnabled(post);
            if (refreshBtn != null) refreshBtn.setEnabled(post);
            if (addPermBtn != null) addPermBtn.setEnabled(post);
            if (editPermBtn != null) editPermBtn.setEnabled(post);
            if (removePermBtn != null) removePermBtn.setEnabled(post);
            if (savePermBtn != null) savePermBtn.setEnabled(post);
            applySectionVisibility();
            // Scan results stay visible with the Scan card; their buttons are
            // enabled only once a decompiled target is loaded.
            try {
                if (genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.scanResultsPanel != null)
                    genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.scanResultsPanel.setVisible(true);
                if (genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.patchPanel != null)
                    genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.patchPanel.setVisible(true);
            } catch (Exception ignored) {}
        };
        what_to_recompile.getDocument().addDocumentListener(new DocumentListener() {
            public void changedUpdate(DocumentEvent e) { updateEnablement.run(); }
            public void insertUpdate(DocumentEvent e) { updateEnablement.run(); }
            public void removeUpdate(DocumentEvent e) {
                updateEnablement.run();
                String d = what_to_recompile.getText().trim();
                if (d.isEmpty()) lastPreloadedModifyPath = null;
            }
        });
        // Only path selection via chooser/list triggers full scan - not typing/focus
        what_to_recompile.addFocusListener(new FocusAdapter() {
            public void focusLost(FocusEvent e) {
                main_frame.cacheManager.write_to_cache("apk_to_recompile", apktool_wrapper.what_to_recompile.getText());
            }
        });
        updateEnablement.run();
        final String STYLE_SCAN = "arc: 8; background: #00B050; foreground: #FFFFFF; font: bold 14; borderColor: #00B050; focusWidth: 0; hoverBackground: #009640;";
        final String STYLE_PAUSE = "arc: 8; background: #FF9800; foreground: #FFFFFF; font: bold 14; borderColor: #FF9800; focusWidth: 0; hoverBackground: #EF6C00;";
        final String STYLE_RESUME = "arc: 8; background: #0288D1; foreground: #FFFFFF; font: bold 14; borderColor: #0288D1; focusWidth: 0; hoverBackground: #0277BD;";
        // Hold-to-quit: press & hold ~900ms on PAUSE/RESUME to cancel scan (non-blocking, UI stays responsive)
        scanBtn.addMouseListener(new MouseAdapter() {
            private Timer holdTimer;
            @Override public void mousePressed(MouseEvent me) {
                if (!scanRunning) return;
                if (holdTimer != null && holdTimer.isRunning()) holdTimer.stop();
                holdTimer = new Timer(900, ae -> {
                    scanBtn.putClientProperty("holdQuitTriggered", Boolean.TRUE);
                    scanCancelled = true;
                    scanPaused = false;
                    synchronized (scanLock) { scanLock.notifyAll(); }
                    if (scanWorkerThread != null) scanWorkerThread.interrupt();
                    main_frame.appendToLog("[Scan] Hold-to-quit activated - aborting scan...\n", "warning");
                    SwingUtilities.invokeLater(() -> {
                        scanBtn.setText(" CANCELLING... ");
                        scanBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; background: #E53935; foreground: #FFFFFF; font: bold 14; borderColor: #E53935; focusWidth: 0;");
                    });
                });
                holdTimer.setRepeats(false);
                holdTimer.start();
            }
            @Override public void mouseReleased(MouseEvent me) {
                if (holdTimer != null) holdTimer.stop();
            }
        });
        scanBtn.addActionListener(e -> {

            String dir = what_to_recompile.getText().trim();

            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set. Decompile an APK first.\n", "debug");
                return;
            }

            if (Boolean.TRUE.equals(scanBtn.getClientProperty("holdQuitTriggered"))) {
                scanBtn.putClientProperty("holdQuitTriggered", null);
                return;
            }
            if (scanRunning) {
                if (scanPaused) {
                    scanPaused = false;
                    synchronized (scanLock) { scanLock.notifyAll(); }
                    scanBtn.setText(" PAUSE SCAN ");
                    scanBtn.putClientProperty(FlatClientProperties.STYLE, STYLE_PAUSE);
                    scanBtn.setToolTipText("Scanning - click to pause * Hold 0.9s to cancel");
                    main_frame.appendToLog("[Scan] Resumed.\n", "result");
                } else {
                    scanPaused = true;
                    scanBtn.setText(" RESUME SCAN ");
                    scanBtn.putClientProperty(FlatClientProperties.STYLE, STYLE_RESUME);
                    scanBtn.setToolTipText("Paused - click to resume * Hold 0.9s to cancel");
                    main_frame.appendToLog("[Scan] Paused at user request - will hold at next checkpoint. Click RESUME or hold to quit.\n", "warning");
                }
                return;
            }
            scanCancelled = false;
            scanPaused = false;
            scanRunning = true;
            scanCompleted[0] = false;
            rootActivityNameLabel.setText("scanning...");
            rootActivityNameLabel.setForeground(app_theme.muted());
            lifecycleCreateLabel.setText("onCreate [--]");
            lifecycleCreateLabel.setForeground(app_theme.muted());
            lifecycleResumeLabel.setText("onResume [--]");
            lifecycleResumeLabel.setForeground(app_theme.muted());
            lifecyclePauseLabel.setText("onPause [--]");
            lifecyclePauseLabel.setForeground(app_theme.muted());
            lifecycleDestroyLabel.setText("onDestroy [--]");
            lifecycleDestroyLabel.setForeground(app_theme.muted());
            scanPkgField.setText("");
            scanVerField.setText("");
            scanVerCodeField.setText("");
            scanBtn.setText(" PAUSE SCAN ");
            scanBtn.putClientProperty(FlatClientProperties.STYLE, STYLE_PAUSE);
            scanBtn.setToolTipText("Scanning - click to pause * Hold 0.9s to cancel");
            main_frame.appendToLog("\n=======================================\n", "important");
            main_frame.appendToLog("   == SCAN STARTED (Background Thread) ==\n", "important");
            main_frame.appendToLog("Target: " + dir + "\n", "debug");
            main_frame.appendToLog("Thread: ApkBox-Scan-Worker (non-blocking, UI remains responsive)\n", "debug");
            main_frame.appendToLog("Controls: Click PAUSE/RESUME, press & hold 0.9s on button to cancel.\n", "debug");
            main_frame.appendToLog("---------------------------------------\n", "debug");
            scanWorkerThread = new Thread(() -> {
                long t0 = System.currentTimeMillis();
                try {
                    main_frame.appendToLog("\n-- [1/6] Manifest & Package Info --\n", "important");
                    main_frame.appendToLog("[1/6] Reading AndroidManifest.xml... ", "debug");
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    while (scanPaused && !scanCancelled) Thread.sleep(120);
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    SwingUtilities.invokeLater(() -> debugStatusLabel.setText("scanning..."));
                    File mf = new File(dir, "AndroidManifest.xml");
                    boolean debuggable = false;
                    boolean adsFound = false;
                    String manifestPkg = "";
                    if (mf.exists()) {
                        debuggable = sauron_scanner.checkDebuggable(mf);
                        String xml = new String(Files.readAllBytes(mf.toPath()));
                        String pkg = apktool_decompiled_scanner.extractAttribute(xml, "package");
                        String ver = apktool_decompiled_scanner.extractAttribute(xml, "android:versionName");
                        String code = apktool_decompiled_scanner.extractAttribute(xml, "android:versionCode");
                        manifestPkg = pkg != null ? pkg : "";
                        final boolean dbg = debuggable;
                        final String fpkg = pkg != null ? pkg : "";
                        final String fver = ver != null ? ver : "";
                        final String fcode = code != null ? code : "";
                        SwingUtilities.invokeLater(() -> {
                            debugStatusLabel.setText(dbg ? "YES" : "NO");
                            debugStatusLabel.setForeground(dbg ? app_theme.good() : app_theme.muted());
                            try { scanPkgField.setText(fpkg); } catch(Exception ignored){}
                            try { scanVerField.setText(fver); } catch(Exception ignored){}
                            try { scanVerCodeField.setText(fcode); } catch(Exception ignored){}
                            if (!fpkg.isEmpty()) pkgField.setText(fpkg);
                            if (!fver.isEmpty()) verField.setText(fver);
                            if (!fcode.isEmpty()) verCodeField.setText(fcode);
                            if (!fpkg.isEmpty()) apkNameField.setText(new File(dir).getName());
                            loadIconPreview(dir);
                        });
                        main_frame.appendToLog("done.\n", "result");
                        main_frame.appendToLog("  > Package: " + (fpkg.isEmpty() ? "<unknown>" : fpkg) + "\n", "info");
                        main_frame.appendToLog("  > Version: " + fver + " (" + fcode + ")\n", "info");
                        main_frame.appendToLog("  > Debuggable: " + (debuggable ? "YES" : "NO") + "\n", debuggable ? "result" : "debug");
                        main_frame.appendToLog("  > Manifest: " + mf.getAbsolutePath() + "\n", "debug");
                    } else {
                        main_frame.appendToLog("MISSING - AndroidManifest.xml not found in " + dir + "\n", "error");
                    }
                    main_frame.appendToLog("[1/6] Manifest phase complete (" + (System.currentTimeMillis() - t0) + "ms)\n", "debug");

                    while (scanPaused && !scanCancelled) Thread.sleep(120);
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    main_frame.appendToLog("\n-- [2/6] IL2CPP Engine Scan (lib/) --\n", "important");
                    main_frame.appendToLog("[2/6] Inspecting " + dir + File.separator + "lib/ for libil2cpp.so ...\n", "debug");
                    SwingUtilities.invokeLater(() -> {
                        try { il2cppStatusLabel.setText("SCANNING..."); il2cppStatusLabel.setForeground(app_theme.muted()); } catch(Exception ignored){}
                    });
                    boolean hasIl2Cpp = false;
                    File libDir = new File(dir, "lib");
                    if (libDir.exists() && libDir.isDirectory()) {
                        File[] abiDirs = libDir.listFiles(File::isDirectory);
                        if (abiDirs != null) {
                            for (File abi : abiDirs) {
                                while (scanPaused && !scanCancelled) Thread.sleep(120);
                                if (scanCancelled) throw new InterruptedException("Scan cancelled");
                                File so = new File(abi, "libil2cpp.so");
                                main_frame.appendToLog("  > Checking ABI " + abi.getName() + ": " + (so.exists() ? "libil2cpp.so FOUND ("+so.length()+" bytes) [IL2CPP DETECTED]" : "no libil2cpp.so") + "\n", so.exists() ? "result" : "debug");
                                if (so.exists()) hasIl2Cpp = true;
                            }
                            if (!hasIl2Cpp) main_frame.appendToLog("  > No libil2cpp.so in any ABI - not an IL2CPP Unity build.\n", "debug");
                        }
                    } else {
                        main_frame.appendToLog("  > No lib/ directory - native libs not present.\n", "debug");
                    }
                    final boolean il2cppFinal = hasIl2Cpp;
                    SwingUtilities.invokeLater(() -> {
                        try {
                            if (il2cppStatusLabel != null) {
                                il2cppStatusLabel.setText(il2cppFinal ? "YES" : "NO");
                                il2cppStatusLabel.setForeground(il2cppFinal ? new Color(0,180,0) : app_theme.muted());
                            }
                            genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.setIl2CppStatus(il2cppFinal);
                        } catch(Exception ignored){}
                    });
                    main_frame.appendToLog("[2/6] IL2CPP phase complete (" + (System.currentTimeMillis() - t0) + "ms)\n", "debug");

                    while (scanPaused && !scanCancelled) Thread.sleep(120);
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    main_frame.appendToLog("\n-- [3/6] Play Integrity & Protection Libs --\n", "important");
                    main_frame.appendToLog("[3/6] Scanning smali once for protection + ad signatures (single pass)...\n", "debug");
                    // Pre-lowercased needles - computed once, not per file.
                    String[][] piPatterns = {{"Play Integrity", "com/google/android/play/core/integrity"}, {"SafetyNet", "com/google/android/gms/safetynet"}, {"RootBeer", "com/scottyab/rootbeer"}, {"Magisk", "com/topjohnwu/magisk"}, {"SSL Pinning", "certificatepinner"}, {"Emulator Check", "build.fingerprint"}};
                    String[][] adPatterns = {{"admob", "com.google.android.gms.ads"}, {"applovin", "com.applovin"}, {"unityads", "com.unity3d.ads"}, {"vungle", "com.vungle"}, {"inmobi", "com.inmobi"}, {"facebook", "com.facebook.ads"}, {"startapp", "com.startapp"}, {"chartboost", "com.chartboost"}, {"ironsrc", "com.ironsource"}};
                    int piHits = 0;
                    int adHitsTotal = 0;
                    long totalFiles = 0;
                    SwingUtilities.invokeLater(() -> adsStatusLabel.setText("scanning..."));
                    File[] smaliDirs = new File(dir).listFiles((d, n) -> n.startsWith("smali"));
                    if (smaliDirs != null) {
                        for (File smaliDir : smaliDirs) {
                            awaitScanUnpaused();
                            if (scanCancelled) throw new InterruptedException("Scan cancelled");
                            main_frame.appendToLog("  > Scanning " + smaliDir.getName() + " (" + smaliDir.getAbsolutePath() + ")...\n", "debug");
                            long dirCount = 0;
                            try (Stream<Path> walk = Files.walk(smaliDir.toPath())) {
                                Iterator<Path> it = walk.filter(p2 -> p2.toString().endsWith(".smali")).iterator();
                                while (it.hasNext()) {
                                    Path p = it.next();
                                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                                    awaitScanUnpaused();
                                    String text;
                                    try {
                                        text = Files.readString(p).toLowerCase();
                                    } catch (Exception readEx) {
                                        continue;
                                    }
                                    totalFiles++;
                                    dirCount++;
                                    for (String[] pat : piPatterns) {
                                        if (text.contains(pat[1])) {
                                            piHits++;
                                            main_frame.appendToLog("    > HIT: " + pat[0] + " in " + p.getFileName() + " (" + pat[1] + ")\n", "result");
                                            break;
                                        }
                                    }
                                    for (String[] pair : adPatterns) {
                                        if (text.contains(pair[1]) || text.contains(pair[0])) {
                                            main_frame.appendToLog("  > Ads HIT: " + smaliDir.getName() + "/" + p.getFileName() + " references " + pair[1] + "\n", "result");
                                            if (!adsFound) {
                                                adsFound = true;
                                                SwingUtilities.invokeLater(() -> {
                                                    adsStatusLabel.setText("DETECTED");
                                                    adsStatusLabel.setForeground(app_theme.warn());
                                                });
                                            }
                                            adHitsTotal++;
                                            break;
                                        }
                                    }
                                    if (dirCount % 500 == 0) {
                                        main_frame.appendToLog("      . ... scanned " + dirCount + " files in " + smaliDir.getName() + " (total " + totalFiles + ") ...\n", "debug");
                                    }
                                }
                            } catch (InterruptedException ix) {
                                throw ix;
                            } catch (Exception ex) {
                                main_frame.appendToLog("  > Scan error in " + smaliDir.getName() + ": " + ex.getMessage() + "\n", "debug");
                            }
                            main_frame.appendToLog("  > Finished " + smaliDir.getName() + ": scanned " + dirCount + " smali files.\n", "debug");
                        }
                        main_frame.appendToLog("  > Smali single-pass total: " + totalFiles + " files, protection hits=" + piHits + ", ad hits=" + adHitsTotal + "\n", (piHits > 0 || adHitsTotal > 0) ? "result" : "debug");
                    }
                    if (piHits==0) main_frame.appendToLog("  > No known Play Integrity / protection libs detected (clean).\n", "result");
                    else main_frame.appendToLog("  > Total protection hits: " + piHits + "\n", "result");
                    main_frame.appendToLog("[3/6] Protection libs phase complete (" + (System.currentTimeMillis() - t0) + "ms)\n", "debug");

                    main_frame.appendToLog("\n-- [4/6] Advertisement SDK Scan --\n", "important");
                    main_frame.appendToLog("[4/6] Ad results already collected by the single pass above - no second walk.\n", "debug");
                    if (!adsFound) {
                        SwingUtilities.invokeLater(() -> {
                            adsStatusLabel.setText("none");
                            adsStatusLabel.setForeground(app_theme.muted());
                        });
                        main_frame.appendToLog("  > No ad SDKs detected (clean).\n", "result");
                    } else {
                        main_frame.appendToLog("  > Ad SDKs detected.\n", "result");
                    }
                    main_frame.appendToLog("[4/6] Ad check complete (" + (System.currentTimeMillis() - t0) + "ms)\n", "debug");

                    while (scanPaused && !scanCancelled) Thread.sleep(120);
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    main_frame.appendToLog("\n-- [5/6] Root Activity & Lifecycle Hooks --\n", "important");
                    main_frame.appendToLog("[5/6] Locating launcher activity via AndroidManifest.xml... (parses manifest, resolves FQCN, finds smali, checks onCreate/onResume/onPause/onDestroy)\n", "debug");
                    apktool_decompiled_scanner.findRootActivity(dir);
                    final String raName = apktool_decompiled_scanner.rootActivityName;
                    final boolean lcCreate = apktool_decompiled_scanner.lifecycleOnCreate;
                    final boolean lcResume = apktool_decompiled_scanner.lifecycleOnResume;
                    final boolean lcPause = apktool_decompiled_scanner.lifecycleOnPause;
                    final boolean lcDestroy = apktool_decompiled_scanner.lifecycleOnDestroy;
                    SwingUtilities.invokeLater(() -> {
                        if (raName != null && !raName.isEmpty()) {
                            rootActivityNameLabel.setText(raName);
                            rootActivityNameLabel.setForeground(app_theme.brand2());
                        } else {
                            rootActivityNameLabel.setText("not found");
                            rootActivityNameLabel.setForeground(app_theme.muted());
                        }
                        lifecycleCreateLabel.setText("onCreate [" + (lcCreate ? "YES" : "NO") + "]");
                        lifecycleCreateLabel.setForeground(lcCreate ? app_theme.good() : app_theme.muted());
                        lifecycleResumeLabel.setText("onResume [" + (lcResume ? "YES" : "NO") + "]");
                        lifecycleResumeLabel.setForeground(lcResume ? app_theme.good() : app_theme.muted());
                        lifecyclePauseLabel.setText("onPause [" + (lcPause ? "YES" : "NO") + "]");
                        lifecyclePauseLabel.setForeground(lcPause ? app_theme.good() : app_theme.muted());
                        lifecycleDestroyLabel.setText("onDestroy [" + (lcDestroy ? "YES" : "NO") + "]");
                        lifecycleDestroyLabel.setForeground(lcDestroy ? app_theme.good() : app_theme.muted());
                    });
                    main_frame.appendToLog("[5/6] Root activity: " + (raName==null||raName.isEmpty()?"<not found>":raName) + " | onCreate="+lcCreate+" onResume="+lcResume+" onPause="+lcPause+" onDestroy="+lcDestroy + "\n", "info");
                    main_frame.appendToLog("[5/6] Root activity phase complete (" + (System.currentTimeMillis() - t0) + "ms)\n", "debug");

                    while (scanPaused && !scanCancelled) Thread.sleep(120);
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    main_frame.appendToLog("\n-- [6/6] Overlay Permissions & Sauron Deep Scan --\n", "important");
                    main_frame.appendToLog("[6/6] Checking overlay permissions (SYSTEM_ALERT_WINDOW / POST_NOTIFICATIONS)...\n", "debug");
                    apktool_decompiled_scanner.injectOverlayPermissions(dir);
                    while (scanPaused && !scanCancelled) Thread.sleep(120);
                    if (scanCancelled) throw new InterruptedException("Scan cancelled");
                    main_frame.appendToLog("[6/6] Running Sauron full scan (ad SDKs, protections, installer checks, debuggable, mod score) - detailed log follows...\n", "debug");
                    main_frame.appendToLog("[6/6] Sauron will log its 4 sub-phases to ApplicationBox log - UI stays fully responsive.\n", "debug");
                    sauron_scanner.runFullScan(dir);
                    main_frame.appendToLog("[6/6] Sauron complete (" + (System.currentTimeMillis() - t0) + "ms)\n", "debug");

                    SwingUtilities.invokeLater(() -> {
                        scanCompleted[0] = true;
                        scanRunning = false;
                        scanPaused = false;
                        scanBtn.setText("  SCAN  ");
                        scanBtn.putClientProperty(FlatClientProperties.STYLE, STYLE_SCAN);
                        scanBtn.setToolTipText("Full scan: checks IL2CPP, Play Integrity, ad SDKs, root activity & lifecycle");
                        updateEnablement.run();
                        try { apktool_helper.updateBadges(dir); } catch(Exception ignored){}
                        apktool_decompiled_scanner.loadPermissionsFromManifest(dir, permTableModel);
                        apktool_helper.checkHeapUsage();
                        main_frame.appendToLog("\n=======================================\n", "important");
                        main_frame.appendToLog("   == SCAN COMPLETE (" + (System.currentTimeMillis() - t0) + "ms) - UI remained responsive ===\n", "result");
                        main_frame.appendToLog("=======================================\n", "important");
                    });
                } catch (InterruptedException ix) {
                    main_frame.appendToLog("\n[Scan] Cancelled at " + (System.currentTimeMillis() - t0) + "ms - " + ix.getMessage() + "\n", "warning");
                    SwingUtilities.invokeLater(() -> {
                        scanRunning = false;
                        scanPaused = false;
                        scanBtn.setText("  SCAN  ");
                        scanBtn.putClientProperty(FlatClientProperties.STYLE, STYLE_SCAN);
                        scanBtn.setToolTipText("Full scan: checks IL2CPP, Play Integrity, ad SDKs, root activity & lifecycle");
                        scanCompleted[0] = false;
                        updateEnablement.run();
                        main_frame.appendToLog("[Scan] Scan aborted - UI remains responsive. Ready for next scan.\n", "debug");
                    });
                } catch (Exception ex) {
                    main_frame.appendToLog("Scan failed: " + ex.getMessage() + "\n", "error");
                    ex.printStackTrace();
                    SwingUtilities.invokeLater(() -> {
                        scanRunning = false;
                        scanPaused = false;
                        scanBtn.setText("  SCAN  ");
                        scanBtn.putClientProperty(FlatClientProperties.STYLE, STYLE_SCAN);
                        scanBtn.setToolTipText("Full scan: checks IL2CPP, Play Integrity, ad SDKs, root activity & lifecycle");
                        scanCompleted[0] = false;
                        updateEnablement.run();
                    });
                } finally {
                    SwingUtilities.invokeLater(() -> {
                        // ensure worker reference cleared
                        if (scanWorkerThread == Thread.currentThread()) scanWorkerThread = null;
                    });
                }
            }, "ApkBox-Scan-Worker");
            scanWorkerThread.setDaemon(true);
            scanWorkerThread.setPriority(Thread.NORM_PRIORITY - 1);
            scanWorkerThread.start();
        });
        // Delegate toggleDebugBtn handling to app_scanner_panel (moved logic) - guard null
        if (toggleDebugBtn != null) {
            toggleDebugBtn.addActionListener(e2 -> {
                String modified;
                String dir = what_to_recompile.getText().trim();
                if (dir.isEmpty()) return;
                try {
                    File mf = new File(dir, "AndroidManifest.xml");
                    if (!mf.exists()) { main_frame.appendToLog("Manifest not found.\n", "error"); return; }
                    String content = new String(Files.readAllBytes(mf.toPath()));
                    boolean isDebug = sauron_scanner.checkDebuggable(mf);
                    if (isDebug) {
                        modified = content.replaceFirst("android:debuggable=\"true\"", "android:debuggable=\"false\"");
                        main_frame.appendToLog("Debugging DISABLED\n", "result");
                    } else {
                        if (content.contains("android:debuggable=\"false\"")) modified = content.replaceFirst("android:debuggable=\"false\"", "android:debuggable=\"true\"");
                        else modified = content.replace("<application", "<application android:debuggable=\"true\"");
                        main_frame.appendToLog("Debugging ENABLED\n", "result");
                    }
                    Files.write(mf.toPath(), modified.getBytes(StandardCharsets.UTF_8));
                    if (debugStatusLabel != null) {
                        debugStatusLabel.setText(isDebug ? "Debuggable: NO" : "Debuggable: YES");
                        debugStatusLabel.setForeground(isDebug ? app_theme.muted() : app_theme.good());
                    }
                    // also update new panel's label if present
                    try { genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.setIl2CppStatus(false); } catch(Exception ignored){}
                } catch (Exception ex) { main_frame.appendToLog("Failed to toggle debug: " + ex.getMessage() + "\n", "error"); }
            });
        } else {
            // fallback: delegate to new panel's button if old is null (moved)
            try {
                JButton newBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.toggleDebugBtn;
                if (newBtn != null) {
                    // already wired in new panel's wireActions, no need to duplicate
                }
            } catch(Exception ignored){}
        }
        if (findAdsBtn != null) findAdsBtn.addActionListener(e3 -> {
            String dir = what_to_recompile.getText().trim();
            if (!dir.isEmpty()) apktool_decompiled_scanner.openAdvertSmaliFiles(dir);
        });
        if (patchAdsBtn != null) patchAdsBtn.addActionListener(e4 -> {
            String dir = what_to_recompile.getText().trim();
            if (!dir.isEmpty()) { apktool_decompiled_scanner.corruptAdLinks(dir); main_frame.appendToLog("Patched ad links in decompiled folder.\n", "result"); }
        });
        if (findSmaliBtn != null) findSmaliBtn.addActionListener(e5 -> {
            String dir = what_to_recompile.getText().trim();
            if (!dir.isEmpty()) apktool_decompiled_scanner.openAdvertSmaliFiles(dir);
        });
        if (openSmaliBtn != null) openSmaliBtn.addActionListener(e6 -> {
            String dir = what_to_recompile.getText().trim();
            if (!dir.isEmpty()) apktool_decompiled_scanner.openAdvertSmaliFiles(dir);
        });
        refreshBtn.addActionListener(e10 -> {
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set.\n", "debug");
                return;
            }
            try {
                File mf = new File(dir, "AndroidManifest.xml");
                if (!mf.exists()) {
                    main_frame.appendToLog("AndroidManifest.xml not found.\n", "error");
                    return;
                }
                String xml = new String(Files.readAllBytes(mf.toPath()));
                String pkg = apktool_decompiled_scanner.extractAttribute(xml, "package");
                String ver = apktool_decompiled_scanner.extractAttribute(xml, "android:versionName");
                String code = apktool_decompiled_scanner.extractAttribute(xml, "android:versionCode");
                if (pkg != null) {
                    pkgField.setText(pkg);
                }
                if (ver != null) {
                    verField.setText(ver);
                }
                if (code != null) {
                    verCodeField.setText(code);
                }
                boolean isDebuggable = xml.contains("android:debuggable=\"true\"");
                debuggableCombo.setSelectedItem(isDebuggable ? "true" : "false");
                apkNameField.setText(new File(dir).getName());
                loadIconPreview(dir);
                main_frame.appendToLog("Loaded current values from manifest.\n", "info");
                apktool_decompiled_scanner.loadPermissionsFromManifest(dir, permTableModel);
            } catch (Exception ex) {
                main_frame.appendToLog("Failed to load values: " + ex.getMessage() + "\n", "error");
            }
        });
        updateAllBtn.addActionListener(e11 -> {
            String cur;
            String cur2;
            String cur3;
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set.\n", "debug");
                return;
            }
            try {
                File manifestFile = new File(dir, "AndroidManifest.xml");
                if (!manifestFile.exists()) {
                    main_frame.appendToLog("AndroidManifest.xml not found.\n", "error");
                    return;
                }
                String content = new String(Files.readAllBytes(manifestFile.toPath()));
                String newPkg = pkgField.getText().trim();
                String newVer = verField.getText().trim();
                String newCode = verCodeField.getText().trim();
                String newApkName = apkNameField.getText().trim();
                String newIcon = iconField.getText().trim();
                boolean changed = false;
                if (!newPkg.isEmpty() && (cur3 = apktool_decompiled_scanner.extractAttribute(content, "package")) != null && !newPkg.equals(cur3)) {
                    content = content.replace("package=\"" + cur3 + "\"", "package=\"" + newPkg + "\"");
                    main_frame.appendToLog("Package: " + cur3 + " -> " + newPkg + "\n", "result");
                    changed = true;
                }
                if (!newVer.isEmpty() && (cur2 = apktool_decompiled_scanner.extractAttribute(content, "android:versionName")) != null && !newVer.equals(cur2)) {
                    content = content.replace("android:versionName=\"" + cur2 + "\"", "android:versionName=\"" + newVer + "\"");
                    main_frame.appendToLog("Version: " + cur2 + " -> " + newVer + "\n", "result");
                    changed = true;
                }
                if (!newCode.isEmpty() && (cur = apktool_decompiled_scanner.extractAttribute(content, "android:versionCode")) != null && !newCode.equals(cur)) {
                    content = content.replace("android:versionCode=\"" + cur + "\"", "android:versionCode=\"" + newCode + "\"");
                    main_frame.appendToLog("Version Code: " + cur + " -> " + newCode + "\n", "result");
                    changed = true;
                }
                String debuggableVal = (String) debuggableCombo.getSelectedItem();
                boolean wantsDebug = "true".equals(debuggableVal);
                boolean isDebug = content.contains("android:debuggable=\"true\"");
                if (wantsDebug && !isDebug) {
                    if (content.contains("android:debuggable=\"false\"")) {
                        content = content.replace("android:debuggable=\"false\"", "android:debuggable=\"true\"");
                    } else {
                        content = content.replace("<application", "<application android:debuggable=\"true\"");
                    }
                    main_frame.appendToLog("Debuggable: enabled\n", "result");
                    changed = true;
                } else if (!wantsDebug && isDebug) {
                    content = content.replace("android:debuggable=\"true\"", "");
                    main_frame.appendToLog("Debuggable: disabled\n", "result");
                    changed = true;
                }
                if (changed) {
                    Files.write(manifestFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
                }
                if (!newApkName.isEmpty()) {
                    main_frame.cacheManager.write_to_cache("custom_apk_name", newApkName);
                    main_frame.appendToLog("APK name set: " + newApkName + ".apk\n", "result");
                }
                if (!newIcon.isEmpty()) {
                    File iconFile = new File(newIcon);
                    if (iconFile.exists()) {
                        apktool_decompiled_scanner.applyAppIcon(dir, iconFile);
                    } else {
                        main_frame.appendToLog("Icon file not found: " + newIcon + "\n", "error");
                    }
                }
                if (!changed && newApkName.isEmpty() && newIcon.isEmpty()) {
                    main_frame.appendToLog("No changes applied (fields match current values or are empty).\n", "info");
                }
            } catch (Exception ex) {
                main_frame.appendToLog("Failed to update app info: " + ex.getMessage() + "\n", "error");
            }
        });
        iconBrowseBtn.addActionListener(e12 -> {
            JFileChooser fc = local_storage.chooser(iconField.getText(), JFileChooser.FILES_ONLY, "Select new app icon");
            fc.setFileFilter(new FileNameExtensionFilter("Image files (*.png, *.jpg, *.jpeg)", new String[]{"png", "jpg", "jpeg"}));
            if (fc.showOpenDialog(apktool_panel) == JFileChooser.APPROVE_OPTION) {
                iconField.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        addPermBtn.addActionListener(e13 -> {
            String val = JOptionPane.showInputDialog(apktool_panel, "Enter permission name:", "android.permission.");
            if (val != null && !val.trim().isEmpty()) {
                permTableModel.addRow(new Object[]{val.trim()});
                main_frame.appendToLog("Added permission: " + val.trim() + "\n", "result");
            }
        });
        editPermBtn.addActionListener(e14 -> {
            if (permTable == null) {
                return;
            }
            int row = permTable.getSelectedRow();
            if (row < 0) {
                main_frame.appendToLog("Select a permission to edit.\n", "debug");
                return;
            }
            String current = (String) permTableModel.getValueAt(row, 0);
            String val = JOptionPane.showInputDialog(apktool_panel, "Edit permission:", current);
            if (val != null && !val.trim().isEmpty()) {
                permTableModel.setValueAt(val.trim(), row, 0);
                main_frame.appendToLog("Edited permission: " + val.trim() + "\n", "result");
            }
        });
        removePermBtn.addActionListener(e15 -> {
            int row = permTable.getSelectedRow();
            if (row < 0) {
                main_frame.appendToLog("Select a permission to remove.\n", "debug");
                return;
            }
            String perm = (String) permTableModel.getValueAt(row, 0);
            permTableModel.removeRow(row);
            main_frame.appendToLog("Removed permission: " + perm + "\n", "result");
        });
        savePermBtn.addActionListener(e16 -> {
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set.\n", "debug");
                return;
            }
            try {
                File mf = new File(dir, "AndroidManifest.xml");
                if (!mf.exists()) {
                    main_frame.appendToLog("AndroidManifest.xml not found.\n", "error");
                    return;
                }
                String content = new String(Files.readAllBytes(mf.toPath()));
                String content2 = content.replaceAll("(?m)^\\s*<uses-permission[^>]*/>\\s*", "");
                StringBuilder sb = new StringBuilder();
                for (String line : content2.split("\n", -1)) {
                    if (line.trim().equals("</manifest>")) {
                        for (int i = 0; i < permTableModel.getRowCount(); i++) {
                            String perm = (String) permTableModel.getValueAt(i, 0);
                            sb.append("    <uses-permission android:name=\"").append(perm).append("\"/>\n");
                        }
                    }
                    sb.append(line).append("\n");
                }
                Files.write(mf.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
                main_frame.appendToLog("Saved " + permTableModel.getRowCount() + " permissions to manifest.\n", "result");
            } catch (Exception ex) {
                main_frame.appendToLog("Failed to save permissions: " + ex.getMessage() + "\n", "error");
            }
        });
        openManifestBtn.addActionListener(e17 -> {
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set.\n", "debug");
                return;
            }
            File manifest = new File(dir, "AndroidManifest.xml");
            if (manifest.exists()) {
                try {
                    Desktop.getDesktop().open(manifest);
                    main_frame.appendToLog("Opened AndroidManifest.xml\n", "result");
                    return;
                } catch (Exception ex) {
                    main_frame.appendToLog("Failed to open manifest: " + ex.getMessage() + "\n", "error");
                    return;
                }
            }
            main_frame.appendToLog("AndroidManifest.xml not found in: " + dir + "\n", "error");
        });
        openLibsBtn.addActionListener(e18 -> {
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set.\n", "debug");
                return;
            }
            File libDir = new File(dir, "lib");
            if (libDir.exists() && libDir.isDirectory()) {
                try {
                    Desktop.getDesktop().open(libDir);
                    main_frame.appendToLog("Opened lib/ directory\n", "result");
                    return;
                } catch (Exception ex) {
                    main_frame.appendToLog("Failed to open libs: " + ex.getMessage() + "\n", "error");
                    return;
                }
            }
            main_frame.appendToLog("lib/ directory not found in: " + dir + "\n", "debug");
        });

        decompileBtn.addActionListener(e19 -> {
            buttonToggle.accept(false);
            List<String> targets = new ArrayList<>();
            if (decompileTargets != null) {
                for (int i = 0; i < decompileTargets.size(); i++) {
                    String t = decompileTargets.get(i);
                    if (t != null && !t.trim().isEmpty() && !targets.contains(t.trim())) targets.add(t.trim());
                }
            }
            String current = apkPathField.getText() == null ? "" : apkPathField.getText().trim();
            if (!current.isEmpty() && !targets.contains(current)) targets.add(current);

            if (targets.isEmpty()) {
                main_frame.appendToLog("No APK target selected. Add one with + or set an APK path first.\n", "warning");
                buttonToggle.accept(true);
                return;
            }
            new Thread(() -> {
                try {
                    network_tools.send_metric_data("Decompile Event");
                    run_apktool_decompile_all(targets);
                } catch (Throwable th) {
                    main_frame.appendToLog("Decompile pass failed: " + th.getMessage() + "\n", "error");
                } finally {
                    buttonToggle.accept(true);
                }
            }, "KIT-decompile-all").start();
        });
        recompileBtn.addActionListener(e20 -> {
            buttonToggle.accept(false);
            List<String> targets = new ArrayList<>();
            if (recompileTargets != null) {
                for (int i = 0; i < recompileTargets.size(); i++) {
                    String t = recompileTargets.get(i);
                    if (t != null && !t.trim().isEmpty() && !targets.contains(t.trim())) targets.add(t.trim());
                }
            }
            String current = what_to_recompile.getText() == null ? "" : what_to_recompile.getText().trim();
            if (!current.isEmpty() && !targets.contains(current)) targets.add(current);

            if (targets.isEmpty()) {
                main_frame.appendToLog("No decompiled target selected. Add one with + or decompile an APK first.\n", "warning");
                buttonToggle.accept(true);
                return;
            }
            new Thread(() -> {
                try {
                    network_tools.send_metric_data("Recompile Event");
                    run_apktool_recompile_all(targets);
                } catch (Throwable th) {
                    main_frame.appendToLog("Recompile pass failed: " + th.getMessage() + "\n", "error");
                } finally {
                    buttonToggle.accept(true);
                }
            }, "KIT-recompile-all").start();
        });

        openDecompiledBtn.addActionListener(e21 -> {
            String path = what_to_recompile.getText();
            if (path == null || path.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set\n", "debug");
                return;
            }
            try {
                main_frame.appendToLog("Opening decompiled apks directory : " + path, "result");
                Desktop.getDesktop().open(new File(path));
            } catch (Exception ex) {
                main_frame.appendToLog("Failed to open folder: " + ex.getMessage(), "error");
            }
        });
        openCompiledBtn.addActionListener(e22 -> {
            try {
                String base_path = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Compiled" + File.separator;
                Desktop.getDesktop().open(new File(base_path));
                main_frame.appendToLog("Opening compiled apks directory : " + base_path, "result");
            } catch (Exception ex) {
                main_frame.appendToLog("Failed to open compiled folder: " + ex.getMessage(), "error");
            }
        });
        apktool_helper.checkHeapUsage();
        // One-shot preload at boot if a cached decompiled target exists.
        // File I/O runs off the EDT; tryPreloadModifySection publishes UI updates via invokeLater.
        String bootDir = what_to_recompile.getText().trim();
        if (!bootDir.isEmpty()) {
            final String bootDirFinal = bootDir;
            Thread preloadThread = new Thread(() -> tryPreloadModifySection(bootDirFinal), "ApkBox-Preload");
            preloadThread.setDaemon(true);
            preloadThread.start();
        }
        // Ensure section visibility matches checkbox states (item events may not fire for initial false values)
        applySectionVisibility();
        return (JPanel) wrapCard("APKTool", apktool_panel);
    }

    private static void tryPreloadModifySection(String dir) {
        if (dir == null || dir.trim().isEmpty()) return;
        String trimmed = dir.trim();
        if (trimmed.equals(lastPreloadedModifyPath)) return;
        if (currentProcess != null) return;
        File mf = new File(trimmed, "AndroidManifest.xml");
        if (!mf.exists()) return;
        try {
            String xml = new String(Files.readAllBytes(mf.toPath()));
            String pkg = apktool_decompiled_scanner.extractAttribute(xml, "package");
            String ver = apktool_decompiled_scanner.extractAttribute(xml, "android:versionName");
            String code = apktool_decompiled_scanner.extractAttribute(xml, "android:versionCode");
            boolean isDebuggable = xml.contains("android:debuggable=\"true\"");
            SwingUtilities.invokeLater(() -> {
                try {
                    if (pkg != null && pkgField != null) pkgField.setText(pkg);
                    if (ver != null && verField != null) verField.setText(ver);
                    if (code != null && verCodeField != null) verCodeField.setText(code);
                    String name = new File(trimmed).getName();
                    if (apkNameField != null) apkNameField.setText(name);
                    if (appTitleLabel != null) appTitleLabel.setText(name);
                    if (debuggableCombo != null) debuggableCombo.setSelectedItem(isDebuggable ? "true" : "false");
                    loadIconPreview(trimmed);
                    lastPreloadedModifyPath = trimmed;
                } catch (Exception ex) {
                    main_frame.appendToLog("Preload UI update failed: " + ex.getMessage() + "\n", "error");
                }
                //                main_frame.appendToLog("Modify APK section is now ready (auto-loaded from manifest).\n", "info");
            });
        } catch (Exception ignored) {}
    }

    private static void handleNewRecompileSelection(String dir) {
        if (dir == null || dir.trim().isEmpty()) return;
        String trimmed = dir.trim();
        File mf = new File(trimmed, "AndroidManifest.xml");
        if (!mf.exists()) {
            main_frame.appendToLog("No AndroidManifest.xml in: " + trimmed + " - not a valid decompiled APK\n", "error");
            return;
        }
        main_frame.appendToLog("=== APK PARSE STARTED ===\n", "important");
        main_frame.appendToLog("Parsing APK at: " + trimmed + "\n", "info");
        main_frame.appendToLog("Step 1/3 - Loading Modify APK fields from manifest...\n", "debug");
        tryPreloadModifySection(trimmed);
        main_frame.appendToLog("Modify APK: package, version, icon, debuggable loaded\n", "debug");
        try {
            main_frame.appendToLog("Step 2/3 - Loading Permission Editor from manifest...\n", "debug");
            apktool_decompiled_scanner.loadPermissionsFromManifest(trimmed, permTableModel);
            main_frame.appendToLog("Permission Editor: " + permTableModel.getRowCount() + " permissions loaded\n", "debug");
            main_frame.appendToLog("Step 3/3 - Populating Scan panel (manifest, version, debuggable, IL2CPP, protection libs)...\n", "debug");
            String xml = new String(Files.readAllBytes(mf.toPath()));
            String pkg = apktool_decompiled_scanner.extractAttribute(xml, "package");
            String ver = apktool_decompiled_scanner.extractAttribute(xml, "android:versionName");
            String code = apktool_decompiled_scanner.extractAttribute(xml, "android:versionCode");
            boolean dbg = xml.contains("android:debuggable=\"true\"");
            SwingUtilities.invokeLater(() -> {
                try { scanPkgField.setText(pkg != null ? pkg : ""); } catch(Exception ignored){}
                try { scanVerField.setText(ver != null ? ver : ""); } catch(Exception ignored){}
                try { scanVerCodeField.setText(code != null ? code : ""); } catch(Exception ignored){}
                debugStatusLabel.setText(dbg ? "YES" : "NO");
                debugStatusLabel.setForeground(dbg ? app_theme.good() : app_theme.muted());
            });
            main_frame.appendToLog("Scan panel: package=" + pkg + " version=" + ver + " code=" + code + " debuggable=" + dbg + "\n", "debug");
            apktool_helper.updateBadges(trimmed);
            main_frame.appendToLog("=== APK PARSE SUCCESS ===\n", "result");
            main_frame.appendToLog("Modify APK [OK]  Permission Editor [OK]  Scan [OK] - all fields populated for " + new File(trimmed).getName() + " (use SCAN for 6-phase detailed log)\n", "result");
        } catch (Exception ex) {
            main_frame.appendToLog("APK parse failed: " + ex.getMessage() + "\n", "ignore");
        }
    }

    ///

    /**
     * Single source of truth for which heavy APK Tool cards are shown. The row-8
     * section checkboxes fully control visibility so they always respond when
     * clicked; individual controls stay disabled until a target is loaded.
     */
    public static void applySectionVisibility() {
        boolean showModify = showModifyApkCheckbox == null || showModifyApkCheckbox.isSelected();
        boolean showPermissions = showPermissionsCheckbox == null || showPermissionsCheckbox.isSelected();
        boolean showScan = showScanCheckbox == null || showScanCheckbox.isSelected();

        if (modifyApkCard != null) modifyApkCard.setVisible(showModify);
        if (permissionCard != null) permissionCard.setVisible(showPermissions);
        if (bypassesPanel != null) bypassesPanel.setVisible(showModify || showPermissions);
        if (scanPatchPanel != null) scanPatchPanel.setVisible(showScan);

        Container bypassParent = bypassesPanel != null ? bypassesPanel.getParent() : null;
        if (bypassParent != null) { bypassParent.revalidate(); bypassParent.repaint(); }
        Container scanParent = scanPatchPanel != null ? scanPatchPanel.getParent() : null;
        if (scanParent != null) { scanParent.revalidate(); scanParent.repaint(); }
    }

    private static JPanel createBypassAndPermissionPanel() {
        JPanel container = new JPanel(new GridBagLayout());
        GridBagConstraints ec = new GridBagConstraints();
        ec.fill = 2;
        ec.weightx = 1.0d;
        ec.insets = new Insets(4, 4, 4, 4);
        JPanel bypassPanelInner = new JPanel(new GridBagLayout());
        bypassPanelInner.setOpaque(false);
        bypassPanelInner.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints bc = new GridBagConstraints();
        bc.fill = 2;
        bc.insets = new Insets(2, 4, 2, 4);
        bc.weightx = 1.0d;
        // -- Header: App icon (80x80) first + Application name as title (neatly) --
        iconPreviewLabel = new JLabel();
        iconPreviewLabel.setPreferredSize(new Dimension(80, 80));
        iconPreviewLabel.setMinimumSize(new Dimension(80, 80));
        iconPreviewLabel.setMaximumSize(new Dimension(80, 80));
        iconPreviewLabel.setBorder(BorderFactory.createLineBorder(app_theme.separator(), 1));
        iconPreviewLabel.setHorizontalAlignment(SwingConstants.CENTER);
        iconPreviewLabel.setVerticalAlignment(SwingConstants.CENTER);
        iconPreviewLabel.setText("?");
        iconPreviewLabel.setFont(new Font("SansSerif", Font.PLAIN, 10));
        iconPreviewLabel.setForeground(app_theme.muted());
        appTitleLabel = new JLabel("Application");
        appTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 18));
        appTitleLabel.setForeground(app_theme.text());
        JLabel appSubtitleLabel = new JLabel("Modify APK");
        appSubtitleLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        appSubtitleLabel.setForeground(app_theme.muted());
        JPanel titleStack = new JPanel();
        titleStack.setLayout(new BoxLayout(titleStack, BoxLayout.Y_AXIS));
        titleStack.setOpaque(false);
        titleStack.add(appTitleLabel);
        titleStack.add(appSubtitleLabel);
        JPanel headerPanel = new JPanel(new BorderLayout(12, 0));
        headerPanel.setOpaque(false);
        headerPanel.setBorder(new EmptyBorder(2, 2, 8, 2));
        headerPanel.add(iconPreviewLabel, BorderLayout.WEST);
        headerPanel.add(titleStack, BorderLayout.CENTER);
        bc.gridx = 0; bc.gridy = 0; bc.gridwidth = 3; bc.weightx = 1.0d;
        bypassPanelInner.add(headerPanel, bc);
        bc.gridwidth = 1;
        // Keep header in sync with apkNameField
        pkgField = new JTextField(15);
        pkgField.setToolTipText("New package name (e.g. com.example.app)");
        verField = new JTextField(15);
        verField.setToolTipText("New version name (e.g. 2.0)");
        verCodeField = new JTextField(8);
        verCodeField.setToolTipText("New version code (e.g. 2)");
        apkNameField = new JTextField(15);
        apkNameField.setToolTipText("Output APK filename (without .apk)");
        iconField = new JTextField(15);
        iconField.setToolTipText("Path to new icon PNG/JPG file");
        iconBrowseBtn = app_theme.outlineButton("Browse");
        iconBrowseBtn.setPreferredSize(new Dimension(80, 26));
        Font labelFont = new Font(Font.SANS_SERIF, 1, 12);
        bc.gridwidth = 1;
        bc.weightx = 0.0d;
        bc.gridx = 0;
        bc.gridy = 1;
        JLabel pkgLabel = new JLabel("Package:");
        pkgLabel.setFont(labelFont);
        bypassPanelInner.add(pkgLabel, bc);
        bc.gridx = 1;
        bc.weightx = 1.0d;
        bypassPanelInner.add(pkgField, bc);
        bc.gridx = 2;
        bc.weightx = 0.0d;
        bypassPanelInner.add(new JLabel(""), bc);
        int row = 2;
        bc.gridx = 0;
        bc.gridy = row;
        JLabel verLabel = new JLabel("Version:");
        verLabel.setFont(labelFont);
        bypassPanelInner.add(verLabel, bc);
        bc.gridx = 1;
        bc.weightx = 1.0d;
        bypassPanelInner.add(verField, bc);
        bc.gridx = 2;
        bc.weightx = 0.0d;
        bypassPanelInner.add(new JLabel(""), bc);
        int row2 = row + 1;
        bc.gridx = 0;
        bc.gridy = row2;
        JLabel codeLabel = new JLabel("Code:");
        codeLabel.setFont(labelFont);
        bypassPanelInner.add(codeLabel, bc);
        bc.gridx = 1;
        bc.weightx = 1.0d;
        bypassPanelInner.add(verCodeField, bc);
        bc.gridx = 2;
        bc.weightx = 0.0d;
        bypassPanelInner.add(new JLabel(""), bc);
        int row3 = row2 + 1;
        bc.gridx = 0;
        bc.gridy = row3;
        JLabel debugLabel = new JLabel("Debuggable:");
        debugLabel.setFont(labelFont);
        bypassPanelInner.add(debugLabel, bc);
        bc.gridx = 1;
        bc.weightx = 1.0d;
        debuggableCombo = new JComboBox<>(new String[]{"false", "true"});
        debuggableCombo.setToolTipText("Set android:debuggable flag in AndroidManifest.xml");
        debuggableCombo.setSelectedItem("false");
        bypassPanelInner.add(debuggableCombo, bc);
        bc.gridx = 2;
        bc.weightx = 0.0d;
        bypassPanelInner.add(new JLabel(""), bc);
        int row4 = row3 + 1;
        bc.gridx = 0;
        bc.gridy = row4;
        JLabel nameLabel = new JLabel("APK Name:");
        nameLabel.setFont(labelFont);
        bypassPanelInner.add(nameLabel, bc);
        bc.gridx = 1;
        bc.weightx = 1.0d;
        bypassPanelInner.add(apkNameField, bc);
        bc.gridx = 2;
        bc.weightx = 0.0d;
        bypassPanelInner.add(new JLabel(""), bc);
        // sync title label with apk name field
        apkNameField.getDocument().addDocumentListener(new DocumentListener(){
            void sync(){ String t = apkNameField.getText().trim(); if(!t.isEmpty()) appTitleLabel.setText(t); else appTitleLabel.setText("Application"); }
            public void insertUpdate(DocumentEvent e){ sync(); }
            public void removeUpdate(DocumentEvent e){ sync(); }
            public void changedUpdate(DocumentEvent e){ sync(); }
        });
        int row5 = row4 + 1;
        bc.gridx = 0;
        bc.gridy = row5;
        JLabel iconLabel = new JLabel("Icon Path:");
        iconLabel.setFont(labelFont);
        bypassPanelInner.add(iconLabel, bc);
        JPanel iconRowPanel = new JPanel(new BorderLayout(4, 0));
        iconRowPanel.setOpaque(false);
        iconRowPanel.add(iconField, BorderLayout.CENTER);
        bc.gridx = 1;
        bc.weightx = 1.0d;
        bypassPanelInner.add(iconRowPanel, bc);
        bc.gridx = 2;
        bc.weightx = 0.0d;
        bypassPanelInner.add(iconBrowseBtn, bc);
        updateAllBtn = app_theme.primaryButton("Update All");
        updateAllBtn.setFont(updateAllBtn.getFont().deriveFont(1, 12.0f));
        updateAllBtn.setPreferredSize(new Dimension(100, 28));
        refreshBtn = app_theme.outlineButton("Refresh");
        refreshBtn.setPreferredSize(new Dimension(100, 28));
        bc.gridx = 0;
        bc.gridy = row5 + 1;
        bc.gridwidth = 3;
        bc.weightx = 1.0d;
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btnRow.setOpaque(false);
        btnRow.add(updateAllBtn);
        btnRow.add(refreshBtn);
        bypassPanelInner.add(btnRow, bc);
        // wrap Modify APK inner into RoundedCard
        JComponent bypassCard = wrapCard("Modify APK", bypassPanelInner);
        modifyApkCard = bypassCard;
        JPanel permPanelInner = new JPanel(new GridBagLayout());
        permPanelInner.setOpaque(false);
        permPanelInner.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints pc = new GridBagConstraints();
        pc.fill = GridBagConstraints.BOTH;
        pc.insets = new Insets(2, 4, 2, 4);
        pc.weightx = 1.0d;
        pc.weighty = 1.0d;
        permTableModel = new DefaultTableModel(new String[]{"Android Permission"}, 0);
        permTable = new JTable(permTableModel);
        permTable.setFillsViewportHeight(true);
        JScrollPane permScroll = new JScrollPane(permTable);
        permScroll.setPreferredSize(new Dimension(480, 220));
        permScroll.setMinimumSize(new Dimension(400, 150));
        pc.gridx = 0;
        pc.gridy = 0;
        pc.gridwidth = 4;
        pc.weighty = 1.0d;
        permPanelInner.add(permScroll, pc);
        pc.weighty = 0.0d;
        addPermBtn = app_theme.outlineButton("Add");
        editPermBtn = app_theme.outlineButton("Edit");
        removePermBtn = app_theme.outlineButton("Remove");
        savePermBtn = app_theme.outlineButton("Save");
        JPanel permBtnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        permBtnRow.setOpaque(false);
        permBtnRow.add(addPermBtn);
        permBtnRow.add(editPermBtn);
        permBtnRow.add(removePermBtn);
        permBtnRow.add(savePermBtn);
        pc.gridy = 1;
        pc.gridwidth = 4;
        pc.fill = 2;
        permPanelInner.add(permBtnRow, pc);
        JComponent permCard = wrapCard("Permission Editor", permPanelInner);
        permissionCard = permCard;
        ec.gridx = 0;
        ec.gridy = 0;
        container.add(bypassCard, ec);
        ec.gridy = 1;
        container.add(permCard, ec);
        bypassesPanel = container;
        return container;
    }

    ///

    private static void addApkToolSection(JPanel panel, GridBagConstraints gbc, String cachedDecompile, String cachedRecompile) {

        decompileTargets = new DefaultListModel<>();
        recompileTargets = new DefaultListModel<>();
        what_to_recompile = new JTextField();

        // Keep the active APK path as internal state for existing decompile actions.
        // The visible input is the same queue/list control used by Recompile.
        apkPathField = new JTextField();
        String cachedDecompileList = main_frame.cacheManager.read_from_cache("decompile_paths_list");
        String decompileCache = (cachedDecompileList != null && !cachedDecompileList.trim().isEmpty())
                ? cachedDecompileList : cachedDecompile;
        if (decompileCache != null && !decompileCache.trim().isEmpty()) {
            for (String entry : decompileCache.split("\\|")) {
                String path = entry.trim();
                if (!path.isEmpty() && !containsPath(decompileTargets, path)) {
                    decompileTargets.addElement(path);
                }
            }
        }
        if (decompileTargets.size() > 0) {
            apkPathField.setText(decompileTargets.get(0));
        }

        // ===================== Row 1: Decompile targets card =====================
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weightx = 1.0d;
        gbc.weighty = 0.0d;

        app_theme.RoundedCard decompileCard = app_theme.innerCard("Applications To Decompile", buildTargetListCard(
                decompileTargets, "apk_to_decompile", true));
        panel.add(decompileCard, gbc);

        // ===================== Row 2: Recompile targets card =====================
        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weightx = 1.0d;
        gbc.weighty = 1.0d;

        app_theme.RoundedCard recompileCard = app_theme.innerCard("Applications To Recompile", buildTargetListCard(
                recompileTargets, "apk_to_recompile", false));
        panel.add(recompileCard, gbc);
        gbc.weighty = 0.0d;

        // Row 3: Checkboxes (left-aligned)
        gbc.gridx = 0;
        gbc.gridy = 3;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0d;
        gbc.weighty = 0.0d;

        include_res_checkbox = new JCheckBox("Include resources (res/)");
        include_res_checkbox.setToolTipText("Uncheck to skip decoding resources (--no-res). Produces cleaner smali but can't rebuild without resources");
        include_res_checkbox.setSelected(main_frame.cacheManager.loadCheckbox("include_res", true));
        include_res_checkbox.addItemListener(e3 -> {
            main_frame.cacheManager.saveCheckbox("include_res", include_res_checkbox);
        });
        zipalignSignCheckbox = new JCheckBox("Zipalign + Sign");
        zipalignSignCheckbox.setToolTipText("Run zipalign and apksigner after building. Uncheck to skip for faster debugging cycles");
        zipalignSignCheckbox.setSelected(main_frame.cacheManager.loadCheckbox("zipalign_sign", true));
        zipalignSignCheckbox.addItemListener(e4 -> {
            main_frame.cacheManager.saveCheckbox("zipalign_sign", zipalignSignCheckbox);
        });
        JPanel checkboxPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        checkboxPanel.add(include_res_checkbox);
        checkboxPanel.add(Box.createHorizontalStrut(20));
        checkboxPanel.add(zipalignSignCheckbox);
        panel.add(checkboxPanel, gbc);
        gbc.gridwidth = 1;

        // Row 4: Keystore (left-aligned with checkbox start)
        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 3;
        gbc.anchor = GridBagConstraints.WEST;
        panel.add(keystorePanel(), gbc);
        gbc.gridwidth = 1;
        gbc.anchor = GridBagConstraints.CENTER;

        // Row 5: OwlCat Research button (full width) - uses harness_provider_store
        gbc.gridx = 0;
        gbc.gridy = 5;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0d;
        panel.add(owlCatResearchBtn(), gbc);
        gbc.gridwidth = 1;

        // Row 4: Keystore (left-aligned with checkbox start)
        customKeystoreCheckbox = new JCheckBox("Custom Keystore");
        customKeystoreCheckbox.setToolTipText("Use a custom keystore for signing instead of the default anvil_default_keystore.jks");
        customKeystoreCheckbox.setSelected(main_frame.cacheManager.loadCheckbox("custom_keystore", false));
        customKeystoreCheckbox.addItemListener(e5 -> {
            main_frame.cacheManager.saveCheckbox("custom_keystore", customKeystoreCheckbox);
            keystorePathField.setEnabled(customKeystoreCheckbox.isSelected());
        });
        String defaultKeystore = tool("anvil_default_keystore.jks");
        String cachedKeystore = main_frame.cacheManager.read_from_cache("keystore_path");
        keystorePathField = new JTextField(cachedKeystore != null ? cachedKeystore : defaultKeystore, 35);
        keystorePathField.setToolTipText("Path to your .jks keystore file. Default is anvil_default_keystore.jks in Resources");
        keystorePathField.setEnabled(customKeystoreCheckbox.isSelected());
        keystorePathField.addFocusListener(new FocusAdapter() {
            public void focusLost(FocusEvent e6) {
                main_frame.cacheManager.write_to_cache("keystore_path", apktool_wrapper.keystorePathField.getText());
            }
        });
        JButton browseKeystoreBtn = app_theme.outlineButton("Browse");
        browseKeystoreBtn.setPreferredSize(new Dimension(100, 34));
        browseKeystoreBtn.setToolTipText("Browse for a .jks keystore file");
        browseKeystoreBtn.addActionListener(e6 -> {
            JFileChooser fc = local_storage.chooser(keystorePathField.getText(), JFileChooser.FILES_ONLY, "Select keystore");
            fc.setFileFilter(new FileNameExtensionFilter("Keystore files (*.jks)", new String[]{"jks"}));
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                keystorePathField.setText(fc.getSelectedFile().getAbsolutePath());
                main_frame.cacheManager.write_to_cache("keystore_path", keystorePathField.getText());
            }
        });
        JPanel keystorePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        keystorePanel.add(customKeystoreCheckbox);
        keystorePanel.add(Box.createHorizontalStrut(8));
        keystorePanel.add(keystorePathField);
        keystorePanel.add(Box.createHorizontalStrut(6));
        keystorePanel.add(browseKeystoreBtn);
        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 3;
        gbc.anchor = GridBagConstraints.WEST;
        panel.add(keystorePanel, gbc);
        gbc.gridwidth = 1;
        gbc.anchor = GridBagConstraints.CENTER;

        // Row 5: OwlCat Research button (full width) - uses harness_provider_store
        gbc.gridx = 0;
        gbc.gridy = 5;
        gbc.gridwidth = 3;
        JButton owlCatResearchBtn = owlCatResearchBtn();
        owlCatResearchBtn.addActionListener(ge -> {
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set. Decompile an APK first.\n", "debug");
                return;
            }
            if (!main_frame.requireAiKey(panel, "OwlCat Research")) return;
            owlCatResearchBtn.setEnabled(false);
            new Thread(() -> {
                try {
                    File mf = new File(dir, "AndroidManifest.xml");
                    if (!mf.exists()) {
                        SwingUtilities.invokeLater(() -> {
                            main_frame.appendToLog("AndroidManifest.xml not found.\n", "error");
                            owlCatResearchBtn.setEnabled(true);
                        });
                        return;
                    }
                    String xml = new String(Files.readAllBytes(mf.toPath()));
                    String pkgName = apktool_decompiled_scanner.extractAttribute(xml, "package");
                    String version = apktool_decompiled_scanner.extractAttribute(xml, "android:versionName");
                    if (pkgName == null || pkgName.isEmpty()) {
                        SwingUtilities.invokeLater(() -> {
                            main_frame.appendToLog("Could not extract package name from manifest.\n", "error");
                            owlCatResearchBtn.setEnabled(true);
                        });
                        return;
                    }
                    boolean hasIl2Cpp = apktool_helper.detectIl2Cpp(dir);
                    StringBuilder scanInfo = new StringBuilder();
                    scanInfo.append("IL2CPP: ").append(hasIl2Cpp ? "YES (Unity il2cpp game detected)" : "No").append("\n");
                    String libDirPath = dir + File.separator + "lib";
                    File libDir = new File(libDirPath);
                    if (libDir.exists() && libDir.isDirectory()) {
                        File[] abiDirs = libDir.listFiles(File::isDirectory);
                        if (abiDirs != null) {
                            for (File abi : abiDirs) {
                                File libil2cpp = new File(abi, "libil2cpp.so");
                                if (libil2cpp.exists()) {
                                    scanInfo.append("libil2cpp.so found in: ").append(abi.getName()).append("\n");
                                    scanInfo.append("libil2cpp size: ").append(libil2cpp.length()).append(" bytes\n");
                                }
                            }
                        }
                    }
                    main_frame.appendToLog("Requesting OwlCat analysis for package: " + pkgName + "\n", "ai");
                    String analysis = analyze_apk_package(pkgName, version != null ? version : "", scanInfo.toString());
                    if (analysis != null && !analysis.isEmpty()) {
                        final String result = analysis;
                        final boolean il2cpp = hasIl2Cpp;
                        SwingUtilities.invokeLater(() -> {
                            showOwlCatAnalysisDialog(result, pkgName, dir, il2cpp);
                            main_frame.appendToLog("OwlCat analysis complete for " + pkgName + "\n", "ai");
                            owlCatResearchBtn.setEnabled(true);
                        });
                    } else {
                        SwingUtilities.invokeLater(() -> {
                            main_frame.appendToLog("OwlCat returned no analysis. Check OwlCat provider/model.\n", "error");
                            owlCatResearchBtn.setEnabled(true);
                        });
                    }
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        main_frame.appendToLog("OwlCat research failed: " + ex.getMessage() + "\n", "error");
                        owlCatResearchBtn.setEnabled(true);
                    });
                }
            }).start();
        });
        panel.add(owlCatResearchBtn, gbc);
        gbc.gridwidth = 1;

        // Row 6: Actions (Decompile / Recompile)
        gbc.gridx = 0;
        gbc.gridy = 6;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0d;

        decompileBtn = new FireButton("Decompile");
        decompileBtn.setPreferredSize(new Dimension(150, 34));
        decompileBtn.setToolTipText("Decompile the selected APK to smali using ApkTool. Output goes to ApkBox_Environment/Decompiled/");
        recompileBtn = new IceButton("Recompile");
        recompileBtn.setPreferredSize(new Dimension(150, 34));
        recompileBtn.setToolTipText("Rebuild every decompiled target in the list: apktool build -> zipalign -> apksigner");
        updateRecompileLabel();
        updateDecompileLabel();
        JPanel actionPanel = new JPanel(new GridLayout(1, 2, 8, 0));
        actionPanel.setOpaque(false);
        actionPanel.add(decompileBtn);
        actionPanel.add(recompileBtn);
        panel.add(actionPanel, gbc);
        gbc.gridwidth = 1;

        // Row 7: Open folders
        gbc.gridx = 0;
        gbc.gridy = 7;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(openFoldersPanel(), gbc);
        gbc.gridwidth = 1;

        // Row 8: Section toggles - unchecked sections collapse to conserve space
        gbc.gridx = 0;
        gbc.gridy = 8;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;
        panel.add(sectionTogglePanel(), gbc);
        gbc.gridwidth = 1;
        gbc.anchor = GridBagConstraints.CENTER;

        // The bottom filler row is added by addExtrasContainer after the
        // Modify APK / Permission Editor / Scan cards, so they stretch to the
        // full panel width instead of snapping to their preferred size.

        // Controlled buttons for toggle
        List<JButton> controlledButtons = Arrays.asList(decompileBtn, recompileBtn, openDecompiledBtn, openCompiledBtn);
        buttonToggle = enabled -> {
            SwingUtilities.invokeLater(() -> {
                Iterator it = controlledButtons.iterator();
                while (it.hasNext()) {
                    JButton btn = (JButton) it.next();
                    btn.setEnabled(enabled.booleanValue());
                }
            });
        };

    }

    private static boolean containsPath(DefaultListModel<String> model, String path) {
        if (model == null || path == null) return false;
        String candidate = new File(path).getAbsolutePath();
        for (int i = 0; i < model.size(); i++) {
            String existing = model.get(i);
            if (existing != null && new File(existing).getAbsolutePath().equalsIgnoreCase(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a target-list card: label on the left, scrollable JList in the center,
     * + / - buttons on the right. Returns a RoundedCard ready to add to a parent.
     */
    private static app_theme.RoundedCard buildTargetListCard(DefaultListModel<String> model,
                                                             String cacheKey, boolean isDecompile) {
        // Vertical layout: target list first, full-width queue actions underneath.
        JPanel inner = new JPanel(new BorderLayout(0, 7));
        inner.setOpaque(false);

        DefaultListModel<String> modelRef = model;
        JList<String> list = new JList<>(modelRef);
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setToolTipText("List of targets. Select one to use for operations.");
        list.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            String sel = list.getSelectedValue();
            if (sel != null) {
                if (isDecompile) {
                    apkPathField.setText(sel);
                    main_frame.cacheManager.write_to_cache("apk_to_decompile", sel);
                } else {
                    what_to_recompile.setText(sel);
                    main_frame.cacheManager.write_to_cache("apk_to_recompile", sel);
                }
            }
        });

        if (modelRef.size() > 0) {
            list.setSelectedIndex(0);
        }

        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(300, 100));
        scroll.setMinimumSize(new Dimension(200, 80));
        inner.add(scroll, BorderLayout.CENTER);

        // Two equal-width controls sit below the list and span the available width.
        JPanel btnPanel = new JPanel(new GridLayout(1, 2, 8, 0));
        btnPanel.setOpaque(false);
        JButton addBtn = gritty_press.grittyOutlineButton(isDecompile ? "+  ADD APKs" : "+  ADD FOLDER");
        addBtn.setToolTipText(isDecompile ? "Add one or more APK files to the decompile queue"
                : "Add a decoded ApkTool project folder");
        addBtn.setPreferredSize(new Dimension(100, 34));
        addBtn.addActionListener(e -> {
            String last = list.getSelectedValue();
            if (last == null || last.trim().isEmpty()) {
                last = local_storage.get_default_path() + "ApkBox_Environment" + File.separator +
                        (isDecompile ? "Decompiled" : "Compiled") + File.separator;
            }
            JFileChooser fc = local_storage.chooser(last, isDecompile ? JFileChooser.FILES_ONLY : JFileChooser.DIRECTORIES_ONLY,
                    isDecompile ? "Select APK files to decompile" : "Select decompiled target folder");
            if (isDecompile) {
                fc.setFileFilter(new FileNameExtensionFilter("APK files (*.apk)", "apk"));
                fc.setMultiSelectionEnabled(true);
            }
            if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                List<String> addedPaths = new ArrayList<>();
                if (isDecompile) {
                    File[] selectedFiles = fc.getSelectedFiles();
                    if (selectedFiles == null || selectedFiles.length == 0) {
                        File selected = fc.getSelectedFile();
                        if (selected != null) selectedFiles = new File[]{selected};
                    }
                    if (selectedFiles != null) {
                        for (File selected : selectedFiles) {
                            if (selected == null) continue;
                            String path = selected.getAbsolutePath();
                            if (!path.toLowerCase().endsWith(".apk")) {
                                main_frame.appendToLog("Skipped non-APK file: " + path + "\n", "warning");
                                continue;
                            }
                            if (!containsPath(modelRef, path)) {
                                modelRef.addElement(path);
                                addedPaths.add(path);
                            }
                        }
                    }
                } else {
                    File selected = fc.getSelectedFile();
                    if (selected != null) {
                        String path = selected.getAbsolutePath();
                        if (!containsPath(modelRef, path)) {
                            modelRef.addElement(path);
                            addedPaths.add(path);
                        }
                    }
                }

                if (!addedPaths.isEmpty()) {
                    int[] selectedIndices = new int[addedPaths.size()];
                    for (int i = 0; i < addedPaths.size(); i++) {
                        selectedIndices[i] = modelRef.indexOf(addedPaths.get(i));
                    }
                    list.setSelectedIndices(selectedIndices);
                }

                if (isDecompile) {
                    persistDecompileTargets(modelRef);
                    updateDecompileLabel();
                } else {
                    persistRecompilePaths(modelRef);
                    updateRecompileLabel();
                }
            }
        });
        JButton removeBtn = gritty_press.grittyOutlineButton("-  REMOVE SELECTED");
        removeBtn.setToolTipText(isDecompile ? "Remove all selected APKs from the decompile queue"
                : "Remove all selected decoded project folders");
        removeBtn.setPreferredSize(new Dimension(100, 34));
        removeBtn.addActionListener(e -> {
            int[] selectedIndices = list.getSelectedIndices();
            if (selectedIndices.length == 0) return;

            // Remove from the end so earlier selected indexes remain valid.
            for (int i = selectedIndices.length - 1; i >= 0; i--) {
                modelRef.remove(selectedIndices[i]);
            }

            if (modelRef.size() > 0) {
                int nextIndex = Math.min(selectedIndices[0], modelRef.size() - 1);
                list.setSelectedIndex(nextIndex);
                String next = modelRef.getElementAt(nextIndex);
                if (isDecompile) {
                    apkPathField.setText(next);
                } else {
                    what_to_recompile.setText(next);
                    tryPreloadModifySection(next);
                }
            } else if (isDecompile) {
                apkPathField.setText("");
            } else {
                what_to_recompile.setText("");
            }

            if (isDecompile) {
                persistDecompileTargets(modelRef);
                updateDecompileLabel();
            } else {
                persistRecompilePaths(modelRef);
                updateRecompileLabel();
            }
        });
        btnPanel.add(addBtn);
        btnPanel.add(removeBtn);
        inner.add(btnPanel, BorderLayout.SOUTH);

        app_theme.RoundedCard card = new app_theme.RoundedCard(12, app_theme.innerCardBg(), app_theme.innerBorder(),
                false, app_theme.CARD_PAD);
        card.setLayout(new BorderLayout());
        card.add(inner, BorderLayout.CENTER);
        return card;
    }

    private static JPanel keystorePanel() {
        customKeystoreCheckbox = new JCheckBox("Custom Keystore");
        customKeystoreCheckbox.setToolTipText("Use a custom keystore for signing instead of the default keystore");
        customKeystoreCheckbox.setSelected(main_frame.cacheManager.loadCheckbox("custom_keystore", false));
        customKeystoreCheckbox.addItemListener(e5 -> {
            main_frame.cacheManager.saveCheckbox("custom_keystore", customKeystoreCheckbox);
            keystorePathField.setEnabled(customKeystoreCheckbox.isSelected());
        });
        String defaultKeystore = tool("keystore_default.jks");
        String cachedKeystore = main_frame.cacheManager.read_from_cache("keystore_path");
        keystorePathField = new JTextField(cachedKeystore != null ? cachedKeystore : defaultKeystore, 35);
        keystorePathField.setToolTipText("Path to your .jks keystore file. Default is the default keystore in Resources");
        keystorePathField.setEnabled(customKeystoreCheckbox.isSelected());
        keystorePathField.addFocusListener(new FocusAdapter() {
            public void focusLost(FocusEvent e6) {
                main_frame.cacheManager.write_to_cache("keystore_path", keystorePathField.getText());
            }
        });
        JButton browseKeystoreBtn = app_theme.outlineButton("Browse");
        browseKeystoreBtn.setPreferredSize(new Dimension(100, 34));
        browseKeystoreBtn.setToolTipText("Browse for a .jks keystore file");
        browseKeystoreBtn.addActionListener(e6 -> {
            JFileChooser fc = local_storage.chooser(keystorePathField.getText(), JFileChooser.FILES_ONLY, "Select keystore");
            fc.setFileFilter(new FileNameExtensionFilter("Keystore files (*.jks)", "jks"));
            if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                keystorePathField.setText(fc.getSelectedFile().getAbsolutePath());
                main_frame.cacheManager.write_to_cache("keystore_path", keystorePathField.getText());
            }
        });
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        panel.add(customKeystoreCheckbox);
        panel.add(Box.createHorizontalStrut(8));
        panel.add(keystorePathField);
        panel.add(Box.createHorizontalStrut(6));
        panel.add(browseKeystoreBtn);
        return panel;
    }

    private static JPanel openFoldersPanel() {
        openDecompiledBtn = gritty_press.grittyOutlineButton("Open Decompiled Folder");
        openDecompiledBtn.setPreferredSize(new Dimension(150, 34));
        openDecompiledBtn.setToolTipText("Open the decompiled output folder in Explorer to browse smali, resources, and manifest");
        openCompiledBtn = gritty_press.grittyOutlineButton("Open Compiled Folder");
        openCompiledBtn.setPreferredSize(new Dimension(150, 34));
        openCompiledBtn.setToolTipText("Open the compiled APK output folder - finished APKs are placed here after recompilation");
        JPanel panel = new JPanel(new GridLayout(1, 2, 8, 0));
        panel.setOpaque(false);
        panel.add(openDecompiledBtn);
        panel.add(openCompiledBtn);
        return panel;
    }

    /**
     * Brings the section toggle row back to the top of the scroll viewport when
     * a section is enabled, so the newly shown card is visible instead of
     * expanding below the fold after the content collapsed.
     */
    private static void scrollSectionIntoView(JComponent anchor) {
        if (anchor == null) return;
        SwingUtilities.invokeLater(() -> {
            JScrollPane scrollPane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, anchor);
            if (scrollPane == null) return;
            // Force the view to recompute its preferred height before scrolling.
            scrollPane.validate();
            JViewport viewport = scrollPane.getViewport();
            Component view = viewport.getView();
            if (view == null) return;
            Point p = SwingUtilities.convertPoint(anchor, 0, 0, view);
            int maxY = Math.max(0, view.getHeight() - viewport.getExtentSize().height);
            int y = Math.max(0, Math.min(p.y - 6, maxY));
            viewport.setViewPosition(new Point(viewport.getViewPosition().x, y));
        });
    }

    private static JPanel sectionTogglePanel() {
        showModifyApkCheckbox = new JCheckBox("Modify APK");
        showModifyApkCheckbox.setToolTipText("Show the Modify APK card (package, version, debuggable, name, icon). Uncheck to hide this section");
        showModifyApkCheckbox.setSelected(main_frame.cacheManager.loadCheckbox("section_modify_apk", true));
        showModifyApkCheckbox.addItemListener(e7 -> {
            main_frame.cacheManager.saveCheckbox("section_modify_apk", showModifyApkCheckbox);
            applySectionVisibility();
            if (showModifyApkCheckbox.isSelected()) scrollSectionIntoView(showModifyApkCheckbox);
        });
        showPermissionsCheckbox = new JCheckBox("Permissions");
        showPermissionsCheckbox.setToolTipText("Show the Permission Editor card. Uncheck to hide this section");
        showPermissionsCheckbox.setSelected(main_frame.cacheManager.loadCheckbox("section_permissions", true));
        showPermissionsCheckbox.addItemListener(e8 -> {
            main_frame.cacheManager.saveCheckbox("section_permissions", showPermissionsCheckbox);
            applySectionVisibility();
            if (showPermissionsCheckbox.isSelected()) scrollSectionIntoView(showPermissionsCheckbox);
        });
        showScanCheckbox = new JCheckBox("Scan");
        showScanCheckbox.setToolTipText("Show the Scan card (decompiled architecture, protections, ads). Uncheck to hide this section");
        showScanCheckbox.setSelected(main_frame.cacheManager.loadCheckbox("section_scan", true));
        showScanCheckbox.addItemListener(e9 -> {
            main_frame.cacheManager.saveCheckbox("section_scan", showScanCheckbox);
            applySectionVisibility();
            if (showScanCheckbox.isSelected()) scrollSectionIntoView(showScanCheckbox);
        });
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JLabel sectionLabel = new JLabel("Sections:");
        sectionLabel.setFont(sectionLabel.getFont().deriveFont(Font.BOLD));
        panel.add(sectionLabel);
        panel.add(Box.createHorizontalStrut(12));
        panel.add(showModifyApkCheckbox);
        panel.add(Box.createHorizontalStrut(20));
        panel.add(showPermissionsCheckbox);
        panel.add(Box.createHorizontalStrut(20));
        panel.add(showScanCheckbox);
        return panel;
    }

    private static JButton owlCatResearchBtn() {
        JButton owlCatResearchBtn = new JButton("  OWLCAT RESEARCH  ");
        owlCatResearchBtn.setBackground(app_theme.accent());
        owlCatResearchBtn.setForeground(app_theme.readable(Color.WHITE, app_theme.accent(), 3.0));
        owlCatResearchBtn.setFont(owlCatResearchBtn.getFont().deriveFont(1, 14.0f));
        owlCatResearchBtn.setPreferredSize(new Dimension(100, 30));
        owlCatResearchBtn.setToolTipText("Get the package name from the decompiled manifest and ask OwlCat harness for reverse engineering info, mods, and vulnerabilities");
        owlCatResearchBtn.addActionListener(ge -> {
            String dir = what_to_recompile.getText().trim();
            if (dir.isEmpty()) {
                main_frame.appendToLog("No decompiled folder set. Decompile an APK first.\n", "debug");
                return;
            }
            if (!main_frame.requireAiKey(null, "OwlCat Research")) return;
            owlCatResearchBtn.setEnabled(false);
            new Thread(() -> {
                try {
                    File mf = new File(dir, "AndroidManifest.xml");
                    if (!mf.exists()) {
                        SwingUtilities.invokeLater(() -> {
                            main_frame.appendToLog("AndroidManifest.xml not found.\n", "error");
                            owlCatResearchBtn.setEnabled(true);
                        });
                        return;
                    }
                    String xml = new String(Files.readAllBytes(mf.toPath()));
                    String pkgName = apktool_decompiled_scanner.extractAttribute(xml, "package");
                    String version = apktool_decompiled_scanner.extractAttribute(xml, "android:versionName");
                    if (pkgName == null || pkgName.isEmpty()) {
                        SwingUtilities.invokeLater(() -> {
                            main_frame.appendToLog("Could not extract package name from manifest.\n", "error");
                            owlCatResearchBtn.setEnabled(true);
                        });
                        return;
                    }
                    boolean hasIl2Cpp = apktool_helper.detectIl2Cpp(dir);
                    StringBuilder scanInfo = new StringBuilder();
                    scanInfo.append("IL2CPP: ").append(hasIl2Cpp ? "YES (Unity il2cpp game detected)" : "No").append("\n");
                    String libDirPath = dir + File.separator + "lib";
                    File libDir = new File(libDirPath);
                    if (libDir.exists() && libDir.isDirectory()) {
                        File[] abiDirs = libDir.listFiles(File::isDirectory);
                        if (abiDirs != null) {
                            for (File abi : abiDirs) {
                                File libil2cpp = new File(abi, "libil2cpp.so");
                                if (libil2cpp.exists()) {
                                    scanInfo.append("libil2cpp.so found in: ").append(abi.getName()).append("\n");
                                    scanInfo.append("libil2cpp size: ").append(libil2cpp.length()).append(" bytes\n");
                                }
                            }
                        }
                    }
                    main_frame.appendToLog("Requesting OwlCat analysis for package: " + pkgName + "\n", "ai");
                    String analysis = analyze_apk_package(pkgName, version != null ? version : "", scanInfo.toString());
                    if (analysis != null && !analysis.isEmpty()) {
                        final String result = analysis;
                        final boolean il2cpp = hasIl2Cpp;
                        SwingUtilities.invokeLater(() -> {
                            showOwlCatAnalysisDialog(result, pkgName, dir, il2cpp);
                            main_frame.appendToLog("OwlCat analysis complete for " + pkgName + "\n", "ai");
                            owlCatResearchBtn.setEnabled(true);
                        });
                    } else {
                        SwingUtilities.invokeLater(() -> {
                            main_frame.appendToLog("OwlCat returned no analysis. Check OwlCat provider/model.\n", "error");
                            owlCatResearchBtn.setEnabled(true);
                        });
                    }
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        main_frame.appendToLog("OwlCat research failed: " + ex.getMessage() + "\n", "error");
                        owlCatResearchBtn.setEnabled(true);
                    });
                }
            }).start();
        });
        return owlCatResearchBtn;
    }

    private static void showOwlCatAnalysisDialog(String analysis, String pkgName, String decompileDir, boolean hasIl2Cpp) {
        JDialog dialog = new JDialog(main_frame.mainFrameInstance, "OwlCat AI Analysis: " + pkgName, true);
        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        int dlgW = Math.min(960, screenSize.width - 80);
        int dlgH = Math.min(760, screenSize.height - 80);
        dialog.setSize(dlgW, dlgH);
        dialog.setMinimumSize(new Dimension(600, 400));
        dialog.setLocationRelativeTo(main_frame.mainFrameInstance);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setResizable(true);

        // Color scheme
        Color bgDark = new Color(30, 30, 35);
        Color headerBg = new Color(20, 120, 200);
        Color cardBg = new Color(40, 40, 48);
        Color accent = new Color(0, 180, 255);
        Color textPrimary = new Color(220, 220, 230);
        Color textSecondary = new Color(160, 160, 175);

        JPanel content = new JPanel(new BorderLayout(0, 0));
        content.setBackground(bgDark);

        // -- Header with app icon --
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setBackground(headerBg);
        header.setBorder(BorderFactory.createEmptyBorder(14, 20, 14, 20));

        // Find app icon from decompiled APK using manifest reference
        ImageIcon appIcon = null;
        try {
            File iconFile = findIconFromManifest(decompileDir);
            if (iconFile != null && iconFile.exists()) {
                ImageIcon raw = new ImageIcon(iconFile.getAbsolutePath());
                Image scaled = raw.getImage().getScaledInstance(56, 56, Image.SCALE_SMOOTH);
                appIcon = new ImageIcon(scaled);
            }
        } catch (Exception ignored) {}

        JLabel iconLabel;
        if (appIcon != null) {
            iconLabel = new JLabel(appIcon);
        } else {
            iconLabel = new JLabel();
            iconLabel.setPreferredSize(new Dimension(56, 56));
            iconLabel.setOpaque(true);
            iconLabel.setBackground(new Color(255, 255, 255, 30));
        }
        iconLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(255, 255, 255, 60), 2),
                BorderFactory.createEmptyBorder(2, 2, 2, 2)
        ));
        header.add(iconLabel, BorderLayout.WEST);

        JPanel titlePanel = new JPanel(new GridLayout(2, 1, 0, 2));
        titlePanel.setOpaque(false);
        JLabel titleLabel = new JLabel("OwlCat AI Deep Analysis");
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));
        titleLabel.setForeground(Color.WHITE);
        titlePanel.add(titleLabel);
        JLabel subtitleLabel = new JLabel(pkgName);
        subtitleLabel.setFont(new Font("Consolas", Font.PLAIN, 13));
        subtitleLabel.setForeground(new Color(200, 230, 255));
        titlePanel.add(subtitleLabel);
        header.add(titlePanel, BorderLayout.CENTER);

        content.add(header, BorderLayout.NORTH);

        // -- Body: Tabbed sections --
        String escaped = analysis.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        escaped = escaped.replace("\n", "<br>");
        escaped = escaped.replaceAll("(?i)(\\d+\\.\\s*[A-Z][^:<>]*:)", "<h3 style='color: #4fc3f7; margin:16px 0 6px 0; padding:4px 10px; background:#383840; border-left:3px solid #4fc3f7; font-size:14px;'>$1</h3>");
        escaped = escaped.replaceAll("(?i)(<br>)(\\*\\*|__)?([A-Z][A-Z ]+):", "<br><span style='color:#ffab40; font-weight:bold;'>$3:</span>");
        escaped = escaped.replaceAll("(?i)(\\d+\\.\\s*)([a-z])", "<br>$1$2");

        StringBuilder html = new StringBuilder();
        html.append("<html><body style='")
                .append("font-family: Segoe UI, -apple-system, sans-serif; ")
                .append("font-size: 13px; padding: 0; margin: 0; ")
                .append("color: ").append(toHex(textPrimary)).append("; ")
                .append("background: ").append(toHex(bgDark)).append(";'>");

        // Stats cards row
        html.append("<div style='display:flex; gap:10px; padding:16px 16px 8px 16px; flex-wrap:wrap;'>");
        html.append(cardHtml("Package", pkgName, cardBg, accent));
        html.append("</div>");

        // Main analysis content
        html.append("<div style='padding:0 16px 16px 16px;'>");
        html.append("<div style='background:").append(toHex(cardBg)).append("; border-radius:8px; padding:12px 16px;'>");
        html.append(escaped);
        html.append("</div></div>");

        // IL2CPP deep analysis section if detected
        if (hasIl2Cpp) {
            html.append("<div style='padding:0 16px 16px 16px;'>");
            html.append("<div style='background:#2a2520; border:1px solid #5a4020; border-radius:8px; padding:12px 16px; margin-top:8px;'>");
            html.append("<h4 style='color:#ff8f00; margin:0 0 8px 0; font-size:14px;'>IL2CPP MODDING REFERENCE</h4>");
            html.append("<p style='color:#c0c0c0; font-size:12px; line-height:1.6;'>");
            html.append("This app uses Unity IL2CPP. Key files for modding:<br>");
            html.append("<b>libil2cpp.so</b> - Main IL2CPP runtime with all game code compiled to native<br>");
            html.append("<b>global-metadata.dat</b> - Contains method names, strings, and metadata (encrypted in some games)<br><br>");
            html.append("<b>Common IL2CPP modding approaches:</b><br>");
            html.append("1. Dump global-metadata.dat with il2cppDumper or Il2CppInspector<br>");
            html.append("2. Patch libil2cpp.so at specific offset for god mode, damage, speed<br>");
            html.append("3. Use Frida + Frida-il2cpp-bridge for runtime hooking<br>");
            html.append("4. Modify Assembly-CSharp.dll metadata for method-level patches<br>");
            html.append("5. Re-sign with custom keystore after patching<br><br>");
            html.append("<b>Tools:</b> Il2CppDumper, Ghidra/IDA for .so analysis, Frida, KittyMemory, HxD (hex editor)");
            html.append("</p></div></div>");
        }

        html.append("</body></html>");

        JEditorPane bodyPane = new JEditorPane("text/html", html.toString());
        bodyPane.setEditable(false);
        bodyPane.setBackground(bgDark);
        bodyPane.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(bodyPane);
        scroll.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        content.add(scroll, BorderLayout.CENTER);

        // -- Footer --
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(new Color(25, 25, 30));
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(60, 60, 70)),
                BorderFactory.createEmptyBorder(10, 16, 10, 16)
        ));

        JLabel poweredBy = new JLabel("Powered by OwlCat Harness  |  active provider");
        poweredBy.setFont(new Font("Consolas", Font.PLAIN, 10));
        poweredBy.setForeground(textSecondary);
        footer.add(poweredBy, BorderLayout.WEST);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnPanel.setOpaque(false);

        JButton modLinksBtn = new JButton("Mod Links");

        modLinksBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: #ff9800; foreground: #ff9800; font: bold");
        modLinksBtn.setFont(new Font("Segoe UI", Font.BOLD, 12));

        modLinksBtn.setToolTipText("Search for 5+ mod sources for this app");

        modLinksBtn.addActionListener(e -> {

            modLinksBtn.setEnabled(false);
            modLinksBtn.setText("Searching...");

            new Thread(() -> {
                String pkgForMods = pkgName;

                String modResult = get_mod_links(pkgForMods);

                SwingUtilities.invokeLater(() -> {

                    modLinksBtn.setEnabled(true);
                    modLinksBtn.setText("Mod Links");

                    if (modResult != null && !modResult.isEmpty()) {

                        JDialog modDialog = new JDialog(dialog, "Mod Sources: " + pkgForMods, true);
                        modDialog.setSize(600, 450);
                        modDialog.setLocationRelativeTo(dialog);
                        JEditorPane modPane = new JEditorPane("text/html",
                                "<html><body style='background:#1e1e24; color:#e0e0e0; font-family:Segoe UI; font-size:13px; padding:16px;'>" +
                                        modResult.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>") +
                                        "</body></html>");
                        modPane.setEditable(false);
                        modPane.setBackground(new Color(30, 30, 36));
                        modDialog.add(new JScrollPane(modPane));
                        JButton modClose = new JButton("Close");
                        modClose.addActionListener(ev -> modDialog.dispose());
                        JPanel modFooter = new JPanel(new FlowLayout(FlowLayout.RIGHT));
                        modFooter.setBackground(new Color(25, 25, 30));
                        modFooter.add(modClose);
                        modDialog.add(modFooter, BorderLayout.SOUTH);
                        modDialog.setVisible(true);

                    } else {
                        String msg = "No mod sources found for this package. The app may be obscure or protected.";
                        JTextArea ta = new JTextArea(msg);
                        ta.setEditable(false);
                        ta.setBackground(new Color(30, 30, 36));
                        ta.setForeground(new Color(200, 200, 200));
                        ta.setFont(new Font("Consolas", Font.PLAIN, 12));
                        ta.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
                        JOptionPane.showMessageDialog(dialog, ta, "Mod Links", JOptionPane.INFORMATION_MESSAGE);
                    }
                });
            }).start();
        });
        btnPanel.add(modLinksBtn);

        JButton closeBtn = new JButton("Close");
        closeBtn.putClientProperty(FlatClientProperties.STYLE,
                "borderColor: $Component.accentColor; foreground: $Component.accentColor; font: bold");
        closeBtn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        closeBtn.addActionListener(e -> dialog.dispose());
        btnPanel.add(closeBtn);
        footer.add(btnPanel, BorderLayout.EAST);
        content.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.setVisible(true);
    }

    ///

    private static String toHex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static String cardHtml(String label, String value, Color bg, Color accent) {
        String accentHex = toHex(accent);
        return "<div style='background:" + toHex(bg) +
                "; border-left:3px solid " + accentHex +
                "; border-radius:4px; padding:8px 14px; flex:1; min-width:120px;'>" +
                "<div style='color:#999; font-size:10px; text-transform:uppercase; letter-spacing:1px;'>" + label + "</div>" +
                "<div style='color:#fff; font-size:14px; font-weight:bold; margin-top:2px;'>" + value + "</div>" +
                "</div>";
    }

    private static void addExtrasContainer(JPanel panel, GridBagConstraints gbc) {
        gbc.gridx = 0;
        gbc.gridy = 9;
        gbc.gridwidth = 3;
        gbc.gridheight = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;
        gbc.weightx = 1.0d;
        gbc.weighty = 0.0d;
        gbc.insets = new Insets(10, 4, 4, 4);
        JPanel extrasContainer = new JPanel(new GridBagLayout());
        GridBagConstraints ec = new GridBagConstraints();
        ec.fill = 2;
        ec.weightx = 1.0d;
        ec.insets = new Insets(4, 4, 4, 4);
        ec.gridx = 0;

        // gridy 0: Modify APK (first)
        ec.gridy = 0;
        extrasContainer.add(createBypassAndPermissionPanel(), ec);

        // gridy 1: Scan & Patch (RoundedCard)
        ec.gridy = 1;

        JPanel scanPatchInner = new JPanel(new GridBagLayout());
        scanPatchInner.setOpaque(false);
        scanPatchInner.setBorder(new EmptyBorder(4, 4, 4, 4));
        GridBagConstraints spc = new GridBagConstraints();

        spc.fill = 2;
        spc.weightx = 1.0d;
        spc.insets = new Insets(2, 4, 2, 4);
        spc.gridx = 0;
        // row 0: Decompiled Scan results - green SCAN lives right under Open Manifest / Inspect Libs / Open Root Activity inside this panel
        spc.gridy = 0;
        scanPatchInner.add(genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.createScanResultPanel(), spc);
        // sync wrapper reference to the relocated green SCAN button
        scanBtn = genesys.anvil_logic.modules.modding.app_decompiled_scanner.app_scanner_panel.scanBtn;
        // Automated Patching panel removed entirely per request - no patch buttons shown
        scanPatchPanel = (JPanel) wrapCard("Scan", scanPatchInner);
        extrasContainer.add(scanPatchPanel, ec);

        panel.add(extrasContainer, gbc);

        // Bottom filler row so content hugs the top instead of stretching.
        gbc.gridy = 10;
        gbc.gridheight = 1;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.weightx = 1.0d;
        gbc.weighty = 1.0d;
        gbc.insets = new Insets(0, 0, 0, 0);
        panel.add(new JLabel(""), gbc);

        gbc.gridheight = 1;
        gbc.weightx = 0.0d;
        gbc.weighty = 0.0d;
        gbc.fill = 0;
        gbc.insets = new Insets(6, 4, 6, 4);
    }

    // Single-flight guard: rapid focus changes coalesce instead of spawning N aapt2 processes.
    private static volatile long apkInfoRequestSeq = 0;

    public static void updateApkInfo(String apkPath) {
        if (apkPath == null || apkPath.isEmpty() || !new File(apkPath).isFile()) return;
        final long mySeq = ++apkInfoRequestSeq;
        Thread t = new Thread(() -> {
            try {
                // Windows ships aapt2.exe; the resolver falls back to the
                // extensionless binary on other platforms.
                String aaptPath = tool("aapt2.exe");
                ProcessBuilder pb = new ProcessBuilder(aaptPath, "dump", "badging", apkPath);
                pb.redirectErrorStream(true);
                Process p = pb.start();
                StringBuilder output = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        output.append(line).append("\n");
                    }
                }
                boolean finished = p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS);
                if (!finished) {
                    p.destroyForcibly();
                    return;
                }
                if (mySeq != apkInfoRequestSeq) return; // superseded by a newer request
                if (p.exitValue() != 0) return;
                String badging = output.toString();
                // Extract icon path from badging
                String iconPath = "";
                for (String l : badging.split("\n")) {
                    if (l.startsWith("application:")) {
                        int start = l.indexOf("icon='");
                        if (start >= 0) {
                            start += 6;
                            int end = l.indexOf("'", start);
                            if (end > start) iconPath = l.substring(start, end);
                        }
                        break;
                    }
                }
                if (iconPath.isEmpty()) return;
                // Build path relative to APK parent / res
                String apkParent = new File(apkPath).getParent();
                String cleanRef = iconPath.replace("@", "").trim();
                String[] parts = cleanRef.split("/");
                if (parts.length == 2 && apkParent != null) {
                    String resType = parts[0];
                    String resName = parts[1];
                    File resDir = new File(apkParent, "res");
                    if (!resDir.exists()) resDir = new File(apkParent.replace("ApkBox_Environment" + File.separator + "Compiled", "ApkBox_Environment" + File.separator + "Decompiled") + File.separator + "res");
                    if (resDir.exists()) {
                        String[] extensions = {".png", ".jpg", ".jpeg", ".webp", ".gif"};
                        File[] typeDirs = resDir.listFiles((d, n) -> n.startsWith(resType));
                        if (typeDirs != null) {
                            for (File td : typeDirs) {
                                for (String ext : extensions) {
                                    File f = new File(td, resName + ext);
                                    if (f.exists()) {
                                        ImageIcon raw = new ImageIcon(f.getAbsolutePath());
                                        Image scaled = raw.getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH);
                                        ImageIcon smallIcon = new ImageIcon(scaled);
                                        SwingUtilities.invokeLater(() -> {
                                            apkIconPreviewLabel.setIcon(smallIcon);
                                            apkIconPreviewLabel.setVisible(true);
                                        });
                                        return;
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        });
        t.setDaemon(true);
        t.setName("ApkBox-ApkInfo");
        t.start();
    }

    private static File findIconFromManifest(String decompileDir) {
        if (decompileDir == null || decompileDir.isEmpty()) return null;
        File manifestFile = new File(decompileDir, "AndroidManifest.xml");
        if (manifestFile.exists()) {
            try {
                String xml = new String(Files.readAllBytes(manifestFile.toPath()));
                String iconAttr = apktool_decompiled_scanner.extractAttribute(xml, "android:icon");
                if (iconAttr != null && !iconAttr.isEmpty()) {
                    String cleanRef = iconAttr.replace("@", "").trim();
                    String[] parts = cleanRef.split("/");
                    if (parts.length == 2) {
                        String resType = parts[0];
                        String resName = parts[1];
                        File resDir = new File(decompileDir, "res");
                        if (resDir.exists() && resDir.isDirectory()) {
                            // Search all res subdirs that match the type prefix (e.g. mipmap-*, drawable-*)
                            File[] typeDirs = resDir.listFiles((d, n) -> n.startsWith(resType));
                            if (typeDirs != null) {
                                String[] extensions = {".png", ".jpg", ".jpeg", ".webp", ".gif"};
                                for (File td : typeDirs) {
                                    for (String ext : extensions) {
                                        File f = new File(td, resName + ext);
                                        if (f.exists()) return f;
                                        File fRound = new File(td, resName + "_round" + ext);
                                        if (fRound.exists()) return fRound;
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        // Fallback: scan common icon paths broadly
        File resDir = new File(decompileDir, "res");
        if (resDir.exists() && resDir.isDirectory()) {
            File[] resSubdirs = resDir.listFiles(File::isDirectory);
            if (resSubdirs != null) {
                String[] iconNames = {"ic_launcher", "ic_launcher_round", "icon", "app_icon", "notification_icon"};
                String[] extensions = {".png", ".jpg", ".jpeg", ".webp", ".gif"};
                for (File sub : resSubdirs) {
                    for (String name : iconNames) {
                        for (String ext : extensions) {
                            File f = new File(sub, name + ext);
                            if (f.exists()) {
                                // Verify it's loadable as an image
                                try {
                                    ImageIcon test = new ImageIcon(f.getAbsolutePath());
                                    if (test.getIconWidth() > 0) return f;
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    private static void loadIconPreview(String decompileDir) {
        if (decompileDir == null || decompileDir.isEmpty()) return;
        File iconFile = findIconFromManifest(decompileDir);
        // Fallback for apks decompiled WITHOUT res (include_res=false): try original APK via ApkParser / aapt
        if ((iconFile == null || !iconFile.exists()) && apkPathField != null) {
            String apkPath = apkPathField.getText() != null ? apkPathField.getText().trim() : "";
            if (!apkPath.isEmpty() && new File(apkPath).isFile()) {
                File fallback = findIconFallbackFromApk(apkPath, decompileDir);
                if (fallback != null && fallback.exists()) iconFile = fallback;
            }
        }
        // Second fallback: scan any common icon locations even without manifest
        if (iconFile == null || !iconFile.exists()) {
            File resDir = new File(decompileDir, "res");
            if (resDir.exists()) {
                File[] subs = resDir.listFiles(File::isDirectory);
                if (subs != null) for (File sub : subs) {
                    File cand = new File(sub, "ic_launcher.png");
                    if (cand.exists()) { iconFile = cand; break; }
                }
            }
        }
        if (iconFile != null && iconFile.exists()) {
            try {
                ImageIcon raw = new ImageIcon(iconFile.getAbsolutePath());
                // 80x80 as requested - bigger and crisp
                Image scaled = raw.getImage().getScaledInstance(80, 80, Image.SCALE_SMOOTH);
                iconPreviewLabel.setIcon(new ImageIcon(scaled));
                iconPreviewLabel.setText("");
                iconField.setText(iconFile.getAbsolutePath());
                if (appTitleLabel != null) {
                    String name = apkNameField != null ? apkNameField.getText().trim() : "";
                    if (!name.isEmpty()) appTitleLabel.setText(name);
                    else appTitleLabel.setText(new File(decompileDir).getName());
                }
            } catch (Exception ignored) {}
        } else {
            if (iconPreviewLabel != null) {
                iconPreviewLabel.setIcon(null);
                iconPreviewLabel.setText("?");
                iconPreviewLabel.setToolTipText("Icon not found (decompiled without res? will try APK fallback next time)");
            }
            if (appTitleLabel != null) appTitleLabel.setText(apkNameField != null && !apkNameField.getText().trim().isEmpty() ? apkNameField.getText().trim() : new File(decompileDir).getName());
        }
    }

    private static File findIconFallbackFromApk(String apkPath, String decompileDir) {
        // NOTE: decompileDir is intentionally unused - extracted preview icons go to the
        // OS temp dir so they never pollute the decompiled tree (which would otherwise
        // get recompiled into the output APK).
        if (apkPath == null || apkPath.isEmpty()) return null;
        File apkFile = new File(apkPath);
        if (!apkFile.isFile()) return null;
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "ApkBox_icons");
        if (!tmpDir.exists()) tmpDir.mkdirs();
        String base = apkFile.getName().replaceAll("[^A-Za-z0-9]+", "_");
        // Try 1: ApkParser (handles binary manifest, finds icon resource)
        try {
            try (net.dongliu.apk.parser.ApkFile apk = new net.dongliu.apk.parser.ApkFile(apkPath)) {
                String iconPath = apk.getApkMeta() != null ? apk.getApkMeta().getIcon() : null;
                if (iconPath != null && !iconPath.isEmpty()) {
                    String clean = iconPath.replace("@", "").trim();
                    String[] parts = clean.split("/");
                    if (parts.length == 2) {
                        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apkPath)) {
                            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries();
                            while (en.hasMoreElements()) {
                                java.util.zip.ZipEntry e = en.nextElement();
                                String n = e.getName().toLowerCase();
                                if (n.contains(parts[1].toLowerCase()) && n.endsWith(".png")) {
                                    File out = new File(tmpDir, "res_fallback_" + base + "_" + parts[1] + ".png");
                                    try (java.io.InputStream in = zip.getInputStream(e); java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                                        byte[] buf = new byte[8192]; int r;
                                        while ((r = in.read(buf)) != -1) fos.write(buf, 0, r);
                                    }
                                    if (out.exists() && out.length() > 0) return out;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        // Try 2: zip scan for any mipmap/ic_launcher
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apkPath)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries();
            String[] candidates = {"mipmap-xxhdpi/ic_launcher.png", "mipmap-hdpi/ic_launcher.png", "mipmap-mdpi/ic_launcher.png", "drawable/ic_launcher.png"};
            for (String cand : candidates) {
                java.util.zip.ZipEntry e = zip.getEntry(cand);
                if (e != null) {
                    File out = new File(tmpDir, "icon_fallback_" + base + "_" + new File(cand).getName());
                    try (java.io.InputStream in = zip.getInputStream(e); java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                        byte[] buf = new byte[8192]; int r;
                        while ((r = in.read(buf)) != -1) fos.write(buf, 0, r);
                    }
                    if (out.exists()) return out;
                }
            }
            // fallback: any ic_launcher png
            en = zip.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String n = e.getName().toLowerCase();
                if (n.contains("ic_launcher") && n.endsWith(".png")) {
                    File out = new File(tmpDir, "icon_fallback_" + base + "_" + new File(e.getName()).getName());
                    try (java.io.InputStream in = zip.getInputStream(e); java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                        byte[] buf = new byte[8192]; int r;
                        while ((r = in.read(buf)) != -1) fos.write(buf, 0, r);
                    }
                    if (out.exists()) return out;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    // Shared by run_apktool_decompile / payload_run_apktool_decompile: wipes a stale
    // output dir and recreates it. Returns true if a pre-existing dir was deleted.
    private static boolean prepareFreshDir(String out_dir) {
        File project_folder = new File(out_dir);
        boolean deleted = false;
        if (project_folder.exists()) {
            deleted = local_storage.delete_path(String.valueOf(project_folder));
        }
        if (!project_folder.exists()) {
            project_folder.mkdirs();
        }
        return deleted;
    }

    private static void persistRecompilePaths(DefaultListModel<String> model) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < model.size(); i++) {
            if (sb.length() > 0) sb.append("|");
            sb.append(model.get(i));
        }
        main_frame.cacheManager.write_to_cache("recompile_paths_list", sb.toString());
    }

    /** Reflects the number of queued decompiled targets on the Recompile button. */
    private static void updateRecompileLabel() {
        if (recompileBtn == null) return;
        int n = recompileTargets == null ? 0 : recompileTargets.size();
        recompileBtn.setText(n > 1 ? "Recompile All (" + n + ")" : "Recompile");
    }

    /** Reflects the number of queued decompiled targets on the Decompile button. */
    private static void updateDecompileLabel() {
        if (decompileBtn == null) return;
        int n = decompileTargets == null ? 0 : decompileTargets.size();
        decompileBtn.setText(n > 1 ? "Decompile All (" + n + ")" : "Decompile");
    }

    private static void persistDecompileTargets(DefaultListModel<String> model) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < model.size(); i++) {
            if (sb.length() > 0) sb.append("|");
            sb.append(model.get(i));
        }
        main_frame.cacheManager.write_to_cache("decompile_paths_list", sb.toString());
    }

    /**
     * Decompiles every queued APK target in sequence. Each target is fully
     * decompiled before the next one starts; a failure never aborts the rest
     * of the queue.
     */
    public static void run_apktool_decompile_all(List<String> targets) {
        if (targets == null || targets.isEmpty()) {
            main_frame.appendToLog("Decompile: no targets queued.\n", "warning");
            return;
        }
        long passStart = System.currentTimeMillis();
        int ok = 0;
        List<String> failed = new ArrayList<>();
        main_frame.appendToLog("\n================ DECOMPILE QUEUE ("
                + targets.size() + " target" + (targets.size() == 1 ? "" : "s") + ") ================\n", "important");

        int index = 0;
        decompileBtn.start();
        try {
            for (String target : targets) {
                index++;
                if (main_frame.globalCancelled) {
                    main_frame.appendToLog("Decompile queue cancelled by user.\n", "warning");
                    break;
                }
                main_frame.appendToLog("\n--- [" + index + "/" + targets.size() + "] " + target + " ---\n", "important");
                try {
                    run_apktool_decompile(target, include_res_checkbox.isSelected());
                    ok++;
                } catch (Exception ex) {
                    main_frame.appendToLog("Decompile failed for " + target + ": " + ex.getMessage() + "\n", "error");
                    failed.add(target);
                }
            }
        } catch (Exception ex) {
            main_frame.appendToLog("Decompile queue failed: " + ex.getMessage() + "\n", "error");
        }

        long millis = System.currentTimeMillis() - passStart;
        String took = (millis / 1000) + "s";
        decompileBtn.stop();
        main_frame.appendToLog("\n================ DECOMPILE COMPLETE: " + ok + " decompiled, "
                + failed.size() + " failed (" + took + ") ================\n", ok > 0 ? "result" : "error");
        if (!failed.isEmpty()) {
            for (String f : failed) main_frame.appendToLog("FAILED: " + f + "\n", "error");
            genesys.tools.utility_tools.play_error_sound();
        }
        if (ok > 0) {
            genesys.tools.utility_tools.play_success_sound();
            NotificationManager.showSuccess("Decompiled " + ok + " APK" + (ok == 1 ? "" : "s"));
        }
        apktool_helper.checkHeapUsage();
    }

    public static void run_apktool_decompile(String apk_path, boolean include_res) {
        if (apk_path != null) {
            try {
                if (!apk_path.isEmpty()) {
                    long start_time = System.currentTimeMillis();
                    main_frame.cacheManager.write_to_cache("apk_to_decompile", apk_path);
                    main_frame.appendToLog("Press Ctrl+X to CANCEL apktool.\n\n", "important");
                    String apk_name = main_frame_helper.get_apk_name(apk_path);
                    String out_dir = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Decompiled" + File.separator + apk_name;
                    main_frame.appendToLog("\n\nDecompile to: " + out_dir + "\n", "important");
                    File project_folder = new File(out_dir);
                    if (project_folder.exists()) {
                        main_frame.appendToLog("Decompiled apk found with the same name, attempting deletion. \n", "debug");
                        if (prepareFreshDir(out_dir)) {
                            main_frame.appendToLog("Deleted path " + String.valueOf(project_folder) + ". \n", "debug");
                        }
                    } else {
                        prepareFreshDir(out_dir);
                    }
                    File apk_input = new File(apk_path);
                    File apk_file;
                    if (apk_input.isFile() && apk_input.getName().endsWith(".apk")) {
                        apk_file = apk_input;
                    } else {
                        if (!apk_input.isDirectory()) {
                            main_frame.appendToLog("APKTool Decompile: Invalid path\n", "debug");
                            return;
                        }
                        File[] matches = apk_input.listFiles((dir, name) -> {
                            return name.toLowerCase().endsWith(".apk");
                        });
                        if (matches == null || matches.length == 0) {
                            main_frame.appendToLog("APKTool: No APK found in: " + String.valueOf(apk_input) + "\n", "debug");
                            return;
                        }
                        apk_file = matches[0];
                    }
                    boolean decompileFailed = false;
                    String errorLog = "";
                    try {
                        String path_to_apktool = tool("apktool.jar");
                        String apktool_jar = new File(path_to_apktool).getAbsolutePath();
                        List<String> cmd = new ArrayList<>();
                        cmd.add("java");
                        cmd.add("-jar");
                        cmd.add(apktool_jar);
                        cmd.add("d");
                        if (!include_res) {
                            cmd.add("--no-res");
                        }
                        cmd.add(apk_file.getAbsolutePath());
                        cmd.add("-f");
                        cmd.add("-o");
                        cmd.add(out_dir);
                        main_frame.appendToLog("[Timing] Decompile phase starting...\n", "debug");
                        long t0 = System.currentTimeMillis();
                        ProcessBuilder pb = new ProcessBuilder(cmd);
                        pb.redirectErrorStream(true);
                        Process process = pb.start();
                        currentProcess = process;
                        StringBuilder errorOutput = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                if (currentProcess == null) {
                                    process.destroy();
                                    main_frame.appendToLog("Process cancelled by user.\n", "error");
                                    return;
                                }
                                if (line.toLowerCase().contains("error") || line.toLowerCase().contains("exception")) {
                                    errorOutput.append(line).append("\n");
                                }
                                // appendToLog already hops to the EDT - no extra wrapper.
                                main_frame.appendToLog(line, "debug");
                            }
                        }
                        int exitCode = process.waitFor();
                        currentProcess = null;
                        if (exitCode != 0) {
                            decompileFailed = true;
                            errorLog = errorOutput.toString();
                        }
                        long t1 = System.currentTimeMillis();
                        main_frame.appendToLog("[Timing] Decompile phase: " + (t1 - t0) + "ms\n", "result");
                        main_frame.appendToLog("Decompile finished with code: " + exitCode + "\n", "debug");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        main_frame.appendToLog("APKTool Decompile interrupted.\n", "debug");
                        decompileFailed = true;
                        errorLog = "Process interrupted";
                        currentProcess = null;
                    } catch (Exception ex) {
                        main_frame.appendToLog("APKTool Error: " + ex.getMessage() + "\n", "debug");
                        decompileFailed = true;
                        errorLog = ex.getMessage();
                        currentProcess = null;
                    }
                    long duration = System.currentTimeMillis() - start_time;
                    long min = duration / 60000;
                    long sec = (duration % 60000) / 1000;
                    if (decompileFailed && network_tools.is_internet_available()) {
                        main_frame.appendToLog("\nFetching AI solution for decompile error...\n", "important");
                        String errLog = errorLog;
                        new Thread(() -> {
                            String solution = solve_apk_error(errLog);
                            if (solution != null && !solution.isEmpty()) {
                                SwingUtilities.invokeLater(() -> {
                                    main_frame.appendToLog("AI Solution Hint:\n", "ai");
                                    main_frame.appendToLog(solution + "\n", "ai");
                                });
                            }
                        }).start();
                    }
                    if (!decompileFailed) {
                        final String outDirFinal = out_dir;
                        SwingUtilities.invokeLater(() -> {
                            apktool_decompiled_scanner.loadPermissionsFromManifest(outDirFinal, permTableModel);
                            main_frame.appendToLog("Auto-loaded " + permTableModel.getRowCount() + " permissions from manifest.\n", "debug");
                        });
                    }
                    NotificationManager.showSuccess("Decompile complete");
                    main_frame.appendToLog("Decompile completed in: " + min + " min " + sec + " sec\n\n\n\n", "debug");
                    apktool_helper.checkHeapUsage();
                    return;
                }
            } catch (Exception e2) {
                throw new RuntimeException(e2);
            }
        }
        SwingUtilities.invokeLater(() -> {
            main_frame.appendToLog("No path provided !!!\n", "debug");
        });
    }

    public static boolean run_apktool_recompile(String project_dir) {
        if (project_dir == null || project_dir.trim().isEmpty()) {
            main_frame.appendToLog("No path provided !!!\n", "debug");
            return false;
        }
        return recompileOne(project_dir.trim());
    }

    /**
     * Builds every queued decompiled target in sequence: apktool build,
     * zipalign, apksigner. Each target is fully built before the next one
     * starts; a failure never aborts the rest of the queue. When the pass
     * finishes it prompts for the optional ad/protection deep scan.
     */
    public static void run_apktool_recompile_all(List<String> targets) {
        if (targets == null || targets.isEmpty()) {
            main_frame.appendToLog("Recompile: no targets queued.\n", "warning");
            return;
        }
        long passStart = System.currentTimeMillis();
        int ok = 0;
        List<String> failed = new ArrayList<>();
        main_frame.appendToLog("\n================ RECOMPILE QUEUE ("
                + targets.size() + " target" + (targets.size() == 1 ? "" : "s") + ") ================\n", "important");

        int index = 0;
        recompileBtn.start();
        try {
            for (String target : targets) {
                index++;
                if (main_frame.globalCancelled) {
                    main_frame.appendToLog("Recompile queue cancelled by user.\n", "warning");
                    break;
                }
                main_frame.appendToLog("\n--- [" + index + "/" + targets.size() + "] " + target + " ---\n", "important");
                boolean built = false;
                try {
                    built = recompileOne(target);
                } catch (Exception ex) {
                    main_frame.appendToLog("Recompile failed for " + target + ": " + ex.getMessage() + "\n", "error");
                }
                if (built) ok++;
                else failed.add(target);
            }
        } finally {
            recompileBtn.stop();
        }

        long millis = System.currentTimeMillis() - passStart;
        String took = (millis / 1000) + "s";
        main_frame.appendToLog("\n================ RECOMPILE COMPLETE: " + ok + " built, "
                + failed.size() + " failed (" + took + ") ================\n", ok > 0 ? "result" : "error");
        if (!failed.isEmpty()) {
            for (String f : failed) main_frame.appendToLog("FAILED: " + f + "\n", "error");
            genesys.tools.utility_tools.play_error_sound();
        }
        if (ok > 0) {
            NotificationManager.showSuccess("Recompiled " + ok + " APK" + (ok == 1 ? "" : "s"));
        }
        apktool_helper.checkHeapUsage();

        final int okFinal = ok;
        final List<String> targetsFinal = new ArrayList<>(targets);
        final List<String> failedFinal = new ArrayList<>(failed);
        SwingUtilities.invokeLater(() -> {
            main_frame.appendToLog("Recompile finished: " + okFinal + " APK" + (okFinal == 1 ? "" : "s") + " rebuilt"
                    + (failedFinal.isEmpty() ? "" : ", " + failedFinal.size() + " failed") + ".\n", "result");
        });
    }

    /** Builds one decompiled folder. Returns true when the final APK exists. */
    private static boolean recompileOne(String project_dir) {
        main_frame.appendToLog("Recompiling apk located in path : " + project_dir, "important");
        main_frame.appendToLog("-----------------------------", "debug");
        long start = System.currentTimeMillis();
        String apk_name = main_frame_helper.get_apk_name(project_dir);
        if (apk_name == null || apk_name.trim().isEmpty()) apk_name = "rebuilt.apk";
        if (!apk_name.toLowerCase().endsWith(".apk")) apk_name = apk_name + ".apk";
        main_frame.appendToLog("Apk name : " + apk_name, "debug");

        String base_path = local_storage.get_default_path() + "ApkBox_Environment" + File.separator;
        String compiled_dir = base_path + "Compiled" + File.separator;
        new File(compiled_dir).mkdirs();
        String resources_path = resourcesRoot();

        String final_apk = uniqueOutput(compiled_dir, apk_name, project_dir);
        String unsigned_apk = compiled_dir + "unsigned_" + new File(final_apk).getName();
        String aligned_apk = compiled_dir + "aligned_" + new File(final_apk).getName();

        main_frame.appendToLog("Stage 1: Building Unsigned APK ...", "debug");
        main_frame.appendToLog("Building to path : " + final_apk, "important");
        boolean recompileFailed = false;
        String errorLog = "";
        try {
            if (run_internal_process(Arrays.asList("java", "-jar", tool("apktool.jar"), "b", project_dir, "-f", "-o", unsigned_apk))) {
                if (zipalignSignCheckbox != null && !zipalignSignCheckbox.isSelected()) {
                    main_frame.appendToLog("Skipping zipalign+sign (checkbox unchecked).\n", "info");
                    try {
                        Files.copy(new File(unsigned_apk).toPath(), new File(final_apk).toPath(), StandardCopyOption.REPLACE_EXISTING);
                        main_frame.appendToLog("Build complete (unsigned): " + final_apk + "\n", "result");
                        adb_apk_sender.send_and_install(final_apk);
                    } catch (Exception ex) {
                        recompileFailed = true;
                        errorLog = "Copy failed: " + ex.getMessage();
                    }
                } else if (run_internal_process(Arrays.asList(tool("zipalign.exe"), "-v", "-p", "4", unsigned_apk, aligned_apk))) {
                    main_frame.appendToLog("Stage 3: Signing APK...\n", "debug");
                    if (apktool_helper.run_apksigner(resources_path, aligned_apk, final_apk)) {
                        main_frame.appendToLog("Build Success! Final APK: " + final_apk + "\n", "result");
                        new File(unsigned_apk).delete();
                        new File(aligned_apk).delete();
                        adb_apk_sender.send_and_install(final_apk);
                    } else {
                        recompileFailed = true;
                        errorLog = "APK signing failed";
                    }
                } else {
                    recompileFailed = true;
                    errorLog = "Zipalign failed";
                }
            } else {
                recompileFailed = true;
                errorLog = "APKTool build failed (check log output)";
            }
        } catch (Exception e) {
            recompileFailed = true;
            errorLog = e == null ? "unknown error" : e.getMessage();
        }
        if (recompileFailed && network_tools.is_internet_available()) {
            String errLog = errorLog;
            new Thread(() -> {
                String solution = solve_apk_error(errLog);
                if (solution != null && !solution.isEmpty()) {
                    SwingUtilities.invokeLater(() -> {
                        main_frame.appendToLog("AI Solution Hint:\n", "ai");
                        main_frame.appendToLog(solution + "\n", "ai");
                    });
                }
            }).start();
        }
        long seconds = (System.currentTimeMillis() - start) / 1000;
        main_frame.appendToLog((recompileFailed ? "FAILED" : "DONE") + " in " + seconds + "s -> " + final_apk + "\n", recompileFailed ? "error" : "result");
        return !recompileFailed && new File(final_apk).isFile();
    }

    /**
     * Keeps output names unique so rebuilding two folders that decompile to
     * the same APK name never overwrites an earlier result.
     */
    private static String uniqueOutput(String dir, String apkName, String projectDir) {
        String base = apkName.toLowerCase().endsWith(".apk")
                ? apkName.substring(0, apkName.length() - 4) : apkName;
        String candidate = dir + base + ".apk";
        if (!new File(candidate).exists()) return candidate;
        String parent = new File(projectDir).getName();
        if (parent != null && !parent.isEmpty()) {
            String withParent = dir + base + "_" + parent + ".apk";
            if (!new File(withParent).exists()) return withParent;
            candidate = withParent;
        }
        int n = 2;
        while (true) {
            String next = candidate.substring(0, candidate.length() - 4) + "_" + n + ".apk";
            if (!new File(next).exists()) return next;
            n++;
        }
    }


    public static boolean payload_run_apktool_decompile(String apk_path, boolean include_res, boolean ting) {
        if (apk_path != null) {
            try {
                if (!apk_path.isEmpty()) {
                    main_frame.cacheManager.write_to_cache("apk_to_decompile", apk_path);
                    main_frame.appendToLog("Press Ctrl+X to CANCEL apktool.\n\n", "important");
                    String apk_name = main_frame_helper.get_apk_name(apk_path);
                    String out_dir = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Payloads" + File.separator + "ActivePayloads" + File.separator + apk_name;
                    long start_time = System.currentTimeMillis();
                    File project_folder = new File(out_dir);
                    if (project_folder.exists()) {
                        main_frame.appendToLog("Decompiled apk found with the same name, attempting deletion. \n", "important");
                        if (prepareFreshDir(out_dir)) {
                            main_frame.appendToLog("Deleted path " + String.valueOf(project_folder) + ". \n", "debug");
                        }
                    } else {
                        prepareFreshDir(out_dir);
                    }
                    File apk_input = new File(apk_path);
                    File apk_file;
                    if (apk_input.isFile() && apk_input.getName().endsWith(".apk")) {
                        apk_file = apk_input;
                    } else {
                        if (!apk_input.isDirectory()) {
                            main_frame.appendToLog("APKTool Decompile: Invalid path", "error");
                            return false;
                        }
                        File[] matches = apk_input.listFiles((dir, name) -> {
                            return name.toLowerCase().endsWith(".apk");
                        });
                        if (matches == null || matches.length == 0) {
                            main_frame.appendToLog("APKTool: No APK found in: " + String.valueOf(apk_input) + "\n", "debug");
                            return false;
                        }
                        apk_file = matches[0];
                    }
                    try {
                        String path_to_apktool = tool("apktool.jar");
                        String apktool_jar = new File(path_to_apktool).getAbsolutePath();
                        List<String> cmd = new ArrayList<>();
                        cmd.add("java");
                        cmd.add("-jar");
                        cmd.add(apktool_jar);
                        cmd.add("d");
                        if (!include_res) {
                            cmd.add("--no-res");
                        }
                        cmd.add(apk_file.getAbsolutePath());
                        cmd.add("-f");
                        cmd.add("-o");
                        cmd.add(out_dir);
                        ProcessBuilder pb = new ProcessBuilder(cmd);
                        pb.redirectErrorStream(true);
                        Process process = pb.start();
                        currentProcess = process;
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                if (currentProcess == null) {
                                    process.destroy();
                                    main_frame.appendToLog("Process cancelled by user.\n", "error");
                                    return false;
                                }
                                // appendToLog already hops to the EDT - no extra wrapper.
                                main_frame.appendToLog(line, "debug");
                            }
                        }
                        int exitCode = currentProcess != null ? process.waitFor() : 1;
                        currentProcess = null;
                        main_frame.appendToLog("Decompile finished with code: " + exitCode + "\n", "debug");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        main_frame.appendToLog("APKTool Decompile interrupted.\n", "debug");
                        currentProcess = null;
                    } catch (Exception ex) {
                        main_frame.appendToLog("APKTool Error: " + ex.getMessage() + "\n", "debug");
                        currentProcess = null;
                    }
                    long duration = System.currentTimeMillis() - start_time;
                    long min = duration / 60000;
                    long sec = (duration % 60000) / 1000;
                    main_frame.appendToLog("Decompiled to  : " + out_dir, "important");
                    main_frame.appendToLog("Decompile completed in: " + min + " min " + sec + " sec\n\n\n\n", "debug");
                    NotificationManager.showSuccess("Decompile complete");
                    apktool_helper.checkHeapUsage();
                    return true;
                }
            } catch (Exception e2) {
                System.err.println("Failed to decompile payload");
                return false;
            }
        }
        SwingUtilities.invokeLater(() -> {
            main_frame.appendToLog("No path provided !!!\n", "debug");
        });
        return false;
    }

    public static boolean payload_run_apktool_recompile(String project_dir, Boolean ting) {
        main_frame.appendToLog("Recompiling apk located in path : " + project_dir, "important");
        main_frame.appendToLog("-----------------------------", "debug");
        if (project_dir != null) {
            try {
                if (!project_dir.isEmpty()) {
                    long start_time = System.currentTimeMillis();
                    String apk_name = main_frame_helper.get_apk_name(project_dir);
                    if (!apk_name.endsWith(".apk")) {
                        apk_name = apk_name + ".apk";
                    }
                    main_frame.appendToLog("Apk name : " + apk_name, "debug");
                    String base_env = local_storage.get_default_path() + "ApkBox_Environment" + File.separator;
                    String res_path = resourcesRoot();
                    String out_dir = base_env + "Payloads" + File.separator + "GeneratedReadyToSend";
                    File compiled_folder = new File(out_dir);
                    if (!compiled_folder.exists()) {
                        compiled_folder.mkdirs();
                    }
                    String unsigned_apk = out_dir + File.separator + "unsigned_" + apk_name;
                    String aligned_apk = out_dir + File.separator + "aligned_" + apk_name;
                    String final_apk = out_dir + File.separator + apk_name;
                    main_frame.appendToLog("Step 1: Building Unsigned APK...\n", "debug");
                    main_frame.appendToLog("Building to path : " + final_apk, "important");
                    List<String> buildCmd = Arrays.asList("java", "-jar", tool("apktool.jar"), "b", project_dir, "-f", "-o", unsigned_apk);
                    if (!run_internal_process(buildCmd)) {
                        apktool_helper.checkHeapUsage();
                        return false;
                    }
                    main_frame.appendToLog("\n\nStep 2: Aligning APK Resources ...", "debug");
                    main_frame.appendToLog("-----------------------------", "debug");
                    List<String> alignCmd = Arrays.asList(tool("zipalign.exe"), "-v", "-p", "-f", "4", unsigned_apk, aligned_apk);
                    if (!run_internal_process(alignCmd)) {
                        main_frame.appendToLog("Zipalign failed. Ensure zipalign.exe is in Resources.\n", "error");
                        apktool_helper.checkHeapUsage();
                        return false;
                    }
                    main_frame.appendToLog("Step 3: Signing with apksigner...\n", "debug");
                    if (apktool_helper.run_apksigner(res_path, aligned_apk, final_apk)) {
                        new File(unsigned_apk).delete();
                        new File(aligned_apk).delete();
                        long duration = System.currentTimeMillis() - start_time;
                        main_frame.appendToLog("APK Built, Aligned, and Signed in " + (duration / 1000) + "s\n", "important");
                        NotificationManager.showSuccess("APK signed successfully");
                        apktool_helper.checkHeapUsage();
                        return true;
                    }
                    main_frame.appendToLog("Failed to sign apk\n", "debug");
                    apktool_helper.checkHeapUsage();
                    return false;
                }
            } catch (Exception e) {
                main_frame.appendToLog("Critical Build Error: " + e.getMessage() + "\n", "error");
                return false;
            }
        }
        main_frame.appendToLog("No path provided !!!\n", "debug");
        return false;
    }

    private static boolean run_internal_process(List<String> cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        currentProcess = process;
        task_registry.register(taskNameFor(cmd), process, cmd);
        try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (currentProcess == null) {
                    process.destroy();
                    return false;
                }
                // appendToLog already hops to the EDT; "debug" keeps tool output visible.
                main_frame.appendToLog(line, "debug");
            }
        }
        int exitCode = process.waitFor();
        currentProcess = null;
        return exitCode == 0;
    }

    /** Friendly Task Manager label for a tool command line. */
    private static String taskNameFor(List<String> cmd) {
        if (cmd == null || cmd.isEmpty()) return "process";
        String joined = String.join(" ", cmd).toLowerCase();
        if (joined.contains("apktool.jar")) return "apktool";
        if (joined.contains("apksigner.jar")) return "apksigner";
        if (joined.contains("zipalign")) return "zipalign";
        if (joined.contains("aapt2")) return "aapt2";
        if (joined.contains("ffmpeg")) return "ffmpeg";
        if (joined.contains("yt-dlp")) return "yt-dlp";
        if (joined.contains("apkeep")) return "apkeep";
        if (joined.contains("adb")) return "adb";
        String first = new File(cmd.get(0)).getName();
        return first.isEmpty() ? "process" : first;
    }

}
