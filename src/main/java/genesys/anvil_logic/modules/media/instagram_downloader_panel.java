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
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class instagram_downloader_panel {

    private static final String TOOL_NAME = "yt-dlp";
    private static final String DEFAULT_SAVE_DIR = "Instagram_Downloads";

    private static JTextField urlField;
    private static JCheckBox storyCheckbox, reelCheckbox, igtvCheckbox;
    private static JCheckBox audioOnlyCheckbox;
    private static JTextField savePathField;
    private static JProgressBar progressBar;
    private static JLabel statusLabel;
    private static JButton fetchInfoBtn, formatsBtn, downloadBtn, cancelBtn;

    private static volatile Process currentProcess = null;
    private static final AtomicBoolean cancelled = new AtomicBoolean(false);

    private static String ytDlpPath = null;

    private static final Dimension BTN_SIZE = new Dimension(150, 34);
    private static final Font TITLE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 14);
    private static final Font LABEL_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private static final Font CONSOLE_FONT = new Font("Consolas", Font.PLAIN, 11);

    private static void styleBtn(JButton btn) {
        btn.setPreferredSize(BTN_SIZE);
        btn.putClientProperty(FlatClientProperties.STYLE,
            "borderColor: $Component.accentColor; foreground: $Component.accentColor");
    }

    private static String resolveToolPath() {
        if (ytDlpPath != null) return ytDlpPath;
        File f = ensure_my_tools_exist.findTool(TOOL_NAME + ".exe");
        if (f != null) { ytDlpPath = f.getAbsolutePath(); return ytDlpPath; }
        f = ensure_my_tools_exist.findTool(TOOL_NAME);
        if (f != null) { ytDlpPath = f.getAbsolutePath(); return ytDlpPath; }
        try {
            Process p = Runtime.getRuntime().exec(TOOL_NAME + " --version");
            int exit = p.waitFor();
            if (exit == 0) { ytDlpPath = TOOL_NAME; return ytDlpPath; }
        } catch (Exception ignored) {}
        return null;
    }

    public static JPanel build_panel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder((Border) null,
                "Instagram Downloader", 0, 0, TITLE_FONT));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.weightx = 1.0;

        File projectDir = new File(local_storage.get_default_path());

        // Row 0: URL
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1; gbc.weightx = 0.0;
        JLabel urlLabel = new JLabel("URL:");
        urlLabel.setFont(LABEL_FONT);
        panel.add(urlLabel, gbc);

        gbc.gridx = 1; gbc.gridwidth = 2; gbc.weightx = 1.0;
        urlField = new JTextField(30);
        urlField.setToolTipText("Instagram post, reel, story, or profile URL");
        String cachedUrl = cacheManager.read_from_cache("ig_url");
        if (cachedUrl != null) urlField.setText(cachedUrl);
        urlField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ig_url", urlField.getText().trim());
            }
        });
        panel.add(urlField, gbc);
        gbc.gridwidth = 1;

        // Row 1: Content type checkboxes
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel typePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        typePanel.setOpaque(false);
        JLabel typeLabel = new JLabel("Get:");
        typeLabel.setFont(LABEL_FONT);
        typePanel.add(typeLabel);

        storyCheckbox = new JCheckBox("Stories", true);
        storyCheckbox.setToolTipText("Download Instagram stories");
        typePanel.add(storyCheckbox);

        reelCheckbox = new JCheckBox("Reels", true);
        reelCheckbox.setToolTipText("Download Instagram reels");
        typePanel.add(reelCheckbox);

        igtvCheckbox = new JCheckBox("IGTV", true);
        igtvCheckbox.setToolTipText("Download IGTV videos");
        typePanel.add(igtvCheckbox);

        audioOnlyCheckbox = new JCheckBox("Audio only", false);
        audioOnlyCheckbox.setToolTipText("Download audio only (mp3)");
        typePanel.add(audioOnlyCheckbox);

        panel.add(typePanel, gbc);

        // Row 2: Fetch Info + Show Formats (centered)
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel fetchRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        fetchRow.setOpaque(false);
        fetchInfoBtn = new JButton("Fetch Info");
        styleBtn(fetchInfoBtn);
        fetchInfoBtn.setPreferredSize(new Dimension(140, 30));
        fetchInfoBtn.addActionListener(e -> fetchInfo());
        fetchRow.add(fetchInfoBtn);
        formatsBtn = new JButton("Show Formats");
        styleBtn(formatsBtn);
        formatsBtn.setPreferredSize(new Dimension(140, 30));
        formatsBtn.addActionListener(e -> showFormats());
        fetchRow.add(formatsBtn);
        panel.add(fetchRow, gbc);
        gbc.gridwidth = 1;

        // Row 3: Save directory + Browse
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 1; gbc.weightx = 0.0;
        JLabel saveLabel = new JLabel("Save to:");
        saveLabel.setFont(LABEL_FONT);
        panel.add(saveLabel, gbc);

        String defaultPath = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + DEFAULT_SAVE_DIR;
        String cachedPath = cacheManager.read_from_cache("ig_save_path");
        gbc.gridx = 1; gbc.weightx = 1.0;
        savePathField = new JTextField(cachedPath != null ? cachedPath : defaultPath, 30);
        savePathField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ig_save_path", savePathField.getText().trim());
            }
        });
        panel.add(savePathField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        JButton browseBtn = new JButton("Browse");
        styleBtn(browseBtn);
        browseBtn.setPreferredSize(new Dimension(100, 30));
        browseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(projectDir);
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            String cur = savePathField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf); }
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                savePathField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache("ig_save_path", fc.getSelectedFile().getAbsolutePath());
            }
        });
        panel.add(browseBtn, gbc);

        // Row 4: Progress bar
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3; gbc.weightx = 1.0;
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setValue(0);
        progressBar.setString("Ready");
        progressBar.setPreferredSize(new Dimension(200, 22));
        progressBar.setForeground(new Color(200, 60, 60));
        panel.add(progressBar, gbc);
        gbc.gridwidth = 1;

        // Row 5: Status + Cancel + Download
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        statusLabel = new JLabel("Enter an Instagram URL");
        statusLabel.setFont(CONSOLE_FONT);
        statusLabel.setForeground(Color.GRAY);
        actionRow.add(statusLabel, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btnRow.setOpaque(false);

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

        // Row 6: Spacer
        gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 3;
        gbc.weighty = 1.0; gbc.fill = GridBagConstraints.BOTH;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        panel.add(spacer, gbc);

        urlField.addActionListener(e -> startDownload());

        return panel;
    }

    private static void startDownload() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Enter an Instagram URL."); return; }
        cacheManager.write_to_cache("ig_url", url);

        // Validate content type checkboxes against URL
        if (!validateContentType(url)) {
            String type = determineUrlType(url);
            String msg = "Detected URL type: " + type + "\n"
                + "None of the selected content types (" + (storyCheckbox.isSelected() ? "Stories " : "")
                + (reelCheckbox.isSelected() ? "Reels " : "") + (igtvCheckbox.isSelected() ? "IGTV " : "")
                + ") match.\nPlease uncheck types you don't want or ensure at least one matches.";
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, msg, "Content Type Mismatch", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String tool = resolveToolPath();
        if (tool == null) {
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "yt-dlp not found. Place it in Resources/ or add to PATH.");
            return;
        }

        String saveDir = savePathField.getText().trim();
        if (saveDir.isEmpty()) {
            saveDir = local_storage.get_default_path() + "ApkBox_Environment" + File.separator + DEFAULT_SAVE_DIR;
        }
        final String finalSaveDir = saveDir;

        downloadBtn.setEnabled(false);
        fetchInfoBtn.setEnabled(false);
        formatsBtn.setEnabled(false);
        cancelBtn.setEnabled(true);
        cancelled.set(false);

        appendToLog("\n=== Instagram Download Started ===");
        appendToLog("URL: " + url);

        new Thread(() -> {
            long start = System.currentTimeMillis();
            try {
                File dir = new File(finalSaveDir);
                if (!dir.exists()) dir.mkdirs();

                List<String> cmd = new ArrayList<>();
                cmd.add(tool);
                cmd.add("--newline");
                cmd.add("--progress");
                cmd.add("-o");
                cmd.add(finalSaveDir + File.separator + "%(title)s_%(id)s.%(ext)s");
                cmd.add("--no-playlist");
                cmd.add("--embed-thumbnail");

                // Highest quality
                cmd.add("-f");
                if (audioOnlyCheckbox.isSelected()) {
                    cmd.add("bestaudio/best");
                    cmd.add("-x");
                    cmd.add("--audio-format");
                    cmd.add("mp3");
                } else {
                    cmd.add("bestvideo+bestaudio/best");
                }

                cmd.add(url);

                appendToLog("Command: " + String.join(" ", cmd));

                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(false);
                Process proc = pb.start();
                currentProcess = proc;
                task_registry.register("yt-dlp (Instagram)", proc, cmd);

                Thread progressParser = new Thread(() -> {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getErrorStream()))) {
                        String line;
                        Pattern pctPattern = Pattern.compile(
                            "\\[download\\]\\s+(\\d+\\.?\\d*)%\\s+of\\s+~?([\\d.]+\\s*\\w+)");
                        Pattern etaPattern = Pattern.compile("ETA\\s+(\\d+:\\d+)");
                        while ((line = br.readLine()) != null) {
                            if (cancelled.get()) break;
                            String fl = line;
                            SwingUtilities.invokeLater(() -> {
                                if (fl.startsWith("[download]")) {
                                    Matcher m = pctPattern.matcher(fl);
                                    if (m.find()) {
                                        double pct = Double.parseDouble(m.group(1));
                                        progressBar.setValue((int) pct);
                                        String size = m.group(2);
                                        Matcher eta = etaPattern.matcher(fl);
                                        String e = eta.find() ? " ETA " + eta.group(1) : "";
                                        progressBar.setString(String.format("%.1f%% of %s%s", pct, size, e));
                                    }
                                    if (fl.contains("100%")) progressBar.setString("Processing...");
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
                            SwingUtilities.invokeLater(() -> appendToLog(fl));
                        }
                    } catch (IOException ignored) {}
                });
                outputParser.start();

                int exit = proc.waitFor();
                progressParser.join();
                outputParser.join();

                double elapsed = (System.currentTimeMillis() - start) / 1000.0;

                if (cancelled.get()) {
                    appendToLog("[CANCELLED] Aborted.", "warning");
                    statusLabel.setText("Cancelled");
                    progressBar.setString("Cancelled");
                } else if (exit == 0) {
                    appendToLog("[OK] Completed in " + String.format("%.1fs", elapsed), "result");
                    appendToLog("Saved to: " + finalSaveDir);
                    statusLabel.setText("Complete");
                    progressBar.setValue(100);
                    progressBar.setString("Complete!");
                    SwingUtilities.invokeLater(() -> {
                        String[] opts = {"Open Folder", "Close"};
                        int choice = JOptionPane.showOptionDialog(spawner.main_frame.mainFrameInstance,
                            "Download complete!\nSaved to:\n" + finalSaveDir,
                            "Complete", JOptionPane.YES_NO_OPTION,
                            JOptionPane.INFORMATION_MESSAGE, null, opts, opts[1]);
                        if (choice == 0) {
                            try { Desktop.getDesktop().open(new File(finalSaveDir)); } catch (Exception ignored) {}
                        }
                    });
                } else {
                    appendToLog("[FAIL] yt-dlp exited with code " + exit, "error");
                    statusLabel.setText("Failed");
                    progressBar.setString("Failed");
                }

            } catch (Exception ex) {
                appendToLog("[FATAL] " + ex.getMessage(), "error");
                statusLabel.setText("Error");
                progressBar.setString("Error");
            } finally {
                currentProcess = null;
                SwingUtilities.invokeLater(() -> {
                    downloadBtn.setEnabled(true);
                    fetchInfoBtn.setEnabled(true);
                    formatsBtn.setEnabled(true);
                    cancelBtn.setEnabled(false);
                });
            }
        }).start();
    }

    // Determine content type from URL pattern
    private static String determineUrlType(String url) {
        String u = url.toLowerCase();
        if (u.contains("/stories/")) return "stories";
        if (u.contains("/reel/")) return "reels";
        if (u.contains("/reels/")) return "reels";
        if (u.contains("/p/")) return "post";
        if (u.contains("/tv/")) return "igtv";
        // profile URL (just username, no content path segment)
        String stripped = u.replaceAll("https?://(www\\.)?instagram\\.com/", "");
        if (stripped.contains("/")) return "unknown";
        return "profile";
    }

    // Validate that at least one relevant checkbox is checked for the URL type
    private static boolean validateContentType(String url) {
        String type = determineUrlType(url);
        appendToLog("[INFO] Detected Instagram URL type: " + type, "info");
        switch (type) {
            case "stories": return storyCheckbox.isSelected();
            case "reels":   return reelCheckbox.isSelected();
            case "igtv":    return igtvCheckbox.isSelected();
            case "post":    return true; // posts contain images/video, any checkbox ok
            case "profile":
                // profile may contain all types
                if (!storyCheckbox.isSelected() && !reelCheckbox.isSelected() && !igtvCheckbox.isSelected()) {
                    return false;
                }
                return true;
            default: return true;
        }
    }

    private static void fetchInfo() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Enter a URL first."); return; }
        cacheManager.write_to_cache("ig_url", url);

        String tool = resolveToolPath();
        if (tool == null) {
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "yt-dlp not found. Place it in Resources/ or add to PATH.");
            return;
        }

        fetchInfoBtn.setEnabled(false);
        formatsBtn.setEnabled(false);
        downloadBtn.setEnabled(false);
        statusLabel.setText("Fetching info...");
        progressBar.setIndeterminate(true);
        progressBar.setString("Fetching...");

        new Thread(() -> {
            try {
                ProcessBuilder pb = new ProcessBuilder(tool,
                    "--flat-playlist", "--print", "%(title)s",
                    "--print", "%(duration_string)s",
                    "--print", "%(uploader)s",
                    "--print", "%(view_count)s",
                    url);
                pb.redirectErrorStream(false);
                Process p = pb.start();
                List<String> output = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) output.add(line);
                }
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()))) {
                    String line; while ((line = br.readLine()) != null) {
                        if (!line.startsWith("[download]")) appendToLog("[yt-dlp] " + line, "warning");
                    }
                }
                int exit = p.waitFor();

                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Ready");
                    fetchInfoBtn.setEnabled(true);
                    formatsBtn.setEnabled(true);

                    if (exit != 0 || output.isEmpty()) {
                        statusLabel.setText("Failed to fetch info");
                        appendToLog("[FAIL] yt-dlp exited with code " + exit, "error");
                        return;
                    }

                    downloadBtn.setEnabled(true);
                    appendToLog("\n=== Instagram URL Info ===", "info");
                    appendToLog("URL: " + url);
                    appendToLog("Content type: " + determineUrlType(url));
                    if (output.size() >= 1) appendToLog("Title: " + output.get(0));
                    if (output.size() >= 2) appendToLog("Duration: " + output.get(1));
                    if (output.size() >= 3) appendToLog("Uploader: " + output.get(2));
                    if (output.size() >= 4) appendToLog("Views: " + output.get(3));
                    appendToLog("---\n");

                    statusLabel.setText("Ready: " + (output.get(0).length() > 50 ? output.get(0).substring(0, 47) + "..." : output.get(0)));
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    fetchInfoBtn.setEnabled(true);
                    formatsBtn.setEnabled(true);
                    downloadBtn.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Failed");
                    statusLabel.setText("Error: " + ex.getMessage());
                });
                appendToLog("[ERROR] " + ex.getMessage(), "error");
            }
        }).start();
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
                ProcessBuilder pb = new ProcessBuilder(tool, "-F", url);
                pb.redirectErrorStream(true);
                Process p = pb.start();
                List<String> output = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) output.add(line);
                }
                int exit = p.waitFor();

                SwingUtilities.invokeLater(() -> {
                    fetchInfoBtn.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                    progressBar.setString("Ready");
                    formatsBtn.setEnabled(true);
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

    private static void cancelDownload() {
        cancelled.set(true);
        if (currentProcess != null) {
            currentProcess.destroyForcibly();
            currentProcess = null;
        }
        statusLabel.setText("Cancelled");
        progressBar.setString("Cancelled");
    }
}
