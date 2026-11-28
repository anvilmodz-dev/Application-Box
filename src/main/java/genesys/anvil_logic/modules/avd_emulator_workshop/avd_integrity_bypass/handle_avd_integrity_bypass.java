package genesys.anvil_logic.modules.avd_emulator_workshop.avd_integrity_bypass;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.adb_shell_util;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.avd_integrity_config;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.emulator_controller;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static genesys.memory.local_storage.selectDirectory;
import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;
import static spawner.main_frame_helper.styleBtn;

public class handle_avd_integrity_bypass {

    private static final Color ACCENT = new Color(0x7367F0); // More vibrant modern purple
    private static final Color ACCENT2 = new Color(0x00CFE8); // Brighter cyan/blue for gradients
    private static final Color GOOD = new Color(0x28C76F); // Material success green
    private static final Color WARN = new Color(0xFF9F43); // Material warning amber
    private static final Color BAD = new Color(0xEA5455); // Material danger red
    private static final Color DIM = new Color(0xA8B1C2);

    private static final String[] STEP_LABELS = {"Root", "Push to Device", "Modules", "Config", "Keybox", "Test"};
    private static final String[] STEP_SUB = {
            "Root the AVD with Magisk",
            "Push anything you want onto the device",
            "Install the trusted Magisk modules",
            "Deploy PIF + TEESimulator config",
            "Install your private keybox",
            "Pass Play Integrity"
    };
    private static int SIDE_W = 940;
    private static int SIDE_H = 720;

    /**
     * Sizes the widget to the actual screen so it never exceeds the visible width
     * (no horizontal scrolling ever). Falls back to the default 940x720 if unusable.
     */
    private static void measureWorkArea() {
        try {
            Rectangle b = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            SIDE_W = Math.max(700, Math.min(940, b.width - 120));
            SIDE_H = Math.max(520, Math.min(720, b.height - 120));
        } catch (Exception e) {
            SIDE_W = 940;
            SIDE_H = 720;
        }
    }

    // Step progression is session-only on purpose: the wizard always opens on
    // step 1 and nothing about the current step is ever written to cache.
    private static volatile long navLockUntil = 0;

    private static avd_integrity_config cfg;
    private static emulator_controller controller;
    private static adb_shell_util adb;

    // UI shell
    private static JPanel rootPanel;
    private static ProgressTrack track;
    private static SlideHost slideHost;
    private static JButton backBtn;
    private static JButton nextBtn;
    private static JButton cancelBtn;
    private static JLabel statusLine;
    private static boolean[] done = new boolean[6];
    private static int current = 0;
    private static JComponent[] slides = new JComponent[6];

    private static volatile boolean busy = false;
    private static volatile boolean cancelRequested = false;
    private static volatile Process visibleProcess;

    // ---------- entry point (registered from main_frame) ----------
    public static JPanel build_avd_integrity_bypass_panel() {
        measureWorkArea();
        cfg = new avd_integrity_config(cacheManager);
        controller = new emulator_controller(cfg);
        adb = controller.adb();
        // Drop cached slides from any previous build so the UI never shows
        // components bound to the old cfg/controller instance.
        slides = new JComponent[6];
        busy = false;
        cancelRequested = false;

        rootPanel = new JPanel(new BorderLayout(0, 8));
        rootPanel.setBorder(new EmptyBorder(4, 0, 4, 0));
        rootPanel.setOpaque(false);

        track = new ProgressTrack();
        JPanel trackWrap = new JPanel(new BorderLayout());
        trackWrap.setOpaque(false);
        trackWrap.add(track, BorderLayout.CENTER);
        rootPanel.add(trackWrap, BorderLayout.NORTH);

        slideHost = new SlideHost();
        rootPanel.add(slideHost, BorderLayout.CENTER);
        rootPanel.add(buildNav(), BorderLayout.SOUTH);

        // Always open on step 1 - never restore a cached step.
        current = 0;
        done = new boolean[6];
        navLockUntil = 0;
        slides[current] = buildSlide(current);
        slideHost.present(slides[current], true);
        refreshNavState();

        spawner.app_theme.RoundedCard frame = new spawner.app_theme.RoundedCard(16, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder());
        JLabel frameTitle = new JLabel("AVD Integrity Auto-Bypass");
        frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 17));
        frameTitle.setForeground(spawner.app_theme.text());
        frame.add(frameTitle, BorderLayout.NORTH);
        frame.add(rootPanel, BorderLayout.CENTER);
        return frame;
    }

    // ---------- navigation (session-only: no step state touches the cache) ----------
    private static JPanel buildNav() {

        JPanel nav = new JPanel(new BorderLayout(12, 4));
        nav.setBorder(new EmptyBorder(4, 16, 4, 16));
        nav.setOpaque(false);

        statusLine = new JLabel("Ready.");
        statusLine.setFont(statusLine.getFont().deriveFont(Font.PLAIN, 13f));
        statusLine.setForeground(spawner.app_theme.muted());
        nav.add(statusLine, BorderLayout.WEST);

        JPanel right = new JPanel(new GridLayout(1, 3, 12, 0));
        right.setOpaque(false);
        cancelBtn = new JButton("Cancel");
        styleBtn(cancelBtn);
        cancelBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,18,6,18; focusWidth: 0; foreground: #EA5455;");
        cancelBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        cancelBtn.setToolTipText("Abort the running step (kills the visible console window)");
        cancelBtn.setVisible(false);
        cancelBtn.addActionListener(e -> cancelRunning());

        backBtn = new JButton("Back");
        styleBtn(backBtn);
        backBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,18,6,18; focusWidth: 0;");
        backBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        backBtn.addActionListener(e -> navSlide(-1));

        nextBtn = new JButton("Next  >>");
        nextBtn.setFont(nextBtn.getFont().deriveFont(Font.BOLD));
        nextBtn.putClientProperty(FlatClientProperties.STYLE_CLASS, "button.default");
        nextBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,18,6,18; focusWidth: 0; background: " + cHex(ACCENT) + "; foreground: #ffffff;");
        nextBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        nextBtn.setFocusPainted(false);
        nextBtn.addActionListener(e -> navSlide(+1));

        right.add(cancelBtn);
        right.add(backBtn);
        right.add(nextBtn);
        nav.add(right, BorderLayout.EAST);
        return nav;
    }

    private static void navSlide(int dir) {
        if (busy) return;
        // Debounce: ignore clicks while the 350ms slide animation is in flight.
        // Without this, rapid clicks stacked overlapping animations and the
        // buttons felt laggy or dead.
        if (System.currentTimeMillis() < navLockUntil) return;
        int target = current + dir;
        if (target < 0 || target > 5) return;
        setCurrent(target, dir > 0);
    }

    private static void setCurrent(int index, boolean forward) {
        current = index;
        navLockUntil = System.currentTimeMillis() + 400;
        backBtn.setEnabled(false);
        nextBtn.setEnabled(false);
        if (slides[current] == null) slides[current] = buildSlide(current);
        slideHost.present(slides[current], forward);
        track.repaint();
        // Re-enable nav once the animation has landed (one-shot, EDT-safe).
        Timer unlock = new Timer(400, e -> refreshNavState());
        unlock.setRepeats(false);
        unlock.start();
    }

    private static void refreshNavState() {
        backBtn.setEnabled(!busy && current > 0);
        nextBtn.setEnabled(!busy && current < 5);
        cancelBtn.setVisible(busy);
        if (current == 5) nextBtn.setText("Finish");
        else nextBtn.setText("Next  >>");
    }

    private static void markDoneAndAdvance(int index) {
        done[index] = true;
        track.repaint();
        SwingUtilities.invokeLater(() -> {
            if (index + 1 < 6) setCurrent(index + 1, true);
            else refreshNavState();
        });
    }

    // ---------- slide builder ----------
    private static JComponent buildSlide(int index) {
        switch (index) {
            case 0: return buildSlideRoot();
            case 1: return buildSlidePushDevice();
            case 2: return buildSlideModules();
            case 3: return buildSlideConfig();
            case 4: return buildSlideKeybox();
            default: return buildSlideTest();
        }
    }

    private static JPanel slideShell(int index, JComponent body, JComponent footer) {
        JPanel slide = new JPanel(new BorderLayout(0, 14));
        slide.setBackground(slideBg());
        slide.setBorder(new EmptyBorder(4, 8, 4, 8));

        JPanel north = new JPanel(new GridBagLayout());
        north.setOpaque(false);
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(0, 6, 4, 6);
        gc.anchor = GridBagConstraints.WEST;

        gc.gridx = 0; gc.gridy = 0;
        JLabel badge = new JLabel("  STEP " + (index + 1) + " OF 6  ") {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        badge.setOpaque(false);
        badge.setForeground(Color.WHITE);
        badge.setBackground(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 210));
        badge.setFont(badge.getFont().deriveFont(Font.BOLD, 12f));
        north.add(badge, gc);

        gc.gridx = 1; gc.gridy = 0; gc.weightx = 1.0;
        JLabel title = new JLabel(" " + STEP_SUB[index]);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
        title.setForeground(spawner.app_theme.text());
        north.add(title, gc);

        gc.gridx = 0; gc.gridy = 1; gc.gridwidth = 2;
        gc.weighty = 1.0;
        gc.insets = new Insets(4, 6, 12, 6);
        JLabel subtitle = new JLabel(stepIntro(index));
        subtitle.setFont(subtitle.getFont().deriveFont(Font.PLAIN, 13f));
        subtitle.setForeground(spawner.app_theme.muted());
        north.add(subtitle, gc);

        gc.gridy = 2; gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 4, 0, 4);
        north.add(gradBar(), gc);

        JPanel center = new JPanel(new BorderLayout());
        center.setOpaque(false);
        center.add(north, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(body, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        center.add(scroll, BorderLayout.CENTER);

        slide.add(center, BorderLayout.CENTER);
        if (footer != null) slide.add(footer, BorderLayout.SOUTH);
        return slide;
    }

    private static String stepIntro(int index) {
        switch (index) {
            case 0: return "Prepare the emulator for integrity bypassing by installing Magisk root.";
            case 1: return "Copy any files and folders you want onto the emulator - everything is pushed to its Download folder.";
            case 2: return "Install the exact set of modules that produce a clean, attested environment.";
            case 3: return "Deploy the passing fingerprints and TEESimulator spoof configuration.";
            case 4: return "Bolt on a private hardware-backed keybox so Strong Integrity checks out.";
            default: return "Finish with Google Play sign-in and verify all three integrity levels pass.";
        }
    }

    // =====================================================================
    // SLIDE 1 - ROOT
    // =====================================================================
    private static JTextField rootDirField;
    private static JTextField ramdiskField;
    private static JLabel rootStatusLabel;
    private static JLabel deviceLabel;
    private static JLabel androidLabel;

    private static JComponent buildSlideRoot() {
        rootDirField = new JTextField(30);
        File rd = cfg.rootAvdDir();
        rootDirField.setText(rd == null ? "" : rd.getAbsolutePath());
        rootDirField.setEditable(false);
        styleTextField(rootDirField);
        enablePathDrop(rootDirField, cfg::setRootAvdDir);

        ramdiskField = new JTextField(30);
        File rk = cfg.pickRamdisk();
        if (rk != null) ramdiskField.setText(rk.getAbsolutePath());
        styleTextField(ramdiskField);
        enablePathDrop(ramdiskField, cfg::setRamdiskPath);

        rootStatusLabel = new JLabel("unknown");
        rootStatusLabel.setFont(rootStatusLabel.getFont().deriveFont(Font.BOLD, 14f));
        deviceLabel = new JLabel("no device");
        deviceLabel.setFont(deviceLabel.getFont().deriveFont(Font.PLAIN, 13f));
        androidLabel = new JLabel("-");
        androidLabel.setFont(androidLabel.getFont().deriveFont(Font.PLAIN, 13f));
        androidLabel.setForeground(spawner.app_theme.muted());

        JPanel body = slideBody();

        body.add(infoCard("Why root first?",
                "Play Integrity treats an unrooted emulator as untrusted. Rooting it with Magisk is the foundation "
                        + "of the whole bypass - the modules and spoofs you install next depend on Magisk being present."));

        body.add(boxGap());
        body.add(stepCard("What you need", new String[]{
                "A folder containing rootAVD.bat and Magisk.zip.",
                "The ramdisk.img for the emulator's system image.",
                "A running AVD (launched from Emulator Workshop) before you begin or right after."
        }));

        body.add(boxGap());
        JPanel cfgCard = card("Rooting setup");
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(8, 8, 8, 8);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0;
        g.gridy = 0;
        grid.add(new JLabel("rootAVD folder:"), g);
        g.gridx = 1;
        g.weightx = 1.0;
        grid.add(rootDirField, g);
        g.weightx = 0;
        g.gridx = 2;
        g.gridy = 0;
        JButton browseRoot = new JButton("Browse");
        styleBrowseBtn(browseRoot);
        browseRoot.addActionListener(e -> {
            File f = selectDirectory(main_frame.mainFrameInstance, "Select rootAVD folder");
            if (f != null) {
                cfg.setRootAvdDir(f.getAbsolutePath());
                rootDirField.setText(f.getAbsolutePath());
            }
        });
        grid.add(browseRoot, g);
        g.gridy = 1;
        g.gridx = 0;
        grid.add(new JLabel("ramdisk.img:"), g);
        g.gridx = 1;
        g.weightx = 1.0;
        grid.add(ramdiskField, g);
        g.weightx = 0;
        g.gridx = 2;
        JButton browseRam = new JButton("Browse");
        styleBrowseBtn(browseRam);
        browseRam.addActionListener(e -> {
            JFileChooser fc = genesys.memory.local_storage.chooser(ramdiskField.getText(),
                    JFileChooser.FILES_ONLY, "Select ramdisk.img");
            if (fc.showOpenDialog(main_frame.mainFrameInstance) == JFileChooser.APPROVE_OPTION) {
                cfg.setRamdiskPath(fc.getSelectedFile().getAbsolutePath());
                ramdiskField.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        grid.add(browseRam, g);
        cfgCard.add(grid, BorderLayout.CENTER);
        body.add(cfgCard);

        body.add(boxGap());
        JPanel statusCard = card("Live device status");
        JPanel st = new JPanel(new GridBagLayout());
        st.setOpaque(false);
        GridBagConstraints s = new GridBagConstraints();
        s.insets = new Insets(4, 8, 4, 8);
        s.gridx = 0; s.gridy = 0; s.anchor = GridBagConstraints.WEST;
        st.add(new JLabel("Root status:"), s);
        s.gridx = 1; s.weightx = 1.0; s.fill = GridBagConstraints.HORIZONTAL;
        st.add(rootStatusLabel, s);
        s.gridx = 0; s.gridy = 1; s.weightx = 0; s.fill = GridBagConstraints.NONE;
        st.add(new JLabel("Device:"), s);
        s.gridx = 1; s.weightx = 1.0; s.fill = GridBagConstraints.HORIZONTAL;
        st.add(deviceLabel, s);
        s.gridx = 0; s.gridy = 2; s.weightx = 0; s.fill = GridBagConstraints.NONE;
        st.add(new JLabel("Android:"), s);
        s.gridx = 1; s.weightx = 1.0; s.fill = GridBagConstraints.HORIZONTAL;
        st.add(androidLabel, s);
        JButton refreshDev = new JButton("Refresh status");
        styleBrowseBtn(refreshDev);
        refreshDev.addActionListener(e -> refreshDeviceInfo());
        s.gridx = 2; s.gridy = 0; s.gridheight = 3; s.fill = GridBagConstraints.NONE;
        st.add(refreshDev, s);
        statusCard.add(st, BorderLayout.CENTER);
        body.add(statusCard);

        body.add(boxGap());
        body.add(note("When the rootAVD window opens, watch the emulator: as soon as Magisk appears, tap Install > " + "Patch a file, pick Download/fakeboot.img and confirm. Do not close the black window until it exits on its own."));
        body.add(boxGap());
        

        JPanel foot = footBar();

        foot.add(actionBtn("Begin Rooting", ACCENT, e -> beginRooting()));
        foot.add(actionBtn("Already Rooted - Skip", GOOD, e -> markDoneAndAdvance(0)));

        SwingUtilities.invokeLater(handle_avd_integrity_bypass::refreshDeviceInfo);

        return slideShell(0, body, foot);
    }

    private static void refreshDeviceInfo() {
        new Thread(() -> {
            if (controller == null) return;
            String serial = controller.deviceSerial();
            String version;
            String root;
            try {
                version = serial == null ? "-" : controller.androidVersion();
                root = serial == null ? "no device" : controller.rootStatus();
            } catch (Exception e) {
                version = "-";
                root = "error";
            }
            final String fs = serial == null ? "no device" : serial;
            final String fv = version;
            final String fr = root;
            SwingUtilities.invokeLater(() -> {
                deviceLabel.setText(fs + (serial == null ? "" : " (online)"));
                androidLabel.setText(fv);
                rootStatusLabel.setText(fr);
                rootStatusLabel.setForeground(fr.startsWith("ROOTED") ? spawner.app_theme.good() : (fs.equals("no device") ? spawner.app_theme.muted() : spawner.app_theme.warn()));
            });
        }, "avd-bypass-status").start();
    }

    private static void appendRootLog(String msg) {
        bypassLog("root", msg);
    }

    private static void beginRooting() {
        if (busy) return;
        List<String> problems = preflightRoot();
        if (!problems.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String p : problems) sb.append("  - ").append(p).append("\n");
            appendRootLog("[ERROR] preflight failed.\n" + sb);
            return;
        }
        busy = true;
        setBusyUI();
        appendRootLog("Selected rootAVD dir: " + cfg.rootAvdDir());
        appendRootLog("Selected ramdisk:     " + cfg.pickRamdisk());
        appendRootLog("Starting rootAVD in a visible command window...");

        File rootDir = cfg.rootAvdDir();
        File ramdisk = cfg.pickRamdisk();
        File bat = writeBatch(rootDir, "KIT_rootavd_run.bat", buildAvdRootBatch(ramdisk));
        if (bat == null) {
            setFinished(false, "Could not write the helper batch file next to rootAVD.bat.");
            return;
        }

        new Thread(() -> {
            long start = System.currentTimeMillis();
            try {
                // 1) run rootAVD.bat in a visible cmd window (30 min cap - see Cancel)
                appendRootLog("Launching: " + rootDir.getAbsolutePath() + "\\rootAVD.bat " + ramdisk.getName() + " FAKEBOOTIMG");
                Process p = launchVisible(bat, rootDir);
                visibleProcess = p;
                int code = awaitProcess(p, "rootAVD is running (watch the emulator + console)...", 30L * 60 * 1000);
                visibleProcess = null;
                bat.delete();
                long afterBat = System.currentTimeMillis();
                appendRootLog("rootAVD window closed (exit code " + code + ") after " + ((afterBat - start) / 1000) + "s.");

                // 2) launch the rooted emulator
                appendRootLog("Launching the rooted emulator...");
                if (!launchRootedEmulator()) {
                    setFinished(false, "The rooted emulator could not be launched. Check the logs above.");
                    return;
                }
                long afterLaunch = System.currentTimeMillis();
                appendRootLog("Emulator up after " + ((afterLaunch - start) / 1000) + "s.");

                // 3) wait for boot and verify root
                boolean bootOk = controller != null && controller.waitForBoot(240000);
                boolean rootOk = bootOk && controller != null && controller.verifyRoot(120000);
                if (!bootOk) {
                    setFinished(false, "Emulator did not finish booting in time. Relaunch from Emulator Workshop and press 'Already Rooted - Skip'.");
                    return;
                }
                if (!rootOk) {
                    setFinished(false, "Device booted but Magisk root was NOT detected. Check the Magisk patch went through and reboot once, then press 'Already Rooted - Skip'.");
                    return;
                }
                appendRootLog("Magisk root verified. Moving to module installation.");
                SwingUtilities.invokeLater(() -> {
                    rootStatusLabel.setText("ROOTED");
                    rootStatusLabel.setForeground(spawner.app_theme.good());
                });
                setFinished(true, "Rooting complete. Device is rooted with Magisk.");
                markDoneAndAdvance(0);
            } catch (Exception ex) {
                visibleProcess = null;
                bat.delete();
                setFinished(false, "Rooting failed: " + ex.getMessage());
            }
        }, "avd-bypass-root").start();
    }

    private static boolean launchRootedEmulator() {
        // prefer the bundle's launch_rooted_emulator.bat in the rootAVD or recipe folder
        File candidate = null;
        File[] dirs = new File[]{cfg.rootAvdDir(), cfg.recipeFolder() == null ? null : new File(cfg.recipeFolder())};
        for (File d : dirs) {
            if (d != null) {
                File f = new File(d, "launch_rooted_emulator.bat");
                if (f.isFile()) { candidate = f; break; }
            }
        }
        if (candidate != null) {
            appendRootLog("Using " + candidate.getAbsolutePath());
            File runner = writeBatch(candidate.getParentFile(), "KIT_launch_helper.bat",
                    "@echo off\r\nchcp 65001 >nul\r\ntitle Application Box - Rooted Emulator\r\ncd /d \"%~dp0\"\r\ncall \"" + candidate.getAbsolutePath() + "\"\r\ntimeout /t 6 >nul\r\n");
            if (runner != null) {
                try {
                    Process p = launchVisible(runner, candidate.getParentFile());
                    awaitProcess(p, "Rooted emulator is launching...", 10L * 60 * 1000);
                    runner.delete();
                    return true;
                } catch (Exception e) {
                    runner.delete();
                    appendToLog("launch_rooted_emulator.bat failed: " + e.getMessage(), "error");
                }
            }
        } else {
            appendRootLog("No launch_rooted_emulator.bat found - starting with the emulator command line.");
        }
        appendRootLog("Cold-booting the rooted AVD and waiting for boot...");
        return controller != null && controller.launchEmulator(false, 300000);
    }

    private static List<String> preflightRoot() {
        List<String> out = new ArrayList<>();
        File d = cfg.rootAvdDir();
        if (d == null || !d.isDirectory()) out.add("rootAVD folder is missing - pick the folder that contains rootAVD.bat.");
        else {
            if (cfg.rootAvdBat() == null || !cfg.rootAvdBat().isFile()) out.add("rootAVD.bat was not found inside the rootAVD folder.");
            if (cfg.magiskZip() == null || !cfg.magiskZip().isFile())
                out.add("Magisk.zip was not found next to rootAVD.bat - place the bundled Magisk.zip there (rootAVD must not download a fresh one).");
        }
        File ram = cfg.pickRamdisk();
        if (ram == null || !ram.isFile()) out.add("ramdisk.img not found - browse to the system image ramdisk (system-images/android-36/google_apis_playstore/x86_64/ramdisk.img).");
        return out;
    }

    private static String buildAvdRootBatch(File ramdisk) {
        StringBuilder sb = new StringBuilder();
        sb.append("@echo off\r\n");
        sb.append("chcp 65001 >nul\r\n");
        sb.append("title AVD Rooting - rootAVD (Application Box)\r\n");
        sb.append("cd /d \"%~dp0\"\r\n");
        sb.append("echo ============================================\r\n");
        sb.append("echo    AVD ROOTING  (rootAVD.bat FAKEBOOTIMG)\r\n");
        sb.append("echo ============================================\r\n");
        sb.append("echo  Working dir : %CD%\r\n");
        sb.append("echo  Ramdisk     : ").append(ramdisk.getAbsolutePath()).append("\r\n");
        sb.append("echo.\r\n");
        sb.append("echo  KEEP THIS WINDOW OPEN. Watch the emulator window.\r\n");
        sb.append("echo  When Magisk opens: Magisk > Install > Patch a file,\r\n");
        sb.append("echo  choose Download/fakeboot.img and confirm.\r\n");
        sb.append("echo.\r\n");
        sb.append("call rootAVD.bat \"").append(ramdisk.getAbsolutePath()).append("\" FAKEBOOTIMG\r\n");
        sb.append("echo.\r\n");
        sb.append("echo  rootAVD finished with exit code %ERRORLEVEL%\r\n");
        sb.append("timeout /t 8 >nul\r\n");
        return sb.toString();
    }

    // =====================================================================
    // SLIDE 2 - MODULES
    // =====================================================================
    private static JTextField modulesDirField;
    private static JPanel pushRowPanel;
    private static final Map<File, JCheckBox> allZipChecks = new LinkedHashMap<>();
    private static final Map<File, JCheckBox> pushChecks = new LinkedHashMap<>();
    private static JTextField pushExtrasField;
    private static JTextField pushExtrasDestField;

    private static JComponent buildSlideModules() {
        modulesDirField = new JTextField(30);
        File md = cfg.modulesDir();
        modulesDirField.setText(md == null ? "" : md.getAbsolutePath());
        modulesDirField.setEditable(false);
        styleTextField(modulesDirField);
        enablePathDrop(modulesDirField, v -> {
            cfg.setModulesDir(v);
            scanModules();
        });
        modulesDirField.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { cfg.setModulesDir(modulesDirField.getText()); }
        });

        JPanel body = slideBody();

        body.add(infoCard("What are these?",
                "Zygisk Next, Zygisk Assistant, PlayIntegrityFork, TEESimulator and TrickyAddonModule form the exact stack that "
                        + "masks the emulator and keeps Play Integrity clean. Their version numbers change - any recent build "
                        + "of each works fine, the picker below just needs files that start with the same name."));

        body.add(boxGap());
        JPanel outerPush = card("push to device");
        outerPush.setLayout(new BorderLayout(0,8));
        JPanel pg = new JPanel(new BorderLayout(10, 4));
        pg.setOpaque(false);
        pg.add(modulesDirField, BorderLayout.CENTER);
        JButton browseMods = new JButton("Browse");
        styleBrowseBtn(browseMods);
        browseMods.setToolTipText("Pick the folder that contains the module ZIP files.");
        browseMods.addActionListener(e -> {
            File f = selectDirectory(main_frame.mainFrameInstance, "Select modules folder");
            if (f != null) {
                cfg.setModulesDir(f.getAbsolutePath());
                modulesDirField.setText(f.getAbsolutePath());
                scanModules();
            }
        });
        pg.add(browseMods, BorderLayout.EAST);
        outerPush.add(pg, BorderLayout.NORTH);

        pushRowPanel = new JPanel();
        pushRowPanel.setLayout(new BoxLayout(pushRowPanel, BoxLayout.Y_AXIS));
        pushRowPanel.setOpaque(false);
        pushRowPanel.setBorder(new EmptyBorder(8,4,4,4));
        outerPush.add(pushRowPanel, BorderLayout.CENTER);
        body.add(outerPush);

        body.add(boxGap());
        body.add(infoCard("Heads up - update after install",
                "Once the modules are installed, Magisk will show updates for them. After a reboot, open Magisk Manager > Modules and tap Update (or reinstall newer ZIPs from the same folder). Play Integrity fingerprints change often, so keep these 5 modules updated to stay passing."));

        body.add(boxGap());
        JPanel foot = footBar();

        foot.add(actionBtn("Install Modules on Device", ACCENT, e -> deployModules()));
        foot.add(actionBtn("Check for Module updates", ACCENT, e -> {
            String d = modulesDirField == null ? null : modulesDirField.getText().trim();
            File df = d == null || d.isEmpty() ? null : new File(d);
            module_updater.show(d, df, cfg, adb, controller, () -> scanModules());
        }));
        foot.add(actionBtn("I'll Do This Myself - Next", GOOD, e -> markDoneAndAdvance(2)));

        scanModules();
        return slideShell(2, body, foot);
    }

    private static void appendModuleLog(String msg) {
        bypassLog("modules", msg);
    }

    private static void scanModules() {
        if (pushRowPanel != null) { pushRowPanel.removeAll(); pushChecks.clear(); }
        allZipChecks.clear();
        File dir = new File(modulesDirField.getText().trim());
        if (!dir.isDirectory()) {
            if (pushRowPanel != null) {
                JLabel none2 = new JLabel("Pick a folder to see push options.");
                none2.setFont(none2.getFont().deriveFont(Font.PLAIN, 11f));
                none2.setForeground(spawner.app_theme.muted());
                pushRowPanel.add(none2);
                pushRowPanel.revalidate(); pushRowPanel.repaint();
            }
            return;
        }
        List<File> zips = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (f.isFile() && f.getName().toLowerCase().endsWith(".zip")) zips.add(f);
        zips.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));

        String[] families = {"zygisk-next", "zygisk-assistant", "playintegrityfork", "teesimulator", "trickyaddonmodule"};
        // Precompute normalized names / core flags / purposes once (was: regex per comparison, sorted twice).
        String[] famNorm = new String[families.length];
        for (int i = 0; i < families.length; i++) famNorm[i] = module_updater.normName(families[i]);
        String netFixNorm = module_updater.normName("avd-network-fix");
        List<ZipRow> rows = new ArrayList<>(zips.size());
        for (File z : zips) {
            String norm = module_updater.normName(z.getName());
            boolean core = norm.startsWith(netFixNorm);
            if (!core) for (String fn : famNorm) if (norm.startsWith(fn)) { core = true; break; }
            rows.add(new ZipRow(z, norm, core, module_updater.getModulePurpose(z.getName())));
        }
        // push panel (outer "push to device") - show push + install checkboxes for all ZIPs
        if (pushRowPanel != null) {
            pushRowPanel.removeAll();
            pushChecks.clear();
            if (!zips.isEmpty()) {
                JLabel pushTitle = new JLabel("Modules - tick Push and/or Install per ZIP (" + zips.size() + " found):");
                pushTitle.setFont(pushTitle.getFont().deriveFont(Font.BOLD, 11f));
                pushTitle.setForeground(spawner.app_theme.brand2());
                pushTitle.setBorder(new EmptyBorder(4, 0, 4, 0));
                pushRowPanel.add(pushTitle);
                for (ZipRow r : rows) pushRowPanel.add(buildPushRow(r));
                JLabel pushHint = new JLabel("<html><i>Phase 1 pushes ticked ZIPs to /sdcard/Download and verifies them; phase 2 runs magisk --install-module on the Install-ticked ones and reports installed vs failed.</i></html>");
                pushHint.setFont(pushHint.getFont().deriveFont(Font.PLAIN, 10f));
                pushHint.setForeground(spawner.app_theme.muted());
                pushHint.setBorder(new EmptyBorder(6, 12, 2, 0));
                pushRowPanel.add(pushHint);
                pushRowPanel.revalidate(); pushRowPanel.repaint();
            } else {
                JLabel nonePush = new JLabel("No ZIPs to push - add ZIPs to the folder.");
                nonePush.setFont(nonePush.getFont().deriveFont(Font.PLAIN, 11f));
                nonePush.setForeground(spawner.app_theme.muted());
                pushRowPanel.add(nonePush);
                pushRowPanel.revalidate(); pushRowPanel.repaint();
            }
        }
    }

    // Precomputed per-ZIP scan data (normalized once in scanModules).
    private static final class ZipRow {
        final File file;
        final String norm;
        final boolean core;
        final String purpose;
        ZipRow(File file, String norm, boolean core, String purpose) {
            this.file = file;
            this.norm = norm;
            this.core = core;
            this.purpose = purpose;
        }
    }

    private static JPanel buildPushRow(ZipRow r) {
        JLabel mark = new JLabel(r.core ? "[FOUND]" : "[ ]");
        mark.setFont(new Font("Consolas", Font.BOLD, 13));
        mark.setForeground(r.core ? spawner.app_theme.good() : spawner.app_theme.warn());
        mark.setBorder(new EmptyBorder(0, 4, 0, 0));
        mark.setToolTipText(r.core ? "Push selected" : "Not selected for push");
        String html = "<html><span style='font-family:Consolas; font-size:11px; color:#FFFFFF;'>" + escapeHtml(r.file.getName()) + "</span>"
                + "<span style='font-family:Segoe UI; font-size:11px; color:#28C76F'> - [" + escapeHtml(r.purpose) + "]</span></html>";
        JLabel lbl = new JLabel(html);
        lbl.setToolTipText(r.purpose);
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(4, 12, 4, 0));
        JPanel left = new JPanel(new BorderLayout(8, 0));
        left.setOpaque(false);
        left.add(mark, BorderLayout.WEST);
        left.add(lbl, BorderLayout.CENTER);
        row.add(left, BorderLayout.CENTER);
        JPanel checks = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        checks.setOpaque(false);
        JCheckBox pchk = new JCheckBox("Push");
        pchk.setOpaque(false);
        pchk.setFont(pchk.getFont().deriveFont(Font.PLAIN, 11f));
        pchk.setForeground(Color.WHITE);
        pchk.setSelected(r.core);
        pchk.setToolTipText("Tick to push " + r.file.getName() + " to device");
        pushChecks.put(r.file, pchk);
        checks.add(pchk);
        JCheckBox ichk = new JCheckBox("Install");
        ichk.setOpaque(false);
        ichk.setFont(ichk.getFont().deriveFont(Font.PLAIN, 11f));
        ichk.setForeground(r.core ? GOOD : DIM);
        ichk.setSelected(r.core);
        ichk.setToolTipText("Tick to install " + r.file.getName() + " after the push phase (magisk --install-module)");
        allZipChecks.put(r.file, ichk);
        checks.add(ichk);
        row.add(checks, BorderLayout.EAST);
        return row;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void deployModules() {
        if (busy) return;
        String dir = modulesDirField.getText().trim();
        if (dir.isEmpty() || !new File(dir).isDirectory()) {
            appendModuleLog("[ERROR] Modules folder missing. Pick it first.");
            return;
        }
        // gather checked modules - per-ZIP Push and Install boxes side by side
        List<File> toPush = new ArrayList<>();
        for (Map.Entry<File, JCheckBox> e : pushChecks.entrySet()) if (e.getValue().isSelected()) toPush.add(e.getKey());
        List<File> toInstall = new ArrayList<>();
        for (Map.Entry<File, JCheckBox> e : allZipChecks.entrySet()) if (e.getValue().isSelected()) toInstall.add(e.getKey());
        if (toPush.isEmpty() && toInstall.isEmpty()) {
            appendModuleLog("[ERROR] Nothing selected - tick at least one Push or Install box per ZIP above.");
            return;
        }
        if (!toPush.isEmpty()) { appendModuleLog("Selected " + toPush.size() + " module(s) for PUSH to /sdcard/Download:"); for (File f : toPush) appendModuleLog("  - " + f.getName()); }
        if (!toInstall.isEmpty()) { appendModuleLog("Selected " + toInstall.size() + " module(s) for INSTALL via magisk:"); for (File f : toInstall) appendModuleLog("  - " + f.getName()); }

        busy = true;
        setBusyUI();
        if (!toPush.isEmpty()) appendModuleLog("Phase 1/2: pushing " + toPush.size() + " module(s) to device...");
        if (!toInstall.isEmpty()) appendModuleLog("Phase 2/2 will install " + toInstall.size() + " module(s) via magisk after push verifies.");
        new Thread(() -> {
            long deployT0 = System.currentTimeMillis();
            boolean okAll = true;
            int pushOk = 0, pushVerified = 0;
            int instOk = 0, instFail = 0;
            final int pushTotal = toPush.size();
            final int instTotal = toInstall.size();
            try {
                String serial = controller.deviceSerial();
                if (serial == null) {
                    appendModuleLog("[ERROR] No device on adb.");
                    okAll = false;
                } else {
                    adb_shell_util.AdbResult r = adb.suOn(serial, "id", 20, false);
                    if (!r.success() || !r.output.contains("uid=0")) {
                        appendModuleLog("[ERROR] Device is not rooted (su denied). Root it first.");
                        okAll = false;
                    } else {
                        // ---- Phase 1: PUSH ticked ZIPs, then verify each landed on device ----
                        java.util.Set<String> pushed = new java.util.HashSet<>();
                        if (!toPush.isEmpty()) {
                            for (File z : toPush) {
                                String remote = "/sdcard/Download/" + z.getName();
                                appendModuleLog("Pushing " + z.getName() + " -> " + remote + " ...");
                                adb_shell_util.AdbResult pr = adb.push(serial, z.getAbsolutePath(), remote, 120, true);
                                if (!pr.success()) {
                                    appendModuleLog("[ERROR] adb push failed for " + z.getName() + ": " + pr.output.trim());
                                    okAll = false;
                                } else {
                                    appendModuleLog("[OK] Pushed " + z.getName());
                                    pushed.add(remote);
                                    pushOk++;
                                }
                            }
                            for (File z : toPush) {
                                String remote = "/sdcard/Download/" + z.getName();
                                adb_shell_util.AdbResult ls = adb.shellOn(serial,
                                        "ls \"" + remote + "\" >/dev/null 2>&1 && echo PRESENT", 20, false);
                                if (ls.success() && ls.output.contains("PRESENT")) {
                                    pushVerified++;
                                } else {
                                    appendModuleLog("[WARN] Not found on device after push: " + z.getName());
                                }
                            }
                            appendModuleLog("Push phase: pushed " + pushOk + "/" + pushTotal
                                    + ", verified on device " + pushVerified + "/" + pushTotal + ".");
                        } else {
                            appendModuleLog("Push phase skipped - nothing ticked for Push.");
                        }
                        // ---- Phase 2: INSTALL ticked ZIPs (reuses phase-1 pushes), count installed vs failed ----
                        if (!toInstall.isEmpty()) {
                            for (File z : toInstall) {
                                if (installSingleModule(serial, z, pushed)) instOk++;
                                else { instFail++; okAll = false; }
                            }
                            appendModuleLog("Install phase: installed " + instOk + "/" + instTotal + ", failed " + instFail + ".");
                        } else {
                            appendModuleLog("Install phase skipped - nothing ticked for Install.");
                        }
                    }
                }
            } catch (Exception ex) {
                appendModuleLog("[ERROR] " + ex.getMessage());
                okAll = false;
            }
            final boolean ok = okAll;
            final int fPushOk = pushOk, fPushVer = pushVerified, fInstOk = instOk, fInstFail = instFail;
            final long deployMs = System.currentTimeMillis() - deployT0;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                setBusyUI();
                appendModuleLog("Modules step finished in " + (deployMs / 1000) + "s. "
                        + "Pushed " + fPushOk + "/" + pushTotal + " (verified " + fPushVer + "), "
                        + "installed " + fInstOk + "/" + instTotal + " (failed " + fInstFail + ").");
                if (ok || fInstOk > 0) {
                    refreshDeviceInfo();
                    showModulesDoneDialog(fInstOk, instTotal, fInstFail, fPushOk, pushTotal);
                } else {
                    appendModuleLog("Nothing installed - fix the errors above, then run Install Modules again.");
                }
            });
        }, "avd-bypass-modules").start();
    }

    private static boolean installSingleModule(String serial, File zip, java.util.Set<String> alreadyPushed) {
        String remote = "/sdcard/Download/" + zip.getName();
        long t0 = System.currentTimeMillis();
        if (alreadyPushed != null && alreadyPushed.contains(remote)) {
            appendModuleLog(zip.getName() + " already on device - skipping re-push.");
        } else {
            appendModuleLog("Pushing " + zip.getName() + " ...");
            adb_shell_util.AdbResult push = adb.push(serial, zip.getAbsolutePath(), remote, 120, true);
            if (!push.success()) {
                appendModuleLog("[ERROR] adb push failed: " + push.output.trim());
                return false;
            }
        }
        appendModuleLog("Installing " + zip.getName() + " (magisk --install-module)...");
        adb_shell_util.AdbResult inst = adb.suOn(serial, "magisk --install-module " + remote, 120, true);
        if (!inst.success()) {
            appendModuleLog("[ERROR] magisk --install-module failed: " + inst.output.trim());
            return false;
        }
        appendModuleLog("[OK] " + zip.getName() + " installed in " + (System.currentTimeMillis() - t0) / 1000 + "s.");
        return true;
    }

    // Module updater dialog logic lives in module_updater.java (called inline from the footer button).

    // =====================================================================
    // SLIDE 2 - PUSH TO DEVICE
    // =====================================================================
    private static JComponent buildSlidePushDevice() {
        pushExtrasField = new JTextField(30);
        pushExtrasField.setText(cfg.pushExtrasFolder() == null ? "" : cfg.pushExtrasFolder());
        pushExtrasField.setEditable(false);
        styleTextField(pushExtrasField);
        enablePathDrop(pushExtrasField, v -> {
            cfg.setPushExtrasFolder(v);
            pushExtrasField.setText(v);
        });
        pushExtrasField.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { cfg.setPushExtrasFolder(pushExtrasField.getText()); }
        });

        pushExtrasDestField = new JTextField(30);
        pushExtrasDestField.setText(cfg.pushExtrasDest());
        styleTextField(pushExtrasDestField);
        pushExtrasDestField.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { cfg.setPushExtrasDest(pushExtrasDestField.getText()); }
        });

        JPanel body = slideBody();

        body.add(infoCard("What does this do?",
                "Copies any files you want directly onto the device before the module work starts. Pick a root folder "
                        + "and everything inside it is pushed to Download on the emulator, keeping the folder structure. "
                        + "Use it for test APKs, fonts, scripts or anything else you need present on the device."));

        body.add(boxGap());
        JPanel pick = card("Push to device");
        JPanel v = new JPanel();
        v.setLayout(new BoxLayout(v, BoxLayout.Y_AXIS));
        v.setOpaque(false);

        JPanel row1 = new JPanel(new BorderLayout(10, 4));
        row1.setOpaque(false);
        row1.add(new JLabel("Root folder:"), BorderLayout.WEST);
        JPanel rf = new JPanel(new BorderLayout(8, 0));
        rf.setOpaque(false);
        rf.add(pushExtrasField, BorderLayout.CENTER);
        JButton browseExtras = new JButton("Browse");
        styleBrowseBtn(browseExtras);
        browseExtras.setToolTipText("Pick the root folder holding everything you want pushed onto the emulator.");
        browseExtras.addActionListener(e -> {
            File f = selectDirectory(main_frame.mainFrameInstance, "Select root folder to push from");
            if (f != null) {
                cfg.setPushExtrasFolder(f.getAbsolutePath());
                pushExtrasField.setText(f.getAbsolutePath());
            }
        });
        rf.add(browseExtras, BorderLayout.EAST);
        row1.add(rf, BorderLayout.CENTER);
        v.add(row1);
        v.add(Box.createVerticalStrut(8));

        JPanel row2 = new JPanel(new BorderLayout(10, 4));
        row2.setOpaque(false);
        row2.add(new JLabel("Destination:"), BorderLayout.WEST);
        row2.add(pushExtrasDestField, BorderLayout.CENTER);
        v.add(row2);

        pick.add(v, BorderLayout.CENTER);
        body.add(pick);

        body.add(boxGap());
        JPanel foot = footBar();
        foot.add(actionBtn("Push to Device", ACCENT, e -> pushToDevice()));
        foot.add(actionBtn("I'll Do This Myself - Next", GOOD, e -> markDoneAndAdvance(1)));

        return slideShell(1, body, foot);
    }

    private static void appendPushLog(String msg) {
        bypassLog("push", msg);
    }

    private static void pushToDevice() {
        if (busy) return;
        String dir = pushExtrasField.getText().trim();
        if (dir.isEmpty() || !new File(dir).isDirectory()) {
            appendPushLog("[ERROR] Root folder missing - pick a folder first.");
            return;
        }
        String dest = pushExtrasDestField.getText().trim();
        if (dest.isEmpty()) {
            appendPushLog("[ERROR] Destination path is empty.");
            return;
        }
        if (!dest.startsWith("/")) dest = "/" + dest;
        if (!dest.endsWith("/")) dest += "/";
        final String destFinal = dest;
        File root = new File(dir);
        busy = true;
        setBusyUI();
        appendPushLog("Pushing everything from " + root.getAbsolutePath() + " to " + destFinal + " ...");
        new Thread(() -> {
            boolean ok = true;
            int pushed = 0;
            long t0 = System.currentTimeMillis();
            try {
                String serial = controller.deviceSerial();
                if (serial == null) {
                    appendPushLog("[ERROR] No device on adb.");
                    ok = false;
                } else {
                    adb_shell_util.AdbResult rr = adb.suOn(serial, "id", 20, false);
                    if (!rr.success() || !rr.output.contains("uid=0")) {
                        appendPushLog("[ERROR] Device is not rooted (su denied). Root it first.");
                        ok = false;
                    } else {
                        List<File> files = new ArrayList<>();
                        collectFilesRecursively(root, files);
                        if (files.isEmpty()) {
                            appendPushLog("[WARN] No files found inside " + root.getAbsolutePath() + ".");
                            ok = false;
                        } else {
                            appendPushLog("Pushing " + files.size() + " file(s) to " + destFinal);
                            for (File f : files) {
                                if (pushOneExtra(serial, root, f, destFinal)) pushed++;
                                else ok = false;
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                appendPushLog("[ERROR] " + ex.getMessage());
                ok = false;
            }
            final boolean fok = ok && pushed > 0;
            final int fcount = pushed;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                setBusyUI();
                if (fok) {
                    appendPushLog("[OK] Pushed " + fcount + " file(s) to " + destFinal + " in " + (System.currentTimeMillis() - t0) / 1000 + "s.");
                    markDoneAndAdvance(1);
                } else {
                    appendPushLog("Push finished with issues - scroll up for the exact errors.");
                }
            });
        }, "avd-bypass-push").start();
    }

    private static boolean pushOneExtra(String serial, File root, File file, String dest) {
        String rel = root.toPath().relativize(file.toPath()).toString().replace('\\', '/');
        String remote = dest + rel;
        int idx = remote.lastIndexOf('/');
        String remoteDir = idx > 0 ? remote.substring(0, idx) : "/";
        try {
            // Skip identical files: same byte size already on device means nothing to do.
            adb_shell_util.AdbResult st = adb.suOn(serial, "stat -c %s " + shQuote(remote) + " 2>/dev/null", 20, false);
            if (st.success() && st.output.trim().equals(String.valueOf(file.length()))) {
                appendPushLog("[SKIP] " + rel + " (identical " + file.length() + " bytes already on device)");
                return true;
            }
            adb_shell_util.AdbResult mk = adb.suOn(serial, "mkdir -p " + shQuote(remoteDir), 30, true);
            if (!mk.success()) {
                appendPushLog("[ERROR] mkdir failed for " + remoteDir + ": " + cap(mk.output));
                return false;
            }
            adb_shell_util.AdbResult p = adb.push(serial, file.getAbsolutePath(), remote, 120, true);
            if (!p.success()) {
                appendPushLog("[ERROR] push failed for " + rel + ": " + cap(p.output));
                return false;
            }
            appendPushLog("[OK] " + rel + " -> " + remote);
            return true;
        } catch (Exception ex) {
            appendPushLog("[ERROR] " + ex.getMessage());
            return false;
        }
    }

    private static void collectFilesRecursively(File root, List<File> out) {
        // Files.walk (no FOLLOW_LINKS) is immune to symlink cycles that would
        // recurse forever, and skips unreadable dirs instead of dying on null.
        try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(root.toPath())) {
            w.filter(p -> Files.isRegularFile(p)).forEach(p -> out.add(p.toFile()));
        } catch (Exception ignored) {
        }
    }

    private static String shQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    // =====================================================================
    // SLIDE 3 - CONFIG
    // =====================================================================
    private static JTextField recipeField;
    private static JLabel pifDot, pifName;
    private static JLabel teeDot, teeName;
    private static JLabel secDot, secName;
    private static JLabel overallLabel;

    private static JComponent buildSlideConfig() {
        recipeField = new JTextField(30);
        recipeField.setText(cfg.recipeFolder() == null ? "" : cfg.recipeFolder());
        recipeField.setEditable(false);
        styleTextField(recipeField);
        enablePathDrop(recipeField, v -> {
            cfg.setRecipeFolder(v);
            refreshConfigStatus();
        });

        JPanel body = slideBody();

        body.add(infoCard("What does this do?",
                "Pushes your custom PIF fingerprint into the PlayIntegrityFix module and configures TEESimulator's "
                        + "target + security-patch spoofing in /data/adb/tricky_store. Together they make the emulator report "
                        + "a clean, real device profile to Play."));

        body.add(boxGap());
        JPanel pick = card("Your config folder");
        JPanel pg = new JPanel(new BorderLayout(8, 8));
        pg.setOpaque(false);
        JLabel where = new JLabel("Pick any folder that holds the three config files - it no longer has to be named .avd-api36. The files are searched straight in the folder and in any sub-folder.");
        where.setFont(where.getFont().deriveFont(Font.PLAIN, 12f));
        where.setForeground(spawner.app_theme.muted());
        pg.add(where, BorderLayout.CENTER);

        JPanel pick2 = new JPanel(new BorderLayout(10, 4));
        pick2.setOpaque(false);
        pick2.add(recipeField, BorderLayout.CENTER);
        JButton browseRecipe = new JButton("Browse");
        styleBrowseBtn(browseRecipe);
        browseRecipe.setToolTipText("Pick the folder that contains the config files.");
        browseRecipe.addActionListener(e -> {
            File f = selectDirectory(main_frame.mainFrameInstance, "Select config folder");
            if (f != null) {
                cfg.setRecipeFolder(f.getAbsolutePath());
                recipeField.setText(f.getAbsolutePath());
                refreshConfigStatus();
            }
        });
        pick2.add(browseRecipe, BorderLayout.EAST);

        pick.add(pg, BorderLayout.NORTH);
        pick.add(pick2, BorderLayout.SOUTH);
        body.add(pick);

        body.add(boxGap());
        JPanel filesCard = card("Required config files");
        JPanel fg = new JPanel(new GridBagLayout());
        fg.setOpaque(false);
        GridBagConstraints fc = new GridBagConstraints();
        fc.insets = new Insets(6, 8, 6, 8);
        fc.anchor = GridBagConstraints.WEST;
        fc.gridx = 0; fc.gridy = 0;
        pifDot = dotLabel(); fg.add(pifDot, fc);
        fc.gridx = 1;
        pifName = fileLabel(); fg.add(pifName, fc);
        fc.gridx = 0; fc.gridy = 1;
        teeDot = dotLabel(); fg.add(teeDot, fc);
        fc.gridx = 1;
        teeName = fileLabel(); fg.add(teeName, fc);
        fc.gridx = 0; fc.gridy = 2;
        secDot = dotLabel(); fg.add(secDot, fc);
        fc.gridx = 1;
        secName = fileLabel(); fg.add(secName, fc);
        fc.gridy = 3;
        fc.gridwidth = 2;
        fc.insets = new Insets(12, 8, 4, 8);
        overallLabel = new JLabel("Checking...");
        overallLabel.setFont(overallLabel.getFont().deriveFont(Font.BOLD, 14f));
        fg.add(overallLabel, fc);
        filesCard.add(fg, BorderLayout.CENTER);
        body.add(filesCard);

        body.add(boxGap());
        JPanel foot = footBar();

        foot.add(actionBtn("Deploy Configuration", ACCENT, e -> deployConfig()));
        foot.add(actionBtn("Explore paths", ACCENT, e -> {

            try {
                avd_config_explorer.show(controller, cfg, adb); } catch (Exception ex) {
                appendToLog("Explorer failed: " + ex.getMessage(), "error");
            }

        }));
        foot.add(actionBtn("I'll Apply Manually - Next", GOOD, e -> markDoneAndAdvance(3)));

        refreshConfigStatus();
        return slideShell(3, body, foot);
    }

    ///

    private static JLabel dotLabel() {
        JLabel l = new JLabel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                // ensure perfect circle even if layout gives non-square bounds
                int s = Math.min(getWidth(), getHeight());
                int x = (getWidth() - s) / 2;
                int y = (getHeight() - s) / 2;
                g2.fillOval(x, y, s, s);
                g2.dispose();
            }
        };
        l.setOpaque(false);
        l.setPreferredSize(new Dimension(16, 16));
        l.setMinimumSize(new Dimension(16, 16));
        l.setMaximumSize(new Dimension(16, 16));
        l.setBackground(DIM);
        return l;
    }

    private static JLabel fileLabel() {
        JLabel l = new JLabel("-");
        l.setFont(new Font("Consolas", Font.PLAIN, 12));
        return l;
    }

    private static void refreshConfigStatus() {
        if (pifDot == null) return;
        setFileState(pifDot, pifName, cfg.pifProp(), avd_integrity_config.PIF_FILE);
        setFileState(teeDot, teeName, cfg.teeTarget(), avd_integrity_config.TEE_TARGET_FILE);
        setFileState(secDot, secName, cfg.teeSecurity(), avd_integrity_config.TEE_SECURITY_FILE);
        boolean ok = cfg.pifProp() != null && cfg.pifProp().isFile()
                && cfg.teeTarget() != null && cfg.teeTarget().isFile()
                && cfg.teeSecurity() != null && cfg.teeSecurity().isFile();
        overallLabel.setText(ok ? "All three files present - you can deploy." : "Missing files above - add them to the config folder you picked (any folder works).");
        overallLabel.setForeground(ok ? GOOD : WARN);
    }

    private static void setFileState(JLabel dot, JLabel name, File f, String bare) {
        if (f != null && f.isFile()) {
            dot.setBackground(GOOD);
            name.setForeground(spawner.app_theme.good());
            name.setText(bare + "   ->  " + f.getAbsolutePath());
            name.setToolTipText(f.getAbsolutePath());
        } else {
            dot.setBackground(BAD);
            name.setForeground(spawner.app_theme.bad());
            name.setText(bare + "   (MISSING)");
            name.setToolTipText(f == null ? "" : "expected at " + f.getAbsolutePath());
        }
        dot.repaint();
    }

    private static void deployConfig() {
        if (busy) return;
        refreshConfigStatus();
        StringBuilder missing = new StringBuilder();
        if (cfg.pifProp() == null || !cfg.pifProp().isFile()) missing.append("  - custom.pif.prop\n    (put your PIF fingerprint here: ").append(expPath(avd_integrity_config.PIF_FILE)).append(")\n");
        if (cfg.teeTarget() == null || !cfg.teeTarget().isFile()) missing.append("  - tricky-target.txt\n    (comma-separated packages to spoof, e.g. com.google.android.gms - see TEESimulator docs)\n");
        if (cfg.teeSecurity() == null || !cfg.teeSecurity().isFile()) missing.append("  - tricky-security-patch.txt\n    (a security patch date, e.g. 2024-11-05 - see TEESimulator docs)\n");
        if (missing.length() > 0) {
            bypassLog("config", "CANNOT DEPLOY - files missing in your config folder\n" + missing);
            return;
        }
        busy = true;
        setBusyUI();
        new Thread(() -> {
            long cfgT0 = System.currentTimeMillis();
            boolean ok = true;
            List<String> errs = new ArrayList<>();
            try {
                String serial = controller.deviceSerial();
                if (serial == null) { errs.add("No device online via adb."); ok = false; }
                else {
                    adb_shell_util.AdbResult rr = adb.suOn(serial, "id", 20, false);
                    if (!rr.success() || !rr.output.contains("uid=0")) { errs.add("Device not rooted - root it first."); ok = false; }
                    else {
                        appendConfigLog("Device rooted. Pushing PIF Fork fingerprint...");
                        ok = deployPifConfig(serial, errs) && ok;
                        appendConfigLog("Pushing TEESimulator configuration...");
                        ok = deployTeeConfig(serial, errs) && ok;
                    }
                }
            } catch (Exception ex) {
                errs.add(ex.getMessage());
                ok = false;
            }
            final boolean fok = ok;
            final long cfgMs = System.currentTimeMillis() - cfgT0;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                setBusyUI();
                bypassLog("config", "Config step finished in " + (cfgMs / 1000) + "s.");
                if (fok) {
                    bypassLog("config", "Configuration deployed successfully. Deployed:\n"
                            + "  - " + cfg.pifProp().getName() + "  ->  /data/adb/modules/playintegrityfix/custom.pif.prop\n"
                            + "  - tricky-target.txt  ->  /data/adb/tricky_store/target.txt\n"
                            + "  - tricky-security-patch  ->  /data/adb/tricky_store/security_patch.txt");
                    markDoneAndAdvance(3);
                } else {
                    StringBuilder msg = new StringBuilder("DEPLOY FAILED - detailed report\n");
                    for (String s : errs) msg.append("  * ").append(s).append("\n");
                    bypassLog("config", msg.toString());
                }
            });
        }, "avd-bypass-config").start();
    }

    private static void appendConfigLog(String msg) {
        bypassLog("config", msg);
    }

    private static boolean deployPifConfig(String serial, List<String> errs) {
        File pif = cfg.pifProp();
        if (!adb.push(serial, pif.getAbsolutePath(), "/data/local/tmp/custom.pif.prop", 60, true).success()) {
            errs.add("adb push custom.pif.prop FAILED.");
            return false;
        }
        adb_shell_util.AdbResult cp = adb.suOn(serial, "cp /data/local/tmp/custom.pif.prop /data/adb/modules/playintegrityfix/custom.pif.prop", 30, true);
        if (!cp.success()) { errs.add("cp into PlayIntegrityFix module FAILED: " + cap(cp.output)); return false; }
        adb.suOn(serial, "chmod 644 /data/adb/modules/playintegrityfix/custom.pif.prop", 30, true);
        adb_shell_util.AdbResult chk = adb.suOn(serial, "wc -c < /data/adb/modules/playintegrityfix/custom.pif.prop", 30, false);
        if (!chk.success() || chk.output.trim().equals("0")) { errs.add("PIF file not readable after copy (module folder may differ)."); return false; }
        appendConfigLog("[OK] PIF Fork fingerprint deployed (" + chk.output.trim() + " bytes).");
        return true;
    }

    private static boolean deployTeeConfig(String serial, List<String> errs) {
        File target = cfg.teeTarget();
        File sec = cfg.teeSecurity();
        if (!adb.push(serial, target.getAbsolutePath(), "/data/local/tmp/tee-target.txt", 60, true).success()) {
            errs.add("adb push tricky-target.txt FAILED.");
            return false;
        }
        if (!adb.push(serial, sec.getAbsolutePath(), "/data/local/tmp/tee-security-patch.txt", 60, true).success()) {
            errs.add("adb push tricky-security-patch.txt FAILED.");
            return false;
        }
        adb_shell_util.AdbResult mk = adb.suOn(serial, "mkdir -p /data/adb/tricky_store", 30, true);
        if (!mk.success()) { errs.add("mkdir tricky_store FAILED."); return false; }
        adb_shell_util.AdbResult c1 = adb.suOn(serial, "cp /data/local/tmp/tee-target.txt /data/adb/tricky_store/target.txt", 30, true);
        if (!c1.success()) { errs.add("copy target.txt FAILED: " + cap(c1.output)); return false; }
        adb_shell_util.AdbResult c2 = adb.suOn(serial, "cp /data/local/tmp/tee-security-patch.txt /data/adb/tricky_store/security_patch.txt", 30, true);
        if (!c2.success()) { errs.add("copy security_patch.txt FAILED: " + cap(c2.output)); return false; }
        adb.suOn(serial, "chmod 644 /data/adb/tricky_store/target.txt /data/adb/tricky_store/security_patch.txt", 30, true);
        appendConfigLog("[OK] TEESimulator configuration deployed.");
        return true;
    }

    // =====================================================================
    // SLIDE 4 - KEYBOX
    // =====================================================================
    private static JTextField keyboxField;
    private static JLabel keyboxDot;
    private static JLabel keyboxName;

    private static JComponent buildSlideKeybox() {
        keyboxField = new JTextField(30);
        keyboxField.setText(cfg.keyboxPath() == null ? "" : cfg.keyboxPath());
        styleTextField(keyboxField);
        enablePathDrop(keyboxField, v -> {
            cfg.setKeyboxPath(v);
            refreshKeyboxState();
        });
        keyboxField.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent e) { cfg.setKeyboxPath(keyboxField.getText()); }
        });

        keyboxDot = dotLabel();
        keyboxName = fileLabel();

        JPanel body = slideBody();

        // ======  KEYBOX GUIDE - 6 sections in order, attention-grabbing ======
        JPanel warnCard = new JPanel(new BorderLayout(0,0)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(BAD.getRed(), BAD.getGreen(), BAD.getBlue(), 22));
                g2.fillRoundRect(0,0,getWidth(),getHeight(),14,14);
                g2.setColor(new Color(BAD.getRed(), BAD.getGreen(), BAD.getBlue(), 90));
                g2.setStroke(new BasicStroke(1.4f));
                g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        warnCard.setOpaque(false);
        warnCard.setBorder(new EmptyBorder(14,16,12,16));
        JPanel warnInner = new JPanel();
        warnInner.setOpaque(false);
        warnInner.setLayout(new BoxLayout(warnInner, BoxLayout.Y_AXIS));
        JLabel warnTitle = new JLabel("<html><span style='font-size:13px; font-weight:bold; color:#EA5455;'>[KEYBOX] - READ THIS FIRST</span> <span style='font-size:10px; color:#A8B1C2;'>(simple explanation, 60 seconds)</span></html>");
        warnTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        warnInner.add(warnTitle);
        warnInner.add(Box.createVerticalStrut(6));
        // helper to add a section: compact title + wrapped body + divider,
        // so sections never run together and no half-empty box remains
        java.util.function.BiConsumer<String,String> addSec = (t, h) -> {
            JLabel tl = new JLabel(t);
            tl.setFont(new Font("Segoe UI", Font.BOLD, 12));
            tl.setAlignmentX(Component.LEFT_ALIGNMENT);
            tl.setBorder(new EmptyBorder(4,0,1,0));
            warnInner.add(tl);
            // No fixed width: FitPanel tracks the viewport width, so the text
            // wraps at the real panel edge and always fills horizontal space.
            JLabel bl = new JLabel("<html><div style='font-family:Segoe UI; font-size:11px; color:#E6E8F0; line-height:1.4;'>" + h + "</div></html>");
            bl.setAlignmentX(Component.LEFT_ALIGNMENT);
            bl.setBorder(new EmptyBorder(0,4,4,0));
            warnInner.add(bl);
            JSeparator div = new JSeparator();
            div.setForeground(new Color(234,84,85,60));
            div.setBackground(new Color(234,84,85,60));
            div.setAlignmentX(Component.LEFT_ALIGNMENT);
            div.setMaximumSize(new Dimension(Short.MAX_VALUE, 1));
            warnInner.add(div);
            warnInner.add(Box.createVerticalStrut(4));
        };
        addSec.accept("1) What a keybox does",
                "Think of it like a <b style='color:#28C76F;'>hardware ID card</b> from a <b>real phone</b>. Google asks <i>&quot;prove you have a real secure chip&quot;</i>. The keybox answers with a secret signature that is baked into that chip. <b style='color:#00CFE8;'>Without a valid keybox you can never pass <u>Strong Integrity</u></b> - you will only get Basic/Device. The tool just copies your file to <code style='color:#FF9F43;'>/data/adb/tricky_store/keybox.xml</code> so <b>TrickyStore</b> can show it.");
        addSec.accept("2) Why it is SO hard to get",
                "You <b>cannot generate</b> a valid one yourself. Real keyboxes are <b style='color:#EA5455;'>leaked from real Pixel / OEM devices</b> and are <b>private - not sold in any official store</b>. Finding an <b>unabused, private</b> one is like finding a needle in a haystack. If someone offers you one for <b style='color:#EA5455;'>$2 on eBay - it is a scam or already burned</b>.");
        addSec.accept("3) They get patched / banned FAST",
                "Google watches how many phones use the same keybox. Once thousands use the same leaked file, Google <b style='color:#EA5455;'>revokes it</b> - then every device using it instantly drops from <b>Strong > Basic</b>. <b style='color:#FFD54F;'>Lifetime is often <u>days to a few weeks</u></b> for public leaks. That is why you see &quot;Strong was passing yesterday, now it fails&quot;.");
        addSec.accept("4) How to keep yours SAFE (do this or lose it)",
                "<b style='color:#28C76F;'>Treat it like a password:</b> <span style='color:#FF9F43;'>NEVER</span> upload to <b>VirusTotal, GitHub, Discord public, Pastebin, forums</b>. Don't share publicly. Keep <b>one keybox = one device</b> (or few). Store it in a private folder, not in Downloads that syncs. The tool <b>never logs or uploads</b> its contents - it only <code>cp</code>s it on the device.");
        addSec.accept("5) Where people actually find them",
                "<span style='color:#A8B1C2;'>No official source - you have to hunt:</span> <b>Private Telegram channels</b> (e.g. PIF / TrickyStore groups), <b>private Discord servers</b> for Play Integrity, <b>trusted sellers</b> in those groups (ask for proof video of Strong passing, check join date). <b style='color:#EA5455;'>Scam warning:</b> 90% of &quot;sellers&quot; on public Telegram/search are fakes. Never pay with non-refundable crypto to strangers. This app <b>does not provide or sell keyboxes</b>.");
        addSec.accept("6) What it looks like",
                "It is just a small <b style='color:#00CFE8;'>.xml file</b> (2-5 KB). Open it in Notepad - you will see <code style='color:#A8B1C2;'>&lt;AndroidAttestation&gt;</code> > <code style='color:#A8B1C2;'>&lt;Keybox DeviceId=\"...\"&gt;</code> > <code style='color:#A8B1C2;'>&lt;Key&gt;</code> and 2-3 <code style='color:#A8B1C2;'>&lt;Certificate&gt;</code> blocks with long <code>Base64</code> strings. <b>No need to edit it</b> - just make sure it contains <b style='color:#28C76F;'>&lt;Keybox</b> or <b style='color:#28C76F;'>&lt;AndroidAttestation</b> and is not named <code>.txt</code>.");
        warnInner.add(Box.createVerticalStrut(4));
        JLabel footHint = new JLabel("<html><div style='font-size:11px; color:#FFD54F;'><b>Bottom line:</b> Get a <u>private</u> one, keep it <u>private</u>, be ready to replace it when Google burns it.</div></html>");
        footHint.setBorder(new EmptyBorder(6,4,0,0));
        footHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        warnInner.add(footHint);
        warnCard.add(warnInner, BorderLayout.CENTER);
        body.add(warnCard);

        body.add(boxGap());
        JPanel pick = card("Your private keybox.xml");
        JPanel pg = new JPanel(new BorderLayout(10, 4));
        pg.setOpaque(false);
        pg.add(keyboxField, BorderLayout.CENTER);
        JButton browseKeybox = new JButton("Browse");
        styleBrowseBtn(browseKeybox);
        browseKeybox.setToolTipText("Pick a valid, private keybox.xml file.");
        browseKeybox.addActionListener(e -> {
            JFileChooser fc = genesys.memory.local_storage.chooser(keyboxField.getText(),
                    JFileChooser.FILES_ONLY, "Select private hardware-backed keybox.xml");
            fc.setFileFilter(new FileNameExtensionFilter("Keybox XML", "xml"));
            if (fc.showOpenDialog(main_frame.mainFrameInstance) == JFileChooser.APPROVE_OPTION) {
                cfg.setKeyboxPath(fc.getSelectedFile().getAbsolutePath());
                keyboxField.setText(fc.getSelectedFile().getAbsolutePath());
                refreshKeyboxState();
            }
        });
        pg.add(browseKeybox, BorderLayout.EAST);
        pick.add(pg, BorderLayout.CENTER);
        body.add(pick);

        body.add(boxGap());
        JPanel state = card("Selected keybox");
        JPanel sg = new JPanel(new BorderLayout(12, 4));
        sg.setOpaque(false);
        sg.add(keyboxDot, BorderLayout.WEST);
        sg.add(keyboxName, BorderLayout.CENTER);
        state.add(sg, BorderLayout.CENTER);
        body.add(state);

        body.add(boxGap());
        JPanel foot = footBar();
        foot.add(actionBtn("Deploy Keybox", ACCENT, e -> deployKeybox()));
        foot.add(actionBtn("Already Have Keybox On Device - Next", GOOD, e -> markDoneAndAdvance(4)));

        refreshKeyboxState();
        return slideShell(4, body, foot);
    }

    private static void refreshKeyboxState() {
        if (keyboxDot == null) return;
        String p = cfg.keyboxPath();
        if (p == null || p.trim().isEmpty()) {
            keyboxDot.setBackground(WARN);
            keyboxName.setForeground(spawner.app_theme.warn());
            keyboxName.setText("no keybox selected yet");
        } else {
            File f = new File(p);
            keyboxDot.setBackground(f.isFile() ? GOOD : BAD);
            keyboxName.setForeground(f.isFile() ? GOOD : BAD);
            keyboxName.setText(f.getAbsolutePath());
            if (f.isFile()) {
                try {
                    String content = readSnippet(f);
                    boolean looksValid = content.contains("<Keybox") || content.contains("<AndroidAttestation");
                    keyboxName.setText(f.getAbsolutePath() + (looksValid ? "   (looks valid but can still be already banned)" : "   (does not look like a keybox XML!)"));
                    if (!looksValid) keyboxName.setForeground(spawner.app_theme.bad());
                } catch (IOException ignored) {
                }
            }
        }
        keyboxDot.repaint();
    }

    private static void appendKeyboxLog(String msg) {
        bypassLog("keybox", msg);
    }

    private static void deployKeybox() {
        if (busy) return;
        refreshKeyboxState();
        String p = cfg.keyboxPath();
        if (p == null || p.trim().isEmpty()) {
            appendKeyboxLog("[ERROR] Select a keybox.xml file first.");
            return;
        }
        File f = new File(p);
        if (!f.isFile()) { appendKeyboxLog("[ERROR] File not found: " + p); return; }
        try {
            String content = readSnippet(f);
            if (!content.contains("<Keybox") && !content.contains("<AndroidAttestation")) {
                appendKeyboxLog("[ERROR] This file does not appear to be a keybox XML. It should contain <Keybox or <AndroidAttestation.");
                return;
            }
        } catch (IOException ex) {
            appendKeyboxLog("[ERROR] Cannot read keybox file: " + ex.getMessage());
            return;
        }
        busy = true;
        setBusyUI();
        new Thread(() -> {
            long kbT0 = System.currentTimeMillis();
            boolean ok = false;
            String serial = null;
            try {
                serial = controller.deviceSerial();
                if (serial == null) { appendKeyboxLog("[ERROR] No device online via adb."); return; }
                adb_shell_util.AdbResult rr = adb.suOn(serial, "id", 20, false);
                if (!rr.success() || !rr.output.contains("uid=0")) { appendKeyboxLog("[ERROR] Device not rooted - root it first."); return; }
                appendKeyboxLog("Pushing keybox to the device...");
                if (!adb.push(serial, f.getAbsolutePath(), "/data/local/tmp/keybox.xml", 60, true).success()) {
                    appendKeyboxLog("[ERROR] adb push FAILED.");
                    return;
                }
                adb_shell_util.AdbResult cp = adb.suOn(serial, "cp /data/local/tmp/keybox.xml /data/adb/tricky_store/keybox.xml", 30, true);
                if (!cp.success()) { appendKeyboxLog("[ERROR] copy into tricky_store FAILED: " + cap(cp.output)); return; }
                adb.suOn(serial, "chmod 644 /data/adb/tricky_store/keybox.xml", 30, true);
                appendKeyboxLog("[OK] Keybox deployed to /data/adb/tricky_store/keybox.xml");
                ok = true;
            } catch (Exception ex) {
                appendKeyboxLog("[ERROR] " + ex.getMessage());
            }
            final boolean fok = ok;
            final long kbMs = System.currentTimeMillis() - kbT0;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                setBusyUI();
                appendKeyboxLog("Keybox step finished in " + (kbMs / 1000) + "s.");
                if (fok) offerReboot("Keybox installed. Reboot so Tricky Store picks it up.", () -> markDoneAndAdvance(4));
            });
        }, "avd-bypass-keybox").start();
    }

    // =====================================================================
    // SLIDE 5 - TEST
    // =====================================================================
    private static JLabel testDeviceLabel;
    private static JLabel testRootLabel;

    private static JComponent buildSlideTest() {
        testDeviceLabel = new JLabel("-");
        testDeviceLabel.setFont(testDeviceLabel.getFont().deriveFont(Font.PLAIN, 14f));
        testRootLabel = new JLabel("-");
        testRootLabel.setFont(testRootLabel.getFont().deriveFont(Font.BOLD, 14f));

        JPanel body = slideBody();

        JPanel gsCard = stepCard(null, new String[]{
                "Sign into a real Google account on the AVD.",
                "Let Play Store and Play Services finish their initial synchronization.",
                "Install Play Integrity API Checker from the Play Store (gr.nikolasspyr.integritycheck) - do not sideload it for the first test.",
                "Run the check."
        });
        body.add(gsCard);

        body.add(boxGap());
        JPanel expectCard = card("Expected result");
        JTextArea expected = new JTextArea("MEETS_BASIC_INTEGRITY\nMEETS_DEVICE_INTEGRITY\nMEETS_STRONG_INTEGRITY");
        expected.setEditable(false);
        expected.setFont(new Font("Consolas", Font.BOLD, 16));
        expected.setBackground(spawner.app_theme.blend(spawner.app_theme.cardBg(), Color.BLACK, 0.15f));
        expected.setForeground(spawner.app_theme.good());
        expected.setBorder(new EmptyBorder(16, 18, 16, 18));
        expectCard.add(expected, BorderLayout.CENTER);
        body.add(expectCard);

        body.add(boxGap());
        JPanel live = card("Live device status");
        JPanel lg = new JPanel(new GridBagLayout());
        lg.setOpaque(false);
        GridBagConstraints lc = new GridBagConstraints();
        lc.insets = new Insets(6, 8, 6, 8);
        lc.anchor = GridBagConstraints.WEST;
        lc.gridx = 0; lc.gridy = 0;
        lg.add(new JLabel("Device:"), lc);
        lc.gridx = 1; lc.weightx = 1.0; lc.fill = GridBagConstraints.HORIZONTAL;
        lg.add(testDeviceLabel, lc);
        lc.gridx = 0; lc.gridy = 1; lc.weightx = 0; lc.fill = GridBagConstraints.NONE;
        lg.add(new JLabel("Root:"), lc);
        lc.gridx = 1; lc.weightx = 1.0; lc.fill = GridBagConstraints.HORIZONTAL;
        lg.add(testRootLabel, lc);
        JButton refresh = new JButton("Refresh");
        styleBrowseBtn(refresh);
        refresh.addActionListener(e -> refreshDeviceInfo2());
        lc.gridx = 2; lc.gridy = 0; lc.gridheight = 2; lc.fill = GridBagConstraints.NONE;
        lg.add(refresh, lc);
        live.add(lg, BorderLayout.CENTER);
        body.add(live);

        body.add(boxGap());
        JPanel foot = footBar();
        foot.add(actionBtn("Mark Done - All Passed", GOOD, e -> {
            done[5] = true;
            track.repaint();
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance,
                    "All steps complete. Your AVD should now pass Strong Integrity.", "Congratulations",
                    JOptionPane.INFORMATION_MESSAGE);
        }));

        refreshDeviceInfo2();
        return slideShell(5, body, foot);
    }

    private static void refreshDeviceInfo2() {
        new Thread(() -> {
            if (controller == null) return;
            String serial = null, ver = "-", root = "-";
            try {
                serial = controller.deviceSerial();
                if (serial != null) { ver = controller.androidVersion(); root = controller.rootStatus(); }
            } catch (Exception e) {
            }
            final String fs = serial == null ? "no device" : serial;
            final String fv = ver;
            final String fr = root;
            SwingUtilities.invokeLater(() -> {
                testDeviceLabel.setText(fs + "  -  " + fv);
                testRootLabel.setText(fr);
                testRootLabel.setForeground(fr.startsWith("ROOTED") ? GOOD : WARN);
            });
        }, "avd-bypass-status2").start();
    }

    // =====================================================================
    // shared small pieces
    // =====================================================================
    private static String expPath(String file) {
        String resolved = cfg.resolveCfgPath(file);
        if (resolved != null) return resolved;
        return "(not found yet - pick a folder that contains " + file + ")";
    }

    private static String readSnippet(File f) throws IOException {
        byte[] bytes = Files.readAllBytes(f.toPath());
        int len = Math.min(bytes.length, 65536);
        return new String(bytes, 0, len, StandardCharsets.UTF_8);
    }

    private static String cap(String s) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > 180 ? t.substring(0, 180) + "..." : t;
    }

    private static void bypassLog(String section, String msg) {
        if (msg == null) return;
        String t = msg.trim();
        String mode;
        if (t.startsWith("[ERROR]") || t.startsWith("[FAIL]") || t.startsWith("CANNOT DEPLOY") || t.startsWith("DEPLOY FAILED")) {
            mode = "error";
        } else if (t.startsWith("[OK]") || t.startsWith("[SUCCESS]")) {
            mode = "result";
        } else if (t.startsWith("[WARN]")) {
            mode = "warning";
        } else {
            mode = "info";
        }
        // appendToLog adds its own newline - strip trailing whitespace (leading indent is kept).
        appendToLog("AVD bypass [" + section + "]: " + msg.replaceAll("\\s+$", ""), mode);
    }

    private static File writeBatch(File dir, String name, String content) {
        try {
            File f = new File(dir, name);
            try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
                w.print(content);
            }
            return f;
        } catch (Exception e) {
            appendToLog("Could not write batch helper: " + e.getMessage(), "error");
            return null;
        }
    }

    private static Process launchVisible(File script, File workDir) throws IOException {
        ProcessBuilder pb = new ProcessBuilder("cmd.exe", "/c", "call", script.getAbsolutePath());
        pb.directory(workDir);
        return pb.start();
    }

    /**
     * Wait for a visible cmd process to exit, reporting status along the way.
     * Blocks, so call on a background thread. Honors cancelRunning() and an
     * optional timeout (0 = wait forever, as before).
     */
    private static int awaitProcess(final Process p, String workingMsg) throws InterruptedException {
        return awaitProcess(p, workingMsg, 0);
    }

    private static int awaitProcess(final Process p, String workingMsg, long timeoutMs) throws InterruptedException {
        long start = System.currentTimeMillis();
        int lastReport = -1;
        while (p.isAlive()) {
            if (cancelRequested) {
                p.destroyForcibly();
                throw new InterruptedException("Cancelled by user");
            }
            long el = (System.currentTimeMillis() - start) / 1000;
            if (timeoutMs > 0 && (System.currentTimeMillis() - start) > timeoutMs) {
                p.destroyForcibly();
                throw new InterruptedException("Timed out after " + (timeoutMs / 1000) + "s waiting for the console window");
            }
            int bucket = (int) (el / 15);
            if (bucket > lastReport) {
                lastReport = bucket;
                int el2 = (int) el;
                SwingUtilities.invokeLater(() -> statusLine.setText(workingMsg + "  (" + el2 + "s)"));
            }
            Thread.sleep(400);
        }
        return p.exitValue();
    }

    private static void offerReboot(String message, Runnable afterReboot) {
        int r = JOptionPane.showOptionDialog(main_frame.mainFrameInstance,
                message + "\n\nA reboot activates the new setup.\n",
                "Reboot required", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, new Object[]{"Reboot now (recommended)", "I will reboot myself"}, "Reboot now (recommended)");
        if (r == JOptionPane.YES_OPTION) {
            SwingUtilities.invokeLater(() -> statusLine.setText("Rebooting emulator - please wait..."));
            new Thread(() -> {
                try {
                    boolean ok = controller.relaunchAndWaitBoot(240000);
                    SwingUtilities.invokeLater(() -> statusLine.setText(ok ? "Rebooted." : "Reboot did not finish cleanly."));
                } catch (Exception ex) {
                    appendToLog("Reboot from bypass failed: " + ex.getMessage(), "error");
                }
                afterReboot.run();
            }, "avd-bypass-reboot").start();
        } else {
            afterReboot.run();
        }
    }

    private static void showModulesDoneDialog(int instOk, int instTotal, int instFail, int pushOk, int pushTotal) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(10, 10, 6, 10));
        boolean partial = instFail > 0;
        String titleHtml = partial
                ? "<html><span style='font-size:14px; font-weight:bold; color:#FF9F43;'>[WARN] Modules partially installed - " + instOk + "/" + instTotal + " (" + instFail + " failed)</span></html>"
                : "<html><span style='font-size:14px; font-weight:bold; color:#28C76F;'>[OK] Modules installed successfully - " + instOk + "/" + instTotal + "</span></html>";
        JLabel title = new JLabel(titleHtml);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(title);
        panel.add(Box.createVerticalStrut(4));
        JLabel summary = new JLabel("<html><div style='font-family:Consolas; font-size:11px; color:#A8B1C2;'>"
                + "Pushed " + pushOk + "/" + pushTotal + " &nbsp;&nbsp; Installed " + instOk + "/" + instTotal + " &nbsp;&nbsp; Failed " + instFail + "</div></html>");
        summary.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(summary);
        panel.add(Box.createVerticalStrut(8));
        JLabel next = new JLabel("<html><div style='width:520px; font-family:Segoe UI; font-size:12px; color:#E6E8F0; line-height:1.4;'>"
                + "<b style='color:#00CFE8;'>Next step: Configuration</b> - we will push your PIF fingerprint (<code>custom.pif.prop</code>) into <code>/data/adb/modules/playintegrityfix</code> and your TEESimulator files (<code>target.txt</code> + <code>security_patch.txt</code>) into <code>/data/adb/tricky_store</code>.<br>"
                + "Together they make the emulator report a <b>clean, real-device profile</b> so Play Integrity passes.<br>"
                + "<span style='color:#A8B1C2; font-size:11px;'>You picked the folder in the next slide - the tool will verify the 3 files are present before pushing.</span>"
                + "</div></html>");
        next.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(next);
        panel.add(Box.createVerticalStrut(12));
        JCheckBox coldBox = new JCheckBox("Cold boot (full restart) - Recommended");
        coldBox.setSelected(true);
        coldBox.setOpaque(false);
        coldBox.setFont(coldBox.getFont().deriveFont(Font.BOLD, 12f));
        coldBox.setForeground(new Color(0xFFD54F));
        coldBox.setToolTipText("<html>Cold boot fully restarts the emulator (no snapshot), cleanly activating modules.<br>Unticked = soft reboot (faster but may leave old state).</html>");
        coldBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        coldBox.setBorder(new EmptyBorder(4,4,4,4));
        panel.add(coldBox);
        JLabel hint = new JLabel("<html><div style='font-size:11px; color:#A8B1C2;'>(cold boot takes ~30-60s, soft reboot ~15s)</div></html>");
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        hint.setBorder(new EmptyBorder(2, 24, 0, 0));
        panel.add(hint);
        int res = JOptionPane.showOptionDialog(main_frame.mainFrameInstance, panel, "Modules - Done", JOptionPane.OK_CANCEL_OPTION, JOptionPane.INFORMATION_MESSAGE, null, new Object[]{"OK"}, "OK");
        // Only an explicit OK reboots - closing the dialog just advances, never reboots.
        if (res == JOptionPane.OK_OPTION) {
            boolean cold = coldBox.isSelected();
            appendModuleLog("Rebooting emulator (" + (cold ? "cold boot" : "soft reboot") + ") to activate modules...");
            statusLine.setText("Rebooting emulator (" + (cold ? "cold boot" : "soft reboot") + ") - please wait...");
            new Thread(() -> {
                try {
                    boolean ok = controller.relaunchAndWaitBoot(240000, !cold);
                    SwingUtilities.invokeLater(() -> statusLine.setText(ok ? "Rebooted (" + (cold ? "cold" : "soft") + ")." : "Reboot did not finish cleanly."));
                } catch (Exception ex) {
                    appendToLog("Reboot from modules done failed: " + ex.getMessage(), "error");
                }
                SwingUtilities.invokeLater(() -> markDoneAndAdvance(2));
            }, "avd-bypass-reboot-modules").start();
        } else {
            markDoneAndAdvance(2);
        }
    }

    private static void setFinished(boolean ok, String msg) {
        SwingUtilities.invokeLater(() -> {
            busy = false;
            setBusyUI();
            statusLine.setText(msg);
            appendRootLog(ok ? "[OK] " + msg : "[FAIL] " + msg);
        });
    }

    // User cancel for visible console waits (rootAVD / emulator launch).
    public static void cancelRunning() {
        cancelRequested = true;
        try {
            Process p = visibleProcess;
            if (p != null && p.isAlive()) p.destroyForcibly();
        } catch (Exception ignored) {
        }
        if (statusLine != null) statusLine.setText("Cancelling - waiting for the worker to stop...");
    }

    private static void setBusyUI() {
        backBtn.setEnabled(!busy && current > 0);
        nextBtn.setEnabled(!busy && current < 5);
        cancelBtn.setVisible(busy);
        if (busy) {
            // Fresh cancel state for every new step; cancelRunning() sets it while busy.
            cancelRequested = false;
            statusLine.setText("Working... (Cancel aborts console waits)");
        }
    }

    // =====================================================================
    // pretty components
    // =====================================================================

    // Card styling lives in spawner.app_theme (single source of truth).

    private static JPanel footBar() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 0));
        p.setOpaque(false);
        return p;
    }

    private static JPanel infoCard(String title, String text) {
        JPanel card = cardBg(title);
        JLabel l = new JLabel("<html><div style='width:100%; line-height: 1.4;'>" + esc(text) + "</div></html>");
        l.setForeground(spawner.app_theme.text());
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 13f));
        card.add(l, BorderLayout.CENTER);
        return card;
    }

    private static JPanel stepCard(String title, String[] steps) {
        JPanel card = cardBg(title);
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        int n = 1;
        for (String s : steps) {
            JPanel row = new JPanel(new BorderLayout(14, 0));
            row.setOpaque(false);

            final String numStr = String.valueOf(n++);
            JLabel num = new JLabel(numStr) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(getBackground());
                    g2.fillOval(0, 0, getWidth(), getHeight());
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            num.setOpaque(false);
            num.setPreferredSize(new Dimension(28, 28));
            num.setHorizontalAlignment(SwingConstants.CENTER);
            num.setBackground(ACCENT);
            num.setForeground(Color.WHITE);
            num.setFont(num.getFont().deriveFont(Font.BOLD, 13f));

            JLabel body = new JLabel("<html><div style='width:100%; margin-top: 5px;'>" + esc(s) + "</div></html>");
            body.setForeground(spawner.app_theme.text());
            body.setFont(body.getFont().deriveFont(Font.PLAIN, 13f));

            row.add(num, BorderLayout.WEST);
            row.add(body, BorderLayout.CENTER);
            list.add(row);
            list.add(Box.createVerticalStrut(10));
        }
        card.add(list, BorderLayout.CENTER);
        return card;
    }

    private static JPanel card(String title) {
        return cardBg(title);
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

    private static JButton actionBtn(String text, Color accent, ActionListener listener) {
        JButton b = new JButton(text);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 14f));
        b.putClientProperty(FlatClientProperties.STYLE,
                "arc: 12;" +
                        "margin: 8,24,8,24;" +
                        "focusWidth: 0;" +
                        "background: " + cHex(accent) + ";" +
                        "foreground: #FFFFFF;" +
                        "hoverBackground: " + cHex(spawner.app_theme.blend(accent, Color.WHITE, 0.15f)) + ";" +
                        "pressedBackground: " + cHex(spawner.app_theme.blend(accent, Color.BLACK, 0.15f)) + ";" +
                        "borderColor: " + cHex(accent) + ";" +
                        "borderWidth: 0"
        );
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
        b.setFocusPainted(false);
        b.addActionListener(listener);
        b.setPreferredSize(new Dimension(260, 42));
        return b;
    }

    private static void styleTextField(JTextField f) {
        f.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 6,12,6,12; focusWidth: 2;");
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

    private static void styleBrowseBtn(JButton b) {
        styleBtn(b);
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 10; margin: 4,16,4,16; focusWidth: 0;");
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
    }

    private static JLabel note(String text) {
        JLabel l = new JLabel("<html><div style='width:100%'><i>" + esc(text) + "</i></div></html>");
        l.setForeground(spawner.app_theme.muted());
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 13f));
        return l;
    }

    private static Component boxGap() {
        return Box.createVerticalStrut(16);
    }

    /**
     * Slide body that tracks the viewport width, so cards are always forced to
     * fit the visible area and long text wraps - never horizontal overflow.
     */
    private static JPanel slideBody() {
        FitPanel body = new FitPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);
        body.setBorder(new EmptyBorder(8, 0, 8, 0));
        return body;
    }

    private static class FitPanel extends JPanel implements Scrollable {
        FitPanel() {
            super();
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

    private static JComponent gradBar() {
        return new JComponent() {
            {
                setPreferredSize(new Dimension(SIDE_W, 4));
            }
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setPaint(new GradientPaint(0, 0, ACCENT, getWidth(), 0, ACCENT2));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 4, 4);
            }
        };
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Color slideBg() {
        Color base = UIManager.getColor("Panel.background");
        return base == null ? new Color(24, 26, 36) : spawner.app_theme.blend(base, new Color(18, 20, 30), 0.25f);
    }

    // (card helpers moved to spawner.app_theme)

    private static String cHex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    // =====================================================================
    // the slide host (real slide animation)
    // =====================================================================
    static class SlideHost extends JPanel {
        private JComponent cur;
        private JComponent prev;
        private Timer anim;

        SlideHost() {
            setLayout(null);
            setOpaque(false);
            setPreferredSize(new Dimension(SIDE_W, SIDE_H));
        }

        @Override
        public void doLayout() {
            int w = getWidth();
            int h = getHeight();
            for (int i = 0; i < getComponentCount(); i++) {
                Component c = getComponent(i);
                c.setBounds(0, 0, w, h);
            }
        }

        void present(JComponent next, boolean forward) {
            final int w = getWidth() > 0 ? getWidth() : SIDE_W;
            final int h = getHeight() > 0 ? getHeight() : SIDE_H;
            next.setBounds(0, 0, w, h);
            if (cur == null) {
                cur = next;
                add(cur);
                revalidate();
                repaint();
                return;
            }
            // If an animation is still in flight, drop its outgoing slide now -
            // otherwise interrupted slides pile up undisposed in the host,
            // causing ghost visuals and ever-growing repaint cost (lag).
            if (anim != null && anim.isRunning()) {
                anim.stop();
                if (prev != null) {
                    remove(prev);
                    prev = null;
                }
            }
            final JComponent old = cur;
            prev = old;
            cur = next;
            add(next);
            final int fwd = forward ? 1 : -1;
            next.setLocation(fwd * w, 0);
            final long start = System.currentTimeMillis();
            anim = new Timer(12, e -> {
                long el = System.currentTimeMillis() - start;
                double p = Math.min(1.0, el / 350.0);
                double ease = 1 - Math.pow(1 - p, 4); // easeOutQuart for snappier feeling
                int travel = (int) Math.round(ease * w);
                next.setLocation(fwd * (w - travel), 0);
                old.setLocation(-fwd * travel, 0);
                if (p >= 1) {
                    anim.stop();
                    remove(old);
                    if (prev == old) prev = null;
                    next.setLocation(0, 0);
                    revalidate();
                    repaint();
                } else {
                    // repaint only mid-animation - revalidate() every frame is needlessly expensive
                    repaint();
                }
            });
            anim.start();
        }
    }

    // =====================================================================
    // the progress track (6 pips that light up)
    // =====================================================================
    static class ProgressTrack extends JPanel {
        private final Font fNum;
        private final Font fLbl;
        private final Font fLblBold;
        ProgressTrack() {
            setOpaque(false);
            setPreferredSize(new Dimension(SIDE_W, 75));
            Font base = getFont();
            fNum = base.deriveFont(Font.BOLD, 13f);
            fLbl = base.deriveFont(Font.PLAIN, 12f);
            fLblBold = base.deriveFont(Font.BOLD, 12f);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int n = STEP_LABELS.length;
            int w = getWidth();
            int cx0 = 70;
            int cx1 = w - 70;
            int y = 30;

            // connector line
            for (int i = 0; i < n - 1; i++) {
                int x = cx0 + (cx1 - cx0) * i / (n - 1);
                int x2 = cx0 + (cx1 - cx0) * (i + 1) / (n - 1);
                g2.setColor(done[i] ? GOOD : new Color(90, 96, 112, 120));
                g2.setStroke(new BasicStroke(4.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(x, y, x2, y);
            }

            for (int i = 0; i < n; i++) {
                int x = cx0 + (cx1 - cx0) * i / (n - 1);

                // Outer glow/ring for current step
                if (i == current) {
                    g2.setColor(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 50));
                    g2.fillOval(x - 19, y - 19, 38, 38);
                }

                Color fill;
                if (done[i]) fill = GOOD;
                else if (i == current) fill = ACCENT;
                else fill = new Color(70, 76, 92);

                g2.setColor(fill);
                g2.fillOval(x - 14, y - 14, 28, 28);

                g2.setColor(Color.WHITE);
                g2.setFont(fNum);
                String num = String.valueOf(i + 1);
                g2.drawString(num, x - g2.getFontMetrics().stringWidth(num) / 2, y + 5);

                g2.setColor(i == current ? ACCENT2 : (done[i] ? GOOD : DIM));
                g2.setFont(i == current ? fLblBold : fLbl);
                String lbl = STEP_LABELS[i];
                g2.drawString(lbl, x - g2.getFontMetrics().stringWidth(lbl) / 2, y + 36);
            }
        }
    }
}