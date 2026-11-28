package genesys.anvil_logic.modules.media.audio_mastering;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.harness.harness_api_client;
import genesys.anvil_logic.modules.harness.harness_provider_config;
import genesys.anvil_logic.modules.harness.harness_provider_store;
import genesys.memory.local_storage;
import spawner.main_frame;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

import static spawner.main_frame.appendToLog;

/**
 * Audio Mastering Studio: multitrack stem mixing + mastering chain + AI suggestions.
 * Render path is FFmpeg when available, pure-Java DSP fallback for WAV otherwise.
 */
public class audio_mastering_panel {

    private static final String CACHE_STEMS = "audio_master_stems";
    private static final String CACHE_OUTDIR = "audio_master_outdir";

    private static final String MASTERING_GUIDE =
            "You are a professional mastering engineer. The user gives you measured mix statistics "
                    + "(peak/RMS/crest/DC/clipping/stereo) plus a genre. Reply with two parts:\n"
                    + "1) A SETTINGS block of exactly these KEY=VALUE lines (numbers only, dB where noted):\n"
                    + "INPUT_GAIN, HP (Hz, 0=off), LOW, MID, HIGH (EQ dB), THR (compressor threshold dB), "
                    + "RATIO, CEIL (limiter ceiling dB, negative), LUFS (target, negative).\n"
                    + "2) A short human explanation of why. Keep true peak under -1 dBFS. "
                    + "Clipped mixes need negative input gain first. Low crest (<6dB) means go easy on limiting.";

    private static final class StemRow {
        final File file;
        double gainDb;
        double pan;
        StemRow(File file) { this.file = file; }
        @Override public String toString() {
            String p = pan == 0 ? "C" : (pan < 0 ? "L" + (int) Math.round(-pan * 10) : "R" + (int) Math.round(pan * 10));
            return file.getName() + String.format("  [%+.1fdB %s]", gainDb, p);
        }
    }

    private static DefaultListModel<StemRow> stemModel;
    private static JList<StemRow> stemList;
    private static JSlider stemGainSlider;
    private static JSlider stemPanSlider;
    private static JSlider gainSlider;
    private static JSlider hpSlider;
    private static JSlider lowSlider;
    private static JSlider midSlider;
    private static JSlider highSlider;
    private static JSlider thrSlider;
    private static JSlider ratioSlider;
    private static JSlider ceilSlider;
    private static JSlider lufsSlider;
    private static JComboBox<String> formatCombo;
    private static JComboBox<String> presetCombo;
    private static JTextField genreField;
    private static JTextArea reportArea;
    private static JLabel statusLabel;
    private static JLabel engineLabel;
    private static JButton renderBtn;
    private static JButton cancelBtn;
    private static JButton aiBtn;

    private static volatile boolean busy;
    private static volatile File lastMaster;
    private static volatile Clip previewClip;
    private static volatile String ffmpegBin;
    private static volatile boolean ffmpegChecked;

    private static final Map<String, audio_mastering_engine.MasterSettings> PRESETS = new LinkedHashMap<>();

    static {
        audio_mastering_engine.MasterSettings t = new audio_mastering_engine.MasterSettings();
        PRESETS.put("Transparent", t);
        audio_mastering_engine.MasterSettings h = new audio_mastering_engine.MasterSettings();
        h.lowDb = 2.5;
        h.compThrDb = -14;
        h.compRatio = 4;
        PRESETS.put("Warm Hip-Hop", h);
        audio_mastering_engine.MasterSettings p = new audio_mastering_engine.MasterSettings();
        p.highDb = 1.5;
        p.midDb = 0.5;
        p.compThrDb = -16;
        p.compRatio = 3;
        PRESETS.put("Bright Pop", p);
        audio_mastering_engine.MasterSettings e = new audio_mastering_engine.MasterSettings();
        e.lowDb = 3;
        e.highDb = 2;
        e.compThrDb = -12;
        e.compRatio = 5;
        e.targetLufs = -12;
        PRESETS.put("Heavy EDM", e);
        audio_mastering_engine.MasterSettings v = new audio_mastering_engine.MasterSettings();
        v.hpHz = 80;
        v.lowDb = -1;
        v.midDb = 1.5;
        v.compThrDb = -16;
        v.compRatio = 3;
        v.targetLufs = -16;
        PRESETS.put("Podcast Voice", v);
    }

    public static JPanel build_panel() {
        ffmpegBin = null;
        ffmpegChecked = false;

        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        root.add(sectionCard("1) Stems - one file works, several get mixed", buildStemsSection()));
        root.add(Box.createVerticalStrut(10));
        root.add(sectionCard("2) Master chain", buildChainSection()));
        root.add(Box.createVerticalStrut(10));
        root.add(sectionCard("3) Analyze + AI", buildAiSection()));
        root.add(Box.createVerticalStrut(10));
        root.add(sectionCard("Waveform", buildWaveSection()));
        root.add(Box.createVerticalStrut(10));
        root.add(buildActionBar());

        statusLabel = new JLabel("Ready. Add audio stems to begin.");
        statusLabel.setFont(new Font("Consolas", Font.PLAIN, 11));
        statusLabel.setForeground(spawner.app_theme.muted());
        statusLabel.setBorder(BorderFactory.createEmptyBorder(6, 4, 0, 4));
        root.add(statusLabel);

        engineLabel = new JLabel("Engine: probing...");
        engineLabel.setFont(new Font("Consolas", Font.PLAIN, 11));
        engineLabel.setForeground(spawner.app_theme.muted());
        engineLabel.setBorder(BorderFactory.createEmptyBorder(2, 4, 0, 4));
        root.add(engineLabel);

        restoreStems();
        new Thread(() -> {
            String ff = audio_mastering_engine.resolveFfmpeg();
            ffmpegBin = ff;
            ffmpegChecked = true;
            boolean loud = ff != null && audio_mastering_engine.hasLoudnorm(ff);
            SwingUtilities.invokeLater(() -> {
                if (ff == null) {
                    engineLabel.setText("Engine: FFmpeg NOT found - WAV-only Java fallback mode. Drop ffmpeg.exe into Resources/media_tools/ffmpeg for MP3 + loudness targeting.");
                    engineLabel.setForeground(spawner.app_theme.warn());
                } else {
                    engineLabel.setText("Engine: FFmpeg OK (" + new File(ff).getName() + ")" + (loud ? " + loudnorm" : " (no loudnorm - limiter mode)"));
                    engineLabel.setForeground(spawner.app_theme.good());
                }
            });
        }, "audio-master-probe").start();

        return root;
    }

    // ---------- sections ----------

    private static JPanel sectionCard(String title, JPanel inner) {
        JPanel card = new JPanel(new BorderLayout());
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(title));
        card.add(inner, BorderLayout.CENTER);
        return card;
    }

    private static JPanel buildStemsSection() {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setOpaque(false);
        stemModel = new DefaultListModel<>();
        stemList = new JList<>(stemModel);
        stemList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        stemList.setFont(new Font("Consolas", Font.PLAIN, 12));
        stemList.setVisibleRowCount(4);
        JScrollPane sp = new JScrollPane(stemList);
        sp.setPreferredSize(new Dimension(300, 90));
        p.add(sp, BorderLayout.CENTER);

        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setOpaque(false);
        JButton add = ghostBtn("Add...");
        add.addActionListener(e -> addStems());
        JButton rm = ghostBtn("Remove");
        rm.addActionListener(e -> {
            StemRow sel = stemList.getSelectedValue();
            if (sel != null) {
                stemModel.removeElement(sel);
                persistStems();
            }
        });
        JButton clear = ghostBtn("Clear");
        clear.addActionListener(e -> {
            stemModel.clear();
            persistStems();
        });
        side.add(add);
        side.add(Box.createVerticalStrut(6));
        side.add(rm);
        side.add(Box.createVerticalStrut(6));
        side.add(clear);
        p.add(side, BorderLayout.EAST);

        JPanel mix = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        mix.setOpaque(false);
        stemGainSlider = slider(-120, 120, 0, 120);
        stemPanSlider = slider(-10, 10, 0, 20);
        stemGainSlider.addChangeListener(e -> updateSelectedStem());
        stemPanSlider.addChangeListener(e -> updateSelectedStem());
        stemList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            StemRow sel = stemList.getSelectedValue();
            if (sel != null) {
                stemGainSlider.setValue((int) Math.round(sel.gainDb * 10));
                stemPanSlider.setValue((int) Math.round(sel.pan * 10));
            }
        });
        mix.add(new JLabel("Stem gain:"));
        mix.add(stemGainSlider);
        mix.add(new JLabel("Pan L/R:"));
        mix.add(stemPanSlider);
        p.add(mix, BorderLayout.SOUTH);
        return p;
    }

    private static JPanel buildChainSection() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        gainSlider = slider(-120, 120, 0, 120);
        hpSlider = slider(0, 200, 0, 200);
        lowSlider = slider(-120, 120, 0, 120);
        midSlider = slider(-120, 120, 0, 120);
        highSlider = slider(-120, 120, 0, 120);
        thrSlider = slider(-400, 0, -180, 120);
        ratioSlider = slider(10, 200, 30, 120);
        ceilSlider = slider(-30, 0, -10, 120);
        lufsSlider = slider(-230, -80, -140, 120);
        p.add(sliderRow("Input gain (dB):", gainSlider, v -> String.format("%+.1f", v / 10.0)));
        p.add(sliderRow("Highpass (Hz, 0=off):", hpSlider, v -> String.valueOf(v)));
        p.add(sliderRow("Low EQ (dB @250Hz):", lowSlider, v -> String.format("%+.1f", v / 10.0)));
        p.add(sliderRow("Mid EQ (dB @2.5kHz):", midSlider, v -> String.format("%+.1f", v / 10.0)));
        p.add(sliderRow("High EQ (dB @8kHz):", highSlider, v -> String.format("%+.1f", v / 10.0)));
        p.add(sliderRow("Comp threshold (dB):", thrSlider, v -> String.format("%+.1f", v / 10.0)));
        p.add(sliderRow("Comp ratio:", ratioSlider, v -> String.format("%.1f:1", v / 10.0)));
        p.add(sliderRow("Limiter ceiling (dB):", ceilSlider, v -> String.format("%+.1f", v / 10.0)));
        p.add(sliderRow("Target LUFS:", lufsSlider, v -> String.format("%+.1f", v / 10.0)));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        row.setOpaque(false);
        presetCombo = new JComboBox<>(PRESETS.keySet().toArray(new String[0]));
        presetCombo.addActionListener(e -> applyPreset((String) presetCombo.getSelectedItem()));
        formatCombo = new JComboBox<>(new String[]{"wav", "mp3"});
        row.add(new JLabel("Preset:"));
        row.add(presetCombo);
        row.add(new JLabel("Output:"));
        row.add(formatCombo);
        p.add(row);
        return p;
    }

    private static JPanel buildAiSection() {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setOpaque(false);
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        top.setOpaque(false);
        genreField = new JTextField(18);
        genreField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Genre / vibe (e.g. lo-fi hip-hop)");
        top.add(new JLabel("Genre:"));
        top.add(genreField);
        JButton analyzeBtn = ghostBtn("Analyze mix");
        analyzeBtn.addActionListener(e -> analyzeMix());
        aiBtn = ghostBtn("AI Suggest settings");
        aiBtn.addActionListener(e -> aiSuggest());
        top.add(analyzeBtn);
        top.add(aiBtn);
        p.add(top, BorderLayout.NORTH);
        reportArea = new JTextArea(8, 60);
        reportArea.setEditable(false);
        reportArea.setFont(new Font("Consolas", Font.PLAIN, 11));
        JScrollPane sp = new JScrollPane(reportArea);
        sp.setPreferredSize(new Dimension(400, 140));
        p.add(sp, BorderLayout.CENTER);
        return p;
    }

    private static JPanel buildWaveSection() {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        p.setOpaque(false);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        tools.setOpaque(false);
        JButton zin = ghostBtn("Zoom +");
        zin.setToolTipText("Zoom all three views (mouse wheel works too)");
        zin.addActionListener(e -> waveZoomBy(2.0, 0.5));
        JButton zout = ghostBtn("Zoom -");
        zout.setToolTipText("Zoom out");
        zout.addActionListener(e -> waveZoomBy(0.5, 0.5));
        JButton fit = ghostBtn("Fit");
        fit.setToolTipText("Fit whole file (drag to pan when zoomed)");
        fit.addActionListener(e -> waveFit());
        waveRangeLabel = new JLabel("No audio loaded");
        waveRangeLabel.setFont(new Font("Consolas", Font.PLAIN, 11));
        waveRangeLabel.setForeground(spawner.app_theme.muted());
        tools.add(zin);
        tools.add(zout);
        tools.add(fit);
        tools.add(waveRangeLabel);
        p.add(tools, BorderLayout.NORTH);

        JPanel stack = new JPanel();
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setOpaque(false);
        waveSourcePanel = new WaveformPanel("Source - Analyze to load");
        waveMasterPanel = new WaveformPanel("Master - Render to load");
        waveDiffPanel = new WaveformPanel("Difference - Render to compare");
        waveSourcePanel.seekHandler = frac -> seekSource(frac);
        waveMasterPanel.seekHandler = frac -> seekMaster(frac);
        stack.add(waveRow("Original", waveSourcePanel, () -> previewSource()));
        stack.add(Box.createVerticalStrut(6));
        stack.add(waveRow("Mastered", waveMasterPanel, () -> previewMaster()));
        stack.add(Box.createVerticalStrut(6));
        stack.add(waveRow("Differences", waveDiffPanel, null));
        waveDiffStats = new JLabel("");
        waveDiffStats.setFont(new Font("Consolas", Font.PLAIN, 11));
        waveDiffStats.setForeground(spawner.app_theme.warn());
        waveDiffStats.setBorder(BorderFactory.createEmptyBorder(2, 4, 0, 4));
        stack.add(waveDiffStats);
        p.add(stack, BorderLayout.CENTER);
        return p;
    }

    private static JPanel waveRow(String title, WaveformPanel panel, Runnable onPlay) {
        JPanel row = new JPanel(new BorderLayout(0, 2));
        row.setOpaque(false);
        JPanel h = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        h.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(new Font("Segoe UI", Font.BOLD, 12));
        t.setForeground(spawner.app_theme.text());
        h.add(t);
        if (onPlay != null) {
            JButton play = ghostBtn("Play");
            play.setToolTipText("Quick-listen: " + title.toLowerCase());
            play.addActionListener(e -> onPlay.run());
            JButton stop = ghostBtn("Stop");
            stop.addActionListener(e -> stopPreview());
            h.add(play);
            h.add(stop);
        }
        row.add(h, BorderLayout.NORTH);
        panel.setPreferredSize(new Dimension(400, 84));
        row.add(panel, BorderLayout.CENTER);
        return row;
    }

    private static JPanel buildActionBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        bar.setOpaque(false);
        renderBtn = new JButton("Render master");
        renderBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; background: #7367F0; foreground: #ffffff; font: bold 13; focusWidth: 0;");
        renderBtn.addActionListener(e -> renderMaster());
        cancelBtn = ghostBtn("Cancel");
        cancelBtn.setEnabled(false);
        cancelBtn.addActionListener(e -> {
            audio_mastering_engine.cancel();
            setStatus("Cancelling...");
        });
        JButton playSrc = ghostBtn("Preview source");
        playSrc.addActionListener(e -> previewSource());
        JButton playMst = ghostBtn("Preview master");
        playMst.addActionListener(e -> previewMaster());
        JButton stop = ghostBtn("Stop");
        stop.addActionListener(e -> stopPreview());
        JButton openOut = ghostBtn("Open output folder");
        openOut.addActionListener(e -> openOutputFolder());
        bar.add(renderBtn);
        bar.add(cancelBtn);
        bar.add(playSrc);
        bar.add(playMst);
        bar.add(stop);
        bar.add(openOut);
        return bar;
    }

    // ---------- helpers ----------

    private interface Fmt {
        String f(int v);
    }

    private static JSlider slider(int min, int max, int val, int width) {
        JSlider s = new JSlider(min, max, val);
        s.setPreferredSize(new Dimension(width, 40));
        s.setOpaque(false);
        return s;
    }

    private static JPanel sliderRow(String label, JSlider s, Fmt fmt) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        row.setOpaque(false);
        JLabel name = new JLabel(label);
        name.setPreferredSize(new Dimension(150, 24));
        JLabel val = new JLabel(fmt.f(s.getValue()));
        val.setPreferredSize(new Dimension(70, 24));
        val.setFont(new Font("Consolas", Font.PLAIN, 11));
        s.addChangeListener(e -> val.setText(fmt.f(s.getValue())));
        row.add(name);
        row.add(s);
        row.add(val);
        return row;
    }

    private static JButton ghostBtn(String text) {
        JButton b = new JButton(text);
        b.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        return b;
    }

    private static void setStatus(String s) {
        appendToLog("[master] " + s + "\n", "info");
        if (statusLabel != null) {
            final String fs = s;
            SwingUtilities.invokeLater(() -> statusLabel.setText(fs));
        }
    }

    private static void setBusy(boolean b) {
        busy = b;
        SwingUtilities.invokeLater(() -> {
            renderBtn.setEnabled(!b);
            cancelBtn.setEnabled(b);
            aiBtn.setEnabled(!b);
        });
    }

    private static File workDir() {
        File d = new File(local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Mastered" + File.separator + "tmp");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File outDir() {
        String cached = null;
        try { cached = main_frame.cacheManager.read_from_cache(CACHE_OUTDIR); } catch (Exception ignored) {}
        File d = (cached != null && !cached.isEmpty()) ? new File(cached)
                : new File(local_storage.get_default_path() + "ApkBox_Environment" + File.separator + "Mastered");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static void persistStems() {
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < stemModel.size(); i++) {
                if (sb.length() > 0) sb.append('|');
                StemRow r = stemModel.get(i);
                sb.append(r.file.getAbsolutePath()).append(';').append(r.gainDb).append(';').append(r.pan);
            }
            main_frame.cacheManager.write_to_cache(CACHE_STEMS, sb.toString());
        } catch (Exception ignored) {
        }
    }

    private static void restoreStems() {
        try {
            String saved = main_frame.cacheManager.read_from_cache(CACHE_STEMS);
            if (saved == null || saved.isEmpty()) return;
            for (String part : saved.split("\\|")) {
                String[] f = part.split(";", -1);
                if (f.length == 0 || f[0].isEmpty()) continue;
                File file = new File(f[0]);
                if (!file.isFile()) continue;
                StemRow r = new StemRow(file);
                if (f.length > 1) try { r.gainDb = Double.parseDouble(f[1]); } catch (Exception ignored) {}
                if (f.length > 2) try { r.pan = Double.parseDouble(f[2]); } catch (Exception ignored) {}
                stemModel.addElement(r);
            }
            if (stemModel.size() > 0) stemList.setSelectedIndex(0);
        } catch (Exception ignored) {
        }
    }

    private static void addStems() {
        String last = null;
        if (stemModel.size() > 0) last = stemModel.get(stemModel.size() - 1).file.getAbsolutePath();
        if (last == null) last = main_frame.cacheManager.read_from_cache("audio_stems_last_dir");
        JFileChooser fc = local_storage.chooser(last, JFileChooser.FILES_ONLY, "Add audio stems");
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter("Audio (wav, mp3, m4a, flac, ogg)", "wav", "mp3", "m4a", "flac", "ogg"));
        if (fc.showOpenDialog(stemList) == JFileChooser.APPROVE_OPTION) {
            for (File f : fc.getSelectedFiles()) stemModel.addElement(new StemRow(f));
            if (fc.getSelectedFiles().length > 0) {
                main_frame.cacheManager.write_to_cache("audio_stems_last_dir",
                        fc.getSelectedFiles()[0].getAbsolutePath());
            }
            persistStems();
            setStatus(stemModel.size() + " stem(s) loaded.");
        }
    }

    private static void updateSelectedStem() {
        StemRow sel = stemList == null ? null : stemList.getSelectedValue();
        if (sel == null) return;
        sel.gainDb = stemGainSlider.getValue() / 10.0;
        sel.pan = stemPanSlider.getValue() / 10.0;
        stemList.repaint();
        persistStems();
    }

    private static List<audio_mastering_engine.Stem> collectStems() {
        List<audio_mastering_engine.Stem> out = new ArrayList<>();
        for (int i = 0; i < stemModel.size(); i++) {
            StemRow r = stemModel.get(i);
            if (r.file.isFile()) out.add(new audio_mastering_engine.Stem(r.file, r.gainDb, r.pan));
        }
        return out;
    }

    private static audio_mastering_engine.MasterSettings readSettings() {
        audio_mastering_engine.MasterSettings s = new audio_mastering_engine.MasterSettings();
        s.inputGainDb = gainSlider.getValue() / 10.0;
        s.hpHz = hpSlider.getValue();
        s.lowDb = lowSlider.getValue() / 10.0;
        s.midDb = midSlider.getValue() / 10.0;
        s.highDb = highSlider.getValue() / 10.0;
        s.compThrDb = thrSlider.getValue() / 10.0;
        s.compRatio = ratioSlider.getValue() / 10.0;
        s.ceilDb = ceilSlider.getValue() / 10.0;
        s.targetLufs = lufsSlider.getValue() / 10.0;
        return s;
    }

    private static void applySettings(audio_mastering_engine.MasterSettings s) {
        gainSlider.setValue(clampInt((int) Math.round(s.inputGainDb * 10), -120, 120));
        hpSlider.setValue(clampInt((int) Math.round(s.hpHz), 0, 200));
        lowSlider.setValue(clampInt((int) Math.round(s.lowDb * 10), -120, 120));
        midSlider.setValue(clampInt((int) Math.round(s.midDb * 10), -120, 120));
        highSlider.setValue(clampInt((int) Math.round(s.highDb * 10), -120, 120));
        thrSlider.setValue(clampInt((int) Math.round(s.compThrDb * 10), -400, 0));
        ratioSlider.setValue(clampInt((int) Math.round(s.compRatio * 10), 10, 200));
        ceilSlider.setValue(clampInt((int) Math.round(s.ceilDb * 10), -30, 0));
        lufsSlider.setValue(clampInt((int) Math.round(s.targetLufs * 10), -230, -80));
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void applyPreset(String name) {
        audio_mastering_engine.MasterSettings p = PRESETS.get(name);
        if (p != null) {
            applySettings(p);
            setStatus("Preset applied: " + name);
        }
    }

    // ---------- analyze ----------

    private static void analyzeMix() {
        List<audio_mastering_engine.Stem> stems = collectStems();
        if (stems.isEmpty()) {
            setStatus("Add at least one stem first.");
            return;
        }
        setBusy(true);
        setStatus("Analyzing " + stems.size() + " stem(s)...");
        new Thread(() -> {
            try {
                StringBuilder sb = new StringBuilder();
                audio_analysis.Samples first = null;
                for (audio_mastering_engine.Stem st : stems) {
                    audio_analysis.Samples sm = audio_mastering_engine.loadForAnalysis(ffmpegBin, st.file, workDir());
                    if (sm == null) {
                        sb.append("Could not read ").append(st.file.getName()).append(" (need FFmpeg for compressed formats).\n\n");
                        continue;
                    }
                    if (first == null) first = sm;
                    sb.append(audio_analysis.report(audio_analysis.analyze(sm, st.file.getName())));
                    sb.append(String.format("Stem mix: %+.1fdB  pan %+.1f\n\n", st.gainDb, st.pan));
                }
                if (ffmpegBin != null && first != null && stems.size() == 1) {
                    try {
                        File wav = audio_mastering_engine.decodeToWav(ffmpegBin, stems.get(0).file, workDir());
                        double[] m = audio_mastering_engine.measureAstats(ffmpegBin, wav);
                        if (m != null) sb.append(String.format("FFmpeg astats cross-check: peak %.1f dBFS, RMS %.1f dB.\n", m[0], m[1]));
                    } catch (Exception ignored) {
                    }
                }
                final String report = sb.toString();
                final audio_analysis.Samples waveSrc = first;
                SwingUtilities.invokeLater(() -> {
                    reportArea.setText(report);
                    if (waveSrc != null) {
                        waveSourceSamples = waveSrc;
                        waveMultiStem = stems.size() > 1;
                        waveSourcePanel.setData(audio_analysis.waveform(waveSrc, 2000), waveSrc.frames / (double) waveSrc.sampleRate, new Color(108, 92, 231));
                        updateDiffPanel();
                    }
                    setStatus("Analysis complete.");
                });
                appendToLog("[master] analysis:\n" + report + "\n", "result");
            } finally {
                setBusy(false);
            }
        }, "audio-master-analyze").start();
    }

    // ---------- AI suggest ----------

    private static void aiSuggest() {
        String report = reportArea.getText();
        if (report == null || report.trim().isEmpty()) {
            setStatus("Run Analyze first so the AI has measurements to work with.");
            return;
        }
        harness_provider_store.load();
        harness_provider_config chosen = null;
        String model = null;
        for (harness_provider_config p : harness_provider_store.enabled()) {
            if (p.cached_models != null && !p.cached_models.isEmpty() && p.has_key()) {
                chosen = p;
                model = p.cached_models.get(0);
                break;
            }
        }
        if (chosen == null) {
            for (harness_provider_config p : harness_provider_store.all()) {
                if (p.has_key()) {
                    chosen = p;
                    model = p.cached_models != null && !p.cached_models.isEmpty() ? p.cached_models.get(0) : "openai/gpt-oss-120b";
                    break;
                }
            }
        }
        if (chosen == null || model == null) {
            JOptionPane.showMessageDialog(reportArea, "No OwlCat harness provider configured.\nAdd one in OwlCat Agent, or dial the chain in by hand.", "AI unavailable", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final harness_provider_config fc = chosen;
        final String fm = model;
        final String flabel = (fc.label == null || fc.label.isEmpty()) ? fc.base_url : fc.label;
        final String fbase = fc.base_url == null ? "" : fc.base_url;
        String genre = genreField.getText().trim();
        final String fgenre = genre;
        final audio_mastering_engine.MasterSettings seed = readSettings();
        setBusy(true);
        setStatus("Asking " + flabel + " / " + fm + " for mastering settings...");
        new Thread(() -> {
            long aiT0 = System.currentTimeMillis();
            try {
                List<harness_api_client.Msg> msgs = new ArrayList<>();
                msgs.add(new harness_api_client.Msg("system", MASTERING_GUIDE));
                msgs.add(new harness_api_client.Msg("user", "Genre: " + (fgenre.isEmpty() ? "unspecified" : fgenre) + "\n\nMix measurements:\n" + report));
                int sentChars = MASTERING_GUIDE.length() + msgs.get(1).content.length();
                appendToLog("[master] AI harness session > " + flabel + " / " + fm + "\n"
                        + "  endpoint: " + (fbase.isEmpty() ? "<default>" : fbase) + "\n"
                        + "  params: temp=0.3 maxTokens=2048 | genre: " + (fgenre.isEmpty() ? "unspecified" : fgenre) + "\n"
                        + "  sending: guide + measurements (" + sentChars + " chars)\n", "ai");
                java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
                String answer = harness_api_client.streamChat(fc, fm, msgs, 0.3, 2048, cancel, null);
                if (answer == null || answer.isEmpty()) {
                    appendToLog("[master] AI harness session < " + flabel + " / " + fm + " returned EMPTY after "
                            + ((System.currentTimeMillis() - aiT0) / 1000) + "s - check provider/model.\n", "error");
                    setStatus("AI returned nothing - check provider/model.");
                    return;
                }
                final String fa = answer;
                final AiSuggestion sug = parseAiSuggestion(fa, seed);
                final long aiMs = System.currentTimeMillis() - aiT0;
                final String fmeta = (fgenre.isEmpty() ? "General master" : fgenre) + "  *  " + flabel + " / " + fm;
                appendToLog("[master] AI harness session < " + flabel + " / " + fm + " replied in " + (aiMs / 1000) + "s, "
                        + fa.length() + " chars, parsed " + sug.applied + "/9 settings.\n", "ai");
                SwingUtilities.invokeLater(() -> {
                    sug.meta = fmeta;
                    showAiDialog(sug);
                    setStatus("AI (" + flabel + " / " + fm + ") replied - " + sug.applied + "/9 settings recognized. Apply from the dialog.");
                });
                appendToLog("[master] AI suggestion (" + flabel + " / " + fm + "):\n" + answer + "\n", "ai");
            } catch (Exception ex) {
                setStatus("AI suggest failed: " + ex.getMessage());
            } finally {
                setBusy(false);
            }
        }, "audio-master-ai").start();
    }

    /** Canonical AI keys in display order: key, human label, unit. */
    static final String[][] AI_KEYS = {
            {"INPUT_GAIN", "Input gain", "dB"},
            {"HP", "Highpass", "Hz"},
            {"LOW", "Low shelf", "dB"},
            {"MID", "Presence", "dB"},
            {"HIGH", "Air", "dB"},
            {"THR", "Comp threshold", "dB"},
            {"RATIO", "Comp ratio", ":1"},
            {"CEIL", "Ceiling", "dB"},
            {"LUFS", "Target", "LUFS"},
    };

    static final class AiRow {
        final String key;
        final String label;
        final String before;
        final String after;
        AiRow(String key, String label, String before, String after) {
            this.key = key;
            this.label = label;
            this.before = before;
            this.after = after;
        }
    }

    /** Parsed AI reply: ready-to-apply settings + leftover explanation text. */
    static final class AiSuggestion {
        final audio_mastering_engine.MasterSettings settings = new audio_mastering_engine.MasterSettings();
        final List<AiRow> rows = new ArrayList<>();
        String explanation = "";
        String meta = "";
        int applied;
    }

    private static String fmtAi(String key, double v) {
        switch (key) {
            case "HP":
                return String.format("%d Hz", Math.round(v));
            case "RATIO":
                return String.format("%.1f:1", v);
            case "LUFS":
                return String.format("%.1f LUFS", v);
            default:
                return String.format("%+.1f dB", v);
        }
    }

    private static double aiField(audio_mastering_engine.MasterSettings s, String key) {
        switch (key) {
            case "INPUT_GAIN": return s.inputGainDb;
            case "HP": return s.hpHz;
            case "LOW": return s.lowDb;
            case "MID": return s.midDb;
            case "HIGH": return s.highDb;
            case "THR": return s.compThrDb;
            case "RATIO": return s.compRatio;
            case "CEIL": return s.ceilDb;
            case "LUFS": return s.targetLufs;
            default: return 0;
        }
    }

    private static String aliasKey(String raw) {
        String k = raw.trim().toUpperCase().replaceAll("[*_`#>\\-*]", " ").replaceAll("[^A-Z ]", "").trim().replaceAll("\\s+", "_");
        switch (k) {
            case "INPUT_GAIN":
            case "INPUTGAIN":
            case "GAIN":
                return "INPUT_GAIN";
            case "HP":
            case "HIGHPASS":
            case "HIGH_PASS":
            case "HPF":
                return "HP";
            case "LOW":
            case "LOW_EQ":
            case "LOWEQ":
            case "BASS":
            case "LOW_SHELF":
                return "LOW";
            case "MID":
            case "MID_EQ":
            case "MIDEQ":
            case "MIDS":
                return "MID";
            case "HIGH":
            case "HIGH_EQ":
            case "HIGHEQ":
            case "TREBLE":
            case "HIGHS":
                return "HIGH";
            case "THR":
            case "THRESHOLD":
            case "COMP_THRESHOLD":
            case "COMP_THRESH":
                return "THR";
            case "RATIO":
            case "COMP_RATIO":
                return "RATIO";
            case "CEIL":
            case "CEILING":
            case "LIMITER":
            case "LIMITER_CEILING":
                return "CEIL";
            case "LUFS":
            case "TARGET_LUFS":
            case "LUFS_TARGET":
            case "LOUDNESS":
                return "LUFS";
            default:
                return null;
        }
    }

    /** Parses KEY=VALUE lines (bullets, markdown, units tolerated) without touching the UI. */
    static AiSuggestion parseAiSuggestion(String text, audio_mastering_engine.MasterSettings seed) {
        AiSuggestion out = new AiSuggestion();
        StringBuilder expl = new StringBuilder();
        // Seed from the caller's snapshot so keys the AI omits keep their values.
        audio_mastering_engine.MasterSettings s = out.settings;
        if (seed != null) s.copyFrom(seed);
        Map<String, Double> parsed = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String t = line.trim();
            // strip leading bullets / numbering ("- ", "* ", "1. ", "1) ")
            t = t.replaceAll("^[\\-**>]+\\s*", "").replaceAll("^\\d+[.)]\\s*", "");
            int eq = t.indexOf('=');
            int colon = t.indexOf(':');
            int sep = -1;
            if (eq > 0 && (colon <= 0 || eq < colon)) sep = eq;
            else if (colon > 0 && colon < 30) sep = colon;
            String key = sep > 0 ? aliasKey(t.substring(0, sep)) : null;
            if (key != null) {
                String vTok = t.substring(sep + 1).trim().split("\\s+")[0].replace(",", ".");
                try {
                    double v = Double.parseDouble(vTok.replaceAll("[^0-9+\\-.]", ""));
                    if (applyAiValue(s, key, v)) parsed.put(key, v);
                    continue;
                } catch (Exception ignored) {
                }
            }
            expl.append(line).append('\n');
        }
        // Rows in canonical display order with before > after values.
        for (String[] k : AI_KEYS) {
            if (parsed.containsKey(k[0])) {
                double before = aiField(readSettings(), k[0]);
                out.rows.add(new AiRow(k[0], k[1], fmtAi(k[0], before), fmtAi(k[0], parsed.get(k[0]))));
                out.applied++;
            }
        }
        out.explanation = expl.toString().trim();
        return out;
    }

    private static boolean applyAiValue(audio_mastering_engine.MasterSettings s, String key, double v) {
        switch (key) {
            case "INPUT_GAIN": s.inputGainDb = v; return true;
            case "HP": s.hpHz = v; return true;
            case "LOW": s.lowDb = v; return true;
            case "MID": s.midDb = v; return true;
            case "HIGH": s.highDb = v; return true;
            case "THR": s.compThrDb = v; return true;
            case "RATIO": s.compRatio = v; return true;
            case "CEIL": s.ceilDb = v; return true;
            case "LUFS": s.targetLufs = v; return true;
            default: return false;
        }
    }

    private static void showAiDialog(AiSuggestion sug) {
        JDialog dlg = new JDialog(main_frame.mainFrameInstance, "AI Mastering Suggestion", true);
        dlg.setSize(720, 620);
        dlg.setLocationRelativeTo(main_frame.mainFrameInstance);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        Color bg = new Color(0x0B0E14);
        Color card = new Color(0x151822);
        Color cardAlt = new Color(0x10131C);
        Color line = new Color(0x262A3B);
        Color txt = new Color(0xE2E4E9);
        Color dim = new Color(0x8A91A6);
        Color good = new Color(0x28C76F);
        Color warn = new Color(0xFF9F43);
        Color accent = new Color(0x7367F0);

        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setBackground(bg);
        root.setBorder(BorderFactory.createEmptyBorder(20, 24, 18, 24));

        // Header: accent bar + title stack + count badge
        JPanel header = new JPanel(new BorderLayout(14, 2));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(0, 0, 14, 0));
        JPanel accentBar = new JPanel();
        accentBar.setBackground(accent);
        accentBar.setPreferredSize(new Dimension(5, 52));
        header.add(accentBar, BorderLayout.WEST);
        JPanel titleStack = new JPanel(new java.awt.GridLayout(2, 1, 0, 2));
        titleStack.setOpaque(false);
        JLabel title = new JLabel("AI Mastering Suggestion");
        title.setFont(new Font("Segoe UI", Font.BOLD, 20));
        title.setForeground(Color.WHITE);
        JLabel meta = new JLabel(sug.meta.isEmpty() ? "Review each change, then apply." : sug.meta);
        meta.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        meta.setForeground(dim);
        titleStack.add(title);
        titleStack.add(meta);
        header.add(titleStack, BorderLayout.CENTER);
        JLabel badge = new JLabel(sug.applied + " / 9 recognized");
        badge.setFont(new Font("Segoe UI", Font.BOLD, 12));
        badge.setOpaque(true);
        badge.setBackground(sug.applied > 0 ? good : warn);
        badge.setForeground(sug.applied > 0 ? Color.WHITE : new Color(0x111111));
        badge.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 12));
        badgeWrap.setOpaque(false);
        badgeWrap.add(badge);
        header.add(badgeWrap, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        // Center: change list + reasoning, scrollable as one
        JPanel center = new JPanel();
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
        center.setOpaque(false);

        JLabel listTitle = new JLabel("Proposed chain changes");
        listTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        listTitle.setForeground(txt);
        listTitle.setAlignmentX(JPanel.LEFT_ALIGNMENT);
        center.add(listTitle);
        center.add(Box.createVerticalStrut(6));

        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        list.setAlignmentX(JPanel.LEFT_ALIGNMENT);
        if (sug.rows.isEmpty()) {
            JLabel none = new JLabel("No KEY=VALUE lines found - the reasoning below still applies.");
            none.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            none.setForeground(warn);
            none.setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));
            list.add(none);
        }
        for (int i = 0; i < sug.rows.size(); i++) {
            AiRow row = sug.rows.get(i);
            JPanel r = new JPanel(new BorderLayout(12, 0));
            r.setOpaque(true);
            r.setBackground(i % 2 == 0 ? card : cardAlt);
            r.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(line, 1),
                    BorderFactory.createEmptyBorder(9, 14, 9, 14)));
            JLabel name = new JLabel(row.label);
            name.setFont(new Font("Segoe UI", Font.BOLD, 13));
            name.setForeground(txt);
            name.setPreferredSize(new Dimension(150, 22));
            r.add(name, BorderLayout.WEST);
            JLabel change = new JLabel("<html><span style='color:#8A91A6;'>" + row.before + "</span>"
                    + "<span style='color:#E2E4E9;'> &nbsp;>&nbsp; </span>"
                    + "<span style='color:#FFFFFF;'><b>" + row.after + "</b></span></html>");
            change.setFont(new Font("Consolas", Font.PLAIN, 12));
            r.add(change, BorderLayout.CENTER);
            JLabel pill = new JLabel("APPLY");
            pill.setFont(new Font("Consolas", Font.BOLD, 10));
            pill.setOpaque(true);
            pill.setBackground(new Color(0x1C2B22));
            pill.setForeground(good);
            pill.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
            JPanel pillWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            pillWrap.setOpaque(false);
            pillWrap.add(pill);
            r.add(pillWrap, BorderLayout.EAST);
            list.add(r);
            list.add(Box.createVerticalStrut(6));
        }
        center.add(list);
        center.add(Box.createVerticalStrut(12));

        JLabel explTitle = new JLabel("Engineer's reasoning");
        explTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        explTitle.setForeground(txt);
        explTitle.setAlignmentX(JPanel.LEFT_ALIGNMENT);
        center.add(explTitle);
        center.add(Box.createVerticalStrut(6));

        JTextArea expl = new JTextArea(sug.explanation.isEmpty() ? "(no explanation returned)" : sug.explanation);
        expl.setEditable(false);
        expl.setLineWrap(true);
        expl.setWrapStyleWord(true);
        expl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        expl.setForeground(new Color(0xC9CEDB));
        expl.setBackground(card);
        expl.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        expl.setCaretPosition(0);
        JScrollPane explScroll = new JScrollPane(expl);
        explScroll.setPreferredSize(new Dimension(620, 150));
        explScroll.setAlignmentX(JPanel.LEFT_ALIGNMENT);
        explScroll.setBorder(BorderFactory.createLineBorder(line, 1));
        center.add(explScroll);

        JScrollPane centerScroll = new JScrollPane(center);
        centerScroll.setOpaque(false);
        centerScroll.getViewport().setOpaque(false);
        centerScroll.setBorder(BorderFactory.createEmptyBorder());
        centerScroll.getVerticalScrollBar().setUnitIncrement(16);
        root.add(centerScroll, BorderLayout.CENTER);

        // Footer: Apply + Render / Apply only / Close
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        footer.setOpaque(false);
        footer.setBorder(BorderFactory.createEmptyBorder(14, 0, 0, 0));
        JButton applyRender = new JButton("Apply + Render master");
        applyRender.putClientProperty(FlatClientProperties.STYLE, "arc: 10; background: #7367F0; foreground: #ffffff; font: bold 13; focusWidth: 0;");
        applyRender.setEnabled(sug.applied > 0);
        applyRender.addActionListener(e -> {
            applySettings(sug.settings);
            dlg.dispose();
            setStatus("AI settings applied (" + sug.applied + "/9) - rendering...");
            renderMaster();
        });
        JButton applyOnly = ghostBtn("Apply only");
        applyOnly.setEnabled(sug.applied > 0);
        applyOnly.addActionListener(e -> {
            applySettings(sug.settings);
            dlg.dispose();
            setStatus("AI settings applied (" + sug.applied + "/9). Review sliders, then Render.");
        });
        JButton close = ghostBtn("Close");
        close.addActionListener(e -> dlg.dispose());
        footer.add(applyRender);
        footer.add(applyOnly);
        footer.add(close);
        root.add(footer, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setVisible(true);
    }

    // ---------- render ----------

    private static void renderMaster() {
        if (busy) return;
        List<audio_mastering_engine.Stem> stems = collectStems();
        if (stems.isEmpty()) {
            setStatus("Add at least one stem first.");
            return;
        }
        audio_mastering_engine.MasterSettings settings = readSettings();
        String fmt = (String) formatCombo.getSelectedItem();
        if (ffmpegBin == null && "mp3".equals(fmt)) {
            setStatus("No FFmpeg - MP3 unavailable in fallback mode. Rendering WAV instead.");
            fmt = "wav";
            formatCombo.setSelectedItem("wav");
        }
        String base = stems.get(0).file.getName().replaceAll("\\.[A-Za-z0-9]+$", "");
        File out = new File(outDir(), base + "_master." + fmt);
        try {
            main_frame.cacheManager.write_to_cache(CACHE_OUTDIR, outDir().getAbsolutePath());
        } catch (Exception ignored) {
        }
        final File outFinal = out;
        final String fmtFinal = fmt;
        setBusy(true);
        setStatus("Rendering master to " + out.getName() + "...");
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                boolean ok;
                if (ffmpegBin != null) {
                    ok = audio_mastering_engine.renderFfmpeg(ffmpegBin, stems, settings, outFinal,
                            line -> appendToLog("[master/ffmpeg] " + line + "\n", "debug"));
                } else {
                    try {
                        audio_mastering_engine.renderJava(stems, settings, outFinal,
                                line -> appendToLog("[master/java] " + line + "\n", "debug"));
                        ok = true;
                    } catch (Exception ex) {
                        setStatus("Fallback render failed: " + ex.getMessage());
                        return;
                    }
                }
                if (ok) {
                    lastMaster = outFinal;
                    audio_analysis.Samples sm = audio_analysis.readWav(outFinal);
                    if (sm == null && ffmpegBin != null) {
                        try {
                            sm = audio_analysis.readWav(audio_mastering_engine.decodeToWav(ffmpegBin, outFinal, workDir()));
                        } catch (Exception ignored) {
                        }
                    }
                    // Source reference for the Original view + diff (first stem; multitrack noted).
                    audio_analysis.Samples src = audio_mastering_engine.loadForAnalysis(ffmpegBin, stems.get(0).file, workDir());
                    final audio_analysis.Samples waveM = sm;
                    final audio_analysis.Samples waveS = src;
                    final boolean multi = stems.size() > 1;
                    SwingUtilities.invokeLater(() -> {
                        if (waveS != null) {
                            waveSourceSamples = waveS;
                            waveMultiStem = multi;
                            waveSourcePanel.setData(audio_analysis.waveform(waveS, 2000), waveS.frames / (double) waveS.sampleRate, new Color(108, 92, 231));
                        }
                        if (waveM != null) {
                            waveMasterSamples = waveM;
                            waveMasterPanel.setData(audio_analysis.waveform(waveM, 2000), waveM.frames / (double) waveM.sampleRate, new Color(40, 199, 111));
                        }
                        updateDiffPanel();
                        setStatus("Master complete in " + ((System.currentTimeMillis() - t0) / 1000) + "s: " + outFinal.getAbsolutePath());
                    });
                    appendToLog("[master] Master complete: " + outFinal.getAbsolutePath() + "\n", "result");
                } else {
                    setStatus("Render failed - see log. (" + fmtFinal + " path)");
                }
            } finally {
                setBusy(false);
            }
        }, "audio-master-render").start();
    }

    // ---------- preview ----------

    private static volatile WaveformPanel playingPanel;
    private static javax.swing.Timer playTimer;

    private static void stopPreview() {
        try {
            if (previewClip != null) {
                previewClip.stop();
                previewClip.close();
            }
        } catch (Exception ignored) {
        }
        previewClip = null;
        playingPanel = null;
        stopPlayTimer();
        clearPlayheads();
    }

    private static void clearPlayheads() {
        if (waveSourcePanel != null) waveSourcePanel.setPlayhead(-1);
        if (waveMasterPanel != null) waveMasterPanel.setPlayhead(-1);
        if (waveDiffPanel != null) waveDiffPanel.setPlayhead(-1);
    }

    private static synchronized void startPlayTimer() {
        if (playTimer == null) {
            playTimer = new javax.swing.Timer(40, e -> {
                Clip c = previewClip;
                WaveformPanel p = playingPanel;
                if (c == null || p == null || !c.isRunning()) {
                    if (p != null) p.setPlayhead(-1);
                    if (c == null || !c.isOpen()) {
                        playingPanel = null;
                        stopPlayTimer();
                    }
                    return;
                }
                long len = c.getMicrosecondLength();
                if (len > 0) p.setPlayhead(c.getMicrosecondPosition() / (double) len);
            });
            playTimer.setRepeats(true);
            playTimer.setCoalesce(true);
        }
        if (!playTimer.isRunning()) playTimer.start();
    }

    private static synchronized void stopPlayTimer() {
        if (playTimer != null && playTimer.isRunning()) playTimer.stop();
    }

    /** Plays f on the given wave view; frac01 in [0,1] seeks first, <0 plays from start. */
    private static void playFileFrom(File f, double frac01, WaveformPanel panel) {
        stopPreview();
        if (f == null || !f.isFile()) {
            setStatus("Nothing to preview yet.");
            return;
        }
        new Thread(() -> {
            try {
                File wav = f;
                if (!f.getName().toLowerCase().endsWith(".wav")) {
                    if (ffmpegBin == null) {
                        setStatus("Preview of compressed audio needs FFmpeg.");
                        return;
                    }
                    wav = audio_mastering_engine.decodeToWav(ffmpegBin, f, workDir());
                }
                try (AudioInputStream ais = AudioSystem.getAudioInputStream(wav)) {
                    Clip clip = AudioSystem.getClip();
                    clip.open(ais);
                    long len = clip.getMicrosecondLength();
                    if (frac01 >= 0 && len > 0) {
                        clip.setMicrosecondPosition((long) (Math.max(0.0, Math.min(1.0, frac01)) * len));
                    }
                    previewClip = clip;
                    playingPanel = panel;
                    if (panel != null) panel.setPlayhead(frac01 >= 0 ? frac01 : 0);
                    clip.start();
                    startPlayTimer();
                    setStatus("Playing: " + f.getName() + " (Stop to end - click the wave to seek)");
                }
            } catch (Exception ex) {
                setStatus("Preview failed: " + ex.getMessage());
            }
        }, "audio-master-preview").start();
    }

    private static void previewSource() {
        List<audio_mastering_engine.Stem> stems = collectStems();
        if (stems.isEmpty()) {
            setStatus("Add a stem first.");
            return;
        }
        playFileFrom(stems.get(0).file, -1, waveSourcePanel);
    }

    private static void previewMaster() {
        if (lastMaster == null || !lastMaster.isFile()) {
            setStatus("Render a master first.");
            return;
        }
        playFileFrom(lastMaster, -1, waveMasterPanel);
    }

    private static void seekSource(double frac01) {
        List<audio_mastering_engine.Stem> stems = collectStems();
        if (stems.isEmpty()) return;
        playFileFrom(stems.get(0).file, frac01, waveSourcePanel);
    }

    private static void seekMaster(double frac01) {
        if (lastMaster == null || !lastMaster.isFile()) return;
        playFileFrom(lastMaster, frac01, waveMasterPanel);
    }

    private static void openOutputFolder() {
        try {
            java.awt.Desktop.getDesktop().open(outDir());
        } catch (Exception ex) {
            setStatus("Cannot open folder: " + ex.getMessage());
        }
    }

    private static JLabel waveRangeLabel;
    private static JLabel waveDiffStats;
    private static WaveformPanel waveSourcePanel;
    private static WaveformPanel waveMasterPanel;
    private static WaveformPanel waveDiffPanel;
    private static volatile audio_analysis.Samples waveSourceSamples;
    private static volatile audio_analysis.Samples waveMasterSamples;
    private static volatile boolean waveMultiStem;

    /** Shared zoom/pan state so all three views move together for A/B comparison. */
    private static final class WaveState {
        double zoom = 1.0; // 1 = fit, up to 64
        double start01; // window start as a fraction of the file
    }

    private static final WaveState waveState = new WaveState();

    private static void repaintWaves() {
        if (waveSourcePanel != null) waveSourcePanel.repaint();
        if (waveMasterPanel != null) waveMasterPanel.repaint();
        if (waveDiffPanel != null) waveDiffPanel.repaint();
    }

    private static void waveZoomBy(double f, double at01) {
        double old = waveState.zoom;
        waveState.zoom = Math.max(1.0, Math.min(64.0, waveState.zoom * f));
        double window = 1.0 / waveState.zoom;
        if (waveState.zoom == 1.0) {
            waveState.start01 = 0.0;
        } else if (at01 >= 0) {
            double windowOld = 1.0 / old;
            waveState.start01 = clampWaveStart(waveState.start01 + at01 * windowOld - at01 * window, window);
        } else {
            waveState.start01 = clampWaveStart(waveState.start01, window);
        }
        repaintWaves();
        updateWaveRangeLabel();
    }

    private static void waveFit() {
        waveState.zoom = 1.0;
        waveState.start01 = 0.0;
        repaintWaves();
        updateWaveRangeLabel();
    }

    private static double clampWaveStart(double v, double window) {
        return Math.max(0.0, Math.min(Math.max(0.0, 1.0 - window), v));
    }

    private static double waveDuration() {
        if (waveMasterSamples != null) return waveMasterSamples.frames / (double) waveMasterSamples.sampleRate;
        if (waveSourceSamples != null) return waveSourceSamples.frames / (double) waveSourceSamples.sampleRate;
        return 0;
    }

    private static void updateWaveRangeLabel() {
        if (waveRangeLabel == null) return;
        double dur = waveDuration();
        final String ft;
        if (dur <= 0) {
            ft = "No audio loaded";
        } else if (waveState.zoom <= 1.0) {
            ft = "Full file  " + fmtTime(dur) + "  (1x)";
        } else {
            double window = 1.0 / waveState.zoom;
            ft = fmtTime(waveState.start01 * dur) + " - " + fmtTime(Math.min(dur, (waveState.start01 + window) * dur))
                    + "  (" + String.format("%.1fx", waveState.zoom) + ", drag to pan)";
        }
        if (SwingUtilities.isEventDispatchThread()) waveRangeLabel.setText(ft);
        else SwingUtilities.invokeLater(() -> waveRangeLabel.setText(ft));
    }

    /** Time-normalized |master - source| peaks + headline stats. */
    private static void updateDiffPanel() {
        if (waveDiffPanel == null) return;
        float[][] ps = waveSourcePanel != null ? waveSourcePanel.peaks : null;
        float[][] pm = waveMasterPanel != null ? waveMasterPanel.peaks : null;
        if (ps == null || pm == null) {
            waveDiffPanel.clear();
            if (waveDiffStats != null) waveDiffStats.setText("");
            return;
        }
        int n = Math.min(ps.length, pm.length);
        float[][] d = new float[n][2];
        double maxM = 0, sumM = 0;
        int maxIdx = 0;
        long changed = 0;
        for (int i = 0; i < n; i++) {
            double m = Math.max(Math.abs(pm[i][1] - ps[i][1]), Math.abs(pm[i][0] - ps[i][0]));
            if (m > maxM) {
                maxM = m;
                maxIdx = i;
            }
            sumM += m;
            if (m > 0.02) changed++;
            float f = (float) Math.min(1.0, m);
            d[i][0] = -f;
            d[i][1] = f;
        }
        double dur = waveDuration();
        waveDiffPanel.setData(d, dur, new Color(255, 176, 32));
        if (waveDiffStats != null) {
            String peakDb = maxM > 0.0001 ? String.format("%+.1f dB", 20 * Math.log10(maxM)) : "silent";
            waveDiffStats.setText(String.format("Peak change %s @ %s   *   mean change %.3f   *   %.1f%% of timeline audibly touched%s",
                    peakDb, fmtTime(maxIdx / (double) n * dur), sumM / n, 100.0 * changed / n,
                    waveMultiStem ? "   *   vs first stem (multitrack)" : "   *   vs source"));
        }
    }

    private static String fmtTime(double sec) {
        if (sec < 0) sec = 0;
        int m = (int) (sec / 60);
        int s = (int) (sec % 60);
        return String.format("%d:%02d", m, s);
    }

    // ---------- waveform ----------

    private static final class WaveformPanel extends JPanel {
        private static final int RULER_H = 20;
        volatile float[][] peaks; // full resolution
        private volatile double durationSec;
        private volatile Color color = new Color(108, 92, 231);
        private volatile String emptyText = "No audio";
        private volatile double playhead01 = -1; // <0 = hidden
        private volatile java.util.function.DoubleConsumer seekHandler;
        private int dragX = -1;
        private int pressX;

        WaveformPanel(String emptyText) {
            this.emptyText = emptyText;
            setOpaque(true);
            setBackground(new Color(18, 20, 30));
            setBorder(BorderFactory.createLineBorder(new Color(60, 60, 70), 1));
            addMouseWheelListener(e -> {
                if (peaks == null) return;
                double at = (double) e.getX() / Math.max(1, getWidth());
                waveZoomBy(e.getPreciseWheelRotation() < 0 ? 1.3 : (1 / 1.3), at);
            });
            java.awt.event.MouseAdapter ma = new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) {
                    pressX = e.getX();
                    if (waveState.zoom > 1.0) {
                        dragX = e.getX();
                        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR));
                    }
                }
                @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                    // Click (not drag) with a seek target = jump playback there.
                    if (dragX < 0 || Math.abs(e.getX() - pressX) < 5) {
                        java.util.function.DoubleConsumer h = seekHandler;
                        float[][] p = peaks;
                        if (h != null && p != null && p.length > 0 && getWidth() > 0) {
                            double window = 1.0 / waveState.zoom;
                            double frac = waveState.start01 + (double) e.getX() / getWidth() * window;
                            h.accept(Math.max(0.0, Math.min(1.0, frac)));
                        }
                    }
                    dragX = -1;
                    setCursor(java.awt.Cursor.getDefaultCursor());
                }
                @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                    if (dragX < 0 || peaks == null || waveState.zoom <= 1.0) return;
                    double window = 1.0 / waveState.zoom;
                    waveState.start01 = clampWaveStart(waveState.start01 - (double) (e.getX() - dragX) / Math.max(1, getWidth()) * window, window);
                    dragX = e.getX();
                    repaintWaves();
                    updateWaveRangeLabel();
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        void setData(float[][] p, double durSec, Color c) {
            peaks = p;
            durationSec = durSec;
            color = c;
            playhead01 = -1;
            waveFit();
        }

        void setPlayhead(double frac01) {
            playhead01 = frac01;
            repaint();
        }

        void clear() {
            peaks = null;
            playhead01 = -1;
            repaint();
        }

        private double tickStep(double visibleSec) {
            double[] steps = {0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600};
            for (double st : steps) if (visibleSec / st <= 8) return st;
            return 900;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int w = getWidth();
            int h = getHeight();
            float[][] p = peaks;
            g.setFont(new Font("Consolas", Font.PLAIN, 9));
            if (p == null || p.length == 0) {
                g.setColor(new Color(120, 124, 140));
                g.drawString(emptyText + " (wheel = zoom, drag = pan)", 12, h / 2);
                return;
            }
            double window = 1.0 / waveState.zoom;
            // ruler
            g.setColor(new Color(28, 31, 45));
            g.fillRect(0, 0, w, RULER_H);
            g.setColor(new Color(90, 94, 112));
            double step = tickStep(durationSec * window);
            double first = Math.ceil(waveState.start01 * durationSec / step) * step;
            for (double t = first; t <= Math.min(durationSec, (waveState.start01 + window) * durationSec) + 1e-6; t += step) {
                int x = (int) ((t / durationSec - waveState.start01) / window * w);
                g.drawLine(x, RULER_H - 6, x, RULER_H);
                g.setColor(new Color(140, 144, 160));
                g.drawString(fmtTime(t), x + 3, RULER_H - 5);
                g.setColor(new Color(90, 94, 112));
            }
            g.setColor(new Color(60, 60, 70));
            g.drawLine(0, RULER_H, w, RULER_H);
            // wave area guides: center, -6dB, clip
            int top = RULER_H + 2;
            int ah = h - top - 2;
            g.setColor(new Color(70, 60, 60));
            g.drawLine(0, top + 1, w, top + 1); // 0 dBFS clip rails
            g.drawLine(0, top + ah - 1, w, top + ah - 1);
            g.setColor(new Color(60, 64, 80));
            int midY = top + ah / 2;
            g.drawLine(0, midY, w, midY);
            int sixY1 = top + (int) ((1 - (0.5 * 0.5 + 0.5)) * ah);
            int sixY2 = top + (int) ((1 - (-0.5 * 0.5 + 0.5)) * ah);
            g.setColor(new Color(50, 52, 66));
            g.drawLine(0, sixY1, w, sixY1);
            g.drawLine(0, sixY2, w, sixY2);
            // columns
            g.setColor(color);
            int n = p.length;
            for (int x = 0; x < w; x++) {
                double frac = waveState.start01 + ((x + 0.5) / w) * window;
                int idx = (int) (frac * n);
                if (idx < 0 || idx >= n) continue;
                float[] mm = p[idx];
                int y1 = top + (int) ((1 - (mm[1] * 0.5 + 0.5)) * ah);
                int y2 = top + (int) ((1 - (mm[0] * 0.5 + 0.5)) * ah);
                g.drawLine(x, Math.min(y1, y2), x, Math.max(y1, y2) + 1);
            }
            // playhead / seek position
            if (playhead01 >= 0) {
                int px = (int) ((playhead01 - waveState.start01) / window * w);
                if (px >= 0 && px <= w) {
                    g.setColor(new Color(0xFF5C7A));
                    g.drawLine(px, RULER_H, px, h - 1);
                    g.fillPolygon(new int[]{px - 5, px + 5, px}, new int[]{RULER_H, RULER_H, RULER_H + 7}, 3);
                    g.setFont(new Font("Consolas", Font.BOLD, 9));
                    String tt = fmtTime(playhead01 * durationSec);
                    int tw = g.getFontMetrics().stringWidth(tt);
                    int tx = Math.max(2, Math.min(w - tw - 2, px + 6));
                    g.drawString(tt, tx, RULER_H + 12);
                }
            }
        }
    }
}
