package genesys.anvil_logic.modules.media;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;
import genesys.task_registry;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

import javax.swing.*;
import javax.swing.border.Border;
import java.awt.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class youtube_downloader_panel {

    private static final String TOOL_NAME = "yt-dlp";
    private static final String DEFAULT_SAVE_DIR = "YouTube_Downloads";

    private static JTextField urlField;
    private static boolean currentIsPlaylist = false;
    private static JSpinner delaySpinner;
    private static JTextField filterPhraseField;
    private static JCheckBox skipExistingCheckbox;
    private static JTextField existingDirField;
    private static JComboBox<String> qualityCombo;
    private static JComboBox<String> urlModeCombo;
    private static JComboBox<String> clientCombo;
    private static JComboBox<String> cookiesCombo;
    private static JTextField cookiesFileField;
    private static JCheckBox patientCheckbox;
    private static JTextField customFormatField;
    private static JCheckBox audioOnlyCheckbox, embedMetaCheckbox, writeSubsCheckbox;
    private static JTextField savePathField;
    private static JProgressBar progressBar;
    private static JLabel statusLabel;
    private static JButton fetchInfoBtn, formatsBtn, downloadBtn, cancelBtn, verifyBtn;

    private static volatile Process currentProcess = null;
    private static final AtomicBoolean cancelled = new AtomicBoolean(false);

    private static String ytDlpPath = null;
    private static String ffmpegPath = null;

    private static final Dimension BTN_SIZE = new Dimension(150, 34);
    private static final Font TITLE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 14);
    private static final Font LABEL_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private static final Font CONSOLE_FONT = new Font("Consolas", Font.PLAIN, 11);
    private static final String[] AUDIO_EXTENSIONS = {
        ".mp3", ".m4a", ".flac", ".wav", ".ogg", ".opus", ".aac", ".wma", ".webm"
    };
    private static final String[] VIDEO_EXTENSIONS = {
        ".mp4", ".mkv", ".avi", ".mov", ".wmv", ".flv", ".webm", ".m4v", ".3gp"
    };

    public static JPanel build_youtube_panel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder((Border) null,
                "YouTube Downloader", 0, 0, TITLE_FONT));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.weightx = 1.0;

        File projectDir = new File(local_storage.get_default_path());

        // Row 0: URL field + Fetch Info button (inline)
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1; gbc.weightx = 0.0;
        JLabel urlLabel = new JLabel("URL:");
        urlLabel.setFont(LABEL_FONT);
        panel.add(urlLabel, gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        urlField = new JTextField(40);
        urlField.setToolTipText("YouTube URL (single video or playlist)");
        String cachedUrl = cacheManager.read_from_cache("ytdl_url");
        if (cachedUrl != null) urlField.setText(cachedUrl);
        urlField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ytdl_url", urlField.getText().trim());
            }
        });
        urlField.addActionListener(e -> fetchInfo());
        panel.add(urlField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        fetchInfoBtn = new JButton("Fetch Info");
        styleBtn(fetchInfoBtn);
        fetchInfoBtn.setPreferredSize(new Dimension(100, 30));
        fetchInfoBtn.addActionListener(e -> fetchInfo());
        panel.add(fetchInfoBtn, gbc);

        // Row 1: URL type selector (directly under the URL input box)
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        JLabel urlTypeLabel = new JLabel("URL Type:");
        urlTypeLabel.setFont(LABEL_FONT);
        panel.add(urlTypeLabel, gbc);

        gbc.gridx = 1; gbc.gridwidth = 2; gbc.weightx = 1.0;
        urlModeCombo = new JComboBox<>(new String[]{"Is Playlist", "Is Single"});
        urlModeCombo.setToolTipText("Is Single = download one video directly. Is Playlist = fetch every video in the playlist.");
        String cachedMode = cacheManager.read_from_cache("ytdl_url_mode");
        if ("Is Single".equals(cachedMode)) urlModeCombo.setSelectedIndex(1);
        urlModeCombo.addActionListener(e -> cacheManager.write_to_cache("ytdl_url_mode", (String) urlModeCombo.getSelectedItem()));
        panel.add(urlModeCombo, gbc);
        gbc.gridwidth = 1;

        // Row 2: Cookies (fixes YouTube "Sign in to confirm you're not a bot")
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0;
        JLabel cookiesLabel = new JLabel("Cookies:");
        cookiesLabel.setFont(LABEL_FONT);
        panel.add(cookiesLabel, gbc);

        gbc.gridx = 1; gbc.weightx = 0.0;
        cookiesCombo = new JComboBox<>(new String[]{"None", "Chrome", "Edge", "Firefox", "Brave", "Cookies file..."});
        cookiesCombo.setToolTipText("Pass your logged-in browser cookies to yt-dlp (defeats the YouTube bot-check)");
        String cachedCookies = cacheManager.read_from_cache("ytdl_cookies_mode");
        if (cachedCookies != null) cookiesCombo.setSelectedItem(cachedCookies);
        panel.add(cookiesCombo, gbc);

        gbc.gridx = 2; gbc.weightx = 1.0;
        JPanel cookiesFileRow = new JPanel(new BorderLayout(4, 0));
        cookiesFileRow.setOpaque(false);
        cookiesFileField = new JTextField(12);
        cookiesFileField.setToolTipText("Path to cookies.txt (Netscape format, exported via a browser extension)");
        String cachedCookiesFile = cacheManager.read_from_cache("ytdl_cookies_file");
        if (cachedCookiesFile != null) cookiesFileField.setText(cachedCookiesFile);
        cookiesFileField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ytdl_cookies_file", cookiesFileField.getText().trim());
            }
        });
        cookiesFileRow.add(cookiesFileField, BorderLayout.CENTER);
        JButton cookiesBrowseBtn = new JButton("...");
        cookiesBrowseBtn.setMargin(new Insets(2, 8, 2, 8));
        cookiesBrowseBtn.setToolTipText("Pick a cookies.txt file");
        cookiesBrowseBtn.addActionListener(e -> {
            JFileChooser fc = local_storage.chooser(cookiesFileField.getText(),
                    JFileChooser.FILES_ONLY, "Select cookies.txt");
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                cookiesFileField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache("ytdl_cookies_file", fc.getSelectedFile().getAbsolutePath());
            }
        });
        cookiesFileRow.add(cookiesBrowseBtn, BorderLayout.EAST);
        panel.add(cookiesFileRow, gbc);

        Runnable refreshCookiesRow = () -> {
            boolean isFile = "Cookies file...".equals(cookiesCombo.getSelectedItem());
            cookiesFileField.setEnabled(isFile);
            cookiesBrowseBtn.setEnabled(isFile);
        };
        cookiesCombo.addActionListener(e -> {
            cacheManager.write_to_cache("ytdl_cookies_mode", (String) cookiesCombo.getSelectedItem());
            refreshCookiesRow.run();
        });
        refreshCookiesRow.run();

        // Row 3: Quality combo + custom format
        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.0;
        JLabel qualLabel = new JLabel("Quality:");
        qualLabel.setFont(LABEL_FONT);
        panel.add(qualLabel, gbc);

        gbc.gridx = 1; gbc.weightx = 0.4;
        qualityCombo = new JComboBox<>(new String[]{
                "best (default)", "bestvideo+bestaudio", "worst",
                "720p", "1080p", "2160p (4K)", "Custom..."
        });
        qualityCombo.setSelectedIndex(0);
        qualityCombo.setToolTipText("Select output quality or Custom to enter a format string");
        qualityCombo.addActionListener(e -> {
            customFormatField.setEnabled("Custom...".equals(qualityCombo.getSelectedItem()));
            if (!customFormatField.isEnabled()) customFormatField.setText("");
        });
        panel.add(qualityCombo, gbc);

        gbc.gridx = 2; gbc.weightx = 0.6;
        customFormatField = new JTextField(15);
        customFormatField.setToolTipText("yt-dlp format string (e.g. bv*+ba/b)");
        customFormatField.setEnabled(false);
        // FlatLaf 'enabledBackground' style not recognized in v3.5.4;
        panel.add(customFormatField, gbc);

        // Row 4: Options checkboxes (full width)
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel optionsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        optionsPanel.setOpaque(false);

        audioOnlyCheckbox = new JCheckBox("Audio only (MP3)");
        audioOnlyCheckbox.setToolTipText("Download audio only and convert to MP3 (requires ffmpeg)");
        optionsPanel.add(audioOnlyCheckbox);

        embedMetaCheckbox = new JCheckBox("Embed metadata", true);
        embedMetaCheckbox.setToolTipText("Embed title, artist, album art in output file");
        optionsPanel.add(embedMetaCheckbox);

        writeSubsCheckbox = new JCheckBox("Write subtitles", false);
        writeSubsCheckbox.setToolTipText("Download English subtitles when available");
        optionsPanel.add(writeSubsCheckbox);

        patientCheckbox = new JCheckBox("Slow requests (anti-429)", false);
        patientCheckbox.setToolTipText("Adds delays between YouTube requests to avoid HTTP 429 rate-limit bans (slower but safer for big playlists)");
        optionsPanel.add(patientCheckbox);

        panel.add(optionsPanel, gbc);
        gbc.gridwidth = 1;

        // Row 5: Delay + Filter (full width)
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel delayPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        delayPanel.setOpaque(false);
        delayPanel.add(new JLabel("Delay (s):"));
        delaySpinner = new JSpinner(new SpinnerNumberModel(3, 0, 120, 1));
        delaySpinner.setPreferredSize(new Dimension(64, 26));
        delaySpinner.setToolTipText("Seconds to wait between each download (0 = no delay)");
        delayPanel.add(delaySpinner);
        delayPanel.add(new JLabel("Filter:"));
        filterPhraseField = new JTextField(20);
        filterPhraseField.setToolTipText("Only download videos with this word in the title");
        String cachedFilter = cacheManager.read_from_cache("ytdl_filter");
        if (cachedFilter != null) filterPhraseField.setText(cachedFilter);
        filterPhraseField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ytdl_filter", filterPhraseField.getText().trim());
            }
        });
        delayPanel.add(filterPhraseField);
        delayPanel.add(new JLabel("Client:"));
        clientCombo = new JComboBox<>(new String[]{"Default", "Android (dodges 429)", "iOS", "TV", "Web"});
        clientCombo.setToolTipText("YouTube player client: Android/iOS/TV use the mobile APIs and dodge most 429/bot-check blocks");
        String cachedClient = cacheManager.read_from_cache("ytdl_client");
        if (cachedClient != null) clientCombo.setSelectedItem(cachedClient);
        clientCombo.addActionListener(e -> cacheManager.write_to_cache("ytdl_client", (String) clientCombo.getSelectedItem()));
        delayPanel.add(clientCombo);
        panel.add(delayPanel, gbc);
        gbc.gridwidth = 1;

        // Row 6: Skip existing + directory + Browse
        gbc.gridx = 0; gbc.gridy = 6; gbc.weightx = 0.0;
        skipExistingCheckbox = new JCheckBox("Skip existing");
        skipExistingCheckbox.setToolTipText("Scan directory for already-downloaded files and skip matching videos");
        panel.add(skipExistingCheckbox, gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        existingDirField = new JTextField(30);
        existingDirField.setToolTipText("Directory to scan for existing files (scans subdirectories)");
        String cachedExisting = cacheManager.read_from_cache("ytdl_existing_dir");
        if (cachedExisting != null) existingDirField.setText(cachedExisting);
        existingDirField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ytdl_existing_dir", existingDirField.getText().trim());
            }
        });
        panel.add(existingDirField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        JButton existingBrowseBtn = new JButton("Browse");
        styleBtn(existingBrowseBtn);
        existingBrowseBtn.setPreferredSize(new Dimension(100, 30));
        final File existingBrowseDir = projectDir;
        existingBrowseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(existingBrowseDir);
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            String cur = existingDirField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf); }
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                existingDirField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache("ytdl_existing_dir", fc.getSelectedFile().getAbsolutePath());
            }
        });
        panel.add(existingBrowseBtn, gbc);

        // Row 7: Save directory + Browse
        gbc.gridx = 0; gbc.gridy = 7; gbc.weightx = 0.0;
        JLabel saveLabel = new JLabel("Save to:");
        saveLabel.setFont(LABEL_FONT);
        panel.add(saveLabel, gbc);

        String defaultYtdlPath = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + DEFAULT_SAVE_DIR;
        String cachedPath = cacheManager.read_from_cache("ytdl_save_path");
        gbc.gridx = 1; gbc.weightx = 1.0;
        savePathField = new JTextField(cachedPath != null ? cachedPath : defaultYtdlPath, 30);
        savePathField.setToolTipText("Directory where downloaded files will be saved");
        savePathField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ytdl_save_path", savePathField.getText().trim());
            }
        });
        panel.add(savePathField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        JButton browseBtn = new JButton("Browse");
        styleBtn(browseBtn);
        browseBtn.setPreferredSize(new Dimension(100, 30));
        final File browseDir = projectDir;
        browseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(browseDir);
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle("Select download directory");
            String cur = savePathField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf); }
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                savePathField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache("ytdl_save_path", fc.getSelectedFile().getAbsolutePath());
            }
        });
        panel.add(browseBtn, gbc);

        // Row 8: Progress bar
        gbc.gridx = 0; gbc.gridy = 8; gbc.gridwidth = 3; gbc.weightx = 1.0;
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setValue(0);
        progressBar.setString("Ready");
        progressBar.setPreferredSize(new Dimension(200, 22));
        progressBar.setForeground(new Color(200, 60, 60));
        panel.add(progressBar, gbc);
        gbc.gridwidth = 1;

        // Row 9: Status + buttons
        gbc.gridx = 0; gbc.gridy = 9; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        statusLabel = new JLabel("Paste a URL and click Fetch Info");
        statusLabel.setFont(CONSOLE_FONT);
        statusLabel.setForeground(Color.GRAY);
        actionRow.add(statusLabel, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btnRow.setOpaque(false);

        formatsBtn = new JButton("Show Formats");
        styleBtn(formatsBtn);
        formatsBtn.setPreferredSize(new Dimension(120, 30));
        formatsBtn.addActionListener(e -> showFormats());
        btnRow.add(formatsBtn);

        verifyBtn = new JButton("Verify in Browser");
        verifyBtn.setToolTipText("Open this URL in your default browser to solve the YouTube captcha/login, then return and retry");
        verifyBtn.setPreferredSize(new Dimension(150, 30));
        verifyBtn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        verifyBtn.addActionListener(e -> openCurrentUrlInBrowser());
        btnRow.add(verifyBtn);

        JButton updateBtn = new JButton("Update Tool");
        updateBtn.setPreferredSize(new Dimension(120, 30));
        updateBtn.setToolTipText("Update yt-dlp to the latest release (fixes extraction/bot-check errors)");
        updateBtn.addActionListener(e -> updateTool());
        btnRow.add(updateBtn);

        cancelBtn = new JButton("Cancel");
        styleBtn(cancelBtn);
        cancelBtn.setEnabled(false);
        cancelBtn.addActionListener(e -> cancelDownload());
        btnRow.add(cancelBtn);

        downloadBtn = new JButton("Download");
        downloadBtn.setBackground(new Color(0, 120, 200));
        downloadBtn.setForeground(Color.WHITE);
        downloadBtn.setFont(downloadBtn.getFont().deriveFont(Font.BOLD, 13f));
        downloadBtn.setPreferredSize(new Dimension(150, 32));
        downloadBtn.setEnabled(false);
        downloadBtn.addActionListener(e -> startDownload());
        btnRow.add(downloadBtn);

        actionRow.add(btnRow, BorderLayout.EAST);
        panel.add(actionRow, gbc);
        gbc.gridwidth = 1;

        // Row 10: Spacer
        gbc.gridx = 0; gbc.gridy = 10; gbc.gridwidth = 3;
        gbc.weighty = 1.0; gbc.fill = GridBagConstraints.BOTH;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        panel.add(spacer, gbc);

        return panel;
    }

    private static void styleBtn(JButton btn) {
        btn.setPreferredSize(BTN_SIZE);
        btn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
    }

    private static String resolveToolPath() {
        if (ytDlpPath != null) return ytDlpPath;
        File resourcePath = ensure_my_tools_exist.findTool(TOOL_NAME + ".exe");
        if (resourcePath != null) { ytDlpPath = resourcePath.getAbsolutePath(); return ytDlpPath; }
        resourcePath = ensure_my_tools_exist.findTool(TOOL_NAME);
        if (resourcePath != null) { ytDlpPath = resourcePath.getAbsolutePath(); return ytDlpPath; }
        try {
            Process p = Runtime.getRuntime().exec(TOOL_NAME + " --version");
            int exit = p.waitFor();
            if (exit == 0) { ytDlpPath = TOOL_NAME; return ytDlpPath; }
        } catch (Exception ignored) {}
        String cached = cacheManager.read_from_cache("ytdl_tool_path");
        if (cached != null && new File(cached).isFile()) { ytDlpPath = cached; return ytDlpPath; }
        return null;
    }

    private static String resolveFfmpegPath() {
        if (ffmpegPath != null) return ffmpegPath;
        File f = ensure_my_tools_exist.findTool("ffmpeg.exe");
        if (f != null) { ffmpegPath = f.getAbsolutePath(); return ffmpegPath; }
        f = ensure_my_tools_exist.findTool("ffmpeg");
        if (f != null) { ffmpegPath = f.getAbsolutePath(); return ffmpegPath; }
        try {
            Process p = Runtime.getRuntime().exec("ffmpeg -version");
            int exit = p.waitFor();
            if (exit == 0) { ffmpegPath = "ffmpeg"; return ffmpegPath; }
        } catch (Exception ignored) {}
        return null;
    }

    private static volatile boolean botHintLogged = false;
    private static volatile boolean jsHintLogged = false;
    private static volatile boolean rateHintLogged = false;
    private static volatile boolean browserPromptShown = false;

    // Appends --cookies-from-browser or --cookies from the Cookies row (bot-check fix)
    private static void cookiesArgs(List<String> cmd) {
        if (cookiesCombo == null) return;
        String mode = (String) cookiesCombo.getSelectedItem();
        if (mode == null || "None".equals(mode)) return;
        if ("Cookies file...".equals(mode)) {
            String f = cookiesFileField != null ? cookiesFileField.getText().trim() : "";
            if (!f.isEmpty() && new File(f).isFile()) {
                cmd.add("--cookies");
                cmd.add(f);
            }
            return;
        }
        cmd.add("--cookies-from-browser");
        cmd.add(mode.toLowerCase());
    }

    // Appends request pacing flags when "Slow requests (anti-429)" is ticked
    private static void sleepArgs(List<String> cmd) {
        if (patientCheckbox != null && patientCheckbox.isSelected()) {
            cmd.add("--sleep-requests"); cmd.add("3");
            cmd.add("--sleep-interval"); cmd.add("5");
            cmd.add("--max-sleep-interval"); cmd.add("60");
            cmd.add("--retries"); cmd.add("10");
        }
    }

    // Player-client override (anti-429/bot-check: mobile API clients get blocked far less than web)
    private static void clientArgs(List<String> cmd) {
        if (clientCombo == null) return;
        String sel = (String) clientCombo.getSelectedItem();
        if (sel == null || "Default".equals(sel)) return;
        String client = sel.split(" ")[0].toLowerCase();
        String args = "youtube:player_client=" + client;
        // Mobile API clients don't need the webpage at all - and the webpage
        // request is exactly what YouTube 429s. Skipping it dodges the block.
        if (!"web".equals(client)) args += ";player_skip=webpage,configs";
        cmd.add("--extractor-args");
        cmd.add(args);
    }

    // One-time-per-session guidance when yt-dlp output shows known YouTube blocks
    private static void watchForKnownIssues(String line) {
        if (line == null) return;
        if (!botHintLogged && line.contains("Sign in to confirm") && line.contains("not a bot")) {
            botHintLogged = true;
            appendToLog("[HELP] YouTube bot-check: pick a Cookies source above (Chrome/Edge/Firefox or a cookies.txt file), then retry. Or click 'Verify in Browser' to solve the captcha in your default browser. Export tips: https://github.com/yt-dlp/yt-dlp/wiki/Extractors#exporting-youtube-cookies", "warning");
            if (!browserPromptShown) {
                browserPromptShown = true;
                SwingUtilities.invokeLater(() -> offerBrowserVerificationDialog(false));
            }
        }
        if (line.contains("could not find") && line.contains("cookies database")) {
            appendToLog("[HELP] Cookies DB not found - close Chrome completely and retry, or try Edge/Brave/Firefox, or export cookies.txt via 'Get cookies.txt LOCALLY' extension and use 'Cookies file...'.", "warning");
            if (!browserPromptShown) {
                browserPromptShown = true;
                SwingUtilities.invokeLater(() -> offerBrowserVerificationDialog(false));
            }
        }
        if (!jsHintLogged && line.contains("No supported JavaScript runtime")) {
            jsHintLogged = true;
            appendToLog("[HELP] yt-dlp needs Deno for full YouTube format support (https://deno.land - add it to PATH). Some formats may be missing without it.", "warning");
        }
        if (!rateHintLogged && line.contains("HTTP Error 429")) {
            rateHintLogged = true;
            appendToLog("[HELP] HTTP 429 = YouTube rate-limiting this IP. Set Client to 'Android (dodges 429)', tick 'Slow requests (anti-429)', raise Delay (s), or wait and resume later (switching network/VPN also resets it).", "warning");
        }
    }

    // Opens the URL currently in the input field in the system default browser,
    // shows a return dialog, and offers an immediate retry when the user comes back.
    private static void openCurrentUrlInBrowser() {
        String url = urlField != null ? urlField.getText().trim() : "";
        if (url.isEmpty()) {
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Enter a URL first.");
            return;
        }
        boolean opened = openUrlInBrowser(url);
        if (opened) offerBrowserVerificationDialog(true);
    }

    private static boolean openUrlInBrowser(String url) {
        try {
            String target = url.trim();
            if (target.isEmpty()) return false;
            appendToLog("[BROWSER] Opening " + target + " in default browser...", "info");
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(target));
                appendToLog("[BROWSER] Browser launched - solve any captcha/login, then return here.", "info");
                return true;
            }
            // Windows fallback when Desktop is not supported (e.g. some JRE configs)
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                Runtime.getRuntime().exec(new String[]{"rundll32", "url.dll,FileProtocolHandler", target});
                appendToLog("[BROWSER] Browser launched via rundll32 - solve captcha then return.", "info");
                return true;
            }
            if (os.contains("mac")) {
                Runtime.getRuntime().exec(new String[]{"open", target});
                return true;
            }
            Runtime.getRuntime().exec(new String[]{"xdg-open", target});
            return true;
        } catch (Exception ex) {
            appendToLog("[ERROR] Could not open browser: " + ex.getMessage(), "error");
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance,
                    "Could not open browser:\n" + ex.getMessage() + "\n\nCopy this URL manually:\n" + url,
                    "Browser Launch Failed", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    // Shown after we open the browser, or auto-offered when a bot-check is detected.
    // alreadyOpened=true means we already launched the browser; false means we should offer to launch it now.
    private static void offerBrowserVerificationDialog(boolean alreadyOpened) {
        String url = urlField != null ? urlField.getText().trim() : "";
        if (url.isEmpty()) url = "https://www.youtube.com";
        String title = alreadyOpened ? "Browser Opened - Complete Verification" : "YouTube Verification Required";
        String msg;
        if (alreadyOpened) {
            msg = "Browser opened to:\n" + url + "\n\n"
                    + "1. Solve the captcha / log in if prompted.\n"
                    + "2. Make sure the video actually plays.\n"
                    + "3. Keep the browser open, return here and choose Retry.\n\n"
                    + "TIP: If Chrome cookies fail, close Chrome completely and retry,\n"
                    + "or pick Edge/Brave/Firefox above, or export cookies.txt\n"
                    + "(extension: Get cookies.txt LOCALLY) and use Cookies file...";
        } else {
            msg = "YouTube is asking 'Sign in to confirm you're not a bot'.\n\n"
                    + "Open this URL in your default browser to solve the captcha?\n" + url + "\n\n"
                    + "After solving, return here and retry. If Chrome cookies fail,\n"
                    + "close Chrome or try Edge/Brave, or use a cookies.txt file.";
        }
        Object[] options;
        if (alreadyOpened) {
            options = new Object[]{"Retry Download", "Retry Fetch Info", "Close"};
        } else {
            options = new Object[]{"Open Browser", "Close"};
        }
        int choice = JOptionPane.showOptionDialog(spawner.main_frame.mainFrameInstance, msg, title,
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
        if (!alreadyOpened && choice == 0) {
            boolean ok = openUrlInBrowser(url);
            if (ok) offerBrowserVerificationDialog(true);
            return;
        }
        if (alreadyOpened) {
            if (choice == 0) {
                browserPromptShown = false;
                botHintLogged = false;
                startDownload();
            } else if (choice == 1) {
                browserPromptShown = false;
                botHintLogged = false;
                fetchInfo();
            } else {
                // user closed - reset so we can prompt again on next failure
                browserPromptShown = false;
                botHintLogged = false;
            }
        }
    }

    // Shared title cleaning for cross-referencing between filenames and playlist titles
    private static String cleanTitleForMatching(String raw) {
        String clean = raw;
        int dot = clean.lastIndexOf('.');
        if (dot > 0) clean = clean.substring(0, dot);
        clean = clean.replaceFirst("^\\d+\\s*[-._]\\s*", "");
        clean = clean.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
        clean = clean.replaceAll("\\s*\\[[^]]*\\]\\s*$", "").trim();
        return clean.toLowerCase();
    }

    // Scan directory (recursive) for existing media files, return set of cleaned titles
    private static Set<String> scanExistingFiles(File dir) {
        Set<String> titles = new HashSet<>();
        if (dir == null || !dir.exists()) return titles;
        File[] files = dir.listFiles();
        if (files == null) return titles;
        for (File f : files) {
            if (f.isDirectory()) {
                titles.addAll(scanExistingFiles(f));
                continue;
            }
            String name = f.getName().toLowerCase();
            boolean isMedia = false;
            for (String ext : AUDIO_EXTENSIONS) { if (name.endsWith(ext)) { isMedia = true; break; } }
            if (!isMedia) for (String ext : VIDEO_EXTENSIONS) { if (name.endsWith(ext)) { isMedia = true; break; } }
            if (!isMedia) continue;
            String clean = cleanTitleForMatching(f.getName());
            if (!clean.isEmpty()) titles.add(clean);
        }
        return titles;
    }

    // Strip all metadata from a downloaded file, keeping only title, artist, album, and cover art
    private static void cleanMediaMetadata(File file, String title) {
        String ffmpeg = resolveFfmpegPath();
        if (ffmpeg == null) return;
        try {
            String ext = file.getName().substring(file.getName().lastIndexOf('.'));
            File temp = new File(file.getAbsolutePath() + ".clean" + ext);
            List<String> cmd = new ArrayList<>();
            cmd.add(ffmpeg);
            cmd.add("-i"); cmd.add(file.getAbsolutePath());
            cmd.add("-c"); cmd.add("copy");
            cmd.add("-map"); cmd.add("0");
            cmd.add("-map_metadata"); cmd.add("-1");
            String artist = "";
            String songTitle = title;
            int dashIdx = title.indexOf(" - ");
            if (dashIdx > 0) {
                artist = title.substring(0, dashIdx).trim();
                songTitle = title.substring(dashIdx + 3).trim();
            }
            cmd.add("-metadata"); cmd.add("title=" + songTitle);
            if (!artist.isEmpty()) cmd.add("-metadata"); 
            if (!artist.isEmpty()) cmd.add("artist=" + artist);
            cmd.add("-metadata"); cmd.add("album=YouTube");
            cmd.add("-disposition:v:0"); cmd.add("attached_pic");
            cmd.add("-y"); cmd.add(temp.getAbsolutePath());
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            p.waitFor();
            if (p.exitValue() == 0 && temp.isFile() && temp.length() > 0) {
                file.delete();
                temp.renameTo(file);
            } else {
                temp.delete();
            }
        } catch (Exception ignored) {}
    }

    // Fetch playlist video list and apply filters, returning list of (title, id) pairs
    private static List<String[]> fetchPlaylistVideos(String tool, String playlistUrl,
            String filter) throws Exception {
        List<String[]> videos = new ArrayList<>();
        List<String> args = new ArrayList<>();
        args.add(tool);
        args.add("--flat-playlist");
        args.add("--print");
        args.add("%(title)s\t%(id)s\t%(playlist_index)s");
        cookiesArgs(args);
        sleepArgs(args);
        clientArgs(args);
        args.add(playlistUrl);

        ProcessBuilder pb = new ProcessBuilder(args);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        List<String> lines = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line; while ((line = br.readLine()) != null) lines.add(line);
        }
        int exit = p.waitFor();
        if (exit != 0) throw new RuntimeException("Failed to list playlist (exit " + exit + ")");

        boolean hasFilter = filter != null && !filter.isEmpty();
        String filterLower = hasFilter ? filter.toLowerCase() : null;
        for (String line : lines) {
            String[] parts = line.split("\t", 3);
            if (parts.length < 2) continue;
            String title = parts[0];
            String id = parts[1];
            if (hasFilter && !title.toLowerCase().contains(filterLower)) { continue; }
            videos.add(new String[]{title, id});
        }
        return videos;
    }

    // Shared quality/audio/subs flags plus cookies + anti-429 pacing
    private static void addCommonArgs(List<String> cmd, boolean audioOnly, String quality,
            String customFormat, boolean writeSubs) {
        if (audioOnly) {
            cmd.add("-x");
            cmd.add("--audio-format");
            cmd.add("mp3");
            String ffmpeg = resolveFfmpegPath();
            if (ffmpeg != null) {
                cmd.add("--ffmpeg-location");
                cmd.add(new File(ffmpeg).getParent());
            }
        } else {
            if ("Custom...".equals(quality)) {
                if (!customFormat.isEmpty()) { cmd.add("-f"); cmd.add(customFormat); }
            } else if ("best (default)".equals(quality)) {
                cmd.add("-f"); cmd.add("best");
            } else if ("bestvideo+bestaudio".equals(quality)) {
                cmd.add("-f"); cmd.add("bestvideo+bestaudio");
            } else if ("worst".equals(quality)) {
                cmd.add("-f"); cmd.add("worst");
            } else if ("720p".equals(quality)) {
                cmd.add("-f"); cmd.add("bestvideo[height<=720]+bestaudio/best[height<=720]");
            } else if ("1080p".equals(quality)) {
                cmd.add("-f"); cmd.add("bestvideo[height<=1080]+bestaudio/best[height<=1080]");
            } else if ("2160p (4K)".equals(quality)) {
                cmd.add("-f"); cmd.add("bestvideo[height<=2160]+bestaudio/best[height<=2160]");
            }
        }
        if (writeSubs) { cmd.add("--write-subs"); cmd.add("--sub-langs"); cmd.add("en"); }
        cookiesArgs(cmd);
        sleepArgs(cmd);
        clientArgs(cmd);
    }

    // Runs a download command with live progress parsing. Returns process exit code.
    private static int runDownload(List<String> cmd, String label) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(false);
        Process proc = pb.start();
        currentProcess = proc;
        task_registry.register("yt-dlp" + (label == null ? "" : " (" + label + ")"), proc, cmd);

        // Progress parsing thread
        Thread progressParser = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getErrorStream()))) {
                String line;
                Pattern progressPattern = Pattern.compile(
                    "\\[download\\]\\s+(\\d+\\.?\\d*)%\\s+of\\s+~?([\\d.]+\\s*\\w+)");
                Pattern etaPattern = Pattern.compile("ETA\\s+(\\d+:\\d+)");
                while ((line = br.readLine()) != null) {
                    if (cancelled.get()) break;
                    String fl = line;
                    watchForKnownIssues(fl);
                    SwingUtilities.invokeLater(() -> {
                        if (fl.startsWith("[download]")) {
                            Matcher m = progressPattern.matcher(fl);
                            if (m.find()) {
                                double pct = Double.parseDouble(m.group(1));
                                progressBar.setValue((int) pct);
                                String size = m.group(2);
                                Matcher eta = etaPattern.matcher(fl);
                                String etaStr = eta.find() ? " ETA " + eta.group(1) : "";
                                progressBar.setString(label + String.format("%.1f%% of %s%s", pct, size, etaStr));
                            }
                            if (fl.contains("100%")) progressBar.setString(label + " Processing...");
                        }
                        if (!fl.startsWith("[download]") || fl.contains("has already been downloaded")) {
                            appendToLog(fl);
                        }
                    });
                }
            } catch (IOException ignored) {}
        });
        progressParser.start();

        Thread outputParser = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (cancelled.get()) break;
                    String fl = line;
                    watchForKnownIssues(fl);
                    SwingUtilities.invokeLater(() -> appendToLog(fl));
                }
            } catch (IOException ignored) {}
        });
        outputParser.start();

        int exit = proc.waitFor();
        progressParser.join();
        outputParser.join();
        currentProcess = null;
        return exit;
    }

    // Download a single video by ID, track timing, clean metadata after success
    private static boolean downloadSingleVideo(String tool, String videoId, String saveDir,
            boolean audioOnly, String quality, String customFormat,
            boolean embedMeta, boolean writeSubs, int index, int total,
            List<Long> songTimes, String title) throws Exception {
        if (cancelled.get()) return false;

        // Snapshot files before download
        Set<String> beforeFiles = new HashSet<>();
        String[] before = new File(saveDir).list();
        if (before != null) Collections.addAll(beforeFiles, before);

        List<String> cmd = new ArrayList<>();
        cmd.add(tool);
        cmd.add("--newline");
        cmd.add("--progress");
        cmd.add("-o");
        cmd.add(saveDir + File.separator + "%(title)s.%(ext)s");
        cmd.add("--no-playlist");
        cmd.add("--embed-thumbnail");
        // Use video ID for precise targeting
        cmd.add("https://www.youtube.com/watch?v=" + videoId);

        addCommonArgs(cmd, audioOnly, quality, customFormat, writeSubs);

        String label = total > 1 ? "[" + index + "/" + total + "] " : "";
        long songStart = System.currentTimeMillis();
        appendToLog(label + "Downloading video " + videoId + "...");

        int exit = runDownload(cmd, label);

        long elapsed = System.currentTimeMillis() - songStart;
        songTimes.add(elapsed);

        if (cancelled.get()) return false;
        if (exit == 0) {
            // Clean metadata on newly downloaded files
            if (embedMeta) {
                String[] after = new File(saveDir).list();
                if (after != null) {
                    for (String f : after) {
                        if (!beforeFiles.contains(f)) {
                            cleanMediaMetadata(new File(saveDir, f), title);
                        }
                    }
                }
            }
            appendToLog(label + String.format("Done in %.1fs", elapsed / 1000.0), "result");
            return true;
        } else {
            appendToLog(label + "Failed (exit " + exit + ")", "error");
            return false;
        }
    }

    // Direct single-URL download (Is Single mode): one yt-dlp call, no playlist fetch
    private static boolean downloadDirectUrl(String tool, String url, String saveDir,
            boolean audioOnly, String quality, String customFormat,
            boolean writeSubs, List<Long> songTimes) throws Exception {
        if (cancelled.get()) return false;

        List<String> cmd = new ArrayList<>();
        cmd.add(tool);
        cmd.add("--newline");
        cmd.add("--progress");
        cmd.add("-o");
        cmd.add(saveDir + File.separator + "%(title)s.%(ext)s");
        cmd.add("--no-playlist");
        cmd.add("--embed-thumbnail");
        addCommonArgs(cmd, audioOnly, quality, customFormat, writeSubs);
        cmd.add(url);

        long start = System.currentTimeMillis();
        appendToLog("Downloading " + url + "...");
        int exit = runDownload(cmd, "");

        long elapsed = System.currentTimeMillis() - start;
        songTimes.add(elapsed);

        if (cancelled.get()) return false;
        if (exit == 0) {
            appendToLog(String.format("Done in %.1fs", elapsed / 1000.0), "result");
            return true;
        } else {
            appendToLog("Failed (exit " + exit + ")", "error");
            return false;
        }
    }

    private static void fetchInfo() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Enter a URL first."); return; }
        cacheManager.write_to_cache("ytdl_url", url);
        botHintLogged = false;
        browserPromptShown = false;

        String tool = resolveToolPath();
        if (tool == null) {
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance,
                "yt-dlp not found. Place yt-dlp.exe in Resources/media_tools/ or add it to PATH.\n"
                + "Download: https://github.com/yt-dlp/yt-dlp/releases",
                "Tool Not Found", JOptionPane.ERROR_MESSAGE);
            return;
        }

        fetchInfoBtn.setEnabled(false);
        formatsBtn.setEnabled(false);
        downloadBtn.setEnabled(false);
        if (verifyBtn != null) verifyBtn.setEnabled(false);
        statusLabel.setText("Fetching info...");
        progressBar.setIndeterminate(true);
        progressBar.setString("Fetching...");

        final boolean singleMode = urlModeCombo != null && "Is Single".equals(urlModeCombo.getSelectedItem());

        new Thread(() -> {
            try {
                List<String> infoCmd = new ArrayList<>();
                infoCmd.add(tool);
                infoCmd.add("--flat-playlist");
                infoCmd.add(singleMode ? "--no-playlist" : "--yes-playlist");
                cookiesArgs(infoCmd);
                sleepArgs(infoCmd);
                clientArgs(infoCmd);
                infoCmd.add("--print"); infoCmd.add("%(title)s");
                infoCmd.add("--print"); infoCmd.add("%(duration_string)s");
                infoCmd.add("--print"); infoCmd.add("%(view_count)s");
                infoCmd.add("--print"); infoCmd.add("%(channel)s");
                infoCmd.add("--print"); infoCmd.add("%(playlist_count)s");
                infoCmd.add(url);
                ProcessBuilder pb = new ProcessBuilder(infoCmd);
                pb.redirectErrorStream(false);
                Process p = pb.start();
                List<String> output = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) output.add(line);
                }
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                    String line; while ((line = br.readLine()) != null) {
                        watchForKnownIssues(line);
                        if (line.startsWith("WARNING:") || line.startsWith("[youtube]")) {
                            appendToLog("[yt-dlp] " + line, "warning");
                        }
                    }
                }
                int exit = p.waitFor();

                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Ready");
                    fetchInfoBtn.setEnabled(true);
                    formatsBtn.setEnabled(true);
                    if (verifyBtn != null) verifyBtn.setEnabled(true);

                    if (exit != 0 || output.isEmpty()) {
                        statusLabel.setText("Failed to fetch info");
                        appendToLog("[FAIL] yt-dlp exited with code " + exit, "error");
                        if (!output.isEmpty()) for (String l : output) appendToLog("  " + l);
                        return;
                    }

                    downloadBtn.setEnabled(true);
                    // Detect if this URL is a playlist (playlist_count is 5th output line)
                    currentIsPlaylist = output.size() >= 5 && !output.get(4).isEmpty()
                        && !output.get(4).equals("NA");
                    appendToLog("\n=== YouTube URL Info ===", "info");
                    appendToLog("URL: " + url);
                    if (output.size() >= 1) appendToLog("Title: " + output.get(0));
                    if (output.size() >= 2) appendToLog("Duration: " + output.get(1));
                    if (output.size() >= 3) appendToLog("Views: " + output.get(2));
                    if (output.size() >= 4) appendToLog("Channel: " + output.get(3));
                    if (currentIsPlaylist) {
                        appendToLog("Items: " + output.get(4) + " (playlist detected)");
                    }
                    appendToLog("---\n");

                    String title = output.size() >= 1 ? output.get(0) : url;
                    statusLabel.setText("Ready: " + (title.length() > 60 ? title.substring(0, 57) + "..." : title));
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    fetchInfoBtn.setEnabled(true);
                    formatsBtn.setEnabled(true);
                    if (verifyBtn != null) verifyBtn.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Failed");
                    statusLabel.setText("Error: " + ex.getMessage());
                });
                appendToLog("[ERROR] " + ex.getMessage(), "error");
            }
        }).start();
    }

    private static void startDownload() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Enter a URL."); return; }
        botHintLogged = false;
        browserPromptShown = false;

        String tool = resolveToolPath();
        if (tool == null) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "yt-dlp not found."); return; }

        String saveDir = savePathField.getText().trim();
        if (saveDir.isEmpty()) saveDir = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + DEFAULT_SAVE_DIR;
        final String finalSaveDir = saveDir;

        boolean audioOnly = audioOnlyCheckbox.isSelected();
        String quality = (String) qualityCombo.getSelectedItem();
        String customFormat = customFormatField.getText().trim();
        boolean embedMeta = embedMetaCheckbox.isSelected();
        boolean writeSubs = writeSubsCheckbox.isSelected();
        int delaySec = (int) delaySpinner.getValue();
        final boolean isPlaylistMode = urlModeCombo == null || "Is Playlist".equals(urlModeCombo.getSelectedItem());

        downloadBtn.setEnabled(false);
        fetchInfoBtn.setEnabled(false);
        formatsBtn.setEnabled(false);
        if (verifyBtn != null) verifyBtn.setEnabled(false);
        cancelBtn.setEnabled(true);
        cancelled.set(false);

        new Thread(() -> {
            long globalStart = System.currentTimeMillis();
            int totalSongs = 0;
            int successful = 0;
            List<Long> songTimes = new ArrayList<>();

            try {
                File dir = new File(finalSaveDir);
                if (!dir.exists()) dir.mkdirs();

                // --- Is Single mode: one direct download, no playlist fetch ---
                if (!isPlaylistMode) {
                    String qualityLabel = "Custom...".equals(quality) && !customFormat.isEmpty() ? customFormat : quality;
                    String modeLabel = audioOnly ? "Audio (MP3)" : "Video";
                    appendToLog("\n=== Single download ===");
                    appendToLog("URL: " + url + " | Quality: " + qualityLabel + " | Mode: " + modeLabel);
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setIndeterminate(false);
                        progressBar.setValue(0);
                        progressBar.setString("Downloading...");
                        statusLabel.setText("Downloading single video...");
                    });
                    boolean ok = downloadDirectUrl(tool, url, finalSaveDir,
                        audioOnly, quality, customFormat, writeSubs, songTimes);
                    if (ok) successful++;
                    double singleSeconds = (System.currentTimeMillis() - globalStart) / 1000.0;
                    if (ok) {
                        appendToLog("\n=== DOWNLOAD COMPLETE ===", "result");
                        appendToLog("Saved to: " + finalSaveDir);
                        appendToLog("Total time: " + formatDuration(singleSeconds));
                        SwingUtilities.invokeLater(() -> {
                            progressBar.setValue(100);
                            progressBar.setString("Done");
                            statusLabel.setText("Download complete");
                        });
                    } else {
                        SwingUtilities.invokeLater(() -> {
                            statusLabel.setText("Download failed");
                            progressBar.setString("Failed");
                        });
                    }
                    return;
                }

                String filter = filterPhraseField.getText().trim();

                // --- Step 1: Scan existing directory for media files ---
                final Set<String> existingTitles;
                String existingPath = existingDirField.getText().trim();
                if (existingPath.isEmpty()) existingPath = finalSaveDir;
                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(true);
                    progressBar.setString("Scanning...");
                    statusLabel.setText("Scanning for existing files...");
                });
                appendToLog("--- Scanning " + existingPath + " for existing media files...");
                existingTitles = scanExistingFiles(new File(existingPath));
                appendToLog("--- Found " + existingTitles.size() + " existing titles in directory");
                final int existingCount = existingTitles.size();

                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString(existingCount + " known");
                });

                // --- Step 2: Fetch full playlist ---
                appendToLog("\n=== Fetching playlist ===");
                statusLabel.setText("Fetching playlist...");
                progressBar.setIndeterminate(true);
                progressBar.setString("Fetching...");

                List<String[]> allVideos = fetchPlaylistVideos(tool, url, filter);
                totalSongs = allVideos.size();

                if (allVideos.isEmpty()) {
                    appendToLog("FAIL: No videos match filter \"" + filter + "\"", "warning");
                    SwingUtilities.invokeLater(() -> statusLabel.setText("No matching videos"));
                    return;
                }
                appendToLog("--- Playlist contains " + totalSongs + " total videos");

                // --- Step 3: Cross-reference existing vs new ---
                appendToLog("\n=== Pre-Download Summary ===");
                String qualityLabel = "Custom...".equals(quality) && !customFormat.isEmpty() ? customFormat : quality;
                String modeLabel = audioOnly ? "Audio (MP3)" : "Video";
                appendToLog("URL: " + url + " | Quality: " + qualityLabel + " | Mode: " + modeLabel);
                appendToLog("Delay: " + delaySec + "s | Filter: " + (filter.isEmpty() ? "none" : "\"" + filter + "\"") + " | Skip dir: " + existingPath);
                List<String[]> toDownload = new ArrayList<>();
                List<String[]> alreadyOwned = new ArrayList<>();
                for (String[] v : allVideos) {
                    String title = v[0];
                    String clean = cleanTitleForMatching(title);
                    if (existingTitles.contains(clean)) {
                        alreadyOwned.add(v);
                    } else {
                        toDownload.add(v);
                    }
                }

                appendToLog("Total in playlist: " + totalSongs);
                appendToLog("Already owned: " + alreadyOwned.size());
                appendToLog("To download: " + toDownload.size());

                if (!alreadyOwned.isEmpty()) {
                    appendToLog("\n--- Already owned (" + alreadyOwned.size() + ") ---");
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < alreadyOwned.size(); i++) {
                        if (sb.length() > 0) sb.append(" | ");
                        sb.append(alreadyOwned.get(i)[0]);
                        if (sb.length() > 200) { appendToLog(sb.toString()); sb = new StringBuilder(); }
                    }
                    if (sb.length() > 0) appendToLog(sb.toString());
                }

                if (toDownload.isEmpty()) {
                    appendToLog("\n=== All songs already owned. Nothing to download.", "result");
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setValue(100);
                        progressBar.setString("All owned");
                        statusLabel.setText("All " + allVideos.size() + " songs already downloaded");
                    });
                    return;
                }

                appendToLog("\n=== Queued for download (" + toDownload.size() + ") ===");
                StringBuilder sb2 = new StringBuilder();
                for (int i = 0; i < toDownload.size(); i++) {
                    if (sb2.length() > 0) sb2.append(" | ");
                    sb2.append("[" + (i + 1) + "/" + toDownload.size() + "] " + toDownload.get(i)[0]);
                    if (sb2.length() > 200) { appendToLog(sb2.toString()); sb2 = new StringBuilder(); }
                }
                if (sb2.length() > 0) appendToLog(sb2.toString());

                appendToLog("\n=== Starting downloads ===");
                appendToLog("Total: " + toDownload.size() + " songs, Delay: " + delaySec + "s between each");

                progressBar.setIndeterminate(false);
                progressBar.setValue(0);
                progressBar.setString("0/" + toDownload.size());

                // --- Step 5: Download each missing song with delay ---
                for (int i = 0; i < toDownload.size(); i++) {
                    if (cancelled.get()) break;
                    String title = toDownload.get(i)[0];
                    String vid = toDownload.get(i)[1];
                    final int idx = i + 1;
                    final int total = toDownload.size();

                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("[" + idx + "/" + total + "] " + (title.length() > 40 ? title.substring(0, 37) + "..." : title));
                        progressBar.setValue(0);
                        progressBar.setString("[" + idx + "/" + total + "] Starting...");
                    });

                    boolean ok = downloadSingleVideo(tool, vid, finalSaveDir,
                        audioOnly, quality, customFormat, embedMeta, writeSubs,
                        idx, total, songTimes, title);
                    if (ok) successful++;

                    // Delay between downloads
                    if (delaySec > 0 && i < toDownload.size() - 1 && !cancelled.get()) {
                        for (int d = 0; d < delaySec && !cancelled.get(); d++) {
                            Thread.sleep(1000);
                            final int remaining = delaySec - d - 1;
                            SwingUtilities.invokeLater(() -> {
                                progressBar.setString("[" + idx + "/" + total + "] Waiting " + remaining + "s...");
                            });
                        }
                    }
                }

                // --- Step 6: Completion report ---
                double totalSeconds = (System.currentTimeMillis() - globalStart) / 1000.0;
                appendToLog("\n=== DOWNLOAD COMPLETE ===", "result");
                appendToLog("Downloaded: " + successful + "/" + toDownload.size() + " new songs");
                appendToLog("Already had: " + ownedCount(alreadyOwned));
                appendToLog("Total time: " + formatDuration(totalSeconds));
                if (successful > 0) {
                    double avg = songTimes.stream().mapToLong(Long::longValue).average().orElse(0) / 1000.0;
                    appendToLog(String.format("Average: %.1fs per song", avg));
                }
                appendToLog("Saved to: " + finalSaveDir);

                final int finalSuccessful = successful;
                final int finalTotal = toDownload.size();

                if (cancelled.get()) {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Cancelled");
                        progressBar.setString("Cancelled");
                    });
                } else if (finalSuccessful > 0 || finalTotal == 0) {
                    SwingUtilities.invokeLater(() -> {
                        progressBar.setValue(100);
                        progressBar.setString(finalSuccessful + "/" + finalTotal + " Done");
                        statusLabel.setText(finalSuccessful + "/" + finalTotal + " downloaded");
                        String[] options = {"Open Folder", "Close"};
                        int choice = JOptionPane.showOptionDialog(spawner.main_frame.mainFrameInstance,
                            "Download complete!\n" + finalSuccessful + "/" + finalTotal + " new files\n" + ownedCount(alreadyOwned) + " already had\nSaved to:\n" + finalSaveDir,
                            "Download Complete", JOptionPane.YES_NO_OPTION,
                            JOptionPane.INFORMATION_MESSAGE, null, options, options[1]);
                        if (choice == 0) {
                            try { Desktop.getDesktop().open(new File(finalSaveDir)); } catch (Exception ignored) {}
                        }
                    });
                } else {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Download failed");
                        progressBar.setString("Failed");
                    });
                }

            } catch (Exception ex) {
                appendToLog("[FATAL] " + ex.getMessage(), "error");
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Error: " + ex.getMessage());
                    progressBar.setString("Error");
                });
            } finally {
                currentProcess = null;
                SwingUtilities.invokeLater(() -> {
                    downloadBtn.setEnabled(true);
                    fetchInfoBtn.setEnabled(true);
                    formatsBtn.setEnabled(true);
                    if (verifyBtn != null) verifyBtn.setEnabled(true);
                    cancelBtn.setEnabled(false);
                });
            }
        }).start();
    }

    private static int ownedCount(List<String[]> list) {
        return list.size();
    }

    private static void showFormats() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Enter a URL first."); return; }

        String tool = resolveToolPath();
        if (tool == null) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "yt-dlp not found."); return; }

        formatsBtn.setEnabled(false);
        statusLabel.setText("Fetching formats...");
        progressBar.setIndeterminate(true);
        progressBar.setString("Formats...");

        new Thread(() -> {
            try {
                List<String> fmtCmd = new ArrayList<>();
                fmtCmd.add(tool);
                cookiesArgs(fmtCmd);
                sleepArgs(fmtCmd);
                clientArgs(fmtCmd);
                fmtCmd.add("-F");
                fmtCmd.add(url);
                ProcessBuilder pb = new ProcessBuilder(fmtCmd);
                pb.redirectErrorStream(true);
                Process p = pb.start();
                List<String> output = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) output.add(line);
                }
                int exit = p.waitFor();

                SwingUtilities.invokeLater(() -> {
                    formatsBtn.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Ready");
                    statusLabel.setText("Formats fetched");

                    if (exit != 0 || output.isEmpty()) {
                        appendToLog("[FAIL] Failed to fetch formats (exit " + exit + ")", "error");
                        return;
                    }

                    JTextArea ta = new JTextArea(String.join("\n", output));
                    ta.setFont(new Font("Consolas", Font.PLAIN, 11));
                    ta.setEditable(false);
                    JScrollPane sp = new JScrollPane(ta);
                    sp.setPreferredSize(new Dimension(700, 500));
                    JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, sp, "Available Formats - " + url, JOptionPane.PLAIN_MESSAGE);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    formatsBtn.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Failed");
                    statusLabel.setText("Error: " + ex.getMessage());
                });
                appendToLog("[ERROR] " + ex.getMessage(), "error");
            }
        }).start();
    }

    private static void updateTool() {
        String tool = resolveToolPath();
        if (tool == null) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "yt-dlp not found."); return; }
        appendToLog("[yt-dlp] Updating to the latest release...");
        statusLabel.setText("Updating yt-dlp...");
        new Thread(() -> {
            try {
                ProcessBuilder pb = new ProcessBuilder(tool, "-U");
                pb.redirectErrorStream(true);
                Process p = pb.start();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) appendToLog("[yt-dlp] " + line);
                }
                int exit = p.waitFor();
                if (exit == 0) {
                    appendToLog("[yt-dlp] Update finished.", "result");
                } else {
                    appendToLog("[yt-dlp] Self-update failed (exit " + exit + "). Grab a fresh binary: https://github.com/yt-dlp/yt-dlp/releases", "error");
                }
                SwingUtilities.invokeLater(() -> statusLabel.setText("yt-dlp update done"));
            } catch (Exception ex) {
                appendToLog("[ERROR] Update failed: " + ex.getMessage(), "error");
            }
        }).start();
    }

    private static void cancelDownload() {
        cancelled.set(true);
        if (currentProcess != null) {
            currentProcess.destroyForcibly();
            currentProcess = null;
            appendToLog("[CANCEL] Process killed.", "warning");
        }
        statusLabel.setText("Cancelled");
        progressBar.setString("Cancelled");
    }

    private static String formatDuration(double seconds) {
        int hrs = (int) seconds / 3600;
        int mins = ((int) seconds % 3600) / 60;
        int secs = (int) seconds % 60;
        if (hrs > 0) return String.format("%dh %dm %ds", hrs, mins, secs);
        if (mins > 0) return String.format("%dm %ds", mins, secs);
        return String.format("%.1fs", seconds);
    }
}
