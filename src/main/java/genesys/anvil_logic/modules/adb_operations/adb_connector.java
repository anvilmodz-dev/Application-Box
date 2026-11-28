package genesys.anvil_logic.modules.adb_operations;

import com.android.ddmlib.AndroidDebugBridge;
import com.android.ddmlib.DdmPreferences;
import com.android.ddmlib.IDevice;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;
import genesys.notifications.NotificationManager;
import genesys.task_registry;
import spawner.main_frame;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.border.EmptyBorder;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.mainFrameInstance;
import static spawner.main_frame.uiReady;
import static spawner.main_frame_helper.createStatusDot;
import static spawner.main_frame_helper.styleBtn;

/**
 * ADB device connector.
 *
 * Owns ALL connection logic for the remote explorer:
 *   - adb executable resolution
 *   - the DDMLib bridge, its lifecycle, and the reconcile loop
 *   - device connection state (activeDevices) and event distribution
 *   - USB / TCP-IP / pairing-code connections
 *   - QR Code Pairing (Android Studio style - the PC shows a QR code, the
 *     phone scans it with its camera, and the connector auto pairs + connects)
 *   - WiFi target caching for auto-reconnect
 *
 * The explorer panel performs ONLY file work (browsing, push/pull/install,
 * delete, drag-and-drop) and subscribes to connection events through
 * {@link DeviceConnectionListener}.
 */
public class adb_connector {

    public static final String DEFAULT_ADB_PATH = "adb";
    public static final int ADB_WAIT_TIMEOUT_MS = 5000;
    public static final String CACHE_WIFI_TARGETS = "ADB_EXPLORER_WIFI_TARGETS";

    // Outermost border styling - matches AVD Integrity Auto-Bypass RoundedCard (handle_avd_integrity_bypass.java:155,1641)
    private static final Color ACCENT = new Color(0x7367F0);
    private static final Color ACCENT2 = new Color(0x00CFE8);

    /** Resolved adb executable (bundled copy preferred over PATH, since PATH may not carry adb). */
    private static volatile String resolvedAdbPath = null;

    private static AndroidDebugBridge debugBridge = null;
    private static volatile boolean bridgeRegistered = false;
    private static final Map<String, IDevice> activeDevices = new ConcurrentHashMap<>();
    private static volatile boolean reconcileLoopRunning = false;
    private static volatile int lastExitCode = 0;

    /** Cooldown so the reconcile loop never re-tries a failed WiFi target every 15s. */
    private static final Map<String, Long> wifiConnectCooldown = new ConcurrentHashMap<>();
    private static final long WIFI_RETRY_COOLDOWN_MS = 60_000;

    /** Background auto-retry limit (per WiFi target, per session) - prevents endless spam after panel loads. Only applies to cached targets from a previous session. */
    private static final Map<String, Integer> wifiAutoRetryCounts = new ConcurrentHashMap<>();
    private static final int MAX_WIFI_AUTO_RETRIES = 7;
    private static volatile boolean hasLoggedAutoBatch = false;
    private static volatile boolean hasLoggedEmptyWifiCache = false;
    private static volatile boolean hasLoggedMdnsEmpty = false;

    private static final List<DeviceConnectionListener> connListeners = new CopyOnWriteArrayList<>();

    /**
     * Connection lifecycle callbacks. The explorer (and the connector's own
     * panel) register here so connection events drive UI without the connector
     * knowing anything about the tree/file UI.
     */
    public interface DeviceConnectionListener {
        void deviceOnline(IDevice device);
        void deviceOffline(IDevice device);
        void statusChanged(String statusText, String rootObjectText);
        void busyChanged(boolean busy);
    }

    public static void registerDeviceConnectionListener(DeviceConnectionListener listener) {
        connListeners.add(listener);
    }

    public static void unregisterDeviceConnectionListener(DeviceConnectionListener listener) {
        connListeners.remove(listener);
    }

    private static void notifyDeviceOnline(IDevice device) {
        for (DeviceConnectionListener l : connListeners) {
            try { l.deviceOnline(device); } catch (Exception ignored) { }
        }
    }

    private static void notifyDeviceOffline(IDevice device) {
        for (DeviceConnectionListener l : connListeners) {
            try { l.deviceOffline(device); } catch (Exception ignored) { }
        }
    }

    private static void notifyStatus(String statusText, String rootObjectText) {
        for (DeviceConnectionListener l : connListeners) {
            try { l.statusChanged(statusText, rootObjectText); } catch (Exception ignored) { }
        }
    }

    private static void notifyBusy(boolean busy) {
        for (DeviceConnectionListener l : connListeners) {
            try { l.busyChanged(busy); } catch (Exception ignored) { }
        }
    }

    // ==========================================================
    // PANEL UI
    // ==========================================================

    private static JTextArea devicesListArea;
    private static JLabel connector_status_label;
    private static boolean panelListenerRegistered = false;

    public static JPanel build_adb_connector_panel() {

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(4, 8, 4, 8));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- Row 0: ADB Tool Status ---
        JLabel adb_status_label = new JLabel("ADB Tool Status:");
        JLabel adb_status_dot = createStatusDot();
        checkAdbAvailability(adb_status_dot);

        JPanel status_row = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        status_row.add(adb_status_label);
        status_row.add(adb_status_dot);

        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 3; gbc.weightx = 1.0;
        panel.add(status_row, gbc);
        gbc.gridwidth = 1;

        // --- Row 1: Connection Mode Selector ---
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
        panel.add(new JLabel("Connection Mode:"), gbc);

        String[] modes = {
                "USB Connection (Default)",
                "TCP/IP (Known IP:Port)",
                "Wireless Pairing (Code Required)"
        };
        JComboBox<String> mode_selector = new JComboBox<>(modes);
        gbc.gridx = 1; gbc.gridwidth = 2; gbc.weightx = 1.0;
        panel.add(mode_selector, gbc);
        gbc.gridwidth = 1;

        // --- Row 2: Device Address Input ---
        JLabel address_label = new JLabel("Device IP:Port:");
        JTextField address_field = new JTextField(15);
        address_field.setToolTipText("Enter the device's IP address and port (e.g., 192.168.1.10:5555)");
        address_field.setEnabled(false); // Disabled by default for USB mode
        address_field.setText("192.168.1.10:5555");

        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0;
        panel.add(address_label, gbc);
        gbc.gridx = 1; gbc.weightx = 1.0; gbc.gridwidth = 2;
        panel.add(address_field, gbc);
        gbc.gridwidth = 1;

        // --- Row 3: Pairing Code Input (Hidden/Disabled by default) ---
        JLabel pairing_label = new JLabel("Pairing Code:");

        JTextField pairing_code_field = new JTextField(8);
        pairing_code_field.setToolTipText("Enter the 6-digit code shown on the Android device's pairing screen.");
        pairing_code_field.setEnabled(false);

        JButton pairing_btn = new JButton("Start Pairing");
        styleBtn(pairing_btn);
        pairing_btn.setEnabled(false);
        pairing_btn.setMargin(new Insets(2, 4, 2, 4));
        pairing_btn.setBackground(new Color(2, 129, 28));

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0;
        panel.add(pairing_label, gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        panel.add(pairing_code_field, gbc);
        gbc.gridx = 2; gbc.weightx = 0;
        panel.add(pairing_btn, gbc);

        // --- Row 4: Main Action Button ---
        JButton connect_btn = new JButton("Connect via USB");
        styleBtn(connect_btn);
        connect_btn.setFont(connect_btn.getFont().deriveFont(Font.BOLD));
        connect_btn.setBackground(new Color(0, 120, 215)); // Windows Blue accent
        connect_btn.setForeground(Color.WHITE);

        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3;
        gbc.insets = new Insets(10, 6, 6, 6);
        panel.add(connect_btn, gbc);
        gbc.insets = new Insets(6, 6, 6, 6);

        // --- Row 5: QR Code Pairing (Android Studio style) ---
        JButton qr_btn = new JButton("QR Code Pairing (Android Studio style)");
        styleBtn(qr_btn);
        qr_btn.setFont(qr_btn.getFont().deriveFont(Font.BOLD));
        qr_btn.setBackground(new Color(102, 0, 153));
        qr_btn.setForeground(Color.WHITE);
        qr_btn.setToolTipText("Show a QR code, let the phone scan it with its camera, then pair and connect automatically.");

        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3;
        panel.add(qr_btn, gbc);
        gbc.gridwidth = 1;

        // -------------------------------------------------------------------------
        // --- Connected Devices List ---
        // -------------------------------------------------------------------------

        // Row 6: Header, Status, Refresh and SCRPY
        JButton refresh_btn = new JButton("Refresh List");
        styleBtn(refresh_btn);
        refresh_btn.setMargin(new Insets(2, 4, 2, 4));
        refresh_btn.setBackground(new Color(50, 150, 50));
        refresh_btn.setForeground(Color.WHITE);

        JButton jumpstart_btn = new JButton("Jump-Start ADB");
        styleBtn(jumpstart_btn);
        jumpstart_btn.setMargin(new Insets(2, 4, 2, 4));
        jumpstart_btn.setToolTipText("Kill and restart ADB server, then reconnect");

        JButton restart_btn = new JButton("Restart ADB");
        styleBtn(restart_btn);
        restart_btn.setMargin(new Insets(2, 4, 2, 4));
        restart_btn.setToolTipText("Restart ADB server (adb kill-server + adb start-server)");

        JButton clear_cache_btn = new JButton("Clear ADB Cache");
        styleBtn(clear_cache_btn);
        clear_cache_btn.setMargin(new Insets(2, 4, 2, 4));
        clear_cache_btn.setToolTipText("Forget cached WiFi targets and reset auto-reconnect retries");

        JButton open_scrpy = new JButton("SCRPY Remote View");
        styleBtn(open_scrpy);
        open_scrpy.setMargin(new Insets(2, 4, 2, 4));
        open_scrpy.setBackground(new Color(20, 33, 180));
        open_scrpy.setForeground(Color.WHITE);

        JPanel list_header = new JPanel(new BorderLayout(5, 2));
        connector_status_label = new JLabel("Idle");
        JPanel list_actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        list_actions.add(jumpstart_btn);
        list_actions.add(clear_cache_btn);
        list_actions.add(restart_btn);
        list_actions.add(refresh_btn);
        list_header.add(new JLabel("Active ADB Devices:"), BorderLayout.WEST);
        list_header.add(connector_status_label, BorderLayout.CENTER);
        list_header.add(open_scrpy, BorderLayout.NORTH);
        list_header.add(list_actions, BorderLayout.EAST);

        gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 3; gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(list_header, gbc);

        // Row 7: Device List Area
        devicesListArea = new JTextArea(4, 30);
        devicesListArea.setEditable(false);
        devicesListArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JScrollPane scrollPane = new JScrollPane(devicesListArea);

        gbc.gridx = 0; gbc.gridy = 7; gbc.gridwidth = 3; gbc.weightx = 1.0;
        gbc.weighty = 0.5;
        gbc.fill = GridBagConstraints.BOTH;
        panel.add(scrollPane, gbc);
        gbc.weighty = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- Row 8: Hints/Explanation ---
        String initial_hint = "<html><body style='width: 350px; font-family: sans-serif; font-size: 10px;'>" +
                "<b>USB Mode:</b> Simply plug in the device and ensure USB Debugging is ON.<br>" +
                "Click 'Connect via USB' to run <code>adb devices</code> and list devices.<br>" +
                "<b>QR Pairing:</b> fastest and most reliable - the phone camera does the scanning." +
                "</body></html>";

        JLabel hints_label = new JLabel(initial_hint);
        hints_label.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Color.LIGHT_GRAY),
                BorderFactory.createEmptyBorder(10, 5, 5, 5)
        ));

        gbc.gridx = 0; gbc.gridy = 8; gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;
        panel.add(hints_label, gbc);
        gbc.weighty = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- Connection status drives the connector panel's own widgets ---
        if (!panelListenerRegistered) {
            panelListenerRegistered = true;
            registerDeviceConnectionListener(new DeviceConnectionListener() {
                @Override public void deviceOnline(IDevice device) { refreshDevicesList(); genesys.tools.utility_tools.play_adb_connect_sound(); }
                @Override public void deviceOffline(IDevice device) { refreshDevicesList(); }
                @Override public void statusChanged(String statusText, String rootObjectText) {
                    SwingUtilities.invokeLater(() -> {
                        if (connector_status_label != null) connector_status_label.setText(statusText != null ? statusText : "");
                    });
                }
                @Override public void busyChanged(boolean busy) {
                    SwingUtilities.invokeLater(() -> connect_btn.setEnabled(!busy));
                }
            });
        }

        // Auto-bring up the bridge so devices already connected (USB or from a
        // previous session) show in the device list without pressing any button.
        autoInitialize();

        // --- LOGIC: Mode Selector Listener ---
        mode_selector.addActionListener((ActionEvent e) -> {
            String mode = (String) mode_selector.getSelectedItem();

            boolean needsAddress = mode.contains("TCP/IP") || mode.contains("Pairing");
            boolean isPairingMode = mode.contains("Pairing");

            address_field.setEnabled(needsAddress);
            pairing_code_field.setEnabled(isPairingMode);
            pairing_btn.setEnabled(isPairingMode);

            if (needsAddress && address_field.getText().equals("192.168.1.10:5555")) {
                address_field.setText("");
            }

            if (isPairingMode) {
                connect_btn.setText("Finalize Connection");
                hints_label.setText("<html><body style='width: 350px; font-family: sans-serif; font-size: 10px;'>" +
                        "<b>Wireless Pairing:</b><br>" +
                        "1. Go to <b>Developer Options > Wireless Debugging</b> on the device.<br>" +
                        "2. Note the IP:Port for pairing (e.g., 192.168.X.X:40000). Enter this in the field above.<br>" +
                        "3. Click <b>Start Pairing</b>, then enter the 6-digit code shown on the device.<br>" +
                        "4. Update the field to the main IP:Port shown at the TOP of the Wireless debugging screen, then click <b>Finalize Connection</b>." +
                        "</body></html>");
            } else if (mode.contains("TCP/IP")) {
                connect_btn.setText("Connect via IP");
                hints_label.setText("<html><body style='width: 350px; font-family: sans-serif; font-size: 10px;'>" +
                        "<b>TCP/IP (Known IP):</b><br>" +
                        "1. Device must have been connected via USB once to enable TCP/IP mode (<code>adb tcpip 5555</code>).<br>" +
                        "2. Enter the device IP:Port (usually 5555).<br>" +
                        "3. Click <b>Connect via IP</b> (<code>adb connect IP:PORT</code>)." +
                        "</body></html>");
            } else { // USB
                connect_btn.setText("Connect via USB");
                hints_label.setText(initial_hint);
            }
        });

        // --- LOGIC: Main Action Button ---
        connect_btn.addActionListener(e -> {
            String mode = (String) mode_selector.getSelectedItem();
            String address = address_field.getText().trim();

            if (mode.contains("USB")) {
                initializeDDMLib();
            } else if (mode.contains("TCP/IP") || mode.contains("Pairing")) {
                connectWifi(address);
            }
            refreshDevicesList();
        });

        // --- LOGIC: Pairing Button ---
        pairing_btn.addActionListener(e -> {
            String address = address_field.getText().trim();
            String code = pairing_code_field.getText().trim();

            if (address.isEmpty() || code.isEmpty()) {
                JOptionPane.showMessageDialog(panel, "Address and Pairing Code are required.", "Input Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            pairWifi(address, code);
            refreshDevicesList();
        });

        // --- LOGIC: QR Code Pairing ---
        qr_btn.addActionListener(e -> startQrPairing(panel));

        // --- LOGIC: Refresh Button ---
        refresh_btn.addActionListener(e -> refreshDevicesList());

        // --- LOGIC: Jump-Start / Restart ADB Server ---
        jumpstart_btn.addActionListener(e -> jumpStartADB());
        restart_btn.addActionListener(e -> restartADB());
        clear_cache_btn.addActionListener(e -> clearWifiCache());

        open_scrpy.addActionListener(e -> launchScrcpy());

        refreshDevicesList();

        // Wrap in the shared app_theme card (spawner.app_theme.RoundedCard).
        spawner.app_theme.RoundedCard frame = new spawner.app_theme.RoundedCard(16, spawner.app_theme.cardBg(), spawner.app_theme.accentBorder());
        JLabel frameTitle = new JLabel("ADB Device Connector: USB, TCP/IP, QR & Pairing");
        frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 17));
        frameTitle.setForeground(spawner.app_theme.text());
        frame.add(frameTitle, BorderLayout.NORTH);
        frame.add(panel, BorderLayout.CENTER);
        return frame;
    }

    // Card styling lives in spawner.app_theme (single source of truth).

    // ==========================================================
    // DEVICE LIST
    // ==========================================================

    private static void refreshDevicesList() {
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                while (!uiReady) {
                    try { Thread.sleep(100); } catch (InterruptedException ex) { return "App still loading."; }
                }
                if (debugBridge != null) {
                    IDevice[] devs = debugBridge.getDevices();
                    if (devs.length > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (IDevice d : devs) {
                            sb.append(d.getSerialNumber()).append('\t').append(d.getState()).append('\n');
                        }
                        return sb.toString().trim();
                    }
                }
                return getAdbDevicesCommandOutput();
            }

            @Override
            protected void done() {
                if (devicesListArea == null) return;
                try {
                    String t = get();
                    devicesListArea.setText(t == null || t.isEmpty() ? "No devices connected or ADB is not running." : t);
                } catch (Exception ex) {
                    devicesListArea.setText("Failed to retrieve device list.");
                }
            }
        }.execute();
    }

    private static String getAdbDevicesCommandOutput() {
        String raw = runProcessCapture(buildAdbCommand("devices", "-l"), 15);
        StringBuilder result = new StringBuilder();
        String[] lines = raw.split("\r?\n");
        boolean firstLine = true;
        for (String line : lines) {
            if (firstLine) { firstLine = false; continue; }
            if (!line.trim().isEmpty()) result.append(line.trim()).append('\n');
        }
        String t = result.toString().trim();
        return t.isEmpty() ? "No devices connected or ADB is not running." : t;
    }

    // ==========================================================
    // SCREEN SHARE (scrcpy)
    // ==========================================================

    private static volatile Process scrcpyProcess;

    /** True when a bundled or PATH scrcpy is available. */
    public static boolean isScrcpyAvailable() {
        return ensure_my_tools_exist.findTool("scrcpy.exe") != null
                || ensure_my_tools_exist.findTool("scrcpy") != null;
    }

    /**
     * Launches scrcpy (device screen mirroring) using the bundled binary and
     * the resolved adb. Shared by the ADB Connector panel and the pinned
     * SCREEN SHARE toolbar button.
     */
    public static void launchScrcpy() {
        File scrcpy = ensure_my_tools_exist.findTool("scrcpy.exe");
        if (scrcpy == null) scrcpy = ensure_my_tools_exist.findTool("scrcpy");
        if (scrcpy == null) {
            appendToLog("SCREEN SHARE: scrcpy not found. Drop it into Resources/networking/scrcpy/.\n", "error");
            NotificationManager.showError("scrcpy not found");
            return;
        }
        String adb = resolveAdbPath();
        final File exe = scrcpy;
        appendToLog("SCREEN SHARE: launching " + exe.getAbsolutePath() + "\n", "info");
        new Thread(() -> {
            try {
                ProcessBuilder pb = new ProcessBuilder(exe.getAbsolutePath());
                // scrcpy loads scrcpy-server and its DLLs from its own folder.
                pb.directory(exe.getParentFile());
                pb.redirectErrorStream(true);
                // scrcpy honours ADB to locate the adb executable.
                pb.environment().put("ADB", adb);
                Process p = pb.start();
                scrcpyProcess = p;
                genesys.tools.utility_tools.play_scrcpy_connect_sound();
                task_registry.register("scrcpy screen share", p,
                        List.of(exe.getAbsolutePath()));
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        appendToLog("SCRCPY: " + line + "\n", "debug");
                    }
                }
                int exit = p.waitFor();
                appendToLog("SCREEN SHARE closed (exit " + exit + ").\n", exit == 0 ? "result" : "warning");
            } catch (Exception ex) {
                appendToLog("SCREEN SHARE failed: " + ex.getMessage() + "\n", "error");
            } finally {
                scrcpyProcess = null;
            }
        }, "KIT-screen-share").start();
    }

    /** Kills a running Screen Share session, if any. */
    public static void stopScrcpy() {
        Process p = scrcpyProcess;
        if (p != null && p.isAlive()) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
            appendToLog("SCREEN SHARE stopped.\n", "warning");
        }
        scrcpyProcess = null;
    }

    // ==========================================================
    // ADB EXECUTABLE RESOLUTION
    // ==========================================================

    /**
     * Resolves a concrete adb executable.
     *
     * The old logic took the FIRST candidate file that exists. That breaks
     * when launchers resolve different bundled copies: an IntelliJ run uses
     * build/classes/java/ApkBox_Environment/Resources/adb.exe (stale copy)
     * while the shipped JAR uses APKBOX/ApkBox_Environment/Resources/adb.exe
     * (fresh copy). Different platform-tools versions start mutually
     * incompatible adb servers, so each launcher killed the other's server
     * and wireless devices vanished.
     *
     * This version probes EVERY candidate with `adb version`, parses the
     * reported `Version X.Y.Z` line, and picks the NEWEST working binary.
     * Both launchers therefore converge on the same adb and share one server.
     * Candidate order is only a tie-breaker now.
     */
    public static synchronized String resolveAdbPath() {
        if (resolvedAdbPath != null) return resolvedAdbPath;
        // System-level SDK installs first, locally shipped copy next, PATH hits last.
        // This is the display order below, and also the tie-breaker when versions are equal.
        List<File> candidates = new ArrayList<>();
        boolean win = isWindows();
        String home = System.getProperty("user.home");
        if (home != null) {
            candidates.add(new File(home + File.separator + "AppData/Local/Android/Sdk/platform-tools/adb.exe"));
        }
        String sdkEnv = System.getenv("ANDROID_HOME");
        if (sdkEnv == null || sdkEnv.trim().isEmpty()) sdkEnv = System.getenv("ANDROID_SDK_ROOT");
        if (sdkEnv != null && !sdkEnv.trim().isEmpty()) {
            candidates.add(new File(sdkEnv.trim(), "platform-tools/adb.exe"));
            if (!win) candidates.add(new File(sdkEnv.trim(), "platform-tools/adb"));
        }
        try {
            File bundledAdb = ensure_my_tools_exist.findTool("adb.exe");
            if (bundledAdb != null) candidates.add(bundledAdb);
            if (!win) {
                File bundledAdbNix = ensure_my_tools_exist.findTool("adb");
                if (bundledAdbNix != null) candidates.add(bundledAdbNix);
            }
        } catch (Exception ignored) {
        }
        for (String hit : whereAdbHits()) {
            candidates.add(new File(hit));
        }
        String best = null;
        int[] bestVer = new int[]{-1, -1, -1};
        List<String[]> rows = new ArrayList<>(); // each row: {versionLabel, absPath}
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        for (File f : candidates) {
            if (f == null) continue;
            String abs = f.getAbsolutePath();
            if (!seen.add(abs)) continue;
            if (!f.isFile()) {
                rows.add(new String[]{"missing", abs});
                continue;
            }
            int[] ver = probeAdbVersion(abs);
            String label = ver[0] < 0 ? "unknown" : (ver[0] + "." + ver[1] + "." + ver[2]);
            rows.add(new String[]{label, abs});
            if (ver[0] >= 0 && compareVersions(ver, bestVer) > 0) {
                bestVer = ver;
                best = abs;
            }
        }
        if (best == null) {
            // Nothing usable on disk: fall back to PATH lookup and hope for the best.
            best = DEFAULT_ADB_PATH;
        }
        resolvedAdbPath = best;

        appendToLog("Detecting ADB candidates", "important");
        appendToLog("Candidates Found", "important");

        for (String[] row : rows) {
            appendToLog("----", "info");
            appendToLog("Adb version : " + row[0], "result");
            appendToLog("Adb path    : " + row[1], "result");
        }
        appendToLog("\n\nUsing adb path : " + best, "result");
        return resolvedAdbPath;
    }

    /** Runs `<adb> version` and parses the `Version X.Y.Z` line. Returns {-1,-1,-1} when unusable. */
    private static int[] probeAdbVersion(String adbAbs) {
        try {
            ProcessBuilder pb = new ProcessBuilder(adbAbs, "version");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) out.append(line).append('\n');
            }
            boolean done = p.waitFor(10, TimeUnit.SECONDS);
            if (!done) { p.destroyForcibly(); return new int[]{-1, -1, -1}; }
            if (p.exitValue() != 0) return new int[]{-1, -1, -1};
            Matcher m = Pattern.compile("(?m)Version\\s+(\\d+)\\.(\\d+)\\.(\\d+)").matcher(out.toString());
            if (m.find()) {
                return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
            }
            return new int[]{0, 0, 0}; // runs, but version unparsable: usable, lowest rank
        } catch (Exception ignored) {
            return new int[]{-1, -1, -1};
        }
    }

    private static int compareVersions(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        }
        return 0;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    /** Every `where adb` (Windows) / `which -a adb` (unix) hit, for version probing. */
    private static List<String> whereAdbHits() {
        List<String> out = new ArrayList<>();
        try {
            List<String> probe = new ArrayList<>();
            if (isWindows()) {
                probe.add("where"); probe.add("adb");
            } else {
                probe.add("which"); probe.add("-a"); probe.add("adb");
            }
            ProcessBuilder pb = new ProcessBuilder(probe);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }
            if (p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0) {
                for (String line : sb.toString().split("\\R")) {
                    String t = line.trim();
                    if (!t.isEmpty() && new File(t).isFile()) out.add(t);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    // ==========================================================
    // BRIDGE INITIALIZATION & DEVICE HANDLING
    // ==========================================================

    /**
     * Automatically brings up the bridge when a panel is opened, so devices
     * that are already connected (USB / WiFi from a previous session) show up
     * without the user pressing anything. Idempotent; no-op when already up.
     */
    public static void autoInitialize() {
        if (bridgeRegistered && debugBridge != null) {
            reconcileDevices();
            return;
        }
        initializeDDMLib();
    }

    /**
     * Initializes (or reuses) the DDMLib bridge. Idempotent: once registered,
     * subsequent calls just reconcile the already-known devices.
     */
    public static void initializeDDMLib() {
        if (bridgeRegistered && debugBridge != null) {
            reconcileDevices();
            return;
        }
        // Two panels call autoInitialize() at startup; without this guard both
        // threads run the init sequence and the slower one resets the UI labels
        // back to "Connecting..." after the faster one already finished.
        if (!bridgeInitializing.compareAndSet(false, true)) return;
        notifyBusy(true);
        new Thread(() -> {
            try {
                String adbPath = resolveAdbPath();
                notifyStatus("Status: Initializing Bridge...", "ADB Devices (Connecting...)");

                DdmPreferences.setTimeOut(60000);
                AndroidDebugBridge.initIfNeeded(false);
                if (debugBridge == null) {
                    debugBridge = AndroidDebugBridge.createBridge(adbPath, false, 10, TimeUnit.SECONDS);
                }

                if (debugBridge == null) {
                    appendToLog("[ADB] Could not create ADB bridge with " + adbPath + " (timeout). Kill any stale adb server and press Refresh Devices.", "error");
                    notifyStatus("Error: Could not create ADB bridge (timeout). Kill stale adb server and retry.", "ADB Error");
                    return;
                }
                appendToLog("[ADB] Bridge created with " + adbPath + ". Waiting for initial device list...", "debug");

                if (!bridgeRegistered) {
                    AndroidDebugBridge.addDeviceChangeListener(new DeviceChangeListener());
                    bridgeRegistered = true;
                }

                int count = 0;
                while (!debugBridge.isConnected() && count * 100 < ADB_WAIT_TIMEOUT_MS) {
                    Thread.sleep(100);
                    count++;
                }

                notifyStatus("Status: ADB connected. Searching...", "Connected Devices");

                if (!debugBridge.hasInitialDeviceList()) {
                    Thread.sleep(1000);
                }

                reconcileDevices();
                autoConnectCachedWifi();
                startReconcileLoop();

            } catch (Throwable t) {
                // Throwable (not just Exception): a missing runtime library
                // surfaces as NoClassDefFoundError, which must land in the app
                // log instead of killing this thread silently.
                appendToLog("Fatal ADB init error: " + t.getClass().getSimpleName() + ": " + t.getMessage(), "error");
                notifyStatus("Status: initialization failed", "ADB Error");
            } finally {
                bridgeInitializing.set(false);
                notifyBusy(false);
            }
        }).start();
    }

    private static volatile boolean zeroDeviceHintLogged = false;
    private static volatile long lastBridgeRebuildMs = 0;
    private static final long BRIDGE_REBUILD_COOLDOWN_MS = 60_000;
    private static final AtomicBoolean bridgeInitializing = new AtomicBoolean(false);
    private static volatile int lastOnlineNotified = -1;

    private static boolean isBridgeAlive() {
        try {
            return debugBridge != null && debugBridge.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Returns true when the bridge can be queried. When it is dead or missing,
     * kicks off a cooldown-gated rebuild and returns false. This is what heals
     * the "adb devices shows it but the explorer tree is empty/stuck" state:
     * raw CLI commands keep working against a server the bridge lost track of.
     */
    private static boolean ensureBridgeAlive() {
        if (isBridgeAlive()) return true;
        long now = System.currentTimeMillis();
        if (now - lastBridgeRebuildMs < BRIDGE_REBUILD_COOLDOWN_MS) return false;
        lastBridgeRebuildMs = now;
        rebuildBridge();
        return false;
    }

    private static void rebuildBridge() {
        appendToLog("[ADB] Bridge " + (debugBridge == null ? "was never created" : "lost its server connection") + " - rebuilding...", "warning");
        new Thread(() -> {
            try {
                stopReconcileLoop();
                if (debugBridge != null) {
                    try { AndroidDebugBridge.terminate(); } catch (Exception ignored) { }
                }
            } catch (Exception ignored) { }
            debugBridge = null;
            bridgeRegistered = false;
            bridgeInitializing.set(false);
            initializeDDMLib();
        }, "adb-bridge-rebuild").start();
    }

    private static void reconcileDevices() {
        if (!ensureBridgeAlive()) return;
        IDevice[] devices = debugBridge.getDevices();
        if (devices.length == 0) {
            lastOnlineNotified = 0;
            // Print the zero-device hint once per episode (this used to reprint
            // every 5 minutes via the 15s reconcile loop). Re-armed on next ONLINE.
            if (!zeroDeviceHintLogged) {
                boolean initialList = false;
                try { initialList = debugBridge.hasInitialDeviceList(); } catch (Exception ignored) { }
                if (initialList) {
                    zeroDeviceHintLogged = true;
                    appendToLog("[ADB] Bridge connected, initialList=" + initialList + ", devices=0 (adb: " + resolvedAdbPath + "). If a wireless device is on, use the connector panel to Connect via IP, or QR Code Pairing.", "debug");
                }
            }
            return;
        }
        zeroDeviceHintLogged = false;
        int onlineCount = 0;
        for (IDevice device : devices) {
            if (device.getState() == IDevice.DeviceState.ONLINE) {
                onlineCount++;
                handleDeviceConnected(device);
            } else {
                // Never silently drop non-ONLINE devices: tell the user WHY the
                // tree stays empty (stale wireless port, RSA prompt, offline).
                appendToLog("[ADB] Device " + device.getSerialNumber() + " present but state=" + device.getState()
                        + " (need ONLINE). Unauthorized: accept the RSA prompt on the phone. Offline: reconnect via the connector panel.", "warning");
                notifyStatus("Status: device " + device.getSerialNumber() + " is " + device.getState() + " (need ONLINE)", null);
            }
        }
        // Heal a root label stuck at "Connecting...": whenever the online set
        // changes, publish the real state (only on change, so the 15s loop stays quiet).
        if (onlineCount != lastOnlineNotified) {
            lastOnlineNotified = onlineCount;
            if (onlineCount > 0) {
                notifyStatus("Status: " + onlineCount + " device(s) online.", "Connected Devices");
            }
        }
    }

    /**
     * Public refresh for the explorer's Refresh button. Re-scans the bridge for
     * connected devices, loading any newly-found ones and dropping devices that
     * are no longer present. Known devices are not re-notified, so the tree is
     * never reset. Starts the bridge if it is not up yet.
     */
    public static void refreshDevices() {
        if (debugBridge == null) {
            autoInitialize();
            return;
        }
        java.util.Set<String> present = new java.util.HashSet<>();
        if (isBridgeAlive()) {
            IDevice[] devices = debugBridge.getDevices();
            for (IDevice device : devices) {
                if (device.getState() == IDevice.DeviceState.ONLINE) {
                    present.add(device.getSerialNumber());
                    handleDeviceConnected(device);
                } else {
                    appendToLog("[ADB] Refresh: " + device.getSerialNumber() + " is " + device.getState() + " (need ONLINE).", "warning");
                }
            }
        } else {
            // Bridge is blind but the CLI may still see devices: trigger a
            // rebuild and let the CLI cross-check below explain the gap.
            ensureBridgeAlive();
        }
        for (String serial : new ArrayList<>(activeDevices.keySet())) {
            if (!present.contains(serial)) {
                IDevice removed = activeDevices.remove(serial);
                if (removed != null) {
                    notifyStatus("Device " + serial + " no longer present.", null);
                    notifyDeviceOffline(removed);
                }
            }
        }
        // Cross-check the CLI: if `adb devices` sees a serial the bridge does
        // not, say so explicitly instead of leaving the tree silently empty.
        try {
            String out = runAdbCapture("devices");
            if (out != null) {
                for (String line : out.split("\r?\n")) {
                    String t = line.trim();
                    if (t.isEmpty() || t.startsWith("List of")) continue;
                    String[] parts = t.split("\\s+");
                    if (parts.length >= 2 && !present.contains(parts[0]) && activeDevices.get(parts[0]) == null) {
                        appendToLog("[ADB] CLI sees " + parts[0] + " as '" + parts[1] + "' but the bridge has no ONLINE device for it."
                                + ("unauthorized".equals(parts[1]) ? " Accept the RSA prompt on the phone." : " Reconnect via the connector panel."), "warning");
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    private static void startReconcileLoop() {
        if (reconcileLoopRunning) return;
        reconcileLoopRunning = true;
        Thread t = new Thread(() -> {
            while (reconcileLoopRunning && debugBridge != null) {
                try {
                    Thread.sleep(15000);
                    reconcileDevices();
                    autoConnectCachedWifi();
                } catch (InterruptedException e) {
                    break;
                } catch (Exception ignored) {
                }
            }
            reconcileLoopRunning = false;
        }, "adb-reconcile");
        t.setDaemon(true);
        t.start();
    }

    private static void stopReconcileLoop() {
        reconcileLoopRunning = false;
    }

    /**
     * Adds the device to the active set and notifies subscribers (the explorer
     * builds its tree node; the connector panel refreshes its device list).
     *
     * Only notifies when the device is NEW to the active set; repeat calls for
     * an already-known device (e.g. the 15s reconcile loop) just refresh the
     * stored reference so the explorer never wipes/re-explores an existing node.
     */
    public static void handleDeviceConnected(IDevice device) {
        String serial = device.getSerialNumber();
        if (serial == null || serial.isEmpty()) return;
        if (activeDevices.putIfAbsent(serial, device) == null) {
            notifyDeviceOnline(device);
        } else {
            activeDevices.put(serial, device);
        }
    }

    public static class DeviceChangeListener implements AndroidDebugBridge.IDeviceChangeListener {
        @Override
        public void deviceConnected(IDevice device) {
            if (device.getState() == IDevice.DeviceState.ONLINE) handleDeviceConnected(device);
        }

        @Override
        public void deviceDisconnected(IDevice device) {
            String serial = device.getSerialNumber();
            activeDevices.remove(serial);
            notifyStatus("Device " + serial + " disconnected.", null);
            notifyDeviceOffline(device);
        }

        @Override
        public void deviceChanged(IDevice device, int changeMask) {
            if ((changeMask & IDevice.CHANGE_STATE) != 0 && device.getState() == IDevice.DeviceState.ONLINE) {
                handleDeviceConnected(device);
            }
        }
    }

    // ==========================================================
    // ADB JUMP-START / RESTART
    // ==========================================================

    public static void jumpStartADB() {
        notifyBusy(true);
        new Thread(() -> {
            try {
                String adbPath = resolveAdbPath();
                notifyStatus("Status: Jump-starting ADB...", "ADB Devices (Restarting)");

                appendToLog("[ADB] Killing existing ADB server (" + adbPath + ")...", "info");
                ProcessBuilder pbKill = new ProcessBuilder(adbPath, "kill-server");
                pbKill.redirectErrorStream(true);
                Process killProcess = pbKill.start();
                killProcess.waitFor();

                Thread.sleep(1000);

                appendToLog("[ADB] Starting ADB server...", "info");
                ProcessBuilder pbStart = new ProcessBuilder(adbPath, "start-server");
                pbStart.redirectErrorStream(true);
                Process startProcess = pbStart.start();
                startProcess.waitFor();

                Thread.sleep(2000);

                stopReconcileLoop();
                if (debugBridge != null) {
                    AndroidDebugBridge.terminate();
                    debugBridge = null;
                    bridgeRegistered = false;
                }

                Thread.sleep(1000);

                initializeDDMLib();

            } catch (Exception e) {
                appendToLog("[ADB] Jump-start failed: " + e.getMessage(), "error");
                notifyStatus("Status: Jump-start failed. Try manual ADB.", "ADB Error");
            } finally {
                notifyBusy(false);
            }
        }).start();
    }

    public static void restartADB() {
        notifyBusy(true);
        new Thread(() -> {
            try {
                notifyStatus("Status: Restarting ADB...", "ADB Devices (Restarting)");

                String adbPath = resolveAdbPath();
                appendToLog("[ADB] Killing ADB server (" + adbPath + ")...", "info");

                ProcessBuilder pbKill = new ProcessBuilder(adbPath, "kill-server");
                pbKill.redirectErrorStream(true);
                Process kill = pbKill.start();
                kill.waitFor();
                Thread.sleep(1000);

                appendToLog("[ADB] Starting ADB server (" + adbPath + ")...", "info");

                ProcessBuilder pbStart = new ProcessBuilder(adbPath, "start-server");
                pbStart.redirectErrorStream(true);
                Process start = pbStart.start();
                start.waitFor();
                Thread.sleep(2000);

                stopReconcileLoop();
                if (debugBridge != null) {
                    AndroidDebugBridge.terminate();
                    debugBridge = null;
                    bridgeRegistered = false;
                }
                Thread.sleep(1000);

                appendToLog("[ADB] Reinitializing bridge...", "info");
                initializeDDMLib();
            } catch (Exception e) {
                appendToLog("[ADB] Restart failed: " + e.getMessage(), "error");
                notifyStatus("Status: Restart failed", "ADB Error");
            } finally {
                notifyBusy(false);
            }
        }).start();
    }

    // ==========================================================
    // WIFI CONNECT / PAIR
    // ==========================================================

    /**
     * Runs adb connect <ip:port> for a WiFi target, remembers the target in the
     * cache so future connects can auto-reconnect, and refreshes the device list.
     */
    public static void connectWifi(String target) {
        if (target == null || target.trim().isEmpty()) {
            appendToLog("[ADB] Enter a WiFi address like 192.168.1.20:5555 first.", "warning");
            return;
        }
        final String finalTarget = target.trim();
        notifyBusy(true);
        new Thread(() -> {
            try {
                notifyStatus("Status: Connecting to " + finalTarget + " ...", null);
                appendToLog("[ADB] adb connect " + finalTarget, "info");

                String out = runAdbCapture("connect", finalTarget);
                appendToLog(out == null || out.trim().isEmpty() ? "[ADB] connect finished (empty output)" : "[ADB] " + out.trim(), "info");
                persistWifiTarget(finalTarget);

                Thread.sleep(1000);
                reconcileDevices();
                if (findConnectedTarget(ipPartOf(finalTarget)) != null) {
                    appendToLog("[ADB] Connected: " + finalTarget, "result");
                    // Manual success resets background retry state for this target
                    wifiAutoRetryCounts.remove(finalTarget);
                    wifiConnectCooldown.remove(finalTarget);
                    // The server knows the device now, but the bridge can lag
                    // (or be dead). Poll until the explorer can actually see it.
                    new Thread(() -> {
                        try {
                            for (int i = 0; i < 3; i++) {
                                Thread.sleep(3000);
                                if (!activeDevices.isEmpty()) break;
                                reconcileDevices();
                            }
                            if (!activeDevices.isEmpty()) {
                                appendToLog("[ADB] Device visible in explorer: " + finalTarget, "result");
                            } else {
                                appendToLog("[ADB] " + finalTarget + " is connected at server level but the bridge does not see it yet. Press Refresh Devices; a rebuild will trigger automatically if the bridge is down.", "warning");
                            }
                        } catch (InterruptedException ignored) { }
                    }, "adb-wifi-confirm").start();
                }
            } catch (Exception ex) {
                appendToLog("[ADB] WiFi connect failed: " + ex.getMessage(), "error");
            } finally {
                notifyBusy(false);
            }
        }, "adb-wifi-connect").start();
    }

    /**
     * Pairs via adb pair <ip:port> for Android 11+ Wireless Debugging.
     */
    public static void pairWifi(String target, String pairingCode) {
        if (target == null || target.trim().isEmpty() || pairingCode == null || pairingCode.trim().isEmpty()) {
            appendToLog("[ADB] Pair target and pairing code are required.", "warning");
            return;
        }
        final String finalTarget = target.trim();
        final String finalCode = pairingCode.trim();
        notifyBusy(true);
        new Thread(() -> {
            try {
                notifyStatus("Status: Pairing with " + finalTarget + " ...", null);
                appendToLog("[ADB] adb pair " + finalTarget + " " + finalCode, "info");

                String out = runAdbCapture("pair", finalTarget, finalCode);
                appendToLog(out == null || out.trim().isEmpty() ? "[ADB] pair finished" : "[ADB] " + out.trim(), "info");

                if (lastExitCode == 0) {
                    appendToLog("[ADB] Paired successfully with " + finalTarget + ". Now connect to the main IP:Port (top of the Wireless debugging screen).", "result");
                    notifyStatus("Paired with " + finalTarget + ". Enter the main IP:Port and press Connect via IP.", null);
                    reconcileDevices();
                } else {
                    appendToLog("[ADB] Pairing failed: " + (out == null ? "no output" : out.trim()), "error");
                }
            } catch (Exception ex) {
                appendToLog("[ADB] WiFi pair failed: " + ex.getMessage(), "error");
            } finally {
                notifyBusy(false);
            }
        }, "adb-wifi-pair").start();
    }

    private static void persistWifiTarget(String target) {
        try {
            String newIp = ipPartOf(target);
            String existing = main_frame.cacheManager.read_from_cache(CACHE_WIFI_TARGETS);
            if (existing == null || existing.trim().isEmpty()) {
                main_frame.cacheManager.write_to_cache(CACHE_WIFI_TARGETS, target);
                return;
            }
            // Deduplicate by IP - keep only latest port per IP (stale ports accumulate otherwise, e.g. same IP with 40931/40561/41831)
            java.util.LinkedHashMap<String, String> ipToTarget = new java.util.LinkedHashMap<>();
            for (String p : existing.split(",")) {
                String t = p.trim();
                if (t.isEmpty()) continue;
                String ip = ipPartOf(t);
                // keep last occurrence wins; will be overwritten below for newIp
                if (!ip.equals(newIp)) ipToTarget.put(ip, t);
            }
            ipToTarget.put(newIp, target); // latest for this IP wins
            String deduped = String.join(",", ipToTarget.values());
            // If already exactly this deduped value, avoid write
            if (deduped.equals(existing.trim())) return;
            main_frame.cacheManager.write_to_cache(CACHE_WIFI_TARGETS, deduped);
        } catch (Exception ignored) {
        }
    }

    /**
     * Forgets all cached WiFi targets and resets auto-reconnect state
     * (retry counters, cooldowns, one-shot log flags), then disconnects the
     * live wireless devices from the adb server. The disconnect step matters:
     * `adb connect` state lives in the background adb daemon (which survives
     * app restarts), NOT in our cache file, so clearing the cache alone leaves
     * `adb devices` output untouched. Wired to the Clear ADB Cache button.
     * USB devices are unaffected (`adb disconnect` only drops TCP transports).
     */
    public static void clearWifiCache() {
        String cached = null;
        try { cached = main_frame.cacheManager.read_from_cache(CACHE_WIFI_TARGETS); } catch (Exception ignored) { }
        final List<String> targets = new ArrayList<>();
        if (cached != null && !cached.trim().isEmpty()) {
            for (String t : cached.split(",")) {
                if (!t.trim().isEmpty()) targets.add(t.trim());
            }
        }
        // Clear app-side state FIRST so no auto-reconnect pass fires mid-disconnect.
        try { main_frame.cacheManager.remove(CACHE_WIFI_TARGETS); } catch (Exception ignored) { }
        wifiConnectCooldown.clear();
        wifiAutoRetryCounts.clear();
        hasLoggedAutoBatch = false;
        hasLoggedEmptyWifiCache = false;
        hasLoggedMdnsEmpty = false;
        appendToLog(targets.isEmpty()
                ? "[ADB] WiFi cache already empty - nothing cached to clear. Disconnecting any live wireless devices..."
                : "[ADB] Cleared " + targets.size() + " cached WiFi target(s): " + String.join(", ", targets) + ". Disconnecting live wireless devices...", "result");
        new Thread(() -> {
            try {
                for (String t : targets) {
                    String out = runAdbCapture("disconnect", t);
                    if (out != null && !out.trim().isEmpty()) appendToLog("[ADB] " + out.trim(), "info");
                }
                String rest = runAdbCapture("disconnect");
                if (rest != null && !rest.trim().isEmpty()) appendToLog("[ADB] " + rest.trim(), "info");
                Thread.sleep(1500);
            } catch (Exception ex) {
                appendToLog("[ADB] Disconnect failed: " + ex.getMessage(), "error");
            }
            refreshDevices();
            refreshDevicesList();
        }, "adb-clear-cache-disconnect").start();
    }

    private static boolean isAlreadyConnected(String target) {
        // Exact match first
        IDevice dev = activeDevices.get(target);
        if (dev != null && dev.getState() == IDevice.DeviceState.ONLINE) return true;
        if (findConnectedTargetExact(target) != null) return true;
        // Also consider any device with same IP as already connected - prevents stale port retries
        // (e.g. cached 41831 but device is actually 40931 on same IP, still counts as connected)
        String ip = ipPartOf(target);
        for (Map.Entry<String, IDevice> e : activeDevices.entrySet()) {
            if (ipPartOf(e.getKey()).equals(ip) && e.getValue().getState() == IDevice.DeviceState.ONLINE) return true;
        }
        // Fallback to adb devices IP-prefix check
        return findConnectedTarget(ip) != null;
    }

    private static String findConnectedTargetExact(String target) {
        try {
            String out = runAdbCapture("devices");
            if (out == null) return null;
            for (String line : out.split("\r?\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("List of")) continue;
                String serial = t.split("\\s+")[0];
                if (serial.equals(target) && t.contains("device")) return target;
            }
        } catch (Exception ignored) { }
        return null;
    }

    public static void autoConnectCachedWifi() {
        try {
            String cached = main_frame.cacheManager.read_from_cache(CACHE_WIFI_TARGETS);
            if (cached == null || cached.trim().isEmpty()) {
                // Fresh install / different launcher, so a different cache file:
                // say so explicitly instead of returning silently.
                if (!hasLoggedEmptyWifiCache) {
                    hasLoggedEmptyWifiCache = true;
                    String cacheFile = "anvil_memory_cache.dat";
                    try { cacheFile = local_storage.get_default_path() + "anvil_memory_cache.dat"; } catch (Exception ignored) { }
                    appendToLog("[ADB] No cached WiFi targets in " + cacheFile + ". Connect once via the connector panel or QR Code Pairing and it will auto-reconnect next launch.", "debug");
                }
                // Still try cache-independent mDNS discovery before giving up.
                if (activeDevices.isEmpty()) {
                    new Thread(() -> autoConnectMdnsDiscovered(), "adb-mdns-autoconnect").start();
                }
                return;
            }
            // Deduplicate cached list by IP - keep only latest port per IP (prunes stale 40931/40561/41831 duplicates).
            // This reduces "3 cached targets" spam to just the one we are actually using.
            String dedupedCached = cached;
            try {
                java.util.LinkedHashMap<String, String> ipMap = new java.util.LinkedHashMap<>();
                for (String t : cached.split(",")) {
                    String tr = t.trim();
                    if (tr.isEmpty()) continue;
                    ipMap.put(ipPartOf(tr), tr); // last wins per IP
                }
                if (ipMap.size() != cached.split(",").length || ipMap.size() == 1 && !ipMap.values().iterator().next().equals(cached.trim())) {
                    dedupedCached = String.join(",", ipMap.values());
                    if (!dedupedCached.equals(cached.trim())) {
                        main_frame.cacheManager.write_to_cache(CACHE_WIFI_TARGETS, dedupedCached);
                        // Don't spam dedup log at info - debug only once
                        if (!hasLoggedAutoBatch) appendToLog("[ADB] Pruned stale WiFi cache: " + cached.trim() + " > " + dedupedCached, "debug");
                    }
                } else {
                    dedupedCached = String.join(",", ipMap.values());
                }
            } catch (Exception ignored) { dedupedCached = cached; }

            long now = System.currentTimeMillis();
            List<String> toRetry = new ArrayList<>();
            for (String t : dedupedCached.split(",")) {
                String target = t.trim();
                if (target.isEmpty()) continue;
                // If already connected (exact serial), reset retry counter and skip - only retry the one we are NOT connected to.
                if (isAlreadyConnected(target)) {
                    wifiAutoRetryCounts.remove(target);
                    wifiConnectCooldown.remove(target);
                    continue;
                }
                Long lastTry = wifiConnectCooldown.get(target);
                if (lastTry != null && now - lastTry < WIFI_RETRY_COOLDOWN_MS) continue;
                int attempts = wifiAutoRetryCounts.getOrDefault(target, 0);
                if (attempts >= MAX_WIFI_AUTO_RETRIES) {
                    if (attempts == MAX_WIFI_AUTO_RETRIES) {
                        appendToLog("[ADB] Auto-reconnect limit reached for " + target + " (" + MAX_WIFI_AUTO_RETRIES + " attempts) - background retries stopped this session", "warning");
                        wifiAutoRetryCounts.put(target, attempts + 1); // mark as logged to avoid repeating
                    }
                    continue;
                }
                wifiAutoRetryCounts.put(target, attempts + 1);
                wifiConnectCooldown.put(target, now);
                toRetry.add(target);
            }
            // Cache-independent fallback: the WiFi cache file lives next to the
            // CodeSource, so the IDE and the shipped JAR use DIFFERENT caches.
            // When no device is active, ask the adb server's own mDNS backend
            // for wireless devices on this LAN and connect to them directly.
            // This is what makes a fresh JAR see the phone without any cached IP.
            // NOTE: runs even when toRetry is empty (empty cache = fresh JAR).
            if (activeDevices.isEmpty()) {
                new Thread(() -> autoConnectMdnsDiscovered(), "adb-mdns-autoconnect").start();
            }
            if (toRetry.isEmpty()) return;
            // One aggregated log ever per session - then silent background retries until success or limit.
            if (!hasLoggedAutoBatch) {
                appendToLog("[ADB] Auto-reconnecting " + toRetry.size() + " cached WiFi target(s): " + String.join(", ", toRetry) + " (max " + MAX_WIFI_AUTO_RETRIES + " attempts per target) - retries are silent", "debug");
                hasLoggedAutoBatch = true;
            }
            for (String target : toRetry) {
                // Quiet background connect - silent on failure, only logs on NEW connection (not "already connected").
                new Thread(() -> {
                    try {
                        String out = runAdbCapture("connect", target);
                        String trimmed = out == null ? "" : out.trim();
                        String lower = trimmed.toLowerCase();
                        boolean isAlready = lower.contains("already");
                        boolean isNew = lower.contains("connected to") && !isAlready;
                        if (isAlready) {
                            // Already connected - just sync state silently, no spam log
                            wifiAutoRetryCounts.remove(target);
                            wifiConnectCooldown.remove(target);
                            reconcileDevices();
                        } else if (isNew) {
                            appendToLog("[ADB] Auto-connected: " + target, "result");
                            wifiAutoRetryCounts.remove(target);
                            wifiConnectCooldown.remove(target);
                            persistWifiTarget(target);
                            reconcileDevices();
                        } // background failures are intentionally silent - see aggregated batch log and limit warning
                    } catch (Exception ignored) {
                    }
                }, "adb-auto-connect-" + target).start();
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Connects to `_adb-tls-connect` instances reported by `adb mdns services`.
     * Cache-independent, so it works on a fresh install/JAR where the WiFi
     * target cache is empty. Rate-limited by wifiConnectCooldown per target.
     */
    private static void autoConnectMdnsDiscovered() {
        try {
            List<MdnsService> services;
            try {
                services = queryMdnsServices();
            } catch (Exception ex) {
                appendToLog("[ADB] mDNS discovery unavailable (" + ex.getMessage() + "). Enter the IP:Port manually or use QR Code Pairing.", "debug");
                return;
            }
            if (services.isEmpty()) {
                if (!hasLoggedMdnsEmpty) {
                    hasLoggedMdnsEmpty = true;
                    appendToLog("[ADB] mDNS discovery found no wireless ADB devices on this LAN. Enable Wireless debugging on the phone, then use QR Code Pairing or Connect via IP.", "debug");
                }
                return;
            }
            long now = System.currentTimeMillis();
            boolean attempted = false;
            List<String> tried = new ArrayList<>();
            for (MdnsService svc : services) {
                if (!svc.type.contains("_adb-tls-connect")) continue;
                String target = svc.ip + ":" + svc.port;
                if (isAlreadyConnected(target)) continue;
                Long lastTry = wifiConnectCooldown.get(target);
                if (lastTry != null && now - lastTry < WIFI_RETRY_COOLDOWN_MS) continue;
                wifiConnectCooldown.put(target, now);
                attempted = true;
                tried.add(target);
                try {
                    String out = runAdbCapture("connect", target);
                    String trimmed = out == null ? "" : out.trim().toLowerCase();
                    if (trimmed.contains("connected to") && !trimmed.contains("already")) {
                        appendToLog("[ADB] Auto-connected via mDNS discovery: " + target, "result");
                        wifiAutoRetryCounts.remove(target);
                        wifiConnectCooldown.remove(target);
                        persistWifiTarget(target);
                        reconcileDevices();
                    } else if (trimmed.contains("already")) {
                        reconcileDevices();
                    }
                } catch (Exception ignored) { }
            }
            if (attempted) {
                reconcileDevices();
                // Cooldown rate-limits re-attempts to ~1/min, so this line cannot spam.
                if (activeDevices.isEmpty()) {
                    appendToLog("[ADB] mDNS connect failed for: " + String.join(", ", tried) + ". Use QR Code Pairing or enter the IP:Port manually.", "debug");
                }
            }
        } catch (Exception ignored) {
        }
    }

    // ==========================================================
    // QR CODE PAIRING (Android Studio style)
    // ==========================================================

    private static final String QR_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static volatile boolean mdnsForceAttempted = false;

    /**
     * Some adb builds lack the default mDNS backend. adb-qr solves this by
     * restarting the server with ADB_MDNS_OPENSCREEN=1; do the same once.
     */
    private static void ensureMdnsSupportedOnce() {
        if (mdnsForceAttempted) return;
        mdnsForceAttempted = true;
        try {
            runAdbCapture("mdns", "check");
            if (lastExitCode == 0) return;
        } catch (Exception ignored) { }
        appendToLog("[ADB] mDNS backend check failed; restarting adb server with ADB_MDNS_OPENSCREEN=1...", "info");
        try {
            ProcessBuilder pbKill = new ProcessBuilder(buildAdbCommand("kill-server"));
            pbKill.redirectErrorStream(true);
            pbKill.start().waitFor();
            Thread.sleep(600);

            ProcessBuilder pbStart = new ProcessBuilder(buildAdbCommand("start-server"));
            pbStart.redirectErrorStream(true);
            pbStart.environment().put("ADB_MDNS_OPENSCREEN", "1");
            pbStart.start().waitFor();
            Thread.sleep(800);
        } catch (Exception ignored) { }
    }

    /**
     * Shows a QR code the phone scans via "Pair device with QR code". The
     * connector watches mDNS (through the adb server itself) and automatically
     * runs adb pair + adb connect. phone-camera-grade scanning is far more
     * reliable than typing IP:port + code manually.
     */
    public static void startQrPairing(Component parent) {
        String secret = randomPairSecret();
        String instanceName = "studio-" + secret;
        String payload = "WIFI:T:ADB;S:" + instanceName + ";P:" + secret + ";;";

        BufferedImage qr = generateQrImage(payload, 340);
        if (qr == null) {
            appendToLog("[ADB] QR generation failed. Is zxing on the classpath?", "error");
            return;
        }

        JDialog dialog = new JDialog(mainFrameInstance, "Pair Device with QR Code (Android Studio style)");
        dialog.setLayout(new BorderLayout());

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 12, 16));

        String instructions = "<html><body style='width:430px; font-family:sans-serif; font-size:11px;'>" +
                "<b>How to connect:</b><br>" +
                "1. On the phone open <b>Settings &gt; Developer options &gt; Wireless debugging</b>.<br>" +
                "2. Tap <b>Pair device with QR code</b>.<br>" +
                "3. Point the phone camera at the QR code below - it scans it, the connector pairs and connects automatically.<br>" +
                "Phone and PC must be on the same Wi-Fi network." +
                "</body></html>";

        content.add(new JLabel(instructions), BorderLayout.NORTH);

        JLabel qrLabel = new JLabel(new ImageIcon(qr), SwingConstants.CENTER);
        content.add(qrLabel, BorderLayout.CENTER);

        JLabel status = new JLabel("Waiting for the phone to scan the QR code...", SwingConstants.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        content.add(status, BorderLayout.SOUTH);

        JButton cancel = new JButton("Cancel");
        styleBtn(cancel);
        content.add(cancel, BorderLayout.PAGE_END);

        dialog.add(content);
        dialog.setSize(440, 540);
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(parent);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setModal(false);

        final boolean[] cancelled = {false};
        cancel.addActionListener(ev -> {
            cancelled[0] = true;
            dialog.dispose();
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { cancelled[0] = true; }
        });

        Consumer<String> statusUpdater = s -> SwingUtilities.invokeLater(() -> status.setText(s));
        new Thread(() -> runQrPairingFlow(instanceName, secret, statusUpdater, cancelled, dialog), "adb-qr-pair").start();
        dialog.setVisible(true);
    }

    private static void runQrPairingFlow(String instanceName, String password, Consumer<String> statusUpdater, boolean[] cancelled, JDialog dialog) {
        try {
            ensureMdnsSupportedOnce();
            long deadline = System.currentTimeMillis() + 120_000;
            MdnsService pairing = null;

            while (System.currentTimeMillis() < deadline && !cancelled[0]) {
                try {
                    for (MdnsService svc : queryMdnsServices()) {
                        if (svc.type.contains("_adb-tls-pairing") && svc.name.equals(instanceName)) {
                            pairing = svc;
                            break;
                        }
                    }
                } catch (Exception ex) {
                    statusUpdater.accept("mDNS query failed: " + ex.getMessage());
                }
                if (pairing != null) break;
                Thread.sleep(1000);
            }

            if (cancelled[0]) return;
            if (pairing == null) {
                statusUpdater.accept("Timed out waiting for the phone to scan the QR code. Try again, and keep the WiFi networks identical.");
                return;
            }

            String pairTarget = pairing.ip + ":" + pairing.port;
            statusUpdater.accept("Phone found at " + pairTarget + " - pairing...");
            appendToLog("[ADB] adb pair " + pairTarget + " " + password, "info");
            String pairOut = runAdbCapture("pair", pairTarget, password);
            appendToLog("[ADB] " + (pairOut == null ? "no output" : pairOut.trim()), "info");

            boolean pairOk = lastExitCode == 0
                    && (pairOut == null || !pairOut.toLowerCase().contains("failed") && !pairOut.toLowerCase().contains("error"));
            if (!pairOk) {
                statusUpdater.accept("Pairing failed. Keep the phone on 'Pair device with QR code' and retry.");
                return;
            }

            statusUpdater.accept("Paired successfully. Connecting...");

            String connectTarget = null;
            int waited = 0;
            while (waited < 30 && !cancelled[0] && connectTarget == null) {
                try {
                    for (MdnsService svc : queryMdnsServices()) {
                        if (svc.type.contains("_adb-tls-connect") && svc.ip.equals(pairing.ip)) {
                            connectTarget = svc.ip + ":" + svc.port;
                            break;
                        }
                    }
                    if (connectTarget == null) connectTarget = findConnectedTarget(pairing.ip);
                } catch (Exception ignored) { }
                if (connectTarget == null) {
                    Thread.sleep(1000);
                    waited++;
                }
            }

            if (cancelled[0]) return;

            if (connectTarget != null) {
                appendToLog("[ADB] adb connect " + connectTarget, "info");
                String connOut = runAdbCapture("connect", connectTarget);
                appendToLog("[ADB] " + (connOut == null ? "no output" : connOut.trim()), "info");

                boolean connOk = lastExitCode == 0
                        && (connOut == null || connOut.toLowerCase().contains("connected") || connOut.toLowerCase().contains("already"));
                if (connOk) {
                    persistWifiTarget(connectTarget);
                    appendToLog("[ADB] WiFi device connected: " + connectTarget, "result");
                    statusUpdater.accept("Connected: " + connectTarget);
                    final String done = connectTarget;
                    SwingUtilities.invokeLater(() -> {
                        dialog.dispose();
                        JOptionPane.showMessageDialog(mainFrameInstance, "Device connected: " + done);
                    });
                    initializeDDMLib();
                } else {
                    statusUpdater.accept("adb connect returned: " + (connOut == null ? "no output" : connOut.trim()));
                }
            } else {
                statusUpdater.accept("Paired, but the phone did not auto-connect. Read the IP:Port at the top of the Wireless debugging screen and press Connect via IP.");
            }
        } catch (Exception e) {
            appendToLog("[ADB] QR pairing error: " + e.getMessage(), "error");
            statusUpdater.accept("Error: " + e.getMessage());
        }
    }

    private static String randomPairSecret() {
        StringBuilder sb = new StringBuilder();
        SecureRandom r = new SecureRandom();
        for (int i = 0; i < 10; i++) {
            sb.append(QR_CHARS.charAt(r.nextInt(QR_CHARS.length())));
        }
        return sb.toString();
    }

    private static BufferedImage generateQrImage(String payload, int size) {
        try {
            BitMatrix matrix = new MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, size, size);
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, size, size);
            g.setColor(Color.BLACK);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (matrix.get(x, y)) g.fillRect(x, y, 1, 1);
                }
            }
            g.dispose();
            return img;
        } catch (Exception e) {
            appendToLog("[ADB] QR generation failed: " + e.getMessage(), "error");
            return null;
        }
    }

    public static class MdnsService {
        public final String type;
        public final String name;
        public final String ip;
        public final int port;

        public MdnsService(String type, String name, String ip, int port) {
            this.type = type;
            this.name = name;
            this.ip = ip;
            this.port = port;
        }

        @Override
        public String toString() {
            return name + " (" + ip + ":" + port + ") " + type;
        }
    }

    /**
     * Queries the adb server's own mDNS backend (adb mdns services). This avoids
     * any extra multicast library and works exactly where the adb server runs.
     */
    private static List<MdnsService> queryMdnsServices() throws Exception {
        String out = runAdbCapture("mdns", "services");
        List<MdnsService> list = new ArrayList<>();
        if (out == null || out.trim().isEmpty()) return list;

        Pattern linePat = Pattern.compile(
                "\"([^\"]+)\"\\s+with\\s+instance\\s+name\\s+\"([^\"]+)\"\\s+\\(([^)]+)\\)(?:\\s+port\\s+(\\d+))?");
        Pattern portPat = Pattern.compile("(?i)port\\s+(\\d+)");
        String[] lines = out.split("\r?\n");

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            Matcher m = linePat.matcher(line);
            if (m.find()) {
                String type = m.group(1);
                String name = m.group(2);
                String host = m.group(3);
                String port = m.group(4);
                if (port == null && i + 1 < lines.length) {
                    Matcher pm = portPat.matcher(lines[i + 1]);
                    if (pm.find()) port = pm.group(1);
                }
                if (port != null) {
                    try {
                        list.add(new MdnsService(type, name, host, Integer.parseInt(port)));
                    } catch (NumberFormatException ignored) { }
                }
            }
        }
        return list;
    }

    private static String findConnectedTarget(String ip) {
        try {
            String out = runAdbCapture("devices");
            if (out == null) return null;
            for (String line : out.split("\r?\n")) {
                String t = line.trim();
                if (t.startsWith(ip + ":") && t.contains("device")) {
                    return t.split("\\s+")[0];
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static String ipPartOf(String target) {
        int idx = target.indexOf(':');
        return idx >= 0 ? target.substring(0, idx) : target;
    }

    // ==========================================================
    // ADB PROCESS HELPERS
    // ==========================================================

    private static List<String> buildAdbCommand(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(resolveAdbPath());
        cmd.addAll(Arrays.asList(args));
        return cmd;
    }

    private static String runAdbCapture(String... args) {
        return runProcessCapture(buildAdbCommand(args), 60);
    }

    private static String runProcessCapture(List<String> cmd, long timeoutSeconds) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();

            StringBuilder out = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        out.append(line).append('\n');
                    }
                } catch (IOException ignored) { }
            }, "adb-capture-reader");
            reader.setDaemon(true);
            reader.start();

            boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (finished) {
                lastExitCode = p.exitValue();
            } else {
                lastExitCode = -1;
                p.destroyForcibly();
            }
            reader.join(1500);
            return out.toString();
        } catch (Exception e) {
            lastExitCode = -1;
            appendToLog("ADB command failed: " + e.getMessage(), "error");
            return "";
        }
    }

    // ==========================================================
    // ADB AVAILABILITY
    // ==========================================================

    public static void checkAdbAvailability(JLabel status_dot) {
        new Thread(() -> {

            while (!uiReady) {
                try { Thread.sleep(100); } catch (InterruptedException ex) { return; }
            }

            boolean isFound = false;

            try {
                ProcessBuilder pb = new ProcessBuilder(resolveAdbPath(), "--version");
                pb.redirectErrorStream(true);
                Process p = pb.start();
                if (p.waitFor() == 0) {
                    isFound = true;
                }
            } catch (Exception ignored) {
            }

            final boolean finalIsFound = isFound;
            SwingUtilities.invokeLater(() -> {
                if (finalIsFound) {
                    status_dot.setForeground(new Color(0, 180, 0));
                    status_dot.setToolTipText("ADB tool found and ready.");
                } else {
                    status_dot.setForeground(Color.RED);
                    status_dot.setToolTipText("ADB tool not found. Add 'adb.exe' to system PATH.");
                }
            });
        }).start();
    }

    // ==========================================================
    // PUBLIC STATE ACCESSORS
    // ==========================================================

    public static AndroidDebugBridge getDebugBridge() {
        return debugBridge;
    }

    public static Map<String, IDevice> getActiveDevices() {
        return activeDevices;
    }

    public static IDevice getDeviceBySerial(String serial) {
        return activeDevices.get(serial);
    }
}