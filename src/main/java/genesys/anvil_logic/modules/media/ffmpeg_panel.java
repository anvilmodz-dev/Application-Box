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

public class ffmpeg_panel {

    private static final String TOOL_NAME = "ffmpeg.exe";
    private static final String[] OPERATIONS = {
        "Image + Audio to Video",
        "Convert Media",
        "Extract Audio",
        "Compress Video",
        "Trim Video",
        "Create GIF"
    };

    private static JTextField inputPathField;
    private static JTextField imgField;
    private static JTextField audioPathField;
    private static JComboBox<String> operationCombo;
    private static JPanel cardPanel;
    private static CardLayout cardLayout;
    private static JTextField outputPathField;
    private static JProgressBar progressBar;
    private static JLabel statusLabel;
    private static JButton runBtn, cancelBtn;

    // Operation-specific fields
    private static JTextField imgDurationField;
    private static JComboBox<String> imgResolutionCombo;
    private static JComboBox<String> convertFormatCombo;
    private static JSlider qualitySlider;
    private static JLabel qualityLabel;
    private static JComboBox<String> audioFormatCombo;
    private static JComboBox<String> audioBitrateCombo;
    private static JSlider crfSlider;
    private static JLabel crfLabel;
    private static JTextField trimStartField;
    private static JTextField trimDurationField;
    private static JTextField gifStartField;
    private static JTextField gifDurationField;
    private static JTextField gifFpsField;
    private static JTextField gifWidthField;

    private static volatile Process currentProcess = null;
    private static final AtomicBoolean cancelled = new AtomicBoolean(false);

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
        File f = ensure_my_tools_exist.findTool(TOOL_NAME);
        if (f != null) return f.getAbsolutePath();
        f = ensure_my_tools_exist.findTool("ffmpeg");
        if (f != null) return f.getAbsolutePath();
        try {
            Process p = Runtime.getRuntime().exec("ffmpeg -version");
            int exit = p.waitFor();
            if (exit == 0) return "ffmpeg";
        } catch (Exception ignored) {}
        return null;
    }

    public static JPanel build_panel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder((Border) null,
                "FFmpeg Utility", 0, 0, TITLE_FONT));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.weightx = 1.0;

        File projectDir = new File(local_storage.get_default_path());

        // Row 0: Input file + Browse
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1; gbc.weightx = 0.0;
        JLabel inputLabel = new JLabel("Input file:");
        inputLabel.setFont(LABEL_FONT);
        panel.add(inputLabel, gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        inputPathField = new JTextField(25);
        inputPathField.setToolTipText("Video, audio, or image file");
        String cachedInput = cacheManager.read_from_cache("ffmpeg_input");
        if (cachedInput != null) inputPathField.setText(cachedInput);
        panel.add(inputPathField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        JButton inputBrowseBtn = new JButton("Browse");
        styleBtn(inputBrowseBtn);
        inputBrowseBtn.setPreferredSize(new Dimension(100, 30));
        inputBrowseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(projectDir);
            String cur = inputPathField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf.isFile() ? cf.getParentFile() : cf); }
            if (fc.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                inputPathField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache("ffmpeg_input", fc.getSelectedFile().getAbsolutePath());
            }
        });
        panel.add(inputBrowseBtn, gbc);

        // Row 1: Operation
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        JLabel opLabel = new JLabel("Operation:");
        opLabel.setFont(LABEL_FONT);
        panel.add(opLabel, gbc);

        gbc.gridx = 1; gbc.gridwidth = 2; gbc.weightx = 1.0;
        operationCombo = new JComboBox<>(OPERATIONS);
        operationCombo.setSelectedIndex(0);
        operationCombo.addActionListener(e -> {
            cardLayout.show(cardPanel, OPERATIONS[operationCombo.getSelectedIndex()]
                .replaceAll("[^a-zA-Z]", "_"));
            updateOutputSuggestion();
        });
        panel.add(operationCombo, gbc);
        gbc.gridwidth = 1;

        // Row 2: Card panel with operation-specific parameters
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3; gbc.weightx = 1.0;
        cardLayout = new CardLayout();
        cardPanel = new JPanel(cardLayout);
        cardPanel.setBorder(BorderFactory.createTitledBorder("Parameters"));

        buildCards();
        panel.add(cardPanel, gbc);
        gbc.gridwidth = 1;

        // Row 3: Output path + Browse
        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.0;
        JLabel outLabel = new JLabel("Output:");
        outLabel.setFont(LABEL_FONT);
        panel.add(outLabel, gbc);

        gbc.gridx = 1; gbc.weightx = 1.0;
        outputPathField = new JTextField(25);
        outputPathField.setToolTipText("Output file path");
        String cachedOutput = cacheManager.read_from_cache("ffmpeg_output");
        if (cachedOutput != null) outputPathField.setText(cachedOutput);
        panel.add(outputPathField, gbc);

        gbc.gridx = 2; gbc.weightx = 0.0;
        JButton outBrowseBtn = new JButton("Browse");
        styleBtn(outBrowseBtn);
        outBrowseBtn.setPreferredSize(new Dimension(100, 30));
        outBrowseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(projectDir);
            fc.setSelectedFile(new File(outputPathField.getText().trim()));
            String cur = outputPathField.getText().trim();
            if (!cur.isEmpty()) { File cf = new File(cur); if (cf.getParentFile() != null && cf.getParentFile().exists()) fc.setCurrentDirectory(cf.getParentFile()); }
            if (fc.showSaveDialog(panel) == JFileChooser.APPROVE_OPTION) {
                outputPathField.setText(fc.getSelectedFile().getAbsolutePath());
                cacheManager.write_to_cache("ffmpeg_output", fc.getSelectedFile().getAbsolutePath());
            }
        });
        panel.add(outBrowseBtn, gbc);

        // Row 4: Run + Cancel + status
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3; gbc.weightx = 1.0;
        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        actionRow.setOpaque(false);
        statusLabel = new JLabel("Select operation and input file");
        statusLabel.setFont(CONSOLE_FONT);
        statusLabel.setForeground(Color.GRAY);
        actionRow.add(statusLabel, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btnRow.setOpaque(false);

        cancelBtn = new JButton("Cancel");
        styleBtn(cancelBtn);
        cancelBtn.setEnabled(false);
        cancelBtn.addActionListener(e -> cancelProcess());
        btnRow.add(cancelBtn);

        runBtn = new JButton("Run");
        runBtn.setBackground(new Color(0, 120, 200));
        runBtn.setForeground(Color.WHITE);
        runBtn.setFont(runBtn.getFont().deriveFont(Font.BOLD, 13f));
        runBtn.setPreferredSize(new Dimension(150, 32));
        runBtn.addActionListener(e -> runOperation());
        btnRow.add(runBtn);

        actionRow.add(btnRow, BorderLayout.EAST);
        panel.add(actionRow, gbc);
        gbc.gridwidth = 1;

        // Row 5: Progress bar
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3; gbc.weightx = 1.0;
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setValue(0);
        progressBar.setString("Ready");
        progressBar.setPreferredSize(new Dimension(200, 22));
        progressBar.setForeground(new Color(200, 60, 60));
        panel.add(progressBar, gbc);
        gbc.gridwidth = 1;

        // Row 6: Spacer
        gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 3;
        gbc.weighty = 1.0; gbc.fill = GridBagConstraints.BOTH;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        panel.add(spacer, gbc);

        return panel;
    }

    private static void buildCards() {
        // Card 0: Image + Audio to Video
        JPanel imgAudioCard = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 4, 2, 4); c.weightx = 1.0;

        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        imgAudioCard.add(new JLabel("Image file:"), c);
        c.gridx = 1; c.weightx = 1.0;
        imgField = new JTextField(20);
        imgField.setToolTipText("Image file (.png, .jpg, etc.)");
        imgField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ffmpeg_img", imgField.getText().trim());
            }
        });
        String cachedImg = cacheManager.read_from_cache("ffmpeg_img");
        if (cachedImg != null) imgField.setText(cachedImg);
        imgAudioCard.add(imgField, c);
        c.gridx = 2; c.weightx = 0.0;
        JButton imgBrowse = new JButton("Browse");
        styleBtn(imgBrowse);
        imgBrowse.setPreferredSize(new Dimension(90, 26));
        final String imgCard = "img";
        imgBrowse.addActionListener(e -> browseFile(imgField, imgCard));
        imgAudioCard.add(imgBrowse, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        imgAudioCard.add(new JLabel("Audio file:"), c);
        c.gridx = 1; c.weightx = 1.0;
        audioPathField = new JTextField(20);
        audioPathField.setToolTipText("Audio file (.mp3, .wav, etc.)");
        audioPathField.addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusLost(java.awt.event.FocusEvent e) {
                cacheManager.write_to_cache("ffmpeg_audio", audioPathField.getText().trim());
            }
        });
        String cachedAudio = cacheManager.read_from_cache("ffmpeg_audio");
        if (cachedAudio != null) audioPathField.setText(cachedAudio);
        imgAudioCard.add(audioPathField, c);
        c.gridx = 2; c.weightx = 0.0;
        JButton audioBrowse = new JButton("Browse");
        styleBtn(audioBrowse);
        audioBrowse.setPreferredSize(new Dimension(90, 26));
        audioBrowse.addActionListener(e -> browseFile(audioPathField, "audio"));
        imgAudioCard.add(audioBrowse, c);

        c.gridx = 0; c.gridy = 2; c.weightx = 0.0;
        imgAudioCard.add(new JLabel("Duration:"), c);
        c.gridx = 1; c.weightx = 0.3;
        imgDurationField = new JTextField("0");
        imgDurationField.setToolTipText("0 = match audio length, or set seconds (e.g. 30)");
        imgAudioCard.add(imgDurationField, c);
        c.gridx = 2; c.weightx = 0.7;
        imgResolutionCombo = new JComboBox<>(new String[]{
            "1920x1080", "1280x720", "854x480", "640x360", "Original"
        });
        imgResolutionCombo.setToolTipText("Output video resolution");
        imgAudioCard.add(imgResolutionCombo, c);
        cardPanel.add(imgAudioCard, "Image_Audio_to_Video");

        // Card 1: Convert Media
        JPanel convertCard = new JPanel(new GridBagLayout());
        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 4, 2, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        convertCard.add(new JLabel("Output format:"), c);
        c.gridx = 1; c.weightx = 0.5;
        convertFormatCombo = new JComboBox<>(new String[]{
            "mp4", "avi", "mkv", "mov", "wmv", "webm", "gif", "mp3", "wav", "flac", "ogg", "m4a"
        });
        convertFormatCombo.setToolTipText("Target container/codec format");
        convertCard.add(convertFormatCombo, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        convertCard.add(new JLabel("Quality:"), c);
        c.gridx = 1; c.weightx = 1.0;
        qualitySlider = new JSlider(0, 100, 80);
        qualitySlider.setMajorTickSpacing(25);
        qualitySlider.setPaintTicks(true);
        qualitySlider.setPaintLabels(true);
        qualityLabel = new JLabel("80%");
        qualitySlider.addChangeListener(e -> qualityLabel.setText(qualitySlider.getValue() + "%"));
        JPanel qualPanel = new JPanel(new BorderLayout(8, 0));
        qualPanel.setOpaque(false);
        qualPanel.add(qualitySlider, BorderLayout.CENTER);
        qualPanel.add(qualityLabel, BorderLayout.EAST);
        convertCard.add(qualPanel, c);
        cardPanel.add(convertCard, "Convert_Media");

        // Card 2: Extract Audio
        JPanel extractCard = new JPanel(new GridBagLayout());
        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 4, 2, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        extractCard.add(new JLabel("Audio format:"), c);
        c.gridx = 1; c.weightx = 0.5;
        audioFormatCombo = new JComboBox<>(new String[]{"mp3", "wav", "flac", "ogg", "m4a", "opus"});
        extractCard.add(audioFormatCombo, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        extractCard.add(new JLabel("Bitrate:"), c);
        c.gridx = 1; c.weightx = 0.5;
        audioBitrateCombo = new JComboBox<>(new String[]{"128k", "192k", "256k", "320k", "Lossless"});
        audioBitrateCombo.setSelectedIndex(2);
        extractCard.add(audioBitrateCombo, c);
        cardPanel.add(extractCard, "Extract_Audio");

        // Card 3: Compress Video
        JPanel compressCard = new JPanel(new GridBagLayout());
        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 4, 2, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        compressCard.add(new JLabel("CRF (0-51):"), c);
        c.gridx = 1; c.weightx = 1.0;
        crfSlider = new JSlider(0, 51, 23);
        crfSlider.setMajorTickSpacing(10);
        crfSlider.setMinorTickSpacing(5);
        crfSlider.setPaintTicks(true);
        crfSlider.setPaintLabels(true);
        crfLabel = new JLabel("23 (default)");
        crfSlider.addChangeListener(e -> {
            int v = crfSlider.getValue();
            String note = v <= 17 ? " (high quality)" : v <= 28 ? " (default)" : " (small file)";
            crfLabel.setText(v + note);
        });
        JPanel crfPanel = new JPanel(new BorderLayout(8, 0));
        crfPanel.setOpaque(false);
        crfPanel.add(crfSlider, BorderLayout.CENTER);
        crfPanel.add(crfLabel, BorderLayout.EAST);
        compressCard.add(crfPanel, c);
        cardPanel.add(compressCard, "Compress_Video");

        // Card 4: Trim Video
        JPanel trimCard = new JPanel(new GridBagLayout());
        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 4, 2, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        trimCard.add(new JLabel("Start time:"), c);
        c.gridx = 1; c.weightx = 0.5;
        trimStartField = new JTextField("00:00");
        trimStartField.setToolTipText("Start time in seconds or HH:MM:SS");
        trimCard.add(trimStartField, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        trimCard.add(new JLabel("Duration:"), c);
        c.gridx = 1; c.weightx = 0.5;
        trimDurationField = new JTextField("10");
        trimDurationField.setToolTipText("Duration in seconds or HH:MM:SS");
        trimCard.add(trimDurationField, c);
        cardPanel.add(trimCard, "Trim_Video");

        // Card 5: Create GIF
        JPanel gifCard = new JPanel(new GridBagLayout());
        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL; c.insets = new Insets(2, 4, 2, 4); c.weightx = 1.0;
        c.gridx = 0; c.gridy = 0; c.weightx = 0.0;
        gifCard.add(new JLabel("Start time:"), c);
        c.gridx = 1; c.weightx = 0.5;
        gifStartField = new JTextField("00:00");
        gifCard.add(gifStartField, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0.0;
        gifCard.add(new JLabel("Duration:"), c);
        c.gridx = 1; c.weightx = 0.5;
        gifDurationField = new JTextField("5");
        gifCard.add(gifDurationField, c);

        c.gridx = 0; c.gridy = 2; c.weightx = 0.0;
        gifCard.add(new JLabel("FPS:"), c);
        c.gridx = 1; c.weightx = 0.3;
        gifFpsField = new JTextField("10");
        gifCard.add(gifFpsField, c);

        c.gridx = 0; c.gridy = 3; c.weightx = 0.0;
        gifCard.add(new JLabel("Width (px):"), c);
        c.gridx = 1; c.weightx = 0.3;
        gifWidthField = new JTextField("480");
        gifCard.add(gifWidthField, c);
        cardPanel.add(gifCard, "Create_GIF");

        cardLayout.show(cardPanel, "Image_Audio_to_Video");
    }

    private static void browseFile(JTextField field, String cacheKey) {
        JFileChooser fc = new JFileChooser(new File(local_storage.get_default_path()));
        String cur = field.getText().trim();
        if (!cur.isEmpty()) { File cf = new File(cur); if (cf.exists()) fc.setCurrentDirectory(cf.isFile() ? cf.getParentFile() : cf); }
        if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            field.setText(fc.getSelectedFile().getAbsolutePath());
            cacheManager.write_to_cache("ffmpeg_" + cacheKey, fc.getSelectedFile().getAbsolutePath());
        }
    }

    private static void updateOutputSuggestion() {
        String input = inputPathField.getText().trim();
        if (input.isEmpty()) return;
        String base = input.replaceFirst("\\.[^.]+$", "");
        String op = (String) operationCombo.getSelectedItem();
        if (op == null) return;
        switch (op) {
            case "Image + Audio to Video":
                outputPathField.setText(base + "_slideshow.mp4");
                break;
            case "Convert Media":
                String fmt = (String) convertFormatCombo.getSelectedItem();
                outputPathField.setText(base + "." + fmt);
                break;
            case "Extract Audio":
                String af = (String) audioFormatCombo.getSelectedItem();
                outputPathField.setText(base + "." + af);
                break;
            case "Compress Video":
                outputPathField.setText(base + "_compressed.mp4");
                break;
            case "Trim Video":
                outputPathField.setText(base + "_trimmed.mp4");
                break;
            case "Create GIF":
                outputPathField.setText(base + ".gif");
                break;
        }
    }

    private static void runOperation() {
        String tool = resolveToolPath();
        if (tool == null) {
            JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "ffmpeg not found in Resources/ or PATH.");
            return;
        }

        String input = inputPathField.getText().trim();
        if (input.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Select an input file."); return; }

        String op = (String) operationCombo.getSelectedItem();
        String output = outputPathField.getText().trim();
        if (output.isEmpty()) { JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Specify an output path."); return; }

        runBtn.setEnabled(false);
        cancelBtn.setEnabled(true);
        cancelled.set(false);

        appendToLog("\n=== FFmpeg: " + op + " ===");
        appendToLog("Input: " + input);

        new Thread(() -> {
            long start = System.currentTimeMillis();
            try {
                List<String> cmd = new ArrayList<>();
                cmd.add(tool);

                switch (op) {
                    case "Image + Audio to Video": {
                        String img = imgField.getText().trim();
                        String audio = audioPathField.getText().trim();
                        if (img.isEmpty() || audio.isEmpty()) {
                            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(spawner.main_frame.mainFrameInstance, "Select both image and audio files."));
                            return;
                        }
                        String dur = imgDurationField.getText().trim();
                        String res = (String) imgResolutionCombo.getSelectedItem();
                        cmd.add("-loop"); cmd.add("1");
                        cmd.add("-i"); cmd.add(img);
                        cmd.add("-i"); cmd.add(audio);
                        if (!"0".equals(dur) && !dur.isEmpty()) {
                            cmd.add("-t"); cmd.add(dur);
                        }
                        if (!"Original".equals(res)) {
                            cmd.add("-vf"); cmd.add("scale=" + res.replace("x", ":"));
                        }
                        cmd.add("-c:v"); cmd.add("libx264");
                        cmd.add("-c:a"); cmd.add("aac");
                        cmd.add("-shortest");
                        cmd.add("-pix_fmt"); cmd.add("yuv420p");
                        cmd.add(output);
                        break;
                    }
                    case "Convert Media": {
                        cmd.add("-i"); cmd.add(input);
                        String fmt = (String) convertFormatCombo.getSelectedItem();
                        int q = qualitySlider.getValue();
                        if (isAudioFormat(fmt)) {
                            cmd.add("-q:a"); cmd.add(String.valueOf((100 - q) / 10));
                        } else {
                            cmd.add("-c:v"); cmd.add("libx264");
                            cmd.add("-crf"); cmd.add(String.valueOf(51 - (q * 51 / 100)));
                        }
                        cmd.add(output);
                        break;
                    }
                    case "Extract Audio": {
                        cmd.add("-i"); cmd.add(input);
                        cmd.add("-vn");
                        String af = (String) audioFormatCombo.getSelectedItem();
                        String br = (String) audioBitrateCombo.getSelectedItem();
                        if (!"Lossless".equals(br)) {
                            cmd.add("-b:a"); cmd.add(br);
                        }
                        cmd.add("-c:a"); cmd.add(mapAudioCodec(af));
                        cmd.add(output);
                        break;
                    }
                    case "Compress Video": {
                        cmd.add("-i"); cmd.add(input);
                        int crf = crfSlider.getValue();
                        cmd.add("-c:v"); cmd.add("libx264");
                        cmd.add("-crf"); cmd.add(String.valueOf(crf));
                        cmd.add("-c:a"); cmd.add("aac");
                        cmd.add("-b:a"); cmd.add("128k");
                        cmd.add(output);
                        break;
                    }
                    case "Trim Video": {
                        cmd.add("-i"); cmd.add(input);
                        cmd.add("-ss"); cmd.add(trimStartField.getText().trim());
                        cmd.add("-t"); cmd.add(trimDurationField.getText().trim());
                        cmd.add("-c"); cmd.add("copy");
                        cmd.add(output);
                        break;
                    }
                    case "Create GIF": {
                        cmd.add("-i"); cmd.add(input);
                        cmd.add("-ss"); cmd.add(gifStartField.getText().trim());
                        cmd.add("-t"); cmd.add(gifDurationField.getText().trim());
                        cmd.add("-vf");
                        String fps = gifFpsField.getText().trim();
                        String w = gifWidthField.getText().trim();
                        String filter = "fps=" + (fps.isEmpty() ? "10" : fps);
                        if (!w.isEmpty()) filter += ",scale=" + w + ":-1:flags=lanczos";
                        cmd.add(filter);
                        cmd.add(output);
                        break;
                    }
                }

                appendToLog("Command: " + String.join(" ", cmd));

                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(true);
                Process proc = pb.start();
                currentProcess = proc;
                task_registry.register("ffmpeg", proc, cmd);

                Thread outputReader = new Thread(() -> {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                        String line;
                        Pattern timePattern = Pattern.compile("time=(\\d+:\\d+:\\d+\\.\\d+)");
                        Pattern durationPattern = Pattern.compile("Duration: (\\d+:\\d+:\\d+\\.\\d+)");
                        String duration = null;
                        while ((line = br.readLine()) != null) {
                            if (cancelled.get()) break;
                            String fl = line;
                            if (fl.startsWith("  ")) fl = fl.trim();
                            Matcher dm = durationPattern.matcher(fl);
                            if (dm.find()) duration = dm.group(1);
                            final String finalFl = fl;
                            final String finalDuration = duration;
                            SwingUtilities.invokeLater(() -> {
                                if (!finalFl.isEmpty()) appendToLog("[ffmpeg] " + finalFl);
                                if (finalDuration != null) {
                                    Matcher tm = timePattern.matcher(finalFl);
                                    if (tm.find()) {
                                        double pct = parseTimeToSec(tm.group(1)) / parseTimeToSec(finalDuration) * 100;
                                        progressBar.setValue((int) pct);
                                        progressBar.setString(String.format("%.1f%%", pct));
                                    }
                                }
                            });
                        }
                    } catch (IOException ignored) {}
                });
                outputReader.start();

                int exit = proc.waitFor();
                outputReader.join();

                double elapsed = (System.currentTimeMillis() - start) / 1000.0;

                if (cancelled.get()) {
                    appendToLog("[CANCELLED] Operation aborted.", "warning");
                    statusLabel.setText("Cancelled");
                    progressBar.setString("Cancelled");
                } else if (exit == 0) {
                    appendToLog("[OK] Completed in " + String.format("%.1fs", elapsed), "result");
                    statusLabel.setText("Complete");
                    progressBar.setValue(100);
                    progressBar.setString("Complete!");
                    SwingUtilities.invokeLater(() -> {
                        String[] opts = {"Open Folder", "Close"};
                        int choice = JOptionPane.showOptionDialog(spawner.main_frame.mainFrameInstance,
                            "FFmpeg completed successfully!\n" + output,
                            "Complete", JOptionPane.YES_NO_OPTION,
                            JOptionPane.INFORMATION_MESSAGE, null, opts, opts[1]);
                        if (choice == 0) {
                            try { Desktop.getDesktop().open(new File(output).getParentFile()); } catch (Exception ignored) {}
                        }
                    });
                } else {
                    appendToLog("[FAIL] ffmpeg exited with code " + exit, "error");
                    statusLabel.setText("Failed (exit " + exit + ")");
                    progressBar.setString("Failed");
                }

            } catch (Exception ex) {
                appendToLog("[FATAL] " + ex.getMessage(), "error");
                statusLabel.setText("Error");
                progressBar.setString("Error");
            } finally {
                currentProcess = null;
                SwingUtilities.invokeLater(() -> {
                    runBtn.setEnabled(true);
                    cancelBtn.setEnabled(false);
                });
            }
        }).start();
    }

    private static void cancelProcess() {
        cancelled.set(true);
        if (currentProcess != null) {
            currentProcess.destroyForcibly();
            currentProcess = null;
        }
        statusLabel.setText("Cancelled");
        progressBar.setString("Cancelled");
    }

    private static boolean isAudioFormat(String fmt) {
        return fmt.equals("mp3") || fmt.equals("wav") || fmt.equals("flac") || fmt.equals("ogg") || fmt.equals("m4a");
    }

    private static String mapAudioCodec(String fmt) {
        switch (fmt) {
            case "mp3": return "libmp3lame";
            case "wav": return "pcm_s16le";
            case "flac": return "flac";
            case "ogg": return "libvorbis";
            case "m4a": return "aac";
            case "opus": return "libopus";
            default: return "copy";
        }
    }

    private static double parseTimeToSec(String t) {
        String[] parts = t.split(":");
        if (parts.length == 3) {
            return Integer.parseInt(parts[0]) * 3600 + Integer.parseInt(parts[1]) * 60 + Double.parseDouble(parts[2]);
        }
        return Double.parseDouble(t);
    }
}
