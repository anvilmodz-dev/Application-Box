package genesys.anvil_logic.agent.owlcat_video_harness;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.agent.owlcat_api_connections;
import genesys.anvil_logic.agent.owlcat_provider_config;
import genesys.anvil_logic.agent.owlcat_provider_store;
import genesys.anvil_logic.agent.owlcat_session;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

/**
 * OwlCat Video - mini Premiere Pro panel.
 * Layout:
 *  [HEADER] project + transport + state
 *  [CENTER] JSplitPane left: Bin+Effects | center: Preview Monitor | right: Inspector
 *  [TIMELINE] ruler + tracks + zoom/playhead (custom paint, 60fps capped)
 *  [BOTTOM] generation bar: prompt + provider/model + Render/Export + caps
 * Design: Premiere-style stage with ApkBox accents resolved per-theme from
 * spawner.app_theme (glass cards, accent borders); timeline/preview canvas
 * stays a deliberately dark NLE stage on every theme. FlatLaf, no emoji.
 */
public final class owlcat_video_panel {

    // ---- theme-resolved palette (never captured once: switching themes re-reads these) ----
    private static Color BG_BASE()       { return spawner.app_theme.panelBg(); }
    private static Color BG_PANEL()      { return spawner.app_theme.panelBg(); }
    private static Color BG_CARD()       { return spawner.app_theme.glassCardBg(); }
    private static Color BG_TIMELINE()   { return spawner.app_theme.blend(spawner.app_theme.panelBg(), Color.BLACK, 0.25f); }
    private static Color BG_RULER()      { return spawner.app_theme.blend(spawner.app_theme.panelBg(), Color.BLACK, 0.15f); }
    private static Color BORDER()        { return spawner.app_theme.innerBorder(); }
    private static Color BORDER_STRONG() { return spawner.app_theme.accentBorder(); }
    private static Color ACCENT()        { return spawner.app_theme.accent(); }
    private static Color ACCENT2()       { return spawner.app_theme.accent2(); }
    private static Color ACCENT3()       { return spawner.app_theme.good(); }
    private static Color TEXT_MAIN()     { return spawner.app_theme.text(); }
    private static Color TEXT_DIM()      { return spawner.app_theme.muted(); }
    private static Color TEXT_FAINT()    { return spawner.app_theme.muted(); }
    private static Color CLIP_VIDEO()    { return spawner.app_theme.accent(); }
    private static Color CLIP_AUDIO()    { return spawner.app_theme.accent2(); }
    private static Color CLIP_CAP()      { return spawner.app_theme.warn(); }
    private static Color PLAYHEAD()      { return spawner.app_theme.bad(); }

    private static final Font FONT_UI       = new Font("Segoe UI", Font.PLAIN, 12);
    private static final Font FONT_UI_BOLD  = new Font("Segoe UI", Font.BOLD, 12);
    private static final Font FONT_MONO     = new Font("Consolas", Font.PLAIN, 11);
    private static final Font FONT_MONO_BOLD= new Font("Consolas", Font.BOLD, 11);

    private static JPanel rootPanel;
    private static JLabel stateChip;
    private static JLabel runtimeChip;
    private static JTextField projectField;
    private static JLabel projectStatus;
    private static File currentProjectRoot;
    private static owlcat_video_timeline_model timeline;
    private static TimelineView timelineView;
    private static PreviewView previewView;
    private static JLabel timecodeLabel;
    private static JButton playBtn;
    private static javax.swing.Timer playTimer;
    private static boolean isPlaying = false;
    private static double playheadBeforePlay = 0;

    private static JComboBox<owlcat_provider_config> llmProviderCombo;
    private static JButton llmModelBtn;
    private static List<ModelEntry> currentLlmModels = new ArrayList<>();
    private static ModelEntry selectedLlmModel;

    private static JTextArea promptInput;
    private static JComboBox<String> pipelineCombo;
    private static JComboBox<String> aspectCombo;
    private static JComboBox<String> durationCombo;
    private static JCheckBox captionsCheck;
    private static JCheckBox musicCheck;
    private static JButton generateBtn;
    private static JButton stopBtn;
    private static JButton renderBtn;
    private static JButton exportBtn;

    private static JList<String> binList;
    private static DefaultListModel<String> binModel;
    private static JTextArea chatContainer;
    private static JScrollPane chatScroll;
    private static JLabel videoProvidersSummary;
    private static JPanel videoProvidersPanel;

    private static final AtomicBoolean generating = new AtomicBoolean(false);
    private static Thread genThread;

    private static class ModelEntry {
        final String providerId; final String label; final String modelId;
        ModelEntry(String pid, String lab, String mid){ providerId=pid; label=lab; modelId=mid; }
        String display(){ return label + " / " + (modelId.length()>36?modelId.substring(0,36)+"...":modelId); }
    }

    public static JPanel build_panel() {
        long t0 = System.currentTimeMillis();
        owlcat_video_logger.info("panel: build_panel start");
        owlcat_provider_store.load();
        timeline = new owlcat_video_timeline_model();
        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setOpaque(false);
        root.setBackground(BG_BASE());
        root.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel glass = new JPanel(new BorderLayout(8, 8)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(spawner.app_theme.glassPanelBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g2.setColor(BORDER());
                g2.drawRoundRect(0, 0, getWidth()-1, getHeight()-1, 16, 16);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        glass.setOpaque(false);
        glass.setBorder(new EmptyBorder(10, 10, 10, 10));

        glass.add(buildHeader(), BorderLayout.NORTH);

        // Center: 3-column Premiere
        JSplitPane centerSplit = buildCenter();
        glass.add(centerSplit, BorderLayout.CENTER);

        // Timeline + bottom gen bar
        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.setOpaque(false);
        timelineView = new TimelineView(timeline);
        JScrollPane timelineScroll = new JScrollPane(timelineView,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        timelineScroll.setBorder(BorderFactory.createLineBorder(spawner.app_theme.separator(), 1, true));
        timelineScroll.getHorizontalScrollBar().setUnitIncrement(24);
        timelineScroll.setPreferredSize(new Dimension(800, 190));
        JPanel timelineWrap = new JPanel(new BorderLayout(0, 0));
        timelineWrap.setOpaque(false);
        timelineWrap.add(buildTimelineToolbar(), BorderLayout.NORTH);
        timelineWrap.add(timelineScroll, BorderLayout.CENTER);
        south.add(timelineWrap, BorderLayout.CENTER);
        south.add(buildGenerationBar(), BorderLayout.SOUTH);

        JSplitPane vert = new JSplitPane(JSplitPane.VERTICAL_SPLIT, centerSplit, south);
        vert.setOpaque(false); vert.setBorder(null); vert.setDividerSize(6);
        vert.setResizeWeight(0.62); vert.setDividerLocation(460);
        vert.setContinuousLayout(true);
        glass.add(vert, BorderLayout.SOUTH);

        // Actually center vs south: we used BorderLayout, need correct. Rebuild: glass center is vert
        glass.remove(centerSplit);
        glass.add(vert, BorderLayout.CENTER);

        root.add(glass, BorderLayout.CENTER);
        rootPanel = root;

        SwingUtilities.invokeLater(() -> {
            long ms = System.currentTimeMillis() - t0;
            refreshLlmCombo();
            refreshVideoProvidersPanel();
            updateRuntimeChip();
            loadProjectFromCache();
            timelineView.repaint();
            owlcat_video_logger.perf("panel: build_panel", ms, "ready");
        });
        // keyboard: space play/pause when focus not in text
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "togglePlay");
        root.getActionMap().put("togglePlay", new AbstractAction(){ public void actionPerformed(ActionEvent e){ if(promptInput!=null && promptInput.isFocusOwner()) return; togglePlay(); }});

        return root;
    }

    private static JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(10, 6));
        p.setOpaque(false);

        // Title row
        JPanel titleRow = new JPanel(new BorderLayout(8,0));
        titleRow.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        JLabel icon = new JLabel(paintedIcon(22, 22, ACCENT()));
        left.add(icon);
        JLabel title = new JLabel("OwlCat Video");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(TEXT_MAIN());
        left.add(title);
        JLabel sub = new JLabel("mini premiere  *  OpenMontage  *  API keys  *  no GPU needed");
        sub.setFont(new Font("Consolas", Font.PLAIN, 10));
        sub.setForeground(TEXT_DIM());
        left.add(sub);
        titleRow.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6,0));
        right.setOpaque(false);
        runtimeChip = new JLabel("runtime: probing...");
        runtimeChip.setFont(FONT_MONO);
        runtimeChip.setForeground(TEXT_FAINT());
        runtimeChip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(spawner.app_theme.innerBorder(),1,true),
                new EmptyBorder(3,8,3,8)));
        right.add(runtimeChip);

        stateChip = new JLabel("IDLE");
        stateChip.setFont(FONT_MONO_BOLD);
        stateChip.setForeground(spawner.app_theme.muted());
        stateChip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(spawner.app_theme.withAlpha(spawner.app_theme.muted(), 70),1,true),
                new EmptyBorder(4,10,4,10)));
        right.add(stateChip);

        JButton settingsBtn = miniButton("Keys", "Manage video API keys (Fal, Google, Runway...)");
        settingsBtn.addActionListener(e -> showVideoKeysDialog());
        right.add(settingsBtn);

        JButton diagBtn = miniButton("Diag", "Runtime diagnostics");
        diagBtn.addActionListener(e -> showDiagnostics());
        right.add(diagBtn);

        titleRow.add(right, BorderLayout.EAST);
        p.add(titleRow, BorderLayout.NORTH);

        // Project row + transport
        JPanel projRow = glassCard();
        projRow.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4,6,4,6); gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx=0; gbc.gridy=0; gbc.weightx=0;
        JLabel pl = new JLabel("Project"); pl.setFont(FONT_UI_BOLD); pl.setForeground(TEXT_DIM());
        projRow.add(pl, gbc);

        projectField = new JTextField();
        projectField.setFont(FONT_MONO);
        projectField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Select project folder - renders to ApkBox_Environment/Resources/owlcat_tools/projects/<slug>/");
        String cached = cacheManager!=null?cacheManager.read_from_cache("owlcat_video_project"):null;
        if(cached!=null) projectField.setText(cached);
        gbc.gridx=1; gbc.weightx=1.0;
        projRow.add(projectField, gbc);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT,6,0)); btns.setOpaque(false);
        JButton browse = styledBtn("Browse", ACCENT()); browse.addActionListener(e -> chooseProject());
        JButton set = styledBtn("Set", ACCENT()); set.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF");
        set.addActionListener(e -> setProjectFromField());
        btns.add(browse); btns.add(set);
        gbc.gridx=2; gbc.weightx=0; projRow.add(btns, gbc);

        // transport
        JPanel transport = new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0)); transport.setOpaque(false);
        JButton jumpStart = transportBtn("|<", "Go to start (Home)");
        jumpStart.addActionListener(e -> { timeline.setPlayhead(0); previewSync(); });
        JButton back = transportBtn("<<", "-1s");
        back.addActionListener(e -> { timeline.setPlayhead(Math.max(0, timeline.getPlayhead()-1.0)); previewSync(); });
        playBtn = transportBtn(">", "Play/Pause (Space)");
        playBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        playBtn.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF; arc: 8");
        playBtn.addActionListener(e -> togglePlay());
        JButton fwd = transportBtn(">>", "+1s");
        fwd.addActionListener(e -> { timeline.setPlayhead(Math.min(timeline.getDuration(), timeline.getPlayhead()+1.0)); previewSync(); });
        JButton jumpEnd = transportBtn(">|", "Go to end (End)");
        jumpEnd.addActionListener(e -> { timeline.setPlayhead(timeline.getDuration()); previewSync(); });
        timecodeLabel = new JLabel(formatTimecode(0));
        timecodeLabel.setFont(new Font("Consolas", Font.BOLD, 13));
        timecodeLabel.setForeground(ACCENT2());
        timecodeLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(spawner.app_theme.withAlpha(spawner.app_theme.accent2(), 40),1,true),
                new EmptyBorder(4,8,4,8)));
        transport.add(jumpStart); transport.add(back); transport.add(playBtn); transport.add(fwd); transport.add(jumpEnd);
        transport.add(Box.createHorizontalStrut(6)); transport.add(timecodeLabel);
        gbc.gridx=3; gbc.weightx=0; projRow.add(transport, gbc);

        gbc.gridx=0; gbc.gridy=1; gbc.gridwidth=4; gbc.weightx=1.0;
        projectStatus = new JLabel("No project set - pick a folder to enable renders");
        projectStatus.setFont(new Font("Consolas", Font.ITALIC, 11)); projectStatus.setForeground(spawner.app_theme.warn());
        projRow.add(projectStatus, gbc);

        JPanel hintCard = buildHintCard();
        JPanel northWrap = new JPanel(new BorderLayout(0, 6));
        northWrap.setOpaque(false);
        northWrap.add(hintCard, BorderLayout.NORTH);
        northWrap.add(projRow, BorderLayout.CENTER);
        p.add(northWrap, BorderLayout.CENTER);
        return p;
    }

    private static JPanel buildHintCard() {
        JPanel card = new JPanel(new BorderLayout(6, 0)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(spawner.app_theme.glassCardBg());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.setColor(spawner.app_theme.withAlpha(spawner.app_theme.accent(), 45));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        card.setOpaque(false);
        card.setBorder(new EmptyBorder(6, 8, 6, 8));

        JLabel title = new JLabel("Quick start  *  Keys  *  Use  *  Features");
        title.setFont(new Font("Segoe UI", Font.BOLD, 11));
        title.setForeground(spawner.app_theme.brand2());
        card.add(title, BorderLayout.NORTH);

        JTextArea hint = new JTextArea();
        hint.setEditable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setFont(new Font("Consolas", Font.PLAIN, 10));
        hint.setForeground(spawner.app_theme.text());
        hint.setBackground(spawner.app_theme.panelBg());
        hint.setBorder(new EmptyBorder(4, 6, 4, 6));
        hint.setText(
                "GET KEYS: Pexels/Pixabay are free (no cost) - click Get Key > create free account > copy key. "
                + "Fal.ai (one key unlocks FLUX, Kling, Veo, Seedance) $0.03-0.07/s > fal.ai/dashboard/keys. "
                + "Google AI (Imagen + Veo + 700+ TTS voices, free tier) > aistudio.google.com/apikey. "
                + "Add multiple keys per provider - on 429 rate-limit the harness auto-rotates to the next key.\n"
                + "USE: Set Project folder > Import media to Bin or just type a prompt > pick Pipeline/Aspect/Duration > Generate (LLM plans via OpenMontage) > Preview > Export. "
                + "Timeline is fully editable; Quick Render concatenates via FFmpeg.\n"
                + "FEATURES: Text-to-video / image-to-video / stock real footage, 8+ video engines, 700+ TTS voices, TikTok word-level captions, TikTok/YouTube/1:1/21:9 profiles, Remotion/HyperFrames/FFmpeg, no GPU needed - all cloud + CPU."
        );
        JScrollPane sp = new JScrollPane(hint, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createLineBorder(spawner.app_theme.separator(), 1, true));
        sp.setPreferredSize(new Dimension(400, 88));
        sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 88));
        sp.getViewport().setOpaque(false);
        sp.setOpaque(false);
        card.add(sp, BorderLayout.CENTER);
        card.setPreferredSize(new Dimension(400, 112));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 112));
        owlcat_video_logger.debug("panel: hint card built");
        return card;
    }

    private static JSplitPane buildCenter() {
        // Left: Bin + Effects + Video providers
        JPanel leftCol = new JPanel(new BorderLayout(6,6)); leftCol.setOpaque(false);

        JPanel binCard = glassCard();
        binCard.setLayout(new BorderLayout(0,6));
        JLabel binTitle = new JLabel("Project Bin");
        binTitle.setFont(FONT_UI_BOLD); binTitle.setForeground(TEXT_DIM()); binTitle.setBorder(new EmptyBorder(2,4,2,4));
        binCard.add(binTitle, BorderLayout.NORTH);
        binModel = new DefaultListModel<>();
        binList = new JList<>(binModel);
        binList.setFont(FONT_MONO); binList.setBackground(spawner.app_theme.panelBg()); binList.setForeground(TEXT_MAIN());
        binList.setSelectionBackground(spawner.app_theme.withAlpha(spawner.app_theme.accent(), 90)); binList.setVisibleRowCount(8);
        binList.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int idx,boolean s,boolean f){
                super.getListCellRendererComponent(l,v,idx,s,f);
                setBorder(new EmptyBorder(4,8,4,8));
                if(v!=null){
                    String name = v.toString();
                    if(name.endsWith(".mp4")||name.endsWith(".mov")) setForeground(spawner.app_theme.brand());
                    else if(name.endsWith(".mp3")||name.endsWith(".wav")) setForeground(ACCENT2());
                    else if(name.endsWith(".srt")||name.endsWith(".vtt")) setForeground(CLIP_CAP());
                    else if(name.endsWith(".png")||name.endsWith(".jpg")) setForeground(ACCENT3());
                }
                return this;
            }
        });
        binList.addMouseListener(new MouseAdapter(){ public void mouseClicked(MouseEvent e){ if(e.getClickCount()==2){ String sel=binList.getSelectedValue(); if(sel!=null) appendToLog("Bin double-click: "+sel,"debug"); } }});
        JScrollPane binScroll = new JScrollPane(binList); binScroll.setBorder(BorderFactory.createLineBorder(spawner.app_theme.separator(),1)); binScroll.setPreferredSize(new Dimension(220,140));
        binCard.add(binScroll, BorderLayout.CENTER);
        JPanel binBtns = new JPanel(new FlowLayout(FlowLayout.LEFT,4,2)); binBtns.setOpaque(false);
        JButton importBtn = miniButton("+ Import", "Import media into bin");
        importBtn.addActionListener(e -> importMedia());
        JButton clearBtn = miniButton("Clear", "Clear bin");
        clearBtn.addActionListener(e -> { binModel.clear(); owlcat_video_logger.info("bin: cleared"); });
        JButton refreshBin = miniButton("Refresh", "Scan project assets");
        refreshBin.addActionListener(e -> refreshBinFromProject());
        binBtns.add(importBtn); binBtns.add(refreshBin); binBtns.add(clearBtn);
        binCard.add(binBtns, BorderLayout.SOUTH);

        JPanel providersCard = glassCard();
        providersCard.setLayout(new BorderLayout(0,4));
        JLabel provTitle = new JLabel("Video Providers");
        provTitle.setFont(FONT_UI_BOLD); provTitle.setForeground(TEXT_DIM()); provTitle.setBorder(new EmptyBorder(2,4,2,4));
        providersCard.add(provTitle, BorderLayout.NORTH);
        videoProvidersSummary = new JLabel("0/"+owlcat_video_config.CATALOG.size()+" keys");
        videoProvidersSummary.setFont(FONT_MONO); videoProvidersSummary.setForeground(TEXT_FAINT());
        providersCard.add(videoProvidersSummary, BorderLayout.SOUTH);
        videoProvidersPanel = new JPanel(); videoProvidersPanel.setLayout(new BoxLayout(videoProvidersPanel, BoxLayout.Y_AXIS));
        videoProvidersPanel.setOpaque(false); videoProvidersPanel.setBorder(new EmptyBorder(4,4,4,4));
        JScrollPane provScroll = new JScrollPane(videoProvidersPanel); provScroll.setBorder(null); provScroll.setOpaque(false); provScroll.getViewport().setOpaque(false);
        provScroll.setPreferredSize(new Dimension(220,160));
        providersCard.add(provScroll, BorderLayout.CENTER);

        leftCol.add(binCard, BorderLayout.CENTER);
        leftCol.add(providersCard, BorderLayout.SOUTH);

        // Center: Preview Monitor (Premiere Program Monitor style)
        previewView = new PreviewView(timeline);
        JPanel previewWrap = glassCard();
        previewWrap.setLayout(new BorderLayout(0,6));
        JLabel previewTitle = new JLabel("Program Monitor  *  1920x1080  30fps");
        previewTitle.setFont(FONT_UI_BOLD); previewTitle.setForeground(TEXT_DIM());
        previewWrap.add(previewTitle, BorderLayout.NORTH);
        previewWrap.add(previewView, BorderLayout.CENTER);
        JPanel previewControls = new JPanel(new FlowLayout(FlowLayout.CENTER,6,2)); previewControls.setOpaque(false);
        JLabel previewHint = new JLabel("Preview * drag playhead or use Space - FFmpeg preview here when clip has video");
        previewHint.setFont(new Font("Consolas", Font.PLAIN, 9)); previewHint.setForeground(TEXT_FAINT());
        previewControls.add(previewHint);
        previewWrap.add(previewControls, BorderLayout.SOUTH);

        // Right: Inspector + chat
        JPanel rightCol = new JPanel(new BorderLayout(6,6)); rightCol.setOpaque(false);

        JPanel inspector = glassCard();
        inspector.setLayout(new BorderLayout(0,6));
        JLabel inspTitle = new JLabel("Inspector  *  Generation");
        inspTitle.setFont(FONT_UI_BOLD); inspTitle.setForeground(TEXT_DIM()); inspTitle.setBorder(new EmptyBorder(2,4,2,4));
        inspector.add(inspTitle, BorderLayout.NORTH);
        JPanel inspForm = new JPanel(new GridBagLayout()); inspForm.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints(); gbc.insets=new Insets(4,6,4,6); gbc.fill=GridBagConstraints.HORIZONTAL;

        gbc.gridx=0; gbc.gridy=0; gbc.weightx=0; JLabel pl=new JLabel("Pipeline"); pl.setFont(FONT_UI); pl.setForeground(TEXT_DIM()); inspForm.add(pl,gbc);
        pipelineCombo = new JComboBox<>(new String[]{"animated-explainer","cinematic","animation","documentary-montage","hybrid","talking-head"});
        pipelineCombo.setFont(FONT_MONO); pipelineCombo.setSelectedItem("cinematic");
        gbc.gridx=1; gbc.weightx=1.0; inspForm.add(pipelineCombo,gbc);

        gbc.gridx=0; gbc.gridy=1; gbc.weightx=0; JLabel al=new JLabel("Aspect"); al.setFont(FONT_UI); al.setForeground(TEXT_DIM()); inspForm.add(al,gbc);
        aspectCombo = new JComboBox<>(new String[]{"16:9 1920x1080","9:16 1080x1920 (Shorts/Reels)","1:1 1080x1080","21:9 2560x1080 (Cinematic)"});
        aspectCombo.setFont(FONT_MONO);
        gbc.gridx=1; gbc.weightx=1.0; inspForm.add(aspectCombo,gbc);

        gbc.gridx=0; gbc.gridy=2; gbc.weightx=0; JLabel dl=new JLabel("Duration"); dl.setFont(FONT_UI); dl.setForeground(TEXT_DIM()); inspForm.add(dl,gbc);
        durationCombo = new JComboBox<>(new String[]{"15s","30s","45s","60s","90s"});
        durationCombo.setFont(FONT_MONO); durationCombo.setSelectedItem("30s");
        durationCombo.addActionListener(e -> { String sel=(String)durationCombo.getSelectedItem(); if(sel!=null){ int secs=Integer.parseInt(sel.replace("s","")); timeline.setDuration(secs+2); timelineView.repaint(); }});
        gbc.gridx=1; gbc.weightx=1.0; inspForm.add(durationCombo,gbc);

        gbc.gridx=0; gbc.gridy=3; gbc.gridwidth=2;
        captionsCheck = new JCheckBox("Burn captions (word-level, TikTok style)", true);
        captionsCheck.setFont(FONT_UI); captionsCheck.setForeground(TEXT_MAIN()); captionsCheck.setOpaque(false);
        inspForm.add(captionsCheck,gbc);
        gbc.gridy=4;
        musicCheck = new JCheckBox("Auto music (Suno / stock)", true);
        musicCheck.setFont(FONT_UI); musicCheck.setForeground(TEXT_MAIN()); musicCheck.setOpaque(false);
        inspForm.add(musicCheck,gbc);

        inspector.add(inspForm, BorderLayout.CENTER);

        // Chat / log (agent output)
        JPanel chatCard = glassCard();
        chatCard.setLayout(new BorderLayout(0,4));
        JLabel chatTitle = new JLabel("Agent Log * prompts > pipeline > render");
        chatTitle.setFont(FONT_UI_BOLD); chatTitle.setForeground(TEXT_DIM()); chatTitle.setBorder(new EmptyBorder(2,4,2,4));
        chatCard.add(chatTitle, BorderLayout.NORTH);
        chatContainer = new JTextArea();
        chatContainer.setFont(FONT_MONO); chatContainer.setForeground(TEXT_MAIN());
        chatContainer.setBackground(spawner.app_theme.panelBg()); chatContainer.setEditable(false);
        chatContainer.setLineWrap(true); chatContainer.setWrapStyleWord(true);
        chatContainer.setBorder(new EmptyBorder(6,8,6,8));
        chatContainer.setText("Ready. Type a prompt below and press Generate.\nExample: \"Make a 30s cinematic trailer about quantum cities - hero VO, stock + generated, captions on\"\n");
        chatScroll = new JScrollPane(chatContainer); chatScroll.setBorder(BorderFactory.createLineBorder(spawner.app_theme.separator(),1));
        chatScroll.setPreferredSize(new Dimension(320, 180));
        chatCard.add(chatScroll, BorderLayout.CENTER);

        JSplitPane rightSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, inspector, chatCard);
        rightSplit.setOpaque(false); rightSplit.setBorder(null); rightSplit.setDividerSize(6); rightSplit.setResizeWeight(0.42); rightSplit.setDividerLocation(210);
        rightCol.add(rightSplit, BorderLayout.CENTER);

        JSplitPane centerSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCol, previewWrap);
        centerSplit.setOpaque(false); centerSplit.setBorder(null); centerSplit.setDividerSize(6); centerSplit.setResizeWeight(0.28); centerSplit.setDividerLocation(250);
        JSplitPane outer = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, centerSplit, rightCol);
        outer.setOpaque(false); outer.setBorder(null); outer.setDividerSize(6); outer.setResizeWeight(0.66); outer.setDividerLocation(760);
        return outer;
    }

    private static JPanel buildTimelineToolbar() {
        JPanel bar = new JPanel(new BorderLayout(6,0));
        bar.setOpaque(false); bar.setBorder(new EmptyBorder(4,0,4,0));
        JLabel t = new JLabel("Timeline");
        t.setFont(FONT_UI_BOLD); t.setForeground(TEXT_DIM());
        bar.add(t, BorderLayout.WEST);
        JPanel c = new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0)); c.setOpaque(false);
        JButton addVideo = miniButton("+ Clip", "Add clip at playhead");
        addVideo.addActionListener(e -> {
            double ph = timeline.getPlayhead();
            owlcat_video_timeline_model.Track v1 = timeline.getTracks().get(0);
            v1.clips.add(new owlcat_video_timeline_model.Clip(owlcat_video_timeline_model.ClipType.VIDEO, "Clip "+(v1.clips.size()+1), ph, 2.5));
            owlcat_video_logger.info("timeline: added clip at "+ph+" total="+timeline.totalClips());
            timelineView.repaint();
        });
        JButton addCap = miniButton("+ Cap", "Add caption block");
        addCap.addActionListener(e -> {
            double ph = timeline.getPlayhead();
            owlcat_video_timeline_model.Track cap = timeline.getTracks().get(timeline.getTracks().size()-1);
            cap.clips.add(new owlcat_video_timeline_model.Clip(owlcat_video_timeline_model.ClipType.CAPTION, "Cap", ph, 3.0));
            timelineView.repaint();
        });
        JButton zoomIn = miniButton("Zoom +", "Zoom in");
        zoomIn.addActionListener(e -> { timeline.setZoom(timeline.getZoom()+4); timelineView.repaint(); });
        JButton zoomOut = miniButton("Zoom -", "Zoom out");
        zoomOut.addActionListener(e -> { timeline.setZoom(timeline.getZoom()-4); timelineView.repaint(); });
        JButton snapBtn = miniButton("Snap", "Snap: "+timeline.snap(timeline.getPlayhead()));
        snapBtn.addActionListener(e -> {
            double s = timeline.snap(timeline.getPlayhead());
            timeline.setPlayhead(s); previewSync();
        });
        JButton fitBtn = miniButton("Fit", "Fit timeline");
        fitBtn.addActionListener(e -> { double fit = timelineView.getWidth() / Math.max(10, timeline.getDuration()+2); timeline.setZoom(Math.max(6, Math.min(40, fit))); timelineView.repaint(); });
        c.add(addVideo); c.add(addCap); c.add(zoomIn); c.add(zoomOut); c.add(fitBtn);
        bar.add(c, BorderLayout.EAST);
        return bar;
    }

    private static JPanel buildGenerationBar() {
        JPanel wrapper = new JPanel(new BorderLayout(8,8));
        wrapper.setOpaque(false);
        JPanel inputCard = new JPanel(new BorderLayout(8,8)){
            @Override protected void paintComponent(Graphics g){
                Graphics2D g2=(Graphics2D)g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(BG_CARD()); g2.fillRoundRect(0,0,getWidth(),getHeight(),12,12);
                g2.setColor(BORDER_STRONG()); g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);
                g2.dispose(); super.paintComponent(g);
            }
        };
        inputCard.setOpaque(false); inputCard.setBorder(new EmptyBorder(8,10,8,10));

        JLabel promptLbl = new JLabel("Prompt  - describe your video");
        promptLbl.setFont(new Font("Segoe UI", Font.BOLD, 11)); promptLbl.setForeground(TEXT_DIM());
        inputCard.add(promptLbl, BorderLayout.NORTH);

        promptInput = new JTextArea(2, 40);
        promptInput.setFont(new Font("Consolas", Font.PLAIN, 12));
        promptInput.setForeground(TEXT_MAIN()); promptInput.setBackground(spawner.app_theme.ui("TextArea.background", spawner.app_theme.panelBg()));
        promptInput.setCaretColor(ACCENT2()); promptInput.setLineWrap(true); promptInput.setWrapStyleWord(true);
        promptInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Example: Create a 30s anime trailer about a floating library at golden hour - use Kling via Fal, add captions, epic music");
        promptInput.putClientProperty(FlatClientProperties.STYLE, "arc: 10");
        promptInput.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(spawner.app_theme.withAlpha(spawner.app_theme.accent(), 80),1,true),
                new EmptyBorder(8,10,8,10)));
        JScrollPane inputScroll = new JScrollPane(promptInput); inputScroll.setBorder(null); inputScroll.setOpaque(false); inputScroll.getViewport().setOpaque(false);
        inputCard.add(inputScroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(8,6)); bottom.setOpaque(false);
        JPanel leftCtrl = new JPanel(new FlowLayout(FlowLayout.LEFT,6,4)); leftCtrl.setOpaque(false);
        JLabel llmLbl = new JLabel("LLM"); llmLbl.setFont(FONT_UI_BOLD); llmLbl.setForeground(TEXT_DIM()); leftCtrl.add(llmLbl);
        llmProviderCombo = new JComboBox<>(); llmProviderCombo.setFont(FONT_MONO);
        llmProviderCombo.setRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
                super.getListCellRendererComponent(l,v,i,s,f);
                if(v instanceof owlcat_provider_config){ owlcat_provider_config c=(owlcat_provider_config)v; setText(c.label+" ["+c.cached_models.size()+"]"); }
                return this;
            }
        });
        llmProviderCombo.addActionListener(e -> onLlmProviderChanged());
        leftCtrl.add(llmProviderCombo);
        llmModelBtn = new JButton("Select model..."); llmModelBtn.setFont(FONT_MONO);
        llmModelBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; borderColor: $Component.accentColor");
        llmModelBtn.addActionListener(e -> showLlmModelPopup(llmModelBtn));
        leftCtrl.add(llmModelBtn);
        JButton refreshModels = miniButton("Refresh", "Fetch models");
        refreshModels.addActionListener(e -> refreshCurrentLlmModels());
        leftCtrl.add(refreshModels);
        bottom.add(leftCtrl, BorderLayout.WEST);

        JPanel rightCtrl = new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0)); rightCtrl.setOpaque(false);
        generateBtn = new JButton("GENERATE");
        generateBtn.setFont(new Font("Segoe UI", Font.BOLD, 12)); generateBtn.setPreferredSize(new Dimension(120,32));
        generateBtn.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF; arc: 10");
        generateBtn.addActionListener(e -> triggerGenerate());
        stopBtn = new JButton("Stop"); stopBtn.setFont(FONT_UI_BOLD); stopBtn.setPreferredSize(new Dimension(80,32));
        stopBtn.putClientProperty(FlatClientProperties.STYLE, "borderColor: #FF4D5E; foreground: #FF4D5E; arc: 10");
        stopBtn.setVisible(false); stopBtn.addActionListener(e -> stopGenerate());
        renderBtn = miniButton("Quick Render", "FFmpeg concat preview (no AI)");
        renderBtn.addActionListener(e -> quickRender());
        exportBtn = miniButton("Export", "Export timeline to MP4 via FFmpeg");
        exportBtn.addActionListener(e -> exportTimeline());
        rightCtrl.add(renderBtn); rightCtrl.add(exportBtn); rightCtrl.add(stopBtn); rightCtrl.add(generateBtn);
        bottom.add(rightCtrl, BorderLayout.EAST);

        JPanel southHint = new JPanel(new BorderLayout()); southHint.setOpaque(false);
        JLabel hint = new JLabel("Enter = generate  *  Space = play/pause  *  drag playhead  *  API keys unlock full generation");
        hint.setFont(new Font("Consolas", Font.PLAIN, 9)); hint.setForeground(TEXT_FAINT());
        southHint.add(hint, BorderLayout.WEST);
        southHint.setBorder(new EmptyBorder(2,0,0,0));
        bottom.add(southHint, BorderLayout.SOUTH);

        wrapper.add(inputCard, BorderLayout.CENTER);
        wrapper.add(bottom, BorderLayout.SOUTH);
        return wrapper;
    }

    // ---- helpers ----
    private static JPanel glassCard(){
        JPanel p = new JPanel(){ @Override protected void paintComponent(Graphics g){
            Graphics2D g2=(Graphics2D)g.create(); g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(BG_CARD()); g2.fillRoundRect(0,0,getWidth(),getHeight(),12,12);
            g2.setColor(BORDER()); g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);
            g2.dispose(); super.paintComponent(g);
        }};
        p.setOpaque(false); p.setBorder(new EmptyBorder(8,8,8,8)); return p;
    }
    private static JButton styledBtn(String t, Color c){
        JButton b=new JButton(t); b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 10; borderColor: $Component.accentColor");
        b.setFocusPainted(false); return b;
    }
    private static JButton miniButton(String t, String tip){
        JButton b=new JButton(t); b.setFont(new Font("Segoe UI", Font.PLAIN, 10)); b.setMargin(new Insets(2,6,2,6));
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderColor: $Component.accentColor");
        b.setToolTipText(tip); b.setFocusPainted(false); return b;
    }
    private static JButton transportBtn(String t, String tip){
        JButton b=new JButton(t); b.setFont(FONT_MONO_BOLD); b.setPreferredSize(new Dimension(42,28));
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderColor: $Component.accentColor");
        b.setToolTipText(tip); b.setFocusPainted(false); return b;
    }
    private static Icon paintedIcon(int w, int h, Color c){
        return new Icon(){
            public int getIconWidth(){return w;} public int getIconHeight(){return h;}
            public void paintIcon(Component cmp, Graphics g, int x, int y){
                Graphics2D g2=(Graphics2D)g.create(); g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c); g2.fillRoundRect(x,y,w,h,6,6);
                g2.setColor(Color.WHITE); g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
                FontMetrics fm=g2.getFontMetrics(); String s="OV";
                g2.drawString(s, x+(w-fm.stringWidth(s))/2, y+(h+fm.getAscent())/2-2);
                g2.dispose();
            }
        };
    }
    private static String formatTimecode(double sec){
        int s=(int)sec; int ms=(int)((sec-s)*1000);
        return String.format(Locale.ROOT, "%02d:%02d.%03d", s/60, s%60, ms);
    }

    // ---- project ----
    private static void chooseProject(){
        JFileChooser fc=new JFileChooser(); fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Select OwlCat Video Project Root");
        String cur=projectField.getText().trim();
        if(!cur.isEmpty()){ File f=new File(cur); if(f.exists()) fc.setCurrentDirectory(f.isDirectory()?f:f.getParentFile());}
        else { File def=new File(local_storage.get_default_path()); if(def.exists()) fc.setCurrentDirectory(def); }
        if(fc.showOpenDialog(projectField)==JFileChooser.APPROVE_OPTION){
            projectField.setText(fc.getSelectedFile().getAbsolutePath());
            setProjectFromField();
        }
    }
    private static void setProjectFromField(){
        String path=projectField.getText().trim();
        if(path.isEmpty()){ currentProjectRoot=null; if(cacheManager!=null)cacheManager.write_to_cache("owlcat_video_project",""); projectStatus.setText("No project set - pick a folder"); projectStatus.setForeground(spawner.app_theme.warn()); owlcat_video_logger.warn("panel: project cleared"); return; }
        File f=new File(path); if(!f.exists()||!f.isDirectory()){ projectStatus.setText("Invalid folder"); projectStatus.setForeground(spawner.app_theme.bad()); return; }
        currentProjectRoot=f; if(cacheManager!=null)cacheManager.write_to_cache("owlcat_video_project", f.getAbsolutePath());
        projectStatus.setText("Project: "+f.getAbsolutePath()); projectStatus.setForeground(spawner.app_theme.good());
        owlcat_video_logger.info("panel: project set "+f.getAbsolutePath());
        appendToLog("OwlCat Video project set: "+f.getAbsolutePath(),"result");
        refreshBinFromProject();
    }
    private static void loadProjectFromCache(){
        String cached=cacheManager!=null?cacheManager.read_from_cache("owlcat_video_project"):null;
        if(cached!=null && !cached.isEmpty()){
            File f=new File(cached); if(f.isDirectory()){ currentProjectRoot=f; projectField.setText(cached); projectStatus.setText("Project: "+f.getAbsolutePath()); projectStatus.setForeground(spawner.app_theme.good()); refreshBinFromProject(); }
        }
    }
    private static void refreshBinFromProject(){
        if(currentProjectRoot==null || binModel==null) return;
        new Thread(() -> {
            File root=currentProjectRoot;
            List<String> found=new ArrayList<>();
            try{
                java.nio.file.Files.walk(root.toPath(), 3).forEach(p->{
                    if(found.size()>200) return;
                    File ff=p.toFile(); if(ff.isFile()){
                        String n=ff.getName().toLowerCase();
                        if(n.endsWith(".mp4")||n.endsWith(".mov")||n.endsWith(".png")||n.endsWith(".jpg")||n.endsWith(".jpeg")||n.endsWith(".mp3")||n.endsWith(".wav")||n.endsWith(".srt")||n.endsWith(".vtt"))
                            found.add(ff.getAbsolutePath());
                    }
                });
            }catch(Exception e){ owlcat_video_logger.warn("bin scan failed "+e.getMessage()); }
            SwingUtilities.invokeLater(() -> {
                binModel.clear(); for(String s:found) binModel.addElement(s);
                owlcat_video_logger.debug("bin: scanned "+found.size()+" media files");
            });
        }, "owlcat-video-bin-scan").start();
    }
    private static void importMedia(){
        String last = cacheManager != null ? cacheManager.read_from_cache("owlcat_video_last_media_dir") : null;
        if (last == null) last = projectField.getText();
        JFileChooser fc= local_storage.chooser(last, JFileChooser.FILES_ONLY, "Import media");
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter("Media (mp4,mov,png,jpg,mp3,wav,srt)","mp4","mov","png","jpg","jpeg","mp3","wav","srt","vtt"));
        if(fc.showOpenDialog(rootPanel)==JFileChooser.APPROVE_OPTION){
            if (cacheManager != null && fc.getSelectedFiles().length > 0) {
                cacheManager.write_to_cache("owlcat_video_last_media_dir", fc.getSelectedFiles()[0].getAbsolutePath());
            }
            for(File f: fc.getSelectedFiles()){
                binModel.addElement(f.getAbsolutePath());
                owlcat_video_logger.info("bin: imported "+f.getName());
            }
            appendToLog("Imported "+fc.getSelectedFiles().length+" files into bin","result");
        }
    }

    // ---- preview/play ----
    private static void togglePlay(){
        if(isPlaying){ stopPlay(); } else { startPlay(); }
    }
    private static void startPlay(){
        if(isPlaying) return;
        isPlaying=true; playheadBeforePlay=timeline.getPlayhead();
        playBtn.setText("||"); stateChip.setText("PLAY"); stateChip.setForeground(spawner.app_theme.good());
        owlcat_video_logger.debug("transport: play from "+playheadBeforePlay);
        playTimer=new javax.swing.Timer(33, e -> {
            double ph=timeline.getPlayhead()+0.033;
            if(ph >= timeline.getDuration()){ ph=timeline.getDuration(); stopPlay(); }
            timeline.setPlayhead(ph); previewSync();
        });
        playTimer.start();
    }
    private static void stopPlay(){
        isPlaying=false;
        if(playTimer!=null){ playTimer.stop(); playTimer=null; }
        playBtn.setText(">"); stateChip.setText("IDLE"); stateChip.setForeground(spawner.app_theme.muted());
        owlcat_video_logger.debug("transport: stop at "+timeline.getPlayhead());
    }
    private static void previewSync(){
        timecodeLabel.setText(formatTimecode(timeline.getPlayhead()));
        if(timelineView!=null) timelineView.repaint();
        if(previewView!=null) previewView.repaint();
    }

    // ---- providers ----
    private static void refreshLlmCombo(){
        if(llmProviderCombo==null) return;
        Object prev=llmProviderCombo.getSelectedItem();
        String prevId= prev instanceof owlcat_provider_config ? ((owlcat_provider_config)prev).id : null;
        llmProviderCombo.removeAllItems();
        List<owlcat_provider_config> enabled=owlcat_provider_store.enabled();
        List<owlcat_provider_config> all=owlcat_provider_store.all();
        List<owlcat_provider_config> toShow=enabled.isEmpty()?all:enabled;
        for(owlcat_provider_config c:toShow) llmProviderCombo.addItem(c);
        if(llmProviderCombo.getItemCount()==0){ llmModelBtn.setText("No LLM provider"); return; }
        boolean restored=false;
        if(prevId!=null) for(int i=0;i<llmProviderCombo.getItemCount();i++) if(llmProviderCombo.getItemAt(i).id.equals(prevId)){ llmProviderCombo.setSelectedIndex(i); restored=true; break; }
        if(!restored){
            String cached=cacheManager!=null?cacheManager.read_from_cache("owlcat_video_llm_provider"):null;
            if(cached!=null) for(int i=0;i<llmProviderCombo.getItemCount();i++) if(llmProviderCombo.getItemAt(i).id.equals(cached)){ llmProviderCombo.setSelectedIndex(i); restored=true; break; }
        }
        if(!restored) llmProviderCombo.setSelectedIndex(0);
        onLlmProviderChanged();
    }
    private static void onLlmProviderChanged(){
        owlcat_provider_config sel=(owlcat_provider_config)llmProviderCombo.getSelectedItem();
        if(sel==null){ currentLlmModels.clear(); llmModelBtn.setText("Select provider"); selectedLlmModel=null; return; }
        if(cacheManager!=null) cacheManager.write_to_cache("owlcat_video_llm_provider", sel.id);
        List<String> models= sel.cached_models!=null?sel.cached_models:new ArrayList<>();
        currentLlmModels.clear(); for(String m:models) currentLlmModels.add(new ModelEntry(sel.id, sel.label, m));
        if(currentLlmModels.isEmpty()){ llmModelBtn.setText(sel.label+" - 0 models (Refresh)"); selectedLlmModel=null; return; }
        String cached=cacheManager!=null?cacheManager.read_from_cache("owlcat_video_llm_model"):null;
        ModelEntry pick=null;
        if(cached!=null) for(ModelEntry e:currentLlmModels) if(e.modelId.equals(cached) && e.providerId.equals(sel.id)){ pick=e; break; }
        if(pick==null) pick=currentLlmModels.get(0);
        selectedLlmModel=pick; llmModelBtn.setText(pick.display());
        if(cacheManager!=null) cacheManager.write_to_cache("owlcat_video_llm_model", pick.modelId);
    }
    private static void refreshCurrentLlmModels(){
        owlcat_provider_config sel=(owlcat_provider_config)llmProviderCombo.getSelectedItem();
        if(sel==null){ appendToLog("Select LLM provider first","warning"); return; }
        appendToLog("Refreshing models for "+sel.label+"...","debug");
        new Thread(() -> {
            try{
                List<String> models= owlcat_api_connections.listModels(sel);
                sel.cached_models=models; sel.model_count=models.size(); sel.last_verified_ms=System.currentTimeMillis(); sel.last_error=null;
                owlcat_provider_store.upsert(sel);
                SwingUtilities.invokeLater(() -> { onLlmProviderChanged(); refreshVideoProvidersPanel(); appendToLog("Refreshed "+sel.label+": "+models.size()+" models","result"); });
            }catch(Exception e){
                sel.last_error=e.getMessage(); owlcat_provider_store.upsert(sel);
                SwingUtilities.invokeLater(() -> { refreshVideoProvidersPanel(); appendToLog("Refresh failed ("+sel.label+"): "+e.getMessage(),"error"); });
            }
        }).start();
    }
    private static void showLlmModelPopup(Component invoker){
        if(currentLlmModels.isEmpty()){ JOptionPane.showMessageDialog(invoker,"No models. Click Refresh.","No models",JOptionPane.INFORMATION_MESSAGE); return; }
        JPopupMenu popup=new JPopupMenu(); popup.setLayout(new BorderLayout());
        popup.setBorder(BorderFactory.createLineBorder(spawner.app_theme.withAlpha(spawner.app_theme.accent(), 80),1,true));
        JTextField search=new JTextField(); search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,"Search models...");
        search.setFont(FONT_MONO); search.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,spawner.app_theme.withAlpha(spawner.app_theme.accent(), 40)), new EmptyBorder(6,8,6,8)));
        popup.add(search, BorderLayout.NORTH);
        DefaultListModel<ModelEntry> lm=new DefaultListModel<>(); for(ModelEntry e:currentLlmModels) lm.addElement(e);
        JList<ModelEntry> list=new JList<>(lm); list.setFont(FONT_MONO);
        list.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int idx,boolean s,boolean f){
                super.getListCellRendererComponent(l,v,idx,s,f);
                if(v instanceof ModelEntry){ ModelEntry e=(ModelEntry)v; setText(e.modelId); if(selectedLlmModel!=null && e.modelId.equals(selectedLlmModel.modelId)) { setText("\u25CF "+e.modelId); setForeground(spawner.app_theme.brand2()); } }
                setBorder(new EmptyBorder(4,8,4,8)); return this;
            }
        });
        if(selectedLlmModel!=null) for(int i=0;i<lm.size();i++) if(lm.get(i).modelId.equals(selectedLlmModel.modelId)){ list.setSelectedIndex(i); break; }
        JScrollPane sp=new JScrollPane(list); sp.setPreferredSize(new Dimension(Math.max(invoker.getWidth(),380),300)); sp.setBorder(null); popup.add(sp, BorderLayout.CENTER);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            private void filter(){ String q=search.getText().trim().toLowerCase(); lm.clear(); for(ModelEntry e:currentLlmModels) if(q.isEmpty()||e.modelId.toLowerCase().contains(q)) lm.addElement(e); }
            public void insertUpdate(javax.swing.event.DocumentEvent e){filter();} public void removeUpdate(javax.swing.event.DocumentEvent e){filter();} public void changedUpdate(javax.swing.event.DocumentEvent e){filter();}
        });
        list.addMouseListener(new MouseAdapter(){ public void mouseClicked(MouseEvent e){ ModelEntry sel=list.getSelectedValue(); if(sel!=null){ selectLlmModel(sel); popup.setVisible(false);} }});
        popup.show(invoker,0,invoker.getHeight());
        SwingUtilities.invokeLater(() -> search.requestFocusInWindow());
    }
    private static void selectLlmModel(ModelEntry e){ selectedLlmModel=e; llmModelBtn.setText(e.display()); if(cacheManager!=null) cacheManager.write_to_cache("owlcat_video_llm_model", e.modelId); owlcat_video_logger.info("panel: llm model selected "+e.label+" / "+e.modelId); }

    private static void refreshVideoProvidersPanel(){
        if(videoProvidersPanel==null) return;
        videoProvidersPanel.removeAll();
        int have=0;
        int totalKeys=0;
        for(owlcat_video_config.VideoProvider vp: owlcat_video_config.CATALOG){
            boolean has=owlcat_video_config.hasKey(vp);
            int cnt=owlcat_video_config.getKeyCount(vp);
            if(has) have++;
            totalKeys+=cnt;
            JPanel row=new JPanel(new BorderLayout(4,0)); row.setOpaque(false);
            row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(vp.isStockFree? spawner.app_theme.withAlpha(spawner.app_theme.GOOD, 40): spawner.app_theme.withAlpha(spawner.app_theme.accent(), 30),1,true), new EmptyBorder(4,5,4,5)));
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));

            JPanel left = new JPanel(new BorderLayout(2,0)); left.setOpaque(false);
            JLabel name=new JLabel(vp.label); name.setFont(new Font("Segoe UI", Font.BOLD, 10)); name.setForeground(has?TEXT_MAIN():TEXT_FAINT());
            JLabel env=new JLabel(vp.envVar + (cnt>1?"  x"+cnt : "")); env.setFont(new Font("Consolas", Font.PLAIN, 7)); env.setForeground(TEXT_FAINT());
            left.add(name, BorderLayout.NORTH); left.add(env, BorderLayout.SOUTH);
            row.add(left, BorderLayout.CENTER);

            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 3, 0)); right.setOpaque(false);
            String statusText = has ? (cnt>1 ? cnt+" keys" : "key") : "--";
            JLabel status=new JLabel(statusText); status.setFont(new Font("Consolas", Font.BOLD, 9)); status.setForeground(has?ACCENT3():TEXT_FAINT());
            right.add(status);
            JButton webBtn = new JButton("Get Key");
            webBtn.setFont(new Font("Segoe UI", Font.PLAIN, 9)); webBtn.setMargin(new Insets(1,5,1,5));
            webBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 6; borderColor: $Component.accentColor");
            webBtn.setToolTipText("Open " + vp.websiteUrl);
            webBtn.addActionListener(e -> { owlcat_video_config.openWebsite(vp); appendToLog("Opened " + vp.label + " key site: " + vp.websiteUrl, "debug"); });
            webBtn.setFocusPainted(false);
            right.add(webBtn);
            JButton manageBtn = new JButton(has ? "Manage" : "Add");
            manageBtn.setFont(new Font("Segoe UI", Font.PLAIN, 9)); manageBtn.setMargin(new Insets(1,5,1,5));
            manageBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 6; borderColor: $Component.accentColor");
            manageBtn.setToolTipText(has ? "Manage " + cnt + " key(s) for " + vp.label : "Add key for " + vp.label);
            manageBtn.setFocusPainted(false);
            manageBtn.addActionListener(e -> showProviderKeysDialog(vp));
            right.add(manageBtn);
            row.add(right, BorderLayout.EAST);
            row.setToolTipText(vp.description+" ("+vp.envVar+")  *  click Get Key for site, Manage for multi-keys (rotates on 429)");
            videoProvidersPanel.add(row); videoProvidersPanel.add(Box.createVerticalStrut(3));
        }
        videoProvidersPanel.revalidate(); videoProvidersPanel.repaint();
        if(videoProvidersSummary!=null) videoProvidersSummary.setText(have+"/"+owlcat_video_config.CATALOG.size()+" providers * " + totalKeys + " keys * free stock on");
        owlcat_video_logger.debug("panel: video providers have="+have+"/"+owlcat_video_config.CATALOG.size()+" keys="+totalKeys);
    }
    private static void showProviderKeysDialog(owlcat_video_config.VideoProvider vp) {
        if (vp == null) return;
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(rootPanel), vp.label + " - API Keys", Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setSize(560, 420); dlg.setLocationRelativeTo(rootPanel); dlg.setLayout(new BorderLayout(8,8));
        dlg.getContentPane().setBackground(spawner.app_theme.panelBg());
        JPanel hdr = new JPanel(new BorderLayout(6,4)); hdr.setBackground(spawner.app_theme.panelBg()); hdr.setBorder(new EmptyBorder(10,14,10,14));
        JLabel ttl = new JLabel(vp.label + "  *  " + vp.envVar); ttl.setFont(new Font("Segoe UI", Font.BOLD, 13)); ttl.setForeground(spawner.app_theme.text()); hdr.add(ttl, BorderLayout.NORTH);
        JLabel sub = new JLabel(vp.description + "  *  rotates on 429 rate-limit"); sub.setFont(new Font("Consolas", Font.PLAIN, 10)); sub.setForeground(spawner.app_theme.muted()); hdr.add(sub, BorderLayout.CENTER);
        JPanel hdrBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0)); hdrBtns.setOpaque(false);
        JButton siteBtn = new JButton("Open " + vp.label + " site");
        siteBtn.setFont(new Font("Segoe UI", Font.BOLD, 11)); siteBtn.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF; arc: 8");
        siteBtn.addActionListener(e -> owlcat_video_config.openWebsite(vp));
        hdrBtns.add(siteBtn); hdr.add(hdrBtns, BorderLayout.EAST);
        dlg.add(hdr, BorderLayout.NORTH);

        List<String> keys = owlcat_video_config.getKeys(vp);
        JPanel listPanel = new JPanel(); listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS)); listPanel.setOpaque(false); listPanel.setBorder(new EmptyBorder(6,6,6,6));
        JScrollPane sp = new JScrollPane(listPanel); sp.setBorder(BorderFactory.createLineBorder(spawner.app_theme.separator(),1)); sp.getViewport().setOpaque(false); sp.setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(12);

        Runnable[] refreshHolder = new Runnable[1];
        Runnable refresh = () -> {
            listPanel.removeAll();
            List<String> cur = owlcat_video_config.getKeys(vp);
            if (cur.isEmpty()) {
                JLabel empty = new JLabel("No keys yet - add one below. Get Key opens the provider site.");
                empty.setFont(new Font("Consolas", Font.ITALIC, 11)); empty.setForeground(TEXT_FAINT()); empty.setAlignmentX(Component.LEFT_ALIGNMENT);
                empty.setBorder(new EmptyBorder(8,4,8,4)); listPanel.add(empty);
            } else {
                for (int i = 0; i < cur.size(); i++) {
                    final int idx = i;
                    String k = cur.get(i);
                    String preview = k.length() <= 4 ? "...." : "...." + k.substring(k.length()-4);
                    JPanel row = new JPanel(new BorderLayout(6,0)); row.setOpaque(false);
                    row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(spawner.app_theme.withAlpha(spawner.app_theme.accent(), 30),1,true), new EmptyBorder(5,8,5,8)));
                    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
                    JLabel lbl = new JLabel("Key " + (i+1) + "  " + preview + "  (" + k.length() + " chars)"); lbl.setFont(FONT_MONO); lbl.setForeground(TEXT_MAIN());
                    row.add(lbl, BorderLayout.CENTER);
                    JButton del = new JButton("Remove"); del.setFont(new Font("Segoe UI", Font.PLAIN, 10)); del.setMargin(new Insets(2,8,2,8));
                    del.putClientProperty(FlatClientProperties.STYLE, "arc: 6; borderColor: #FF4D5E; foreground: #FF4D5E");
                    del.addActionListener(ev -> {
                        int c = JOptionPane.showConfirmDialog(dlg, "Remove key " + (idx+1) + " for " + vp.label + "?", "Remove", JOptionPane.YES_NO_OPTION);
                        if (c == JOptionPane.YES_OPTION) { owlcat_video_config.removeKey(vp, idx); refreshHolder[0].run(); refreshVideoProvidersPanel(); }
                    });
                    row.add(del, BorderLayout.EAST);
                    listPanel.add(row); listPanel.add(Box.createVerticalStrut(4));
                }
            }
            listPanel.revalidate(); listPanel.repaint();
        };
        refreshHolder[0] = refresh; refresh.run();
        dlg.add(sp, BorderLayout.CENTER);

        JPanel addRow = new JPanel(new BorderLayout(6,6)); addRow.setBorder(new EmptyBorder(6,8,6,8)); addRow.setBackground(spawner.app_theme.panelBg());
        JPasswordField pf = new JPasswordField(); pf.setFont(FONT_MONO);
        pf.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Paste new " + vp.envVar + " key here");
        addRow.add(pf, BorderLayout.CENTER);
        JButton addBtn = new JButton("Add Key"); addBtn.setFont(FONT_UI_BOLD); addBtn.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF; arc: 8");
        addBtn.addActionListener(e -> {
            String nk = new String(pf.getPassword()).trim();
            if (nk.isEmpty()) { JOptionPane.showMessageDialog(dlg, "Paste a key first", "Empty", JOptionPane.WARNING_MESSAGE); return; }
            if (nk.length() < 8) { JOptionPane.showMessageDialog(dlg, "Key looks too short", "Check", JOptionPane.WARNING_MESSAGE); return; }
            owlcat_video_config.addKey(vp, nk);
            pf.setText(""); refreshHolder[0].run(); refreshVideoProvidersPanel();
            appendToLog("Added key for " + vp.label + " (" + owlcat_video_config.getKeyCount(vp) + " total)", "result");
        });
        addRow.add(addBtn, BorderLayout.EAST);
        JPanel addWrap = new JPanel(new BorderLayout()); addWrap.setOpaque(false); addWrap.add(addRow, BorderLayout.NORTH);
        JLabel help = new JLabel("Tip: Get Key opens " + vp.websiteUrl); help.setFont(new Font("Consolas", Font.PLAIN, 9)); help.setForeground(TEXT_FAINT()); help.setBorder(new EmptyBorder(2,8,0,8));
        addWrap.add(help, BorderLayout.CENTER);
        dlg.add(addWrap, BorderLayout.SOUTH);

        dlg.setVisible(true);
    }
    private static void updateRuntimeChip(){
        new Thread(() -> {
            String py=owlcat_video_runtime.pythonVersion();
            String node=owlcat_video_runtime.nodeVersion();
            boolean ff=owlcat_video_runtime.isFfmpegAvailable();
            String sum= py.substring(0, Math.min(22,py.length()))+" | "+node.substring(0,Math.min(14,node.length()))+" | ff:"+ (ff?"ok":"missing");
            SwingUtilities.invokeLater(() -> runtimeChip.setText(sum));
            owlcat_video_logger.info("panel: runtime "+owlcat_video_runtime.summary());
        }, "owlcat-video-runtime-probe").start();
    }

    // ---- generation ----
    private static void triggerGenerate(){
        if(generating.get()){ appendToLog("Already generating - press Stop","warning"); return; }
        String prompt=promptInput.getText().trim();
        if(prompt.isEmpty()){ appendToLog("Prompt empty","warning"); return; }
        if(currentProjectRoot==null){ appendToLog("Set a project folder first","warning"); return; }
        owlcat_provider_config llm=(owlcat_provider_config)llmProviderCombo.getSelectedItem();
        if(llm==null || selectedLlmModel==null){ appendToLog("Select LLM provider/model first (top bar)","warning"); return; }
        String pipeline=(String)pipelineCombo.getSelectedItem();
        String aspect=(String)aspectCombo.getSelectedItem();
        String dur=(String)durationCombo.getSelectedItem();
        boolean caps=captionsCheck.isSelected();
        boolean mus=musicCheck.isSelected();

        generating.set(true);
        generateBtn.setEnabled(false); stopBtn.setVisible(true); stateChip.setText("GEN"); stateChip.setForeground(spawner.app_theme.warn());
        chatAppend(">> Generate ["+pipeline+" "+aspect+" "+dur+(caps?" caps":"")+(mus?" music":"")+"]\nPrompt: "+prompt+"\nModel: "+llm.label+" / "+selectedLlmModel.modelId+"\n");
        owlcat_video_logger.info("generate: pipeline="+pipeline+" aspect="+aspect+" dur="+dur+" caps="+caps+" mus="+mus+" prompt="+prompt.substring(0,Math.min(80,prompt.length())));

        // Build a concise system for video
        String workspace = currentProjectRoot.getAbsolutePath().replace("\\","/");
        String brief = "You are OwlCat Video, a video production agent. Use OpenMontage tools/python bridge to plan and produce. "
                + "Pipeline="+pipeline+" aspect="+aspect+" duration="+dur+" captions="+caps+" music="+mus+" project="+workspace
                + " Available video providers: "+owlcat_video_config.configured().size()+"/"+owlcat_video_config.CATALOG.size()+" (see panel). "
                + "Prefer cloud APIs (Fal, Google) when keys present, else stock footage + Remotion image-anim. "
                + "Steps: 1) preflight (provider_menu_summary), 2) pick pipeline, 3) propose concepts+cost, 4) execute stage by stage. "
                + "Keep outputs under "+workspace+"/renders/final.mp4. Be concise, log steps.";

        genThread=new Thread(() -> {
            long t0=System.currentTimeMillis();
            try{
                owlcat_session sess=new owlcat_session(currentProjectRoot);
                // wire provider
                String apiKey=llm.get_api_key(); String base=llm.base_url; String modelId=selectedLlmModel.modelId;
                sess.setModel(llm.id, llm.label, modelId);
                sess.setListener(new owlcat_session.EventListener(){
                    @Override public void onEvent(owlcat_session.AgentEvent evt){
                        SwingUtilities.invokeLater(() -> {
                            String line="["+evt.type+"] "+evt.title+": "+evt.body;
                            if(line.length()>800) line=line.substring(0,800)+"...";
                            chatAppend(line+"\n");
                        });
                    }
                    @Override public void onStateChanged(owlcat_session.State s){
                        SwingUtilities.invokeLater(() -> stateChip.setText(s.name()));
                    }
                });
                // inject video context into first prompt
                String fullPrompt=brief+"\n\nUSER VIDEO REQUEST:\n"+prompt
                        +"\n\nContext: timeline has "+timeline.totalClips()+" clips, duration "+timeline.getDuration()+"s, fps "+timeline.getFps()
                        +"\nIf you need to run python tools, use exec_shell with: python -c \"...\" or call tools via python snippet. Workspace="+workspace;
                String out=sess.run(fullPrompt, apiKey, base);
                long ms=System.currentTimeMillis()-t0;
                SwingUtilities.invokeLater(() -> {
                    chatAppend("\n-- done in "+formatDuration(ms)+" --\n"+ (out!=null?out.substring(0,Math.min(600,out.length())):"")+"\n");
                    owlcat_video_logger.perf("generate: harness run", ms, "promptLen="+prompt.length());
                });
                appendToLog("OwlCat Video generate finished in "+formatDuration(ms),"result");
            }catch(Exception e){
                owlcat_video_logger.error("generate failed "+e.getMessage(), e);
                SwingUtilities.invokeLater(() -> { chatAppend("ERROR: "+e.getMessage()+"\n"); appendToLog("Video generate error: "+e.getMessage(),"error"); });
            }finally{
                generating.set(false);
                SwingUtilities.invokeLater(() -> { generateBtn.setEnabled(true); stopBtn.setVisible(false); stateChip.setText("IDLE"); stateChip.setForeground(spawner.app_theme.muted()); stateChip.repaint(); });
            }
        }, "owlcat-video-gen");
        genThread.setDaemon(true); genThread.start();
    }

    private static void stopGenerate(){
        generating.set(false);
        if(genThread!=null) genThread.interrupt();
        chatAppend("[stopped]\n");
        owlcat_video_logger.warn("generate: stopped by user");
        generateBtn.setEnabled(true); stopBtn.setVisible(false); stateChip.setText("IDLE");
    }
    private static void quickRender(){
        chatAppend("Quick Render: FFmpeg concat of timeline clips (no AI) ...\n");
        owlcat_video_logger.info("quickRender: timeline clips="+timeline.totalClips());
        if(!owlcat_video_runtime.isFfmpegAvailable()){ chatAppend("FFmpeg not found at "+ ensure_my_tools_exist.toolPath("ffmpeg.exe")+"\n"); appendToLog("FFmpeg missing","error"); return; }
        if(currentProjectRoot==null){ appendToLog("Set project first","warning"); return; }
        new Thread(() -> {
            try{
                List<String> sources=new ArrayList<>();
                for(owlcat_video_timeline_model.Track tr: timeline.getTracks()) for(owlcat_video_timeline_model.Clip c: tr.clips) if(c.type==owlcat_video_timeline_model.ClipType.VIDEO || c.type==owlcat_video_timeline_model.ClipType.IMAGE){
                    if(c.sourcePath!=null && !c.sourcePath.isEmpty() && new File(c.sourcePath).isFile()) sources.add(c.sourcePath);
                }
                if(sources.isEmpty()){
                    SwingUtilities.invokeLater(() -> chatAppend("No clips with real sourcePath - add media to bin and set clip sources, or use Generate for AI.\n"));
                    return;
                }
                Path out=currentProjectRoot.toPath().resolve("renders/quick_preview.mp4");
                owlcat_video_runtime.ensureWorkspace(currentProjectRoot.toPath().resolve("renders"));
                java.nio.file.Files.createDirectories(out.getParent());
                // simple concat via ffmpeg concat demuxer
                File listFile=File.createTempFile("owlcat_concat",".txt");
                try(java.io.PrintWriter pw=new java.io.PrintWriter(listFile, "UTF-8")){
                    for(String s: sources) pw.println("file '"+s.replace("'","'\\''")+"'");
                }
                File ff=new File(ensure_my_tools_exist.toolPath("ffmpeg.exe"));
                String ffPath=ff.isFile()?ff.getAbsolutePath():"ffmpeg";
                List<String> cmd=Arrays.asList(ffPath,"-y","-f","concat","-safe","0","-i",listFile.getAbsolutePath(),"-c","copy",out.toAbsolutePath().toString());
                owlcat_video_logger.info("quickRender: cmd="+String.join(" ",cmd));
                ProcessBuilder pb=new ProcessBuilder(cmd);
                pb.directory(currentProjectRoot); pb.redirectErrorStream(true);
                Process p=pb.start();
                String outLog=new String(p.getInputStream().readAllBytes());
                int code=p.waitFor();
                SwingUtilities.invokeLater(() -> {
                    chatAppend("FFmpeg exit "+code+"\n"+outLog.substring(0,Math.min(800,outLog.length()))+"\n");
                    if(code==0 && out.toFile().exists()) chatAppend("Preview written: "+out+"\n");
                });
                appendToLog("Quick render exit "+code+" -> "+out,"result");
            }catch(Exception e){
                owlcat_video_logger.error("quickRender failed", e);
                SwingUtilities.invokeLater(() -> chatAppend("quickRender error: "+e.getMessage()+"\n"));
            }
        },"owlcat-quick-render").start();
    }
    private static void exportTimeline(){
        chatAppend("Export: renders/final.mp4 via FFmpeg ... (uses bin sources if clips have paths)\n");
        quickRender();
    }

    private static void showVideoKeysDialog(){
        JDialog dlg=new JDialog(SwingUtilities.getWindowAncestor(rootPanel),"OwlCat Video - API Keys", Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setSize(780, 620); dlg.setLocationRelativeTo(rootPanel); dlg.setLayout(new BorderLayout(8,8));
        dlg.getContentPane().setBackground(spawner.app_theme.panelBg());
        JPanel header=new JPanel(new BorderLayout(6,4)); header.setBackground(spawner.app_theme.panelBg()); header.setBorder(new EmptyBorder(12,16,12,16));
        JLabel title=new JLabel("Video Provider Keys  *  multi-key per provider  *  auto-rotates on 429"); title.setFont(new Font("Segoe UI", Font.BOLD, 14)); title.setForeground(spawner.app_theme.text()); header.add(title, BorderLayout.NORTH);
        JLabel hint=new JLabel("Keys vault-encrypted. Add multiple keys per provider > harness rotates on rate-limit. Get Key opens provider site. Stock Pexels/Pixabay are free."); hint.setFont(new Font("Consolas", Font.PLAIN, 10)); hint.setForeground(spawner.app_theme.muted()); header.add(hint, BorderLayout.CENTER);
        JLabel hint2=new JLabel("Tip: click Manage on a provider to add/remove keys individually."); hint2.setFont(new Font("Consolas", Font.PLAIN, 9)); hint2.setForeground(TEXT_FAINT()); header.add(hint2, BorderLayout.SOUTH);
        dlg.add(header, BorderLayout.NORTH);

        JPanel form=new JPanel(); form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS)); form.setBackground(spawner.app_theme.panelBg()); form.setBorder(new EmptyBorder(8,8,8,8));
        for(owlcat_video_config.VideoProvider vp: owlcat_video_config.CATALOG){
            int cnt = owlcat_video_config.getKeyCount(vp);
            JPanel row = new JPanel(new BorderLayout(8,6)); row.setOpaque(false);
            row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(vp.isStockFree?spawner.app_theme.withAlpha(spawner.app_theme.GOOD, 40):spawner.app_theme.withAlpha(spawner.app_theme.accent(), 30),1,true), new EmptyBorder(7,10,7,10)));
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
            JPanel left = new JPanel(new BorderLayout(2,0)); left.setOpaque(false);
            JLabel lb=new JLabel(vp.label + (cnt>0?"  ("+cnt+" key"+(cnt>1?"s":"")+ ")" : "")); lb.setFont(FONT_UI_BOLD); lb.setForeground(vp.isStockFree?ACCENT3():TEXT_MAIN());
            JLabel env=new JLabel(vp.envVar + "  -  " + vp.description); env.setFont(new Font("Consolas", Font.PLAIN, 8)); env.setForeground(TEXT_FAINT());
            left.add(lb, BorderLayout.NORTH); left.add(env, BorderLayout.SOUTH);
            row.add(left, BorderLayout.CENTER);
            JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5,0)); btns.setOpaque(false);
            JButton web = new JButton("Get Key"); web.setFont(new Font("Segoe UI", Font.PLAIN, 10)); web.setMargin(new Insets(3,8,3,8));
            web.putClientProperty(FlatClientProperties.STYLE, "arc: 7; borderColor: $Component.accentColor");
            web.setToolTipText(vp.websiteUrl); web.addActionListener(e -> owlcat_video_config.openWebsite(vp)); web.setFocusPainted(false); btns.add(web);
            JButton manage = new JButton(cnt>0 ? "Manage ("+cnt+")" : "Add"); manage.setFont(new Font("Segoe UI", Font.BOLD, 10)); manage.setMargin(new Insets(3,8,3,8));
            manage.putClientProperty(FlatClientProperties.STYLE, "arc: 7; borderColor: $Component.accentColor");
            manage.addActionListener(e -> { showProviderKeysDialog(vp); form.revalidate(); form.repaint(); }); manage.setFocusPainted(false); btns.add(manage);
            JLabel badge=new JLabel(vp.isStockFree?"FREE":"API"); badge.setFont(new Font("Consolas", Font.BOLD, 9)); badge.setForeground(vp.isStockFree?ACCENT3():ACCENT2());
            badge.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(vp.isStockFree?spawner.app_theme.withAlpha(spawner.app_theme.GOOD, 60):spawner.app_theme.withAlpha(spawner.app_theme.accent2(), 40),1,true), new EmptyBorder(2,6,2,6)));
            btns.add(badge);
            row.add(btns, BorderLayout.EAST);
            form.add(row); form.add(Box.createVerticalStrut(6));
        }
        JScrollPane sp=new JScrollPane(form); sp.setBorder(null); sp.getVerticalScrollBar().setUnitIncrement(12); dlg.add(sp, BorderLayout.CENTER);
        JPanel footer=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,8)); footer.setBackground(spawner.app_theme.panelBg());
        JButton close=new JButton("Close"); close.addActionListener(e->{ refreshVideoProvidersPanel(); dlg.dispose(); }); footer.add(close);
        dlg.add(footer, BorderLayout.SOUTH);
        dlg.setVisible(true);
    }
    private static void showDiagnostics(){
        owlcat_video_bridge.BridgeResult r=owlcat_video_bridge.providerMenuSummary();
        String body="Runtime: "+owlcat_video_runtime.summary()+"\n\n";
        body+="Configured video providers: "+owlcat_video_config.configuredCount()+"/"+owlcat_video_config.CATALOG.size()+"\n";
        for(owlcat_video_config.VideoProvider vp: owlcat_video_config.configured()) body+="- "+vp.label+" ("+vp.envVar+")\n";
        body+="\nBridge probe (first 800 chars):\n"+ (r.stdout!=null?r.stdout.substring(0,Math.min(800,r.stdout.length())):"no stdout")+"\nerr: "+ (r.stderr!=null?r.stderr.substring(0,Math.min(400,r.stderr.length())):"");
        JTextArea ta=new JTextArea(body); ta.setFont(FONT_MONO); ta.setEditable(false); ta.setLineWrap(true); ta.setWrapStyleWord(true);
        JScrollPane sp=new JScrollPane(ta); sp.setPreferredSize(new Dimension(640,380));
        JOptionPane.showMessageDialog(rootPanel, sp, "OwlCat Video Diagnostics", JOptionPane.INFORMATION_MESSAGE);
        owlcat_video_logger.info("diagnostics shown ok="+r.ok);
    }

    private static void chatAppend(String s){
        SwingUtilities.invokeLater(() -> {
            chatContainer.append(s);
            chatContainer.setCaretPosition(chatContainer.getDocument().getLength());
        });
    }

    private static String formatDuration(long ms){
        if(ms<1000) return ms+"ms"; long s=ms/1000; if(s<60) return String.format(Locale.ROOT,"%.1fs",ms/1000.0); long m=s/60; s%=60; return m+"m "+s+"s";
    }

    // ---- custom views ----
    private static class PreviewView extends JPanel {
        private final owlcat_video_timeline_model model;
        PreviewView(owlcat_video_timeline_model m){ this.model=m; setPreferredSize(new Dimension(420,240)); setBackground(new Color(14,15,22)); setBorder(BorderFactory.createLineBorder(new Color(45,48,70),1));
            model.addListener(this::repaint);
        }
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);
            Graphics2D g2=(Graphics2D)g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(), h=getHeight();
            // checker for empty preview
            g2.setColor(new Color(18,20,32)); g2.fillRect(0,0,w,h);
            g2.setColor(new Color(30,32,48)); for(int x=0;x<w;x+=18) for(int y=0;y<h;y+=18) if(((x/18)+(y/18))%2==0) g2.fillRect(x,y,9,9);
            // center card with timecode + clip label
            double ph=model.getPlayhead();
            owlcat_video_timeline_model.Clip hit=model.hitTest(ph, owlcat_video_timeline_model.TrackKind.VIDEO);
            String label= hit!=null? hit.label + "  ["+hit.type+"]" : "No clip at playhead - add clips or Generate";
            g2.setColor(spawner.app_theme.glassCardBg()); int cw=w-24, ch=64;
            g2.fillRoundRect(12, h/2 - ch/2, cw, ch, 12, 12);
            g2.setColor(BORDER()); g2.drawRoundRect(12, h/2 - ch/2, cw, ch, 12, 12);
            g2.setColor(TEXT_MAIN()); g2.setFont(new Font("Segoe UI", Font.BOLD, 13));
            FontMetrics fm=g2.getFontMetrics(); g2.drawString(label, 20, h/2 -6);
            g2.setColor(ACCENT2()); g2.setFont(FONT_MONO_BOLD); g2.drawString(formatTimecode(ph)+" / "+formatTimecode(model.getDuration()), 20, h/2 + 14);
            // thin playhead tick
            g2.setColor(PLAYHEAD()); g2.setStroke(new BasicStroke(1.4f));
            int px=(int)(w*0.5);
            g2.drawLine(px, h/2 - ch/2, px, h/2 + ch/2);
            g2.dispose();
        }
    }

    private static class TimelineView extends JPanel {
        private final owlcat_video_timeline_model model;
        private boolean dragging=false;
        private double dragStartSec=0;
        TimelineView(owlcat_video_timeline_model m){
            this.model=m; setBackground(BG_TIMELINE()); setOpaque(true);
            setPreferredSize(new Dimension((int)(m.getDuration()*m.getZoom())+80, 190));
            addMouseListener(new MouseAdapter(){
                @Override public void mousePressed(MouseEvent e){
                    dragging=true; double sec= xToSec(e.getX()); model.setPlayhead(model.snap(sec)); repaint(); previewSync();
                }
                @Override public void mouseReleased(MouseEvent e){ dragging=false; }
            });
            addMouseMotionListener(new MouseMotionAdapter(){
                @Override public void mouseDragged(MouseEvent e){
                    double sec= xToSec(e.getX()); model.setPlayhead(model.snap(sec)); repaint(); previewSync();
                }
            });
            addMouseWheelListener(e -> {
                if(e.isControlDown()){
                    double nz=model.getZoom() + (e.getWheelRotation()<0? 2 : -2);
                    model.setZoom(nz); updatePreferred(); repaint();
                }
            });
            model.addListener(() -> { SwingUtilities.invokeLater(() -> { updatePreferred(); repaint(); previewSync(); }); });
        }
        private void updatePreferred(){
            int w=(int)(model.getDuration()*model.getZoom())+80;
            setPreferredSize(new Dimension(w, getHeight())); revalidate();
        }
        private double xToSec(int x){
            int left=56; double zoom=model.getZoom();
            return Math.max(0, (x-left)/zoom);
        }
        private int secToX(double sec){
            int left=56; double zoom=model.getZoom();
            return left + (int)(sec*zoom);
        }
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);
            Graphics2D g2=(Graphics2D)g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w=getWidth(), h=getHeight();
            // ruler
            g2.setColor(BG_RULER()); g2.fillRect(0,0,w,22);
            g2.setColor(spawner.app_theme.muted()); g2.setFont(new Font("Consolas", Font.PLAIN, 9));
            double zoom=model.getZoom();
            int step = zoom>28?1 : zoom>14?2 : 5;
            for(int s=0; s<= (int)model.getDuration()+1; s+=step){
                int x=secToX(s); if(x<56 || x>w) continue;
                g2.setColor(spawner.app_theme.withAlpha(spawner.app_theme.muted(), 180)); g2.drawLine(x,12,x,22);
                String label=s+"s"; g2.setColor(spawner.app_theme.muted()); g2.drawString(label, x+3, 10);
            }
            // tracks
            int y=22;
            List<owlcat_video_timeline_model.Track> tracks=model.getTracks();
            for(int ti=0; ti<tracks.size(); ti++){
                owlcat_video_timeline_model.Track tr=tracks.get(ti);
                int th=tr.height;
                // track bg
                g2.setColor(ti%2==0? new Color(28,30,44): new Color(24,26,38));
                g2.fillRect(0,y,w,th);
                // left label column
                g2.setColor(new Color(36,38,56)); g2.fillRect(0,y,56,th);
                g2.setColor(BORDER()); g2.drawLine(56,y,56,y+th);
                g2.setColor(tr.kind==owlcat_video_timeline_model.TrackKind.VIDEO? CLIP_VIDEO() : tr.kind==owlcat_video_timeline_model.TrackKind.AUDIO? CLIP_AUDIO() : CLIP_CAP());
                g2.setFont(new Font("Segoe UI", Font.BOLD, 10)); g2.drawString(tr.name, 8, y+ th/2 +4);
                g2.setColor(TEXT_FAINT()); g2.setFont(new Font("Segoe UI", Font.PLAIN, 8)); if(tr.muted) g2.drawString("M", 34, y+ th/2+4);
                // clips
                for(owlcat_video_timeline_model.Clip c: tr.clips){
                    int x=secToX(c.startSec); int cw=(int)(c.durationSec*zoom);
                    if(x+cw <56) continue; if(x>w) continue;
                    int cx=Math.max(56, x); int cw2= Math.min(cw - Math.max(0,56-x), w-cx);
                    RoundRectangle2D rr=new RoundRectangle2D.Float(cx+1, y+4, Math.max(8, cw2-2), th-8, 8,8);
                    g2.setColor(c.color); g2.fill(rr);
                    g2.setColor(new Color(255,255,255,30)); g2.setStroke(new BasicStroke(1)); g2.draw(rr);
                    // label
                    g2.setColor(Color.WHITE); g2.setFont(new Font("Segoe UI", Font.BOLD, 10));
                    String lab=c.label; if(lab.length()>14) lab=lab.substring(0,14)+"..";
                    g2.setClip(cx, y, cw2, th);
                    g2.drawString(lab, cx+6, y+ th/2 +4);
                    g2.setClip(null);
                    // handles
                    g2.setColor(new Color(255,255,255,70)); g2.fillRect(cx+1, y+4, 3, th-8); g2.fillRect(cx+cw2-4, y+4, 3, th-8);
                }
                g2.setColor(new Color(45,48,70)); g2.drawLine(0,y+th,w,y+th);
                y+=th;
            }
            // playhead
            int px=secToX(model.getPlayhead());
            if(px>=56 && px<=w){
                g2.setColor(PLAYHEAD()); g2.setStroke(new BasicStroke(1.6f)); g2.drawLine(px,0,px,h);
                int[] xs={px-6, px+6, px}; int[] ys={0,0,8};
                g2.fillPolygon(xs,ys,3);
                // time tooltip
                String tc=formatTimecode(model.getPlayhead());
                g2.setFont(FONT_MONO_BOLD); FontMetrics fm=g2.getFontMetrics();
                int tw=fm.stringWidth(tc)+10; int tx=Math.min(w-tw-4, Math.max(56, px - tw/2));
                g2.setColor(spawner.app_theme.BAD); g2.fillRoundRect(tx, 2, tw, 16, 6,6);
                g2.setColor(Color.WHITE); g2.drawString(tc, tx+5, 13);
            }
            g2.dispose();
        }
        @Override public Dimension getPreferredSize(){
            Dimension d=super.getPreferredSize();
            int need=(int)(model.getDuration()*model.getZoom())+80;
            if(d.width < need) d.width=need;
            return d;
        }
    }
}
