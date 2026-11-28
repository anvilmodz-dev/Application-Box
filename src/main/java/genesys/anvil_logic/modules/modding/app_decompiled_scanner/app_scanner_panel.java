package genesys.anvil_logic.modules.modding.app_decompiled_scanner;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.modding.apktool.apktool_decompiled_scanner;
import genesys.anvil_logic.modules.modding.apktool.apktool_helper;
import genesys.anvil_logic.modules.modding.apktool.apktool_wrapper;
import genesys.anvil_logic.modules.quick_search.sauron_scanner;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static spawner.main_frame.appendToLog;

/**
 * Scan and Automatic Patches panel - extracted from apktool_wrapper
 * Handles Decompiled Scan results and Apply Automatic Patches UI + logic.
 * Modernized for AAA production readiness.
 */
public class app_scanner_panel {

    // Re-exported state for apktool_wrapper compatibility
    public static JPanel scanResultsPanel;
    public static JPanel patchPanel;
    public static JPanel scanRow;
    public static JLabel debugStatusLabel;
    public static JLabel adsStatusLabel;
    public static JLabel smaliStatusLabel;
    public static JButton scanBtn;
    public static JLabel il2cppStatusLabel;
    public static JButton toggleDebugBtn;
    public static JButton findAdsBtn;
    public static JButton patchAdsBtn;
    public static JButton findSmaliBtn;
    public static JButton openSmaliBtn;
    public static JButton openManifestBtn;
    public static JButton openLibsBtn;
    public static JButton openMainActivityBtn;
    public static JLabel rootActivityNameLabel;
    public static JLabel lifecycleCreateLabel;
    public static JLabel lifecycleResumeLabel;
    public static JLabel lifecyclePauseLabel;
    public static JLabel lifecycleDestroyLabel;

    private static final String BTN_STYLE_GHOST = "arc: 8; background: null; borderColor: $Component.borderColor; foreground: $Label.foreground; focusWidth: 0; hoverBackground: $Button.hoverBackground;";
    private static final String BTN_STYLE_PRIMARY = "arc: 8; background: null; borderColor: $Component.accentColor; foreground: $Component.accentColor; focusWidth: 0; hoverBackground: $Button.hoverBackground;";
    private static final String BADGE_STYLE_BASE = "arc: 999; border: 4,10,4,10; font: bold 11; background: null; foreground: $Label.foreground;";

    // Card styling lives in spawner.app_theme (single source of truth).

    private static JComponent wrapCard(String title, JComponent inner) {
        try { inner.setOpaque(false); } catch (Exception ignored) {}
        spawner.app_theme.RoundedCard card = new spawner.app_theme.RoundedCard(16, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder(), 20, 24, 20, 24);

        JLabel titleLabel = new JLabel(title);
        titleLabel.putClientProperty(FlatClientProperties.STYLE, "font: bold 17;");
        titleLabel.setForeground(spawner.app_theme.text());
        titleLabel.setBorder(new EmptyBorder(0, 0, 12, 0));

        card.add(titleLabel, BorderLayout.NORTH);
        card.add(inner, BorderLayout.CENTER);
        return card;
    }

    private static JPanel createPropertyRow(String labelText, JLabel valueLabel, JComponent... actions) {
        JPanel row = new JPanel(new BorderLayout(15, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(6, 0, 6, 0));

        JLabel title = new JLabel(labelText);
        title.putClientProperty(FlatClientProperties.STYLE, "font: bold 13;"); title.setForeground(spawner.app_theme.muted());
        title.setPreferredSize(new Dimension(110, 28));

        valueLabel.putClientProperty(FlatClientProperties.STYLE, "font: bold 13;"); valueLabel.setForeground(spawner.app_theme.text());

        JPanel leftGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        leftGroup.setOpaque(false);
        leftGroup.add(title);
        leftGroup.add(valueLabel);
        row.add(leftGroup, BorderLayout.WEST);

        if (actions != null && actions.length > 0) {
            JPanel actionGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
            actionGroup.setOpaque(false);
            for (JComponent act : actions) actionGroup.add(act);
            row.add(actionGroup, BorderLayout.EAST);
        }
        return row;
    }

    private static JButton createBtn(String text, String style) {
        JButton btn = new JButton(text);
        btn.putClientProperty(FlatClientProperties.STYLE, style);
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        return btn;
    }

    public static JPanel createScanResultPanel() {
        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setOpaque(false);

        // --- Initialization ---
        il2cppStatusLabel = new JLabel("PENDING");
        debugStatusLabel = new JLabel("PENDING");
        adsStatusLabel = new JLabel("PENDING");
        smaliStatusLabel = new JLabel("PENDING");
        rootActivityNameLabel = new JLabel("PENDING");

        toggleDebugBtn = createBtn("Toggle", BTN_STYLE_GHOST);
        findAdsBtn = createBtn("Find", BTN_STYLE_GHOST);
        patchAdsBtn = createBtn("Patch", BTN_STYLE_PRIMARY);
        findSmaliBtn = createBtn("Find", BTN_STYLE_GHOST);
        openSmaliBtn = createBtn("Open", BTN_STYLE_GHOST);

        toggleDebugBtn.setEnabled(false);
        findAdsBtn.setEnabled(false);
        patchAdsBtn.setEnabled(false);
        findSmaliBtn.setEnabled(false);
        openSmaliBtn.setEnabled(false);

        // --- Property List ---
        root.add(createPropertyRow("IL2CPP Engine:", il2cppStatusLabel));
        root.add(createPropertyRow("Debuggable:", debugStatusLabel, toggleDebugBtn));
        root.add(createPropertyRow("Ad Libraries:", adsStatusLabel, findAdsBtn, patchAdsBtn));
        root.add(createPropertyRow("Smali Source:", smaliStatusLabel, findSmaliBtn, openSmaliBtn));

        JPanel rootActRow = createPropertyRow("Root Activity:", rootActivityNameLabel);
        rootActivityNameLabel.putClientProperty(FlatClientProperties.STYLE, "font: 13;"); rootActivityNameLabel.setForeground(spawner.app_theme.brand2());
        root.add(rootActRow);

        root.add(Box.createVerticalStrut(15));

        // --- Lifecycle Section ---
        JLabel lifecycleTitle = new JLabel("Lifecycle Hooks");
        lifecycleTitle.putClientProperty(FlatClientProperties.STYLE, "font: bold 12;"); lifecycleTitle.setForeground(spawner.app_theme.muted());

        JPanel lifecycleHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        lifecycleHeader.setOpaque(false);
        lifecycleHeader.add(lifecycleTitle);
        root.add(lifecycleHeader);

        JPanel lifecycleBadges = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        lifecycleBadges.setOpaque(false);
        lifecycleBadges.setBorder(new EmptyBorder(4, -4, 15, 0)); // Shift left to align

        lifecycleCreateLabel = new JLabel("onCreate");
        lifecycleResumeLabel = new JLabel("onResume");
        lifecyclePauseLabel = new JLabel("onPause");
        lifecycleDestroyLabel = new JLabel("onDestroy");

        for (JLabel lbl : new JLabel[]{lifecycleCreateLabel, lifecycleResumeLabel, lifecyclePauseLabel, lifecycleDestroyLabel}) {
            lbl.putClientProperty(FlatClientProperties.STYLE, BADGE_STYLE_BASE);
            lifecycleBadges.add(lbl);
        }
        root.add(lifecycleBadges);

        // --- Global Actions Section ---
        JPanel actionGrid = new JPanel(new GridLayout(1, 3, 10, 0));
        actionGrid.setOpaque(false);

        openManifestBtn = createBtn("Open Manifest", BTN_STYLE_GHOST);
        openLibsBtn = createBtn("Inspect Libs", BTN_STYLE_GHOST);
        openMainActivityBtn = createBtn("Open Root Activity", BTN_STYLE_PRIMARY);

        for (JButton btn : new JButton[]{openManifestBtn, openLibsBtn, openMainActivityBtn}) {
            btn.setEnabled(false);
            btn.setPreferredSize(new Dimension(0, 32));
            actionGrid.add(btn);
        }
        root.add(actionGrid);
        root.add(Box.createVerticalStrut(12));
        scanBtn = new JButton("  SCAN  ");
        scanBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; background: #00B050; foreground: #FFFFFF; font: bold 14; borderColor: #00B050; focusWidth: 0; hoverBackground: #009640;");
        scanBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        scanBtn.setToolTipText("Full scan: checks IL2CPP presence, Play Integrity libs, ad SDKs, root activity & lifecycle hooks, then prepares auto patches");
        scanBtn.setAlignmentX(0.5f);
        scanBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        scanBtn.setPreferredSize(new Dimension(0, 38));
        root.add(scanBtn);

        // Wire custom root activity listener
        openMainActivityBtn.setToolTipText("Open the launcher activity smali file from the decompiled project");
        openMainActivityBtn.addActionListener(e -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (dir.isEmpty()) { main_frame.appendToLog("No decompiled folder set.\n", "debug"); return; }
            new Thread(() -> {
                try {
                    File mf = new File(dir, "AndroidManifest.xml");
                    if (!mf.exists()) { main_frame.appendToLog("AndroidManifest.xml not found.\n", "error"); return; }
                    String xml = new String(Files.readAllBytes(mf.toPath()));
                    String activity = apktool_decompiled_scanner.findLauncherActivity(xml);
                    if (activity == null) activity = apktool_decompiled_scanner.findFirstActivity(xml);
                    if (activity == null) { main_frame.appendToLog("No activity found in manifest.\n", "error"); return; }
                    String pkg = apktool_decompiled_scanner.extractAttribute(xml, "package");
                    if (pkg == null) pkg = "";
                    String fqcn = activity.startsWith(".") ? pkg + activity : activity;
                    main_frame.appendToLog("Activity: " + fqcn + "\n", "debug");
                    if (!fqcn.contains(".")) fqcn = pkg + "." + activity;
                    String smaliPath = fqcn.replace('.', File.separatorChar) + ".smali";
                    File[] smaliDirs = new File(dir).listFiles((d, n) -> n.startsWith("smali"));
                    File foundFile = null;
                    if (smaliDirs != null) for (File sDir : smaliDirs) { File candidate = new File(sDir, smaliPath); if (candidate.exists()) { foundFile = candidate; break; } }
                    if (foundFile != null && foundFile.exists()) {
                        final File target = foundFile;
                        SwingUtilities.invokeLater(() -> { try { Desktop.getDesktop().open(target); main_frame.appendToLog("Opened main activity\n", "result"); } catch (Exception ex) { main_frame.appendToLog("Failed to open: " + ex.getMessage() + "\n", "error"); } });
                    } else main_frame.appendToLog("Smali file not found for activity: " + fqcn + "\n", "error");
                } catch (Exception ex) { main_frame.appendToLog("Failed to locate main activity: " + ex.getMessage() + "\n", "error"); }
            }).start();
        });

        JComponent wrappedScan = wrapCard("Decompiled Architecture", root);
        scanResultsPanel = (JPanel) wrappedScan;
        return (JPanel) wrappedScan;
    }

    public static JPanel createPatchPanel() {
        // Removed per UX request - Automated Patching panel eliminated (no buttons under it)
        JPanel empty = new JPanel();
        empty.setOpaque(false);
        return empty;
    }

    public static void wireActions() {
        openManifestBtn.addActionListener(e -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (dir.isEmpty()) { main_frame.appendToLog("No decompiled folder set.\n", "debug"); return; }
            File manifest = new File(dir, "AndroidManifest.xml");
            if (manifest.exists()) {
                try { Desktop.getDesktop().open(manifest); main_frame.appendToLog("Opened AndroidManifest.xml\n", "result"); return; } catch (Exception ex) { main_frame.appendToLog("Failed to open manifest: " + ex.getMessage() + "\n", "error"); return; }
            }
            main_frame.appendToLog("AndroidManifest.xml not found in: " + dir + "\n", "error");
        });

        openLibsBtn.addActionListener(e -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (dir.isEmpty()) { main_frame.appendToLog("No decompiled folder set.\n", "debug"); return; }
            File libDir = new File(dir, "lib");
            if (libDir.exists() && libDir.isDirectory()) {
                try { Desktop.getDesktop().open(libDir); main_frame.appendToLog("Opened lib/ directory\n", "result"); return; } catch (Exception ex) { main_frame.appendToLog("Failed to open libs: " + ex.getMessage() + "\n", "error"); return; }
            }
            main_frame.appendToLog("lib/ directory not found in: " + dir + "\n", "debug");
        });

        toggleDebugBtn.addActionListener(e2 -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (dir.isEmpty()) return;
            try {
                File mf = new File(dir, "AndroidManifest.xml");
                if (!mf.exists()) { main_frame.appendToLog("Manifest not found.\n", "error"); return; }
                String content = new String(Files.readAllBytes(mf.toPath()));
                boolean isDebug = sauron_scanner.checkDebuggable(mf);
                String modified;
                if (isDebug) {
                    modified = content.replaceFirst("android:debuggable=\"true\"", "android:debuggable=\"false\"");
                    main_frame.appendToLog("Debugging DISABLED\n", "result");
                } else {
                    if (content.contains("android:debuggable=\"false\"")) modified = content.replaceFirst("android:debuggable=\"false\"", "android:debuggable=\"true\"");
                    else modified = content.replace("<application", "<application android:debuggable=\"true\"");
                    main_frame.appendToLog("Debugging ENABLED\n", "result");
                }
                Files.write(mf.toPath(), modified.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                debugStatusLabel.setText(isDebug ? "NO" : "YES");
                debugStatusLabel.setForeground(isDebug ? spawner.app_theme.muted() : spawner.app_theme.good());
            } catch (Exception ex) { main_frame.appendToLog("Failed to toggle debug: " + ex.getMessage() + "\n", "error"); }
        });

        findAdsBtn.addActionListener(e3 -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (!dir.isEmpty()) apktool_decompiled_scanner.openAdvertSmaliFiles(dir);
        });

        patchAdsBtn.addActionListener(e4 -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (!dir.isEmpty()) { apktool_decompiled_scanner.corruptAdLinks(dir); main_frame.appendToLog("Patched ad links in decompiled folder.\n", "result"); }
        });

        findSmaliBtn.addActionListener(e5 -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (!dir.isEmpty()) apktool_decompiled_scanner.openAdvertSmaliFiles(dir);
        });

        openSmaliBtn.addActionListener(e6 -> {
            String dir = apktool_wrapper.what_to_recompile.getText().trim();
            if (!dir.isEmpty()) apktool_decompiled_scanner.openAdvertSmaliFiles(dir);
        });
    }

    public static void updateScanResults(String dir, boolean debuggable, boolean adsFound, String rootActivity, boolean lcCreate, boolean lcResume, boolean lcPause, boolean lcDestroy, String pkg, String ver, String code) {
        SwingUtilities.invokeLater(() -> {
            debugStatusLabel.setText(debuggable ? "YES" : "NO");
            debugStatusLabel.setForeground(debuggable ? spawner.app_theme.good() : spawner.app_theme.muted());

            adsStatusLabel.setText(adsFound ? "DETECTED" : "NONE");
            adsStatusLabel.setForeground(adsFound ? spawner.app_theme.warn() : spawner.app_theme.muted());

            if (rootActivity != null && !rootActivity.isEmpty()) {
                rootActivityNameLabel.setText(rootActivity);
                rootActivityNameLabel.putClientProperty(FlatClientProperties.STYLE, "font: 13;"); rootActivityNameLabel.setForeground(spawner.app_theme.brand2());
            } else {
                rootActivityNameLabel.setText("NOT FOUND");
                rootActivityNameLabel.setForeground(spawner.app_theme.bad());
            }

            updateLifecycleBadge(lifecycleCreateLabel, "onCreate", lcCreate);
            updateLifecycleBadge(lifecycleResumeLabel, "onResume", lcResume);
            updateLifecycleBadge(lifecyclePauseLabel, "onPause", lcPause);
            updateLifecycleBadge(lifecycleDestroyLabel, "onDestroy", lcDestroy);
        });
    }

    public static void setIl2CppStatus(boolean found) {
        SwingUtilities.invokeLater(() -> {
            if (il2cppStatusLabel != null) {
                il2cppStatusLabel.setText(found ? "YES" : "NO");
                il2cppStatusLabel.setForeground(found ? spawner.app_theme.good() : spawner.app_theme.muted());
            }
        });
    }

    private static void updateLifecycleBadge(JLabel badge, String prefix, boolean active) {
        if (active) {
            badge.putClientProperty(FlatClientProperties.STYLE,
                    "arc: 999; border: 4,10,4,10; font: bold 11; background: #1f9d63; foreground: #FFFFFF;");
        } else {
            badge.putClientProperty(FlatClientProperties.STYLE, BADGE_STYLE_BASE);
        }
    }
}