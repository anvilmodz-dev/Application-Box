package genesys.anvil_logic.agent;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.memory.local_storage;
import spawner.app_theme;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import genesys.memory.cache;
import java.util.prefs.Preferences;


/**
 * OwlCat Agent UI - all interface code in one class.
 * Shown as a full activity via agent_activity when the Agent toolbar button is clicked.
 */
public final class owlcat_interface {

    private static JTextField projectField;
    private static JLabel projectStatus;
    private static File currentProjectRoot;
    private static owlcat_session currentSession;

    private static JComboBox<owlcat_provider_config> providerCombo;
    private static JButton modelPickButton;
    private static ModelEntry selectedModelEntry;
    private static List<ModelEntry> currentProviderModels = new ArrayList<>();
    private static JComboBox<String> effortCombo;
    private static JTextArea chatInput;
    private static JPanel chatContainer;
    private static JPanel emptyStatePanel;
    private static JScrollPane chatScroll;
    private static JLabel stateChip;
    private static JButton sendBtn;
    private static JButton stopBtn;
    private static JPanel composerActionPanel;
    private static CardLayout composerActionLayout;
    private static JSplitPane centerSplit;
    private static JSplitPane verticalSplit;

    private static boolean streamingCardOpen = false;
    private static JPanel lastStreamingWrapper = null;
    /** Assistant event currently owning the streaming card (identity compared). */
    private static Object activeStreamEvent = null;
    /** Assistant messages already finalized - late streaming updates for them are dropped. */
    private static final java.util.Set<owlcat_session.AgentEvent> finalizedStreams =
            java.util.Collections.synchronizedSet(
                    java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));

    /** Provider ids whose model list is currently being fetched automatically. */
    private static final java.util.Set<String> autoFetchingProviders = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    // Thinking animation overlay
    private static owlcat_animations.ThinkingOverlay thinkingOverlay;
    /** Layered pane that hosts the chat and the thinking overlay. */
    private static JLayeredPane chatLayer;

    // All colours resolve from the active FlatLaf theme at paint time, so bubbles
    // and text always belong to the theme that is currently active.
    private static Color glassBg() { return app_theme.glassPanelBg(); }
    private static Color glassBorder() { return app_theme.accentBorder(); }
    private static Color accentColor() { return app_theme.accent(); }
    private static Color accent2Color() { return app_theme.accent2(); }
    private static Color surfaceColor() { return app_theme.panelBg(); }
    private static Color cardColor() { return app_theme.glassCardBg(); }

    /** Text colour that always stays readable on the given card fill. */
    private static Color readableOn(Color text, Color fill) {
        return app_theme.readable(text, app_theme.flatten(fill, app_theme.panelBg()), 4.5);
    }

    private static String toHex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    public static class ModelEntry {
        final String providerId; final String providerLabel; final String baseUrl; final String modelId;
        ModelEntry(String pId, String pLabel, String url, String m) { providerId=pId; providerLabel=pLabel; baseUrl=url; modelId=m; }
        @Override public String toString() { return modelId; }
        String display() { return providerLabel + " - " + (modelId.length()>52?modelId.substring(0,52)+"...":modelId); }
    }

    private static long lastStreamUpdateMs = 0;
    private static String pendingStreamBody = null;
    private static Timer streamThrottleTimer = null;

    private static JPanel owlcatRootPanel;
    private static Container owlcatOriginalParent;
    private static JFrame detachedFrame;
    private static boolean isDetached = false;
    private static JButton detachBtn;

    private static final Set<String> memoryDiscoveredProjects = new HashSet<>();

    // Workspace/chat navigation and local usage estimates.
    private static final Preferences UI_PREFS = Preferences.userNodeForPackage(owlcat_interface.class);
    private static final java.util.List<File> workspaces = new ArrayList<>();
    private static final Map<String, owlcat_session> chatSessionsByLabel = new LinkedHashMap<>();
    private static final Map<String, String> chatLabelsById = new HashMap<>();
    private static int chatCounter = 0;
    private static final Map<String, Long> chatTokenTotals = new HashMap<>();
    private static final Map<String, Long> workspaceTokenTotals = new HashMap<>();
    private static DefaultListModel<String> workspaceListModel;

    // Missing fields that were accidentally removed
    private static String activeChatKey = "";
    private static boolean rebuildingNavigation = false;
    private static final Map<String, String> modelAvailability = new java.util.concurrent.ConcurrentHashMap<>();

    // ===================== Public Getters for owlcat_dialogs =====================

    public static JTextField getProjectField() { return projectField; }
    public static JComboBox<owlcat_provider_config> getProviderCombo() { return providerCombo; }
    public static JButton getModelPickButton() { return modelPickButton; }
    public static ModelEntry getSelectedModelEntry() { return selectedModelEntry; }
    public static void setSelectedModelEntry(ModelEntry e) { selectedModelEntry = e; }
    public static JComboBox<String> getEffortCombo() { return effortCombo; }
    public static JTextArea getChatInput() { return chatInput; }
    public static JPanel getOwlcatRootPanel() { return owlcatRootPanel; }
    public static File getCurrentProjectRoot() { return currentProjectRoot; }
    public static cache cacheManager() { return main_frame.cacheManager; }
    public static Map<String, String> getModelAvailability() { return modelAvailability; }
    public static final String STATUS_UNTESTED = "UNTESTED";
    public static String modelKey(ModelEntry m) { return m.providerId + "::" + m.modelId; }
    public static List<ModelEntry> getCurrentProviderModels() { return currentProviderModels; }

    // ===================== Delegate Methods for Internal Use =====================

    public static void testSelectedModel() { owlcat_dialogs.testSelectedModel(); }
    public static void selectModel(ModelEntry e) { owlcat_dialogs.selectModel(e); }
    public static void testModel(ModelEntry model) { owlcat_dialogs.testModel(model); }

    // ===================== Settings entry points (three separate dialogs) =====================

    /** Re-reads providers saved elsewhere, then rebuilds the pickers without a restart. */
    public static void reloadProvidersAndModels() {
        owlcat_provider_store.reload();
        refreshProviderCombo();
        refreshNavigation();
        int usable = 0;
        for (owlcat_provider_config c : owlcat_provider_store.all()) if (c.has_key()) usable++;
        owlcat_logger.info("interface: providers reloaded (" + owlcat_provider_store.all().size() + " total, " + usable + " with key)");
    }

    public static void openAiApiSettings() {
        owlcat_dialogs.showAiApiSettings(owlcatRootPanel, owlcat_interface::reloadProvidersAndModels);
    }

    public static void openMcpSkillsSettings() {
        genesys.anvil_logic.agent.mcp_and_skills.mcp_skills_dialog.show(owlcatRootPanel);
    }

    public static void openWorkspaceSettings() {
        owlcat_settings_dialog.show(owlcatRootPanel);
    }

    /** Small hub that only routes to the three settings dialogs. */
    public static void openSettingsHub() {
        owlcat_dialogs.showSettingsHub(owlcatRootPanel);
    }

    private static DefaultListModel<String> chatListModel;
    private static JList<String> workspaceList;
    private static JList<String> chatList;
    private static JLabel usageLabel;
    private static JLabel workspaceLabel;
    private static JComboBox<String> modelProviderFilter;
    private static JComboBox<String> modelAvailabilityFilter;

    public static JPanel build_panel() {
        owlcat_logger.info("interface: building OwlCat workspace");
        owlcat_provider_store.load();
        owlcat_logger.info("environment: " + genesys.memory.local_storage.get_environment_dir().getAbsolutePath()
                + " | providers: " + owlcat_provider_store.all().size()
                + " | mcp: " + genesys.anvil_logic.agent.mcp_and_skills.mcp_registry.all().size()
                + " | skills: " + genesys.anvil_logic.agent.mcp_and_skills.skills_registry.all().size());
        boolean hasOpenRouter = false;
        for (owlcat_provider_config c : owlcat_provider_store.all()) if (c.base_url != null && c.base_url.contains("openrouter.ai")) hasOpenRouter = true;
        if (!hasOpenRouter) {
            owlcat_provider_config openrouter = owlcat_provider_store.presetOpenRouter();
            boolean exists = false;
            for (owlcat_provider_config c : owlcat_provider_store.all()) if (c.base_url.equals(openrouter.base_url)) exists = true;
            if (!exists) owlcat_provider_store.upsert(openrouter);
        }

        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setOpaque(false);
        root.setBorder(new EmptyBorder(8, 8, 8, 8));
        root.setBackground(surfaceColor()); root.setOpaque(true);

        JPanel shell = createGlassPanel();
        shell.setLayout(new BorderLayout(0, 0));
        shell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(glassBorder(), 1, true),
                new EmptyBorder(10, 10, 10, 10)));
        shell.add(buildHeader(), BorderLayout.NORTH);
        shell.add(buildCenter(), BorderLayout.CENTER);
        shell.add(buildBottomArea(), BorderLayout.SOUTH);
        root.add(shell, BorderLayout.CENTER);
        owlcatRootPanel = root;

        SwingUtilities.invokeLater(() -> {
            loadWorkspaces();
            refreshProviderCombo();
            loadProjectFromCache();
            if (currentProjectRoot != null) bindSession();
            refreshNavigation();
            updateUsageLabel();
        });
        // Any provider change (added key, verify, delete) rebuilds the pickers at once -
        // no application restart is ever needed to use a freshly saved key.
        if (!providerListenerRegistered) {
            owlcat_provider_store.addListener(PROVIDER_LISTENER);
            providerListenerRegistered = true;
        }
        return root;
    }

    private static boolean providerListenerRegistered = false;
    private static final Runnable PROVIDER_LISTENER = () -> SwingUtilities.invokeLater(owlcat_interface::refreshProviderCombo);

    /** Application chrome: compact identity, active workspace and understated usage telemetry. */
    private static JPanel buildHeader() {
        JPanel header = new JPanel(new BorderLayout(18, 0));
        header.setOpaque(false);
        header.setBorder(new EmptyBorder(8, 10, 14, 10));

        JPanel identity = new JPanel();
        identity.setOpaque(false);
        identity.setLayout(new BoxLayout(identity, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("OWLCAT");
        title.setFont(new Font("Segoe UI", Font.BOLD, 19));
        title.setForeground(app_theme.text());
        JLabel subtitle = new JLabel("CODING AGENT  /  WORKSPACE");
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 9));
        subtitle.setForeground(app_theme.muted());
        identity.add(title);
        identity.add(Box.createVerticalStrut(3));
        identity.add(subtitle);
        header.add(identity, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 3));
        right.setOpaque(false);
        stateChip = new JLabel("IDLE");
        stateChip.setFont(new Font("Segoe UI", Font.BOLD, 10));
        stateChip.setForeground(app_theme.muted());
        stateChip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.muted(), 65), 1, true),
                new EmptyBorder(5, 10, 5, 10)));
        usageLabel = new JLabel("Context --  |  Chat --  |  All workspaces --");
        usageLabel.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        usageLabel.setForeground(app_theme.muted());
        usageLabel.setToolTipText("Token counts are estimates unless the provider returns usage metadata.");
        JButton settings = styledButton("Settings", "Open OwlCat settings");
        settings.setPreferredSize(new Dimension(94, 30));
        settings.addActionListener(e -> openSettingsHub());
        JButton detach = styledButton("Detach", "Open OwlCat in a separate window");
        detach.setPreferredSize(new Dimension(76, 30));
        detachBtn = detach;
        detach.addActionListener(e -> toggleDetach());
        JButton copyTranscript = styledButton("Copy Chat", "Copy full conversation transcript to clipboard");
        copyTranscript.setPreferredSize(new Dimension(94, 30));
        copyTranscript.addActionListener(e -> copyFullTranscript());
        right.add(stateChip);
        right.add(usageLabel);
        right.add(copyTranscript);
        right.add(settings);
        right.add(detach);
        header.add(right, BorderLayout.EAST);

        // Retained as hidden compatibility handles for existing project/session methods.
        projectField = new JTextField();
        projectStatus = new JLabel("No workspace selected");
        projectField.setVisible(false);
        projectStatus.setVisible(false);
        return header;
    }

    /** Navigation rail and conversation surface. The split is intentionally resizable. */
    private static JPanel buildCenter() {
        JPanel outer = new JPanel(new BorderLayout(12, 0));
        outer.setOpaque(false);

        JPanel sidebar = createGlassCard();
        sidebar.setLayout(new BorderLayout(0, 12));
        sidebar.setPreferredSize(new Dimension(258, 500));
        sidebar.setMinimumSize(new Dimension(220, 280));
        sidebar.setBorder(new EmptyBorder(14, 12, 12, 12));

        JPanel workspaceHeader = new JPanel(new BorderLayout(8, 8));
        workspaceHeader.setOpaque(false);
        workspaceHeader.add(sectionLabel("WORKSPACES"), BorderLayout.NORTH);
        JButton addWorkspace = styledButton("Add workspace", "Add a project folder to the workspace list");
        addWorkspace.setPreferredSize(new Dimension(0, 32));
        addWorkspace.addActionListener(e -> addWorkspace());
        workspaceHeader.add(addWorkspace, BorderLayout.CENTER);

        workspaceListModel = new DefaultListModel<>();
        workspaceList = new JList<>(workspaceListModel);
        workspaceList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        workspaceList.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        workspaceList.setFixedCellHeight(34);
        workspaceList.setOpaque(false);
        workspaceList.setBorder(new EmptyBorder(4, 0, 4, 0));
        workspaceList.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                setText(String.valueOf(value));
                setFont(new Font("Segoe UI", Font.PLAIN, 12));
                setBorder(new EmptyBorder(7, 10, 7, 8));
                setBackground(selected ? app_theme.withAlpha(app_theme.accent(), 48) : new Color(0, 0, 0, 0));
                setForeground(selected ? app_theme.text() : app_theme.muted());
                setOpaque(selected);
                return this;
            }
        });
        workspaceList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !rebuildingNavigation) activateWorkspaceByName(workspaceList.getSelectedValue());
        });
        JScrollPane wsScroll = new JScrollPane(workspaceList);
        wsScroll.setBorder(null);
        wsScroll.setOpaque(false);
        wsScroll.getViewport().setOpaque(false);
        wsScroll.getVerticalScrollBar().setUnitIncrement(14);

        JPanel chats = new JPanel(new BorderLayout(0, 8));
        chats.setOpaque(false);
        JPanel chatHead = new JPanel(new BorderLayout(8, 0));
        chatHead.setOpaque(false);
        chatHead.add(sectionLabel("RECENT CHATS"), BorderLayout.WEST);
        JButton newChat = styledButton("New", "Start a new conversation in this workspace");
        newChat.setPreferredSize(new Dimension(58, 27));
        newChat.addActionListener(e -> createNewChat());
        chatHead.add(newChat, BorderLayout.EAST);
        chats.add(chatHead, BorderLayout.NORTH);
        chatListModel = new DefaultListModel<>();
        chatList = new JList<>(chatListModel);
        chatList.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        chatList.setFixedCellHeight(32);
        chatList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        chatList.setOpaque(false);
        chatList.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                setText(String.valueOf(value));
                setFont(new Font("Segoe UI", Font.PLAIN, 12));
                setBorder(new EmptyBorder(7, 10, 7, 8));
                setBackground(selected ? app_theme.withAlpha(app_theme.accent(), 48) : new Color(0, 0, 0, 0));
                setForeground(selected ? app_theme.text() : app_theme.muted());
                setOpaque(selected);
                return this;
            }
        });
        chatList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !rebuildingNavigation) selectChatByName(chatList.getSelectedValue());
        });
        JScrollPane chatScrollList = new JScrollPane(chatList);
        chatScrollList.setBorder(null);
        chatScrollList.setOpaque(false);
        chatScrollList.getViewport().setOpaque(false);
        chatScrollList.getVerticalScrollBar().setUnitIncrement(14);
        chats.add(chatScrollList, BorderLayout.CENTER);

        JSplitPane navSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, wsScroll, chats);
        navSplit.setResizeWeight(0.48);
        navSplit.setDividerLocation(220);
        navSplit.setDividerSize(5);
        navSplit.setBorder(null);
        navSplit.setOpaque(false);

        JPanel sideActions = new JPanel(new GridLayout(3, 1, 0, 6));
        sideActions.setOpaque(false);
        JButton integrate = styledButton("MCPs & Skills", "Install MCP servers and agent skills");
        integrate.addActionListener(e -> openMcpSkillsSettings());
        JButton permissions = styledButton("Memory & access", "Workspaces, memory file and outside-project permissions");
        permissions.addActionListener(e -> openWorkspaceSettings());
        JButton allSettings = styledButton("All settings", "Open the OwlCat settings hub");
        allSettings.addActionListener(e -> openSettingsHub());
        sideActions.add(integrate);
        sideActions.add(permissions);
        sideActions.add(allSettings);

        JPanel sideBody = new JPanel(new BorderLayout(0, 10));
        sideBody.setOpaque(false);
        sideBody.add(workspaceHeader, BorderLayout.NORTH);
        sideBody.add(navSplit, BorderLayout.CENTER);
        sideBody.add(sideActions, BorderLayout.SOUTH);
        sidebar.add(sideBody, BorderLayout.CENTER);

        JPanel conversation = createGlassCard();
        conversation.setLayout(new BorderLayout(0, 10));
        conversation.setBorder(new EmptyBorder(16, 20, 14, 20));
        JPanel convoHeader = new JPanel(new BorderLayout(12, 0));
        convoHeader.setOpaque(false);
        JPanel convoIdentity = new JPanel();
        convoIdentity.setOpaque(false);
        convoIdentity.setLayout(new BoxLayout(convoIdentity, BoxLayout.Y_AXIS));
        JLabel chatTitle = new JLabel("Conversation");
        chatTitle.setFont(new Font("Segoe UI", Font.BOLD, 15));
        chatTitle.setForeground(app_theme.text());
        JLabel chatSubtitle = new JLabel("Your agent workspace");
        chatSubtitle.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        chatSubtitle.setForeground(app_theme.muted());
        convoIdentity.add(chatTitle);
        convoIdentity.add(Box.createVerticalStrut(3));
        convoIdentity.add(chatSubtitle);
        convoHeader.add(convoIdentity, BorderLayout.WEST);
        JButton clear = styledButton("Clear conversation", "Clear visible conversation events");
        clear.setPreferredSize(new Dimension(132, 29));
        clear.addActionListener(e -> clearChat());
        convoHeader.add(clear, BorderLayout.EAST);
        conversation.add(convoHeader, BorderLayout.NORTH);

        chatContainer = new JPanel();
        chatContainer.setLayout(new BoxLayout(chatContainer, BoxLayout.Y_AXIS));
        chatContainer.setOpaque(false);
        chatContainer.setBorder(new EmptyBorder(18, 26, 24, 26));
        chatScroll = new JScrollPane(chatContainer);
        chatScroll.setBorder(null);
        chatScroll.setOpaque(false);
        chatScroll.getViewport().setOpaque(false);
        chatScroll.getVerticalScrollBar().setUnitIncrement(20);
        chatScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        // Use JLayeredPane for chat area with thinking overlay on top (no layout manager)
        JLayeredPane chatLayeredPane = new JLayeredPane();
        chatLayeredPane.setOpaque(false);
        chatLayeredPane.add(chatScroll, JLayeredPane.DEFAULT_LAYER);
        chatLayer = chatLayeredPane;

        thinkingOverlay = new owlcat_animations.ThinkingOverlay(chatScroll);
        chatLayeredPane.add(thinkingOverlay, JLayeredPane.PALETTE_LAYER);

        // Layout components manually when resized
        chatLayeredPane.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                chatContainer.revalidate();
                chatContainer.repaint();
                if (chatScroll != null) {
                    chatScroll.setBounds(0, 0, chatLayeredPane.getWidth(), chatLayeredPane.getHeight());
                }
                if (thinkingOverlay != null) {
                    thinkingOverlay.setBounds(0, 0, chatLayeredPane.getWidth(), chatLayeredPane.getHeight());
                }
            }
        });

        conversation.add(chatLayeredPane, BorderLayout.CENTER);
        emptyStatePanel = createEmptyStatePanel();
        chatContainer.add(emptyStatePanel);
        chatContainer.add(Box.createVerticalGlue());

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, conversation);
        split.setResizeWeight(0.0);
        split.setDividerLocation(262);
        split.setDividerSize(6);
        split.setContinuousLayout(true);
        split.setBorder(null);
        split.setOpaque(false);
        outer.add(split, BorderLayout.CENTER);
        return outer;
    }

    /** Quiet model controls above a full-height, aligned message composer. */
    private static JPanel buildBottomArea() {
        JPanel dock = createGlassCard();
        dock.setLayout(new BorderLayout(0, 10));
        dock.setBorder(new EmptyBorder(12, 16, 10, 16));

        JPanel modelBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        modelBar.setOpaque(false);
        providerCombo = new JComboBox<>();
        providerCombo.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        providerCombo.setPreferredSize(new Dimension(158, 32));
        providerCombo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                if (value instanceof owlcat_provider_config) setText(((owlcat_provider_config)value).label);
                return this;
            }
        });
        providerCombo.addActionListener(e -> onProviderChanged());
        modelPickButton = styledButton("Choose model", "Search and select a model across providers");
        modelPickButton.setPreferredSize(new Dimension(250, 32));
        modelPickButton.addActionListener(e -> owlcat_dialogs.showModelSearchPopup(modelPickButton));
        effortCombo = new JComboBox<>(new String[]{"default", "minimal", "low", "medium", "high"});
        effortCombo.setSelectedItem("medium");
        effortCombo.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        effortCombo.setPreferredSize(new Dimension(104, 32));
        String cachedEffort = cacheManager()!=null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_EFFORT) : null;
        if (cachedEffort != null) effortCombo.setSelectedItem(cachedEffort);
        effortCombo.addActionListener(e -> {
            if (cacheManager()!=null && effortCombo.getSelectedItem()!=null)
                cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_EFFORT, effortCombo.getSelectedItem().toString());
        });
        JButton testModel = styledButton("Test access", "Send a small real prompt to verify access, billing and quota");
        testModel.setPreferredSize(new Dimension(96, 32));
        testModel.addActionListener(e -> testSelectedModel());
        JButton refresh = styledButton("Refresh", "Refresh models from selected provider");
        refresh.setPreferredSize(new Dimension(78, 32));
        refresh.addActionListener(e -> refreshCurrentProviderModels());
        JButton apiKeys = styledButton("API keys", "Open the AI API settings to add or edit provider keys");
        apiKeys.setPreferredSize(new Dimension(96, 32));
        apiKeys.addActionListener(e -> openAiApiSettings());
        JLabel reasoningLabel = new JLabel("Reasoning");
        reasoningLabel.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        reasoningLabel.setForeground(app_theme.muted());
        modelBar.add(providerCombo);
        modelBar.add(modelPickButton);
        modelBar.add(reasoningLabel);
        modelBar.add(effortCombo);
        modelBar.add(testModel);
        modelBar.add(refresh);
        modelBar.add(apiKeys);
        dock.add(modelBar, BorderLayout.NORTH);
        dock.add(buildInputRow(), BorderLayout.CENTER);
        return dock;
    }

    private static JPanel buildInputRow() {
        JPanel wrap = new JPanel(new BorderLayout(0, 6));
        wrap.setOpaque(false);
        JPanel inputRow = new JPanel(new BorderLayout(10, 0));
        inputRow.setOpaque(false);

        chatInput = new JTextArea(1, 50);
        chatInput.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        chatInput.setForeground(app_theme.text());
        chatInput.setBackground(app_theme.glassPanelBg());
        chatInput.setCaretColor(app_theme.accent());
        chatInput.setLineWrap(true);
        chatInput.setWrapStyleWord(true);
        chatInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Message OwlCat. Type / for commands. Shift+Enter for a new line.");
        chatInput.putClientProperty(FlatClientProperties.STYLE, "background: " + toHex(app_theme.glassPanelBg()));
        chatInput.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.accent(), 75), 1, true),
                new EmptyBorder(8, 14, 8, 14)));
        chatInput.setToolTipText("Enter sends. Shift+Enter inserts a newline. Start with / for commands.");
        chatInput.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode()==KeyEvent.VK_ENTER && !e.isShiftDown()) { e.consume(); sendPrompt(); }
                if (e.getKeyCode()==KeyEvent.VK_ESCAPE) chatInput.setText("");
            }
            @Override public void keyTyped(KeyEvent e) {
                char c = e.getKeyChar();
                if (c == '/' && chatInput.getText().trim().isEmpty()) {
                    owlcat_dialogs.showSlashCommandPopup(chatInput);
                }
            }
        });
        JScrollPane inputScroll = new JScrollPane(chatInput);
        inputScroll.setBorder(null);
        inputScroll.setOpaque(false);
        inputScroll.getViewport().setOpaque(false);
        inputScroll.setPreferredSize(new Dimension(640, 42));
        inputScroll.setMinimumSize(new Dimension(220, 42));
        inputRow.add(inputScroll, BorderLayout.CENTER);

        composerActionLayout = new CardLayout();
        composerActionPanel = new JPanel(composerActionLayout);
        composerActionPanel.setOpaque(false);
        composerActionPanel.setPreferredSize(new Dimension(112, 42));
        composerActionPanel.setMinimumSize(new Dimension(112, 42));
        composerActionPanel.setMaximumSize(new Dimension(112, 42));
        sendBtn = new JButton("Send");
        sendBtn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        sendBtn.setPreferredSize(new Dimension(112, 42));
        sendBtn.setMinimumSize(new Dimension(112, 42));
        sendBtn.setMaximumSize(new Dimension(112, 42));
        sendBtn.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF; arc: 10");
        sendBtn.setFocusPainted(false);
        sendBtn.addActionListener(e -> sendPrompt());
        stopBtn = styledButton("Stop", "Cancel the current agent run");
        stopBtn.setPreferredSize(new Dimension(112, 42));
        stopBtn.setMinimumSize(new Dimension(112, 42));
        stopBtn.setMaximumSize(new Dimension(112, 42));
        stopBtn.addActionListener(e -> stopAgent());
        composerActionPanel.add(sendBtn, "send");
        composerActionPanel.add(stopBtn, "stop");
        composerActionLayout.show(composerActionPanel, "send");
        inputRow.add(composerActionPanel, BorderLayout.EAST);
        wrap.add(inputRow, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        JLabel hint = new JLabel("/init    /new    /clear    /help    /model    /settings    /api    /workspace    /mcp    /skills");
        hint.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        hint.setForeground(app_theme.muted());
        footer.add(hint, BorderLayout.WEST);
        JLabel keyHint = new JLabel("Enter to send  |  Shift+Enter for newline");
        keyHint.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        keyHint.setForeground(app_theme.muted());
        footer.add(keyHint, BorderLayout.EAST);
        wrap.add(footer, BorderLayout.SOUTH);
        return wrap;
    }

    private static JPanel createEmptyStatePanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        JLabel eyebrow = new JLabel("OWLCAT AGENT");
        eyebrow.setAlignmentX(Component.CENTER_ALIGNMENT);
        eyebrow.setFont(new Font("Segoe UI", Font.BOLD, 10));
        eyebrow.setForeground(app_theme.brand());
        JLabel heading = new JLabel("What are we working on?");
        heading.setAlignmentX(Component.CENTER_ALIGNMENT);
        heading.setFont(new Font("Segoe UI", Font.BOLD, 23));
        heading.setForeground(app_theme.text());
        JLabel description = new JLabel("Ask a question, inspect a codebase, or describe a task.");
        description.setAlignmentX(Component.CENTER_ALIGNMENT);
        description.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        description.setForeground(app_theme.muted());
        content.add(eyebrow);
        content.add(Box.createVerticalStrut(12));
        content.add(heading);
        content.add(Box.createVerticalStrut(8));
        content.add(description);
        content.add(Box.createVerticalStrut(22));
        JPanel suggestions = new JPanel(new GridLayout(1, 3, 10, 0));
        suggestions.setOpaque(false);
        suggestions.add(suggestionCard("Understand a project", "Use /init to map the codebase"));
        suggestions.add(suggestionCard("Fix a problem", "Describe the bug and expected result"));
        suggestions.add(suggestionCard("Build something", "Explain the feature you want"));
        content.add(suggestions);
        panel.add(content, new GridBagConstraints(0, 0, 1, 1, 1, 1,
                GridBagConstraints.CENTER, GridBagConstraints.NONE, new Insets(12, 12, 12, 12), 0, 0));
        return panel;
    }

    private static JPanel suggestionCard(String title, String detail) {
        JPanel card = new JPanel(new BorderLayout(0, 7));
        card.setOpaque(false);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.muted(), 45), 1, true),
                new EmptyBorder(12, 12, 12, 12)));
        JLabel heading = new JLabel(title);
        heading.setFont(new Font("Segoe UI", Font.BOLD, 11));
        heading.setForeground(app_theme.text());
        JLabel sub = new JLabel("<html><div style='width:130px'>" + detail + "</div></html>");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        sub.setForeground(app_theme.muted());
        card.add(heading, BorderLayout.NORTH);
        card.add(sub, BorderLayout.CENTER);
        return card;
    }

    private static JLabel sectionLabel(String value) {
        JLabel l = new JLabel(value); l.setFont(new Font("Segoe UI", Font.BOLD, 10)); l.setForeground(app_theme.muted());
        l.setBorder(new EmptyBorder(2, 3, 2, 3)); return l;
    }


    // ---------------- Workspace, chat and slash-command actions ----------------
    private static void loadWorkspaces() {
        workspaces.clear();
        String raw = null;
        // Workspace list lives in the shared cache; preferences are only a legacy fallback.
        if (cacheManager() != null) raw = cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_WORKSPACES);
        if (raw == null || raw.trim().isEmpty()) raw = UI_PREFS.get("workspaces", "");
        for (String line : raw.split("\n")) { if (line.trim().isEmpty()) continue; File f = new File(line.trim()); if (f.isDirectory()) workspaces.add(f); }
        for (File f : workspaces) workspaceTokenTotals.put(workspaceUsageKey(f), UI_PREFS.getLong(workspaceUsageKey(f), 0L));
        if (currentProjectRoot != null && currentProjectRoot.isDirectory() && !containsWorkspace(currentProjectRoot)) workspaces.add(0, currentProjectRoot);
        if (workspaces.isEmpty()) { String cached = cacheManager() != null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_PROJECT) : null; if (cached != null && new File(cached).isDirectory()) workspaces.add(new File(cached)); }
        persistWorkspaces(); refreshNavigation();
    }
    private static boolean containsWorkspace(File f) { for (File x : workspaces) if (sameWorkspace(x, f)) return true; return false; }
    private static boolean sameWorkspace(File a, File b) { try { return a.getCanonicalPath().equalsIgnoreCase(b.getCanonicalPath()); } catch (Exception e) { return a.getAbsolutePath().equalsIgnoreCase(b.getAbsolutePath()); } }
    private static void persistWorkspaces() {
        StringBuilder b = new StringBuilder();
        for (File f : workspaces) b.append(f.getAbsolutePath()).append('\n');
        if (cacheManager() != null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_WORKSPACES, b.toString());
        UI_PREFS.put("workspaces", b.toString());
    }

    // ---------------- Public workspace API (settings dialog + navigation) ----------------

    public static java.util.List<File> getWorkspaces() { return new ArrayList<>(workspaces); }

    public static boolean isActiveWorkspace(File f) { return currentProjectRoot != null && f != null && sameWorkspace(currentProjectRoot, f); }

    public static void addWorkspaceFolder(File f) {
        if (f == null || !f.isDirectory()) return;
        if (!containsWorkspace(f)) workspaces.add(f);
        persistWorkspaces();
        activateWorkspace(f);
    }

    public static void activateWorkspace(File f) {
        if (f == null || !f.isDirectory()) return;
        if (isActiveWorkspace(f)) return;
        projectField.setText(f.getAbsolutePath());
        setProjectFromField();
        refreshNavigation();
    }

    public static void removeWorkspaceFolder(File f) {
        if (f == null) return;
        workspaces.removeIf(x -> sameWorkspace(x, f));
        persistWorkspaces();
        if (isActiveWorkspace(f)) {
            if (workspaces.isEmpty()) {
                currentProjectRoot = null;
                projectField.setText("");
                setProjectFromField();
            } else {
                activateWorkspace(workspaces.get(0));
            }
        }
        refreshNavigation();
    }


    private static void refreshNavigation() {
        if(workspaceListModel==null)return; rebuildingNavigation=true;
        workspaceListModel.clear(); int selected=-1;
        for(int i=0;i<workspaces.size();i++){File f=workspaces.get(i);workspaceListModel.addElement(f.getName());if(currentProjectRoot!=null&&sameWorkspace(f,currentProjectRoot))selected=i;}
        if(selected>=0)workspaceList.setSelectedIndex(selected);
        if(chatListModel!=null){
            chatListModel.clear();
            if(currentProjectRoot!=null){
                for(Map.Entry<String,owlcat_session> entry:chatSessionsByLabel.entrySet()) if(entry.getValue().projectRoot!=null && sameWorkspace(entry.getValue().projectRoot,currentProjectRoot)) chatListModel.addElement(entry.getKey());
                String currentLabel=chatLabelsById.get(activeChatKey);
                if(currentLabel!=null) chatList.setSelectedValue(currentLabel,true);
                else if(chatListModel.size()>0) chatList.setSelectedIndex(chatListModel.size()-1);
            }
        }
        rebuildingNavigation=false;
        updateUsageLabel();
    }
    private static void activateWorkspaceByName(String name) {
        if (name == null) return;
        for (File f : workspaces) if (f.getName().equals(name)) { activateWorkspace(f); return; }
    }
    private static void addWorkspace() {
        JFileChooser fc = local_storage.chooser(String.valueOf(currentProjectRoot), JFileChooser.DIRECTORIES_ONLY, "Add OwlCat workspace folder");
        if (fc.showOpenDialog(owlcatRootPanel) != JFileChooser.APPROVE_OPTION) return;
        addWorkspaceFolder(fc.getSelectedFile());
        refreshNavigation();
    }
    public static void manageWorkspace() {
        if (currentProjectRoot == null) { addWorkspace(); return; }
        String[] options = {"Change folder path", "Add workspace", "Remove from list", "Cancel"};
        int choice = JOptionPane.showOptionDialog(owlcatRootPanel, "Active workspace: " + currentProjectRoot.getAbsolutePath(),
                "Manage workspace", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (choice == 0) {
            JFileChooser fc = local_storage.chooser(currentProjectRoot.getAbsolutePath(), JFileChooser.DIRECTORIES_ONLY, "Change OwlCat workspace");
            if (fc.showOpenDialog(owlcatRootPanel) == JFileChooser.APPROVE_OPTION) {
                File chosen = fc.getSelectedFile();
                workspaces.removeIf(x -> sameWorkspace(x, currentProjectRoot));
                addWorkspaceFolder(chosen);
                refreshNavigation();
            }
        } else if (choice == 1) addWorkspace();
        else if (choice == 2) {
            int ok = JOptionPane.showConfirmDialog(owlcatRootPanel,
                    "Remove this workspace from OwlCat's list? The folder and its files will NOT be deleted.",
                    "Remove workspace", JOptionPane.YES_NO_OPTION);
            if (ok == JOptionPane.YES_OPTION) {
                File active = currentProjectRoot;
                removeWorkspaceFolder(active);
                if (workspaces.isEmpty()) addSystemCard("No workspace", "Add a workspace folder from the left rail to start again.");
            }
        }
    }
    private static void createNewChat() {
        if(currentProjectRoot==null||!currentProjectRoot.isDirectory()){JOptionPane.showMessageDialog(owlcatRootPanel,"Select a workspace first.");return;}
        // A new conversation takes over the run; the previous one is stopped first so only one chat streams.
        if (currentSession != null && currentSession.isRunning()) {
            owlcat_logger.warn("interface: cancelling the running chat before starting a new one");
            currentSession.cancel();
        }
        currentSession=owlcat_session.create(currentProjectRoot);currentSession.setListener(createListener());currentSession.setPermissionAsker(owlcatPermissionAsker);
        activeChatKey=currentSession.id; String label="Chat "+(++chatCounter); registerChat(currentSession,label); clearChat(); addSystemCard("New conversation","Workspace: "+currentProjectRoot.getName()+"\nReady. Type a prompt or use / for commands.");
        refreshNavigation(); if(chatListModel!=null)chatList.setSelectedValue(label,true); updateUsageLabel();
        owlcat_logger.info("interface: new chat \"" + label + "\" in " + currentProjectRoot.getName());
    }
    private static void registerChat(owlcat_session session, String label) {
        if(session==null)return;
        String existing=chatLabelsById.get(session.id);
        if(existing!=null)return;
        // keep labels unique so two conversations cannot share one entry
        String unique = label;
        int n = 2;
        while (chatSessionsByLabel.containsKey(unique) && chatSessionsByLabel.get(unique) != session) {
            unique = label + " " + (n++);
        }
        chatSessionsByLabel.put(unique,session); chatLabelsById.put(session.id,unique);
        chatTokenTotals.putIfAbsent(session.id,0L);
        // Keep the rail bounded: drop the oldest conversation once it grows past the cap.
        while (chatSessionsByLabel.size() > 30) {
            java.util.Iterator<Map.Entry<String, owlcat_session>> it = chatSessionsByLabel.entrySet().iterator();
            if (!it.hasNext()) break;
            Map.Entry<String, owlcat_session> oldest = it.next();
            if (oldest.getValue() == session) break;
            it.remove();
            chatLabelsById.remove(oldest.getValue().id);
            chatTokenTotals.remove(oldest.getValue().id);
            owlcat_logger.debug("interface: dropped old chat \"" + oldest.getKey() + "\" from the rail");
        }
    }
    private static void selectChatByName(String name) {
        if(name==null)return; owlcat_session target=chatSessionsByLabel.get(name); if(target==null||target==currentSession)return;
        stopRunningChatForSwitch();
        currentSession=target; activeChatKey=target.id; currentSession.setListener(createListener()); currentSession.setPermissionAsker(owlcatPermissionAsker);
        flushStreamingTimer(); streamingCardOpen=false; lastStreamingWrapper=null; activeStreamEvent=null;
        sendEpoch.incrementAndGet();
        releasePromptGuard();
        chatContainer.removeAll();
        for(owlcat_session.AgentEvent event:target.getHistory()) if(!(event.type==owlcat_session.AgentEvent.Type.ASSISTANT_TEXT&&event.streaming)) renderEvent(event,false);
        if(chatContainer.getComponentCount()==0)addSystemCard("Conversation restored",name);
        updateStateChip(target.getState()); updateUsageLabel(); scrollToBottom();
        owlcat_logger.info("interface: switched to chat \"" + name + "\"");
    }
    private static void updateUsageLabel() {
        if(usageLabel==null)return;
        long chat=activeChatKey.isEmpty()?0:chatTokenTotals.getOrDefault(activeChatKey,0L);
        long workspace=0; for(long value:workspaceTokenTotals.values()) workspace+=value;
        long context=0; if(currentSession!=null) for(owlcat_session.AgentEvent e:currentSession.getHistory()) if(e.body!=null)context+=estimateTokens(e.body);
        usageLabel.setText("Context ~"+formatTokens(context)+"  |  Chat ~"+formatTokens(chat)+"  |  All workspaces ~"+formatTokens(workspace));
    }
    private static String workspaceUsageKey(File f){return "workspace.tokens."+Integer.toHexString(f.getAbsolutePath().toLowerCase(Locale.ROOT).hashCode());}
    private static long estimateTokens(String text){return text==null?0:Math.max(0,(text.length()+3)/4);}
    private static String formatTokens(long n){return n>=1000000?String.format(Locale.ROOT,"%.1fM",n/1000000.0):n>=1000?String.format(Locale.ROOT,"%.1fk",n/1000.0):String.valueOf(n);}

    private static void handleSlashCommand(String raw) {
        String[] parts=raw.trim().split("\\s+",2);String command=parts[0].toLowerCase(Locale.ROOT);String arg=parts.length>1?parts[1].trim():"";
        switch(command){
            case "/clear": clearChat(); addSystemCard("Conversation cleared","The visible transcript was cleared. Agent session memory remains available."); break;
            case "/new": createNewChat(); break;
            case "/help": addSystemCard("Slash commands","/init | initialize this project\n/new | new conversation\n/clear | clear visible transcript\n/model | choose model\n/settings | OwlCat settings\n/api | AI API settings\n/workspace | memory, permissions and workspaces\n/mcp | MCP servers and skills\n/skills | MCP servers and skills"); break;
            case "/model": owlcat_dialogs.showModelSearchPopup(modelPickButton); break;
            case "/settings": openSettingsHub(); break;
            case "/api": openAiApiSettings(); break;
            case "/workspace": openWorkspaceSettings(); break;
            case "/mcp": case "/skills": openMcpSkillsSettings(); break;
            case "/init":
                String initPrompt="Initialize this code workspace for an AI coding agent. Inspect the repository structure, identify languages, build/test commands, important modules, conventions and safety constraints. Create or update an AGENTS.md (or project-appropriate agent instruction file) with concise, verified project guidance. Do not invent facts; inspect files first. Summarize what you discovered."+(arg.isEmpty()?"":"\nAdditional focus: "+arg);
                chatInput.setText(initPrompt); sendPrompt(); break;
            default: addSystemCard("Unknown command", "Unknown slash command: "+command+"\nType /help to see available commands.");
        }
    }

    private static JPanel createGlassPanel() {
        return new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D)g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(glassBg());
                g2.fillRoundRect(0,0,getWidth(),getHeight(),18,18);
                g2.setColor(glassBorder());
                g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,18,18);
                g2.dispose();
                super.paintComponent(g);
            }
        };
    }

    private static JPanel createGlassCard() {
        JPanel p = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D)g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(cardColor());
                g2.fillRoundRect(0,0,getWidth(),getHeight(),14,14);
                g2.setColor(app_theme.withAlpha(app_theme.accent(), 30));
                g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,14,14);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(8,8,8,8));
        return p;
    }

    private static JButton styledButton(String text, String tip) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setPreferredSize(new Dimension(90,28));
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 10; borderColor: $Component.accentColor");
        b.setToolTipText(tip);
        b.setFocusPainted(false);
        return b;
    }

    private static void chooseProject() {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Select OwlCat Project Root");
        String cur = projectField.getText().trim();
        if (!cur.isEmpty()) {
            File cf = new File(cur);
            if (cf.exists()) fc.setCurrentDirectory(cf.isDirectory()?cf:cf.getParentFile());
        } else {
            File def = new File(local_storage.get_default_path());
            if (def.exists()) fc.setCurrentDirectory(def);
        }
        if (fc.showOpenDialog(owlcatRootPanel) == JFileChooser.APPROVE_OPTION) {
            projectField.setText(fc.getSelectedFile().getAbsolutePath());
            setProjectFromField();
        }
    }

    private static void setProjectFromField() {
        String path = projectField.getText().trim();
        if (path.isEmpty()) {
            stopRunningChatForSwitch();
            currentProjectRoot = null;
            currentSession = null; activeChatKey = "";
            if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROJECT, "");
            refreshNavigation(); updateUsageLabel();
            projectStatus.setText("No project set - select a folder to enable file operations");
            projectStatus.setForeground(app_theme.warn());
            owlcat_logger.warn("interface: project cleared");
            main_frame.appendToLog("OwlCat project cleared", "warning");
            return;
        }
        File f = new File(path);
        if (!f.exists() || !f.isDirectory()) {
            projectStatus.setText("Invalid folder - not found or not a directory");
            projectStatus.setForeground(app_theme.bad());
            owlcat_logger.warn("interface: invalid project folder " + path);
            return;
        }
        if (!isActiveWorkspace(f)) stopRunningChatForSwitch();
        currentProjectRoot = f;
        workspaceTokenTotals.put(workspaceUsageKey(f), UI_PREFS.getLong(workspaceUsageKey(f), 0L));
        if (!containsWorkspace(f)) { workspaces.add(f); persistWorkspaces(); }
        if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROJECT, f.getAbsolutePath());
        projectStatus.setText("Project: " + f.getAbsolutePath() + " (counting...)");
        projectStatus.setForeground(app_theme.good());
        owlcat_logger.info("interface: project set " + f.getAbsolutePath());
        main_frame.appendToLog("OwlCat project set: " + f.getAbsolutePath(), "result");
        new Thread(() -> {
            int cnt = countFiles(f);
            SwingUtilities.invokeLater(() -> {
                if (currentProjectRoot != null && currentProjectRoot.getAbsolutePath().equals(f.getAbsolutePath())) {
                    projectStatus.setText("Project: " + f.getAbsolutePath() + " (" + cnt + " files)");
                }
            });
            owlcat_logger.debug("interface: project file count " + cnt + " for " + f.getAbsolutePath());
        }, "owlcat-count").start();
        bindSession();
        new Thread(() -> {
            handleMemoryDiscovery(f);
            owlcat_memory_manager mm = new owlcat_memory_manager(f);
            mm.ensurePersistent(f.getName());
            owlcat_logger.debug("interface: ensured memory for " + f.getName() + " -> " + mm.memoryFile().getAbsolutePath());
        }, "owlcat-memory-init").start();
    }

    private static void loadProjectFromCache() {
        String cached = cacheManager()!=null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_PROJECT) : null;
        if (cached != null && !cached.isEmpty()) {
            File f = new File(cached);
            if (f.isDirectory()) {
                currentProjectRoot = f;
                projectField.setText(cached);
                projectStatus.setText("Project: " + f.getAbsolutePath() + " (counting...)");
                projectStatus.setForeground(app_theme.good());
                owlcat_logger.info("interface: restored project from cache " + f.getAbsolutePath());
                new Thread(() -> {
                    int cnt = countFiles(f);
                    SwingUtilities.invokeLater(() -> {
                        if (currentProjectRoot != null && currentProjectRoot.getAbsolutePath().equals(f.getAbsolutePath())) {
                            projectStatus.setText("Project: " + f.getAbsolutePath() + " (" + cnt + " files)");
                        }
                    });
                }, "owlcat-count-restore").start();
                new Thread(() -> {
                    handleMemoryDiscovery(f);
                    owlcat_memory_manager mm = new owlcat_memory_manager(f);
                    mm.ensurePersistent(f.getName());
                }, "owlcat-memory-restore").start();
            } else {
                owlcat_logger.warn("interface: cached project missing " + cached);
            }
        }
    }

    private static int countFiles(File root) {
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(root.toPath())) {
            return (int)s.filter(p->p.toFile().isFile()).limit(5000).count();
        } catch(Exception e){ owlcat_logger.warn("interface: countFiles failed " + e.getMessage()); return 0; }
    }

    /** True while the provider combo is rebuilt; suppresses cache writes from its action events. */
    private static boolean populatingProviders = false;

    private static void refreshProviderCombo() {
        if (providerCombo == null) return;
        Object prev = providerCombo.getSelectedItem();
        String prevId = prev instanceof owlcat_provider_config ? ((owlcat_provider_config)prev).id : null;
        populatingProviders = true;
        try {
            providerCombo.removeAllItems();
            List<owlcat_provider_config> enabled = owlcat_provider_store.enabled();
            List<owlcat_provider_config> all = owlcat_provider_store.all();
            List<owlcat_provider_config> toShow = enabled.isEmpty() ? all : enabled;
            for (owlcat_provider_config c : toShow) providerCombo.addItem(c);
            if (providerCombo.getItemCount() == 0) {
                modelPickButton.setText("No provider - add in Setup");
                selectedModelEntry = null;
                currentProviderModels.clear();
                return;
            }
            boolean restored = false;
            if (prevId != null) {
                for (int i = 0; i < providerCombo.getItemCount(); i++) {
                    if (providerCombo.getItemAt(i).id.equals(prevId)) { providerCombo.setSelectedIndex(i); restored = true; break; }
                }
            }
            if (!restored) {
                // Prefer the provider that owns the remembered model, then the remembered provider.
                String rememberedProvider = null;
                String rememberedKey = cacheManager() != null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_MODEL_KEY) : null;
                if (rememberedKey != null && rememberedKey.contains("::")) rememberedProvider = rememberedKey.substring(0, rememberedKey.indexOf("::"));
                String cachedProv = rememberedProvider != null ? rememberedProvider
                        : (cacheManager() != null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_PROVIDER) : null);
                if (cachedProv != null) {
                    for (int i = 0; i < providerCombo.getItemCount(); i++) {
                        if (providerCombo.getItemAt(i).id.equals(cachedProv)) { providerCombo.setSelectedIndex(i); restored = true; break; }
                    }
                }
            }
            if (!restored) providerCombo.setSelectedIndex(0);
        } finally {
            populatingProviders = false;
        }
        onProviderChanged();
    }

    private static void onProviderChanged() {
        if (populatingProviders) return;
        owlcat_provider_config sel = (owlcat_provider_config) providerCombo.getSelectedItem();
        if (sel == null) {
            currentProviderModels.clear();
            modelPickButton.setText("Select provider first");
            selectedModelEntry = null;
            return;
        }
        if (cacheManager() != null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROVIDER, sel.id);
        List<String> models = sel.cached_models != null ? sel.cached_models : new ArrayList<>();
        currentProviderModels.clear();
        for (String m : models) currentProviderModels.add(new ModelEntry(sel.id, sel.label, sel.base_url, m));
        if (currentProviderModels.isEmpty()) {
            String why = !sel.has_key() ? "no API key" : "0 models (Verify)";
            modelPickButton.setText(sel.label + " - " + why);
            selectedModelEntry = null;
            if (sel.has_key()) autoFetchModelsIfNeeded(sel);
            return;
        }
        // Restore the exact provider+model pair first, then the plain model id.
        String rememberedKey = cacheManager() != null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_MODEL_KEY) : null;
        String rememberedModel = cacheManager() != null ? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_MODEL) : null;
        ModelEntry toSelect = null;
        if (rememberedKey != null) {
            for (ModelEntry e : currentProviderModels) if (modelKey(e).equals(rememberedKey)) { toSelect = e; break; }
        }
        if (toSelect == null && rememberedModel != null) {
            for (ModelEntry e : currentProviderModels) if (e.modelId.equals(rememberedModel)) { toSelect = e; break; }
        }
        if (toSelect == null) toSelect = currentProviderModels.get(0);
        selectedModelEntry = toSelect;
        rememberModel(toSelect);
        String availability = modelAvailability.getOrDefault(modelKey(toSelect), STATUS_UNTESTED);
        modelPickButton.setText(("VERIFIED".equals(availability) ? "[OK] " : "[ ] ") + toSelect.display());
    }

    /** Stores the chosen model in the shared cache (provider+model and plain id). */
    static void rememberModel(ModelEntry e) {
        if (e == null || cacheManager() == null) return;
        cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_MODEL, e.modelId);
        cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_MODEL_KEY, modelKey(e));
        cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROVIDER, e.providerId);
        // Flush now so the choice survives closing the chat right after picking a model.
        cacheManager().flush();
        owlcat_logger.debug("interface: remembered model " + modelKey(e));
    }

    private static void refreshCurrentProviderModels() {
        owlcat_provider_config sel = (owlcat_provider_config) providerCombo.getSelectedItem();
        if (sel == null) { main_frame.appendToLog("Select a provider first", "warning"); return; }
        main_frame.appendToLog("Refreshing models for " + sel.label + "...", "debug");
        new Thread(() -> {
            try {
                List<String> models = owlcat_api_connections.listModels(sel);
                sel.cached_models = models;
                sel.model_count = models.size();
                sel.last_verified_ms = System.currentTimeMillis();
                sel.last_error = null;
                owlcat_provider_store.upsert(sel);
                SwingUtilities.invokeLater(() -> {
                    onProviderChanged();
                    main_frame.appendToLog("Refreshed " + sel.label + ": " + models.size() + " models", "result");
                });
            } catch (Exception e) {
                String msg = e.getMessage();
                sel.last_error = msg;
                owlcat_provider_store.upsert(sel);
                main_frame.appendToLog("Refresh failed (" + sel.label + "): " + msg, "error");
            }
        }).start();
    }

    private static void autoFetchModelsIfNeeded(owlcat_provider_config sel) {
        if (sel == null || !sel.has_key()) return;
        if (sel.cached_models != null && !sel.cached_models.isEmpty()) return;
        if (!autoFetchingProviders.add(sel.id)) return;
        final String providerId = sel.id;
        new Thread(() -> {
            try {
                List<String> models = owlcat_api_connections.listModels(sel);
                if (models != null && !models.isEmpty()) {
                    sel.cached_models = models;
                    sel.model_count = models.size();
                    sel.last_verified_ms = System.currentTimeMillis();
                    sel.last_error = null;
                    owlcat_provider_store.upsert(sel);
                    owlcat_logger.result("interface: auto-fetched " + models.size() + " models for " + sel.label);
                    SwingUtilities.invokeLater(owlcat_interface::onProviderChanged);
                }
            } catch (Exception ex) {
                sel.last_error = ex.getMessage();
                owlcat_provider_store.upsert(sel);
                owlcat_logger.warn("interface: auto-fetch models failed for " + sel.label + ": " + ex.getMessage());
            } finally {
                autoFetchingProviders.remove(providerId);
            }
        }, "owlcat-model-autofetch").start();
    }

    private static void handleMemoryDiscovery(File root) {
        if (root == null) return;
        String key = root.getAbsolutePath();
        synchronized (memoryDiscoveredProjects) {
            if (memoryDiscoveredProjects.contains(key)) return;
            memoryDiscoveredProjects.add(key);
        }
        try {
            File already = owlcat_memory_manager.getSavedMemoryFile(root);
            if (already != null) {
                owlcat_logger.debug("interface: memory discovery skipped, saved exists " + already.getAbsolutePath());
                return;
            }
            File discovered = owlcat_memory_manager.discoverMdFile(root);
            if (discovered != null && discovered.isFile()) {
                owlcat_memory_manager.saveMemoryFile(root, discovered);
                owlcat_logger.info("interface: memory discovery found " + discovered.getAbsolutePath() + " for " + root.getName());
                main_frame.appendToLog("Memory: using existing " + discovered.getName() + " at " + discovered.getAbsolutePath(), "info");
            } else {
                owlcat_logger.debug("interface: memory discovery none, will create AGENT_MEMORY.md");
            }
        } catch (Exception e) { owlcat_logger.warn("interface: memory discovery failed " + e.getMessage()); }
    }

    private static void bindSession() {
        sendEpoch.incrementAndGet();
        streamingCardOpen = false;
        lastStreamingWrapper = null;
        activeStreamEvent = null;
        releasePromptGuard();
        if (currentProjectRoot==null) {
            addSystemCard("No project set", "Choose a project folder above to start an agent session. Edits outside the project will ask for permission.");
            return;
        }
        owlcat_session existing = owlcat_session.latestFor(currentProjectRoot);
        if (existing!=null) {
            currentSession = existing;
            activeChatKey = currentSession.id;
            registerChat(currentSession,"Conversation");
            currentSession.setListener(createListener());
            for (owlcat_session.AgentEvent e : currentSession.getHistory()) {
                if (e.type == owlcat_session.AgentEvent.Type.ASSISTANT_TEXT && e.streaming) continue;
                renderEvent(e, false);
            }
            updateStateChip(currentSession.getState());
            addSystemCard("Session restored", "Resumed session "+currentSession.id.substring(0,8)+" - "+currentSession.getState());
        } else {
            currentSession = owlcat_session.create(currentProjectRoot);
            activeChatKey = currentSession.id;
            registerChat(currentSession,"Conversation");
            currentSession.setListener(createListener());
            currentSession.setPermissionAsker(owlcatPermissionAsker);
            owlcat_memory_manager mm = currentSession.getMemory();
            mm.ensurePersistent(currentProjectRoot.getName());
            addSystemCard("Agent ready", "Project: "+currentProjectRoot.getAbsolutePath()+"\nReady to help with smali, java, c++, rust and more. Pick a provider and model below.");
            updateStateChip(owlcat_session.State.IDLE);
        }
        currentSession.setPermissionAsker(owlcatPermissionAsker);
        if (workspaceTokenTotals.containsKey(workspaceUsageKey(currentProjectRoot)) == false) workspaceTokenTotals.put(workspaceUsageKey(currentProjectRoot), UI_PREFS.getLong(workspaceUsageKey(currentProjectRoot), 0L));
        refreshNavigation();
        updateUsageLabel();
    }

    private static boolean showModernPermissionDialog(String absPath, AtomicBoolean allowAlways) {
        final String pr = currentProjectRoot != null ? currentProjectRoot.getAbsolutePath() : "(no project set)";
        Window owner = SwingUtilities.getWindowAncestor(owlcatRootPanel);
        JDialog dlg = new JDialog(owner, owlcat_constants.PERMISSION_TITLE, Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setSize(560, 420);
        dlg.setLocationRelativeTo(owner);
        dlg.setLayout(new BorderLayout());

        JPanel root = new JPanel(new BorderLayout(0,0)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(app_theme.panelBg());
                g2.fillRoundRect(0,0,getWidth(),getHeight(),18,18);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        root.setOpaque(false);
        root.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.accent(), 70),1,true),
                new EmptyBorder(16,16,16,16)
        ));
        root.setBackground(app_theme.panelBg());

        JPanel header = new JPanel(new BorderLayout(10,10));
        header.setOpaque(false);
        JLabel icon = new JLabel("[!]");
        icon.setFont(new Font("Consolas", Font.BOLD, 24));
        icon.setForeground(app_theme.warn());
        header.add(icon, BorderLayout.WEST);
        JPanel titles = new JPanel(new GridLayout(2,1,0,2));
        titles.setOpaque(false);
        JLabel t1 = new JLabel(owlcat_constants.PERMISSION_HEADER);
        t1.setFont(new Font("Segoe UI", Font.BOLD, 15));
        t1.setForeground(app_theme.text());
        JLabel t2 = new JLabel(owlcat_constants.PERMISSION_SUB);
        t2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        t2.setForeground(app_theme.muted());
        titles.add(t1); titles.add(t2);
        header.add(titles, BorderLayout.CENTER);
        root.add(header, BorderLayout.NORTH);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
        center.setBorder(new EmptyBorder(14,0,10,0));

        JLabel pathLbl = new JLabel("Requested path:");
        pathLbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        pathLbl.setForeground(app_theme.text());
        pathLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(pathLbl);
        center.add(Box.createVerticalStrut(4));
        JTextArea pathArea = new JTextArea(absPath);
        pathArea.setFont(new Font("Consolas", Font.BOLD, 11));
        pathArea.setForeground(app_theme.text());
        pathArea.setBackground(app_theme.glassPanelBg());
        pathArea.setCaretColor(app_theme.accent());
        pathArea.setEditable(false);
        pathArea.setLineWrap(true);
        pathArea.setWrapStyleWord(true);
        pathArea.setBorder(new EmptyBorder(8,10,8,10));
        pathArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        JScrollPane pathScroll = new JScrollPane(pathArea);
        pathScroll.setBorder(BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.WARN, 80),1,true));
        pathScroll.setMaximumSize(new Dimension(520, 60));
        pathScroll.setPreferredSize(new Dimension(520, 48));
        pathScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(pathScroll);
        center.add(Box.createVerticalStrut(8));

        JLabel projLbl = new JLabel("Project root: " + pr);
        projLbl.setFont(new Font("Consolas", Font.PLAIN, 10));
        projLbl.setForeground(app_theme.muted());
        projLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(projLbl);
        center.add(Box.createVerticalStrut(12));

        JPanel hintCard = new JPanel(new BorderLayout(8,8)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(app_theme.glassCardBg());
                g2.fillRoundRect(0,0,getWidth(),getHeight(),12,12);
                g2.setColor(app_theme.withAlpha(app_theme.accent2(), 40));
                g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        hintCard.setOpaque(false);
        hintCard.setBorder(new EmptyBorder(10,12,10,12));
        hintCard.setMaximumSize(new Dimension(520, 80));
        hintCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel infoIcon = new JLabel("INFO");
        infoIcon.setFont(new Font("Segoe UI", Font.BOLD, 16));
        infoIcon.setForeground(app_theme.brand2());
        hintCard.add(infoIcon, BorderLayout.WEST);
        JTextArea info = new JTextArea(owlcat_constants.PERMISSION_INFO);
        info.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        info.setForeground(app_theme.text());
        info.setBackground(new Color(0,0,0,0));
        info.setOpaque(false);
        info.setEditable(false);
        info.setLineWrap(true);
        info.setWrapStyleWord(true);
        hintCard.add(info, BorderLayout.CENTER);
        center.add(hintCard);

        // Allow Always checkbox
        JCheckBox alwaysBox = new JCheckBox("Allow always for this path");
        alwaysBox.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        alwaysBox.setForeground(app_theme.text());
        alwaysBox.setOpaque(false);
        alwaysBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        alwaysBox.setBorder(new EmptyBorder(8,0,0,0));
        center.add(alwaysBox);

        root.add(center, BorderLayout.CENTER);

        AtomicBoolean res = new AtomicBoolean(false);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT,10,0));
        btns.setOpaque(false);
        btns.setBorder(new EmptyBorder(10,0,0,0));
        JButton deny = new JButton("Deny");
        deny.setFont(new Font("Segoe UI", Font.BOLD, 12));
        deny.setPreferredSize(new Dimension(110,36));
        deny.putClientProperty(FlatClientProperties.STYLE, "arc: 12; borderColor: #FF4D5E; foreground: #FF4D5E; background: #2A1E24");
        deny.addActionListener(e->{ res.set(false); dlg.dispose(); });
        JButton allow = new JButton("Allow");
        allow.setFont(new Font("Segoe UI", Font.BOLD, 12));
        allow.setPreferredSize(new Dimension(110,36));
        allow.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF; arc: 12");
        allow.addActionListener(e->{ res.set(true); allowAlways.set(alwaysBox.isSelected()); dlg.dispose(); });
        btns.add(deny); btns.add(allow);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.getRootPane().setDefaultButton(allow);
        dlg.setVisible(true);
        return res.get();
    }

    // Permission memory lives in owlcat_permissions so it survives restarts.

    private static final owlcat_toolbox.PermissionAsker owlcatPermissionAsker = absPath -> {
        // Master switch off = outside-project work is trusted without a prompt.
        if (!owlcat_permissions.askEnabled()) {
            owlcat_logger.debug("interface: outside access auto-allowed (prompt disabled) for " + absPath);
            return true;
        }
        // Check if already allowed always
        if (owlcat_permissions.isAllowed(absPath)) {
            owlcat_logger.debug("interface: permission ALLOWED (always) for: " + absPath);
            return true;
        }

        AtomicBoolean result = new AtomicBoolean(false);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        final AtomicBoolean allowAlways = new AtomicBoolean(false);
        Runnable ask = () -> {
            try {
                boolean v = showModernPermissionDialog(absPath, allowAlways);
                result.set(v);
            } catch (Exception e) { errorRef.set(e); }
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                ask.run();
            } else {
                SwingUtilities.invokeAndWait(ask);
            }
        } catch(Exception e){ owlcat_logger.error("interface: permission dialog invoke failed", e); return false; }
        if (errorRef.get() != null) { owlcat_logger.error("interface: permission dialog error", errorRef.get()); return false; }
        String decision = result.get()? "ALLOWED":"DENIED";
        owlcat_logger.warn("interface: permission " + decision + " for outside path: " + absPath);
        main_frame.appendToLog("Permission "+decision+" for outside path: "+absPath, result.get()?"result":"warning");
        if (result.get() && allowAlways.get()) {
            owlcat_permissions.allow(absPath);
            main_frame.appendToLog("Allow-always added: " + absPath, "info");
        }
        return result.get();
    };

    private static void removeEmptyState() {
        if (chatContainer == null || emptyStatePanel == null) return;
        chatContainer.remove(emptyStatePanel);
        for (Component c : chatContainer.getComponents()) {
            if (c instanceof Box.Filler) { chatContainer.remove(c); break; }
        }
    }

    // ---------------- Transcript actions ----------------

    /**
     * Cancels a chat that is still streaming before the user switches away from it,
     * so an abandoned run can never keep spending tokens in the background.
     */
    private static void stopRunningChatForSwitch() {
        try {
            if (currentSession != null && currentSession.isRunning()) {
                owlcat_logger.warn("interface: cancelling the running chat before a workspace/chat switch");
                currentSession.cancel();
            }
        } catch (Exception e) {
            owlcat_logger.warn("interface: cancel-on-switch failed - " + e.getMessage());
        }
        promptInFlight.set(false);
    }

    /** Clears the visible transcript but keeps the agent session (and its model context). */
    public static void clearChat() {
        sendEpoch.incrementAndGet();
        flushStreamingTimer();
        streamingCardOpen = false;
        lastStreamingWrapper = null;
        activeStreamEvent = null;
        finalizedStreams.clear();
        if (chatContainer == null) return;
        chatContainer.removeAll();
        emptyStatePanel = createEmptyStatePanel();
        chatContainer.add(emptyStatePanel);
        chatContainer.add(Box.createVerticalGlue());
        emptyStatePanel.setVisible(true);
        chatContainer.revalidate();
        chatContainer.repaint();
        owlcat_logger.info("interface: transcript cleared");
    }

    /** Copies the whole conversation (user + assistant + tool events) as plain text. */
    public static void copyFullTranscript() {
        StringBuilder sb = new StringBuilder();
        if (currentSession != null) {
            for (owlcat_session.AgentEvent e : currentSession.getHistory()) {
                if (e.body == null || e.body.trim().isEmpty()) continue;
                String who = e.type == owlcat_session.AgentEvent.Type.USER_PROMPT ? "You"
                        : e.type == owlcat_session.AgentEvent.Type.ASSISTANT_TEXT ? "OwlCat"
                        : e.title == null ? e.type.name() : e.title;
                sb.append(who).append(":\n").append(e.body.trim()).append("\n\n");
            }
        }
        if (sb.length() == 0) {
            main_frame.appendToLog("Nothing to copy - the transcript is empty", "warning");
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(sb.toString()), null);
        main_frame.appendToLog("Conversation copied to clipboard (" + sb.length() + " chars)", "result");
    }

    /** Moves the OwlCat panel into its own window, and back again. */
    public static void toggleDetach() {
        if (owlcatRootPanel == null) return;
        if (!isDetached) {
            owlcatOriginalParent = owlcatRootPanel.getParent();
            Container parent = owlcatOriginalParent;
            if (parent != null) parent.remove(owlcatRootPanel);
            detachedFrame = new JFrame("OwlCat - detached");
            detachedFrame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            detachedFrame.setContentPane(owlcatRootPanel);
            detachedFrame.setSize(1200, 820);
            detachedFrame.setLocationRelativeTo(main_frame.mainFrameInstance);
            detachedFrame.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent e) { toggleDetach(); }
            });
            detachedFrame.setVisible(true);
            isDetached = true;
            if (parent != null) { parent.revalidate(); parent.repaint(); }
            if (detachBtn != null) detachBtn.setText("Attach");
            owlcat_logger.info("interface: panel detached into its own window");
        } else {
            Container parent = owlcatOriginalParent;
            if (detachedFrame != null) {
                detachedFrame.setVisible(false);
                detachedFrame.setContentPane(new JPanel());
                detachedFrame.dispose();
                detachedFrame = null;
            }
            if (parent != null) {
                parent.add(owlcatRootPanel, BorderLayout.CENTER);
                parent.revalidate();
                parent.repaint();
            }
            isDetached = false;
            if (detachBtn != null) detachBtn.setText("Detach");
            owlcat_logger.info("interface: panel re-attached to the workspace");
        }
    }

    // ---------------- Chat naming ----------------

    /**
     * Renames a fresh conversation after the topic of its first prompt so the
     * recent-chats rail reads like a list of subjects instead of "Chat 1..n".
     */
    private static void autoNameChat(String prompt) {
        if (prompt == null) return;
        String current = chatLabelsById.get(activeChatKey);
        if (current == null) return;
        boolean generic = current.startsWith("Chat ") || "Conversation".equals(current) || "New chat".equals(current);
        if (!generic) return;
        String topic = topicFrom(prompt);
        if (topic.isEmpty()) return;
        if (chatSessionsByLabel.containsKey(topic)) return;
        owlcat_session session = chatSessionsByLabel.remove(current);
        if (session == null) return;
        chatSessionsByLabel.put(topic, session);
        chatLabelsById.put(session.id, topic);
        refreshNavigation();
        if (chatList != null) chatList.setSelectedValue(topic, true);
        owlcat_logger.debug("interface: chat renamed to \"" + topic + "\"");
    }

    /** Short, human title derived from the first prompt. */
    private static String topicFrom(String prompt) {
        String t = prompt.replaceAll("```[\\s\\S]*?```", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (t.isEmpty()) return "";
        String lower = t.toLowerCase(Locale.ROOT);
        String[] fillers = {"please ", "can you ", "could you ", "would you ", "help me ", "i want you to ",
                "i need you to ", "i would like to ", "let us ", "let's ", "kindly "};
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String f : fillers) {
                if (lower.startsWith(f)) {
                    t = t.substring(f.length()).trim();
                    lower = t.toLowerCase(Locale.ROOT);
                    changed = true;
                }
            }
        }
        if (t.length() > 46) t = t.substring(0, 46).trim() + "...";
        if (t.isEmpty()) return "";
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static void addSystemCard(String title, String body) {
        removeEmptyState();
        JPanel wrapper = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        wrapper.setOpaque(false);
        wrapper.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel card = new JPanel(new BorderLayout(6,6));
        card.setOpaque(true);
        card.setBackground(app_theme.glassCardBg());
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.accent(), 60),1,true),
                new EmptyBorder(10,14,10,14)
        ));
        JLabel t = new JLabel(title);
        t.setFont(new Font("Segoe UI", Font.BOLD, 11));
        t.setForeground(app_theme.text());
        card.add(t, BorderLayout.NORTH);
        JLabel b = new JLabel("<html>" + body.replace("\n", "<br>") + "</html>");
        b.setFont(new Font("Consolas", Font.PLAIN, 11));
        b.setForeground(app_theme.muted());
        card.add(b, BorderLayout.CENTER);
        wrapper.add(card);
        chatContainer.add(wrapper);
        chatContainer.revalidate();
        chatContainer.repaint();
        scrollToBottom();
    }

    // --- Streaming / rendering ---

    private static void scheduleStreamingUpdate(String body) {
        pendingStreamBody = body;
        long now = System.currentTimeMillis();
        if (now - lastStreamUpdateMs < 40 && streamThrottleTimer != null && streamThrottleTimer.isRunning()) {
            return;
        }
        lastStreamUpdateMs = now;
        if (lastStreamingWrapper != null) {
            updateStreamingCardBody(lastStreamingWrapper, pendingStreamBody);
            scrollToBottom();
        }
        if (streamThrottleTimer == null) {
            streamThrottleTimer = new Timer(40, e -> {
                if (pendingStreamBody != null && lastStreamingWrapper != null && streamingCardOpen) {
                    updateStreamingCardBody(lastStreamingWrapper, pendingStreamBody);
                    lastStreamUpdateMs = System.currentTimeMillis();
                }
            });
            streamThrottleTimer.setRepeats(true);
            streamThrottleTimer.start();
        }
    }

    private static void flushStreamingTimer() {
        if (streamThrottleTimer != null) { streamThrottleTimer.stop(); streamThrottleTimer = null; }
        pendingStreamBody = null;
    }

    private static owlcat_session.EventListener createListener() {
        final owlcat_session bound = currentSession;
        final String boundId = bound == null ? null : bound.id;
        return new owlcat_session.EventListener() {
            @Override public void onEvent(owlcat_session.AgentEvent event) {
                if (event == null) return;
                // Only the chat currently on screen may paint into the transcript.
                String owner = event.sessionId != null ? event.sessionId : boundId;
                if (owner != null) {
                    owlcat_session active = currentSession;
                    if (active == null || !owner.equals(active.id)) {
                        owlcat_logger.debug("interface: dropped event from inactive session " + owner.substring(0, Math.min(8, owner.length())));
                        return;
                    }
                }
                // The session reuses one event object for every streaming delta, so the
                // fields are copied here and rendered from this snapshot.
                final owlcat_session.AgentEvent.Type type = event.type;
                final boolean streaming = event.streaming;
                final String body = event.body == null ? "" : event.body;
                final String title = event.title;
                final long atMs = event.atMs;
                final owlcat_session.AgentEvent identity = event;

                SwingUtilities.invokeLater(() -> {
                    boolean isAssistant = type == owlcat_session.AgentEvent.Type.ASSISTANT_TEXT;
                    boolean blank = body.trim().isEmpty();

                    if (isAssistant && streaming) {
                        // A delta that arrives after its message was finalized is ignored.
                        if (finalizedStreams.contains(identity)) return;
                        if (blank) return; // nothing to show yet - never open an empty bubble
                        if (streamingCardOpen && activeStreamEvent != null && activeStreamEvent != identity) {
                            // A different message started while the previous card was open: close it.
                            flushStreamingTimer();
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                            activeStreamEvent = null;
                        }
                        if (streamingCardOpen && lastStreamingWrapper != null) {
                            scheduleStreamingUpdate(body);
                        } else {
                            owlcat_session.AgentEvent live = new owlcat_session.AgentEvent(type, title, body);
                            live.streaming = true;
                            live.atMs = atMs;
                            lastStreamingWrapper = renderEvent(live, true);
                            streamingCardOpen = lastStreamingWrapper != null;
                            activeStreamEvent = identity;
                            lastStreamUpdateMs = System.currentTimeMillis();
                            pendingStreamBody = body;
                            if (streamThrottleTimer == null) {
                                streamThrottleTimer = new Timer(40, e -> {
                                    if (pendingStreamBody != null && lastStreamingWrapper != null && streamingCardOpen) {
                                        updateStreamingCardBody(lastStreamingWrapper, pendingStreamBody);
                                        lastStreamUpdateMs = System.currentTimeMillis();
                                    }
                                });
                                streamThrottleTimer.setRepeats(true);
                                streamThrottleTimer.start();
                            }
                        }
                    } else if (isAssistant) {
                        // Final message. Once only, whatever order the queued runnables ran in.
                        if (!finalizedStreams.add(identity)) return;
                        if (finalizedStreams.size() > 400) {
                            java.util.Iterator<owlcat_session.AgentEvent> it = finalizedStreams.iterator();
                            if (it.hasNext()) { it.next(); it.remove(); }
                        }
                        flushStreamingTimer();
                        boolean ownsCard = streamingCardOpen && lastStreamingWrapper != null
                                && activeStreamEvent != null && activeStreamEvent == identity;
                        if (blank) {
                            if (ownsCard) {
                                chatContainer.remove(lastStreamingWrapper);
                                chatContainer.revalidate();
                                chatContainer.repaint();
                            }
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                            activeStreamEvent = null;
                            owlcat_logger.warn("interface: empty assistant response dropped from the transcript");
                            return;
                        }
                        if (ownsCard) {
                            updateStreamingCardBody(lastStreamingWrapper, body);
                            lastStreamingWrapper.putClientProperty("streaming", Boolean.FALSE);
                            lastStreamingWrapper.revalidate();
                            lastStreamingWrapper.repaint();
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                            activeStreamEvent = null;
                            scrollToBottom();
                        } else {
                            owlcat_session.AgentEvent fin = new owlcat_session.AgentEvent(type, title, body);
                            fin.streaming = false;
                            fin.atMs = atMs;
                            renderEvent(fin, true);
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                            activeStreamEvent = null;
                        }
                    } else if (type == owlcat_session.AgentEvent.Type.STATUS
                            || type == owlcat_session.AgentEvent.Type.DONE) {
                        // Progress chatter (step counters, "done") belongs in the console, not the chat.
                        if (streamingCardOpen && streamThrottleTimer != null) flushStreamingTimer();
                    } else {
                        if (streamingCardOpen) {
                            flushStreamingTimer();
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                            activeStreamEvent = null;
                        }
                        owlcat_session.AgentEvent copy = new owlcat_session.AgentEvent(type, title, body);
                        copy.streaming = streaming;
                        copy.atMs = atMs;
                        renderEvent(copy, true);
                    }

                    if (isAssistant && !streaming && !blank) {
                        String providerLabel = currentSession == null ? "Unknown" : currentSession.getProviderLabel();
                        String modelId = selectedModelEntry == null ? "Unknown" : selectedModelEntry.modelId;
                        owlcat_logger.info("interface: response received from " + providerLabel + " :: " + modelId);
                        long t = estimateTokens(body);
                        if (!activeChatKey.isEmpty()) chatTokenTotals.put(activeChatKey, chatTokenTotals.getOrDefault(activeChatKey, 0L) + t);
                        if (currentProjectRoot != null) {
                            String k = workspaceUsageKey(currentProjectRoot);
                            long total = workspaceTokenTotals.getOrDefault(k, 0L) + t;
                            workspaceTokenTotals.put(k, total);
                            UI_PREFS.putLong(k, total);
                        }
                        updateUsageLabel();
                    }
                    if (type == owlcat_session.AgentEvent.Type.DONE || type == owlcat_session.AgentEvent.Type.ERROR) {
                        flushStreamingTimer();
                        streamingCardOpen = false;
                        lastStreamingWrapper = null;
                        activeStreamEvent = null;
                        updateStateChip(type == owlcat_session.AgentEvent.Type.DONE
                                ? owlcat_session.State.DONE : owlcat_session.State.ERROR);
                        setBusy(false);
                        releasePromptGuard();
                    }
                });
            }
            @Override public void onStateChanged(owlcat_session.State newState) {
                owlcat_logger.debug("interface: onStateChanged " + newState);
                if (bound != null && currentSession != bound) return;
                if (newState == owlcat_session.State.CANCELLED || newState == owlcat_session.State.DONE
                        || newState == owlcat_session.State.ERROR || newState == owlcat_session.State.IDLE) {
                    releasePromptGuard();
                }
                SwingUtilities.invokeLater(() -> updateStateChip(newState));
                // Wire animation mood to agent state
                if (thinkingOverlay != null && thinkingOverlay.isShowing()) {
                    owlcat_animations.thinking_mood mood = owlcat_animations.thinking_mood.thinking;
                    if (newState == owlcat_session.State.TOOL_EXEC) mood = owlcat_animations.thinking_mood.command;
                    else if (newState == owlcat_session.State.DONE) mood = owlcat_animations.thinking_mood.finishing;
                    thinkingOverlay.set_mood(mood);
                }
            }
        };
    }

    private static void updateStreamingCardBody(JPanel wrapper, String newBody) {
        if (wrapper == null) return;
        try {
            JPanel card = (JPanel) wrapper.getComponent(0);
            JTextArea body = findBodyArea(card);
            if (body != null) {
                body.setText(newBody==null?"":newBody);
                for (Component c : card.getComponents()) {
                    if (c instanceof JScrollPane) {
                        JScrollPane sp = (JScrollPane) c;
                        int estLines = 0;
                        String txt = newBody==null?"":newBody;
                        for (String l : txt.split("\n", -1)) estLines += Math.max(1, (l.length()/90)+1);
                        int h = Math.min(420, Math.max(40, estLines*16 + 20));
                        sp.setPreferredSize(new Dimension(0, h));
                        break;
                    }
                }
                body.setForeground(app_theme.text());
                body.setFont(body.getFont().deriveFont(Font.PLAIN));
                card.revalidate();
                card.repaint();
                wrapper.revalidate();
                wrapper.repaint();
                chatContainer.revalidate();
                chatContainer.repaint();
            }
        } catch (Exception ignored) {}
    }

    private static JTextArea findBodyArea(Container container) {
        for (Component c : container.getComponents()) {
            if (c instanceof JTextArea) return (JTextArea) c;
            if (c instanceof JScrollPane) {
                JScrollPane sp = (JScrollPane) c;
                Component v = sp.getViewport().getView();
                if (v instanceof JTextArea) return (JTextArea) v;
            }
            if (c instanceof Container) {
                JTextArea found = findBodyArea((Container) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void scrollToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = chatScroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private static void updateStateChip(owlcat_session.State st) {
        if (stateChip==null) return;
        String text; Color col;
        boolean running=false;
        switch(st){
            case THINKING: case WAITING_MODEL: text="THINKING"; col=app_theme.warn(); running=true; break;
            case TOOL_EXEC: text="EDITING"; col=app_theme.bad(); running=true; break;
            case DONE: text="DONE"; col=app_theme.good(); break;
            case ERROR: text="ERROR"; col=app_theme.bad(); break;
            case CANCELLED: text="STOPPED"; col=app_theme.muted(); break;
            default: text="IDLE"; col=app_theme.muted(); break;
        }
        stateChip.setText(text);
        stateChip.setForeground(col);
        stateChip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(col.getRed(),col.getGreen(),col.getBlue(),80),1,true),
                new EmptyBorder(4,10,4,10)
        ));
        setBusy(running);
    }

    private static void setBusy(boolean busy) {
        if (composerActionLayout != null && composerActionPanel != null)
            composerActionLayout.show(composerActionPanel, busy ? "stop" : "send");
        if (chatInput!=null) chatInput.setEnabled(!busy);
        if (thinkingOverlay != null) {
            boolean animate = busy && genesys.tools.utility_tools.areAnimationsEnabled();
            if (animate) {
                thinkingOverlay.showAnimation(owlcat_animations.thinking_mood.thinking);
            } else {
                thinkingOverlay.hideAnimation();
                // Clear the vacated overlay area so no frozen frame is left on screen.
                if (chatLayer != null) {
                    chatLayer.repaint();
                    if (chatScroll != null) chatScroll.repaint();
                }
            }
        }
    }
    /** True from the moment a prompt is dispatched until the run finishes. */
    private static final AtomicBoolean promptInFlight = new AtomicBoolean(false);
    /** Bumped by Stop / chat switch / clear so a waiting send can never fire late. */
    private static final java.util.concurrent.atomic.AtomicLong sendEpoch = new java.util.concurrent.atomic.AtomicLong(0);

    /** Reads the composer and dispatches exactly one prompt, or handles a slash command. */
    private static void sendPrompt() {
        String text = chatInput.getText().trim();
        if (text.startsWith("/")) { chatInput.setText(""); handleSlashCommand(text); return; }
        if (text.isEmpty()) { owlcat_logger.warn("interface: sendPrompt empty"); main_frame.appendToLog("Type a prompt first", "warning"); return; }
        dispatchPrompt(text);
    }

    /**
     * The single path that can send a prompt. Guards:
     *  - one prompt at a time per UI (promptInFlight),
     *  - never while a session run is already active (session.isRunning()),
     *  - never a second copy after the "fetch models first" wait.
     */
    private static void dispatchPrompt(String text) {
        if (text == null || text.trim().isEmpty()) return;
        if (currentProjectRoot==null || !currentProjectRoot.isDirectory()) { owlcat_logger.warn("interface: send blocked - no project"); JOptionPane.showMessageDialog(owlcatRootPanel,"Set a valid project folder first"); return; }
        if (currentSession != null && currentSession.isRunning()) {
            owlcat_logger.warn("interface: send blocked - a run is already in progress");
            main_frame.appendToLog("OwlCat is still working - stop it or wait for the current answer", "warning");
            return;
        }
        if (!promptInFlight.compareAndSet(false, true)) {
            owlcat_logger.warn("interface: send blocked - prompt already in flight");
            return;
        }
        boolean submitted = false;
        try {
            owlcat_provider_config prov = (owlcat_provider_config) providerCombo.getSelectedItem();
            if (prov==null) { owlcat_logger.warn("interface: send blocked - no provider"); JOptionPane.showMessageDialog(owlcatRootPanel,"Select a provider first"); return; }
            if (selectedModelEntry==null) {
                // Models not fetched yet: fetch once, wait for the default model, then send
                // THIS text. Never re-enter sendPrompt (which would read the composer again).
                if (prov.has_key() && (prov.cached_models == null || prov.cached_models.isEmpty())) {
                    main_frame.appendToLog("Fetching models for " + prov.label + "...", "debug");
                    autoFetchModelsIfNeeded(prov);
                    waitForModelsThenSend(prov, text, sendEpoch.get());
                    submitted = true; // ownership transferred to the waiter
                    return;
                }
                owlcat_logger.warn("interface: send blocked - no model");
                JOptionPane.showMessageDialog(owlcatRootPanel,"Pick a model from the model dropdown (search inside)");
                owlcat_dialogs.showModelSearchPopup(modelPickButton);
                return;
            }
            if (!prov.id.equals(selectedModelEntry.providerId)) { prov = owlcat_provider_store.byId(selectedModelEntry.providerId); }
            if (prov==null || !prov.has_key()) { owlcat_logger.warn("interface: send blocked - provider has no key"); JOptionPane.showMessageDialog(owlcatRootPanel,"Selected provider has no API key"); return; }
            if (currentSession==null) bindSession();
            if (currentSession == null) { owlcat_logger.warn("interface: send blocked - no session"); return; }
            // bindSession() clears the guard (it also runs on workspace switches); take it back.
            promptInFlight.set(true);

            currentSession.setModel(selectedModelEntry.providerId, selectedModelEntry.providerLabel, selectedModelEntry.modelId);
            rememberModel(selectedModelEntry);
            String effort = (String)effortCombo.getSelectedItem();
            currentSession.setReasoningEffort(effort);
            currentSession.setMaxTokens(4096);
            switch(effort){
                case "minimal": currentSession.setTemperature(0.1); currentSession.setMaxTokens(2048); break;
                case "low": currentSession.setTemperature(0.15); currentSession.setMaxTokens(3072); break;
                case "high": currentSession.setTemperature(0.3); currentSession.setMaxTokens(8192); break;
                default: currentSession.setTemperature(0.2); break;
            }
            currentSession.setPermissionAsker(owlcatPermissionAsker);

            String modelInfo = prov.label + " :: " + selectedModelEntry.modelId + " [" + effort + "]";
            owlcat_logger.info("interface: prompt sent to " + modelInfo);
            main_frame.appendToLog("[AI] PROMPT SENT to " + modelInfo, "ai");

            if(activeChatKey.isEmpty() && currentSession!=null) activeChatKey=currentSession.id;
            long promptTokens=estimateTokens(text);
            chatTokenTotals.put(activeChatKey,chatTokenTotals.getOrDefault(activeChatKey,0L)+promptTokens);
            String usageKey=workspaceUsageKey(currentProjectRoot);
            long workspaceTotal=workspaceTokenTotals.getOrDefault(usageKey,0L)+promptTokens;
            workspaceTokenTotals.put(usageKey,workspaceTotal); UI_PREFS.putLong(usageKey,workspaceTotal);
            chatInput.setText("");
            updateUsageLabel();
            setBusy(true);
            autoNameChat(text);
            boolean queued = owlcat_session.submit(currentSession, text, prov.get_api_key(), prov.base_url);
            if (!queued) {
                owlcat_logger.warn("interface: prompt was not queued (session busy) - restoring the composer");
                chatInput.setText(text);
                setBusy(false);
                main_frame.appendToLog("OwlCat is still working - prompt not sent", "warning");
                return;
            }
            submitted = true;
        } finally {
            if (!submitted) promptInFlight.set(false);
        }
    }

    /**
     * Bounded wait for the model list, then ONE send of the captured text.
     * Runs off the EDT; nothing is re-read from the composer.
     */
    private static void waitForModelsThenSend(owlcat_provider_config prov, String captured, long epoch) {
        new Thread(() -> {
            long deadline = System.currentTimeMillis() + 10_000;
            while (System.currentTimeMillis() < deadline) {
                if (prov.cached_models != null && !prov.cached_models.isEmpty()) break;
                if (!prov.has_key()) break;
                try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            SwingUtilities.invokeLater(() -> {
                if (epoch != sendEpoch.get()) {
                    promptInFlight.set(false);
                    owlcat_logger.info("interface: pending send dropped (stopped or chat changed)");
                    return;
                }
                if (selectedModelEntry == null) onProviderChanged();
                if (selectedModelEntry == null) {
                    promptInFlight.set(false);
                    owlcat_logger.warn("interface: model fetch produced no model for " + prov.label);
                    main_frame.appendToLog("No models returned for " + prov.label + " - verify the provider key in AI API settings", "warning");
                    setBusy(false);
                    return;
                }
                // Hand the in-flight slot back so dispatchPrompt can take it again; the
                // captured text is sent, never whatever the composer holds now.
                promptInFlight.set(false);
                dispatchPrompt(captured);
            });
        }, "owlcat-model-wait").start();
    }

    /** Releases the in-flight guard once the run is over (also used by Stop). */
    private static void releasePromptGuard() {
        promptInFlight.set(false);
    }

    private static void stopAgent() {
        owlcat_logger.warn("interface: stopAgent requested");
        sendEpoch.incrementAndGet();
        if (currentSession!=null) currentSession.cancel();
        flushStreamingTimer();
        streamingCardOpen = false;
        lastStreamingWrapper = null;
        activeStreamEvent = null;
        setBusy(false);
        releasePromptGuard();
        main_frame.appendToLog("OwlCat stop requested", "warning");
    }

    private static JPanel renderEvent(owlcat_session.AgentEvent e, boolean autoScroll) {
        if (e == null) return null;
        // Only the conversation belongs in the transcript: no step counters, no
        // "done" cards, no empty assistant bubbles, no model badges.
        if (e.type == owlcat_session.AgentEvent.Type.STATUS || e.type == owlcat_session.AgentEvent.Type.DONE) return null;
        if (e.type == owlcat_session.AgentEvent.Type.ASSISTANT_TEXT && (e.body == null || e.body.trim().isEmpty())) return null;

        removeEmptyState();
        if (chatContainer.getComponentCount() > 520) {
            for (int i = 0; i < 40 && chatContainer.getComponentCount() > 0; i++) chatContainer.remove(0);
            owlcat_logger.debug("interface: chat history capped, removed oldest");
        }
        JPanel wrapper = createEventCard(e);
        if (wrapper != null) {
            chatContainer.add(wrapper);
            chatContainer.add(Box.createVerticalStrut(8));
        }
        if (!e.streaming) owlcat_logger.debug("interface: renderEvent " + e.type + " " + (e.title==null?"":e.title) + " " + (e.body==null?0:e.body.length()) + " chars");
        chatContainer.revalidate();
        chatContainer.repaint();
        if (autoScroll) scrollToBottom();
        return wrapper;
    }

    private static JPanel createEventCard(owlcat_session.AgentEvent e) {
        boolean isUser = e.type == owlcat_session.AgentEvent.Type.USER_PROMPT;
        int vpW = 640;
        try { if (chatScroll != null && chatScroll.getViewport() != null && chatScroll.getViewport().getWidth() > 0) vpW = chatScroll.getViewport().getWidth(); } catch(Exception ignored){}
        int maxBubbleW = (int)(vpW * (isUser ? 0.72 : 0.86));
        maxBubbleW = Math.max(300, Math.min(maxBubbleW, 820));
        Color bg = cardBg(e.type);
        Color border = cardBorder(e.type);
        JPanel card = new JPanel(new BorderLayout(6,6)){
            private int computeMaxW() {
                int vpW = 640;
                try { if (chatScroll != null && chatScroll.getViewport() != null && chatScroll.getViewport().getWidth() > 0) vpW = chatScroll.getViewport().getWidth(); } catch(Exception ignored){}
                int m = (int)(vpW * (isUser ? 0.72 : 0.86));
                return Math.max(300, Math.min(m, 820));
            }
            @Override public Dimension getMaximumSize() {
                int maxW = computeMaxW();
                Dimension pref = super.getPreferredSize();
                if (pref.width > maxW) pref.width = maxW;
                return new Dimension(maxW, pref.height);
            }
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                int maxW = computeMaxW();
                if (d.width > maxW) {
                    d.width = maxW;
                }
                return d;
            }
            @Override protected void paintComponent(Graphics g){
                Graphics2D g2=(Graphics2D)g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                int arc = 14;
                g2.fillRoundRect(0,0,getWidth(),getHeight(),arc,arc);
                g2.setColor(border);
                g2.setStroke(new BasicStroke(1f));
                g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,arc,arc);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        card.setOpaque(false);
        card.setBackground(bg);
        card.setBorder(new EmptyBorder(10,14,10,14));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel title = new JLabel(e.title==null?e.type.name():e.title);
        title.setFont(new Font("Segoe UI", Font.BOLD, 11));
        title.setForeground(cardTitleColor(e.type));
        header.add(title, BorderLayout.WEST);
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault());
        JLabel time = new JLabel(sdf.format(new Date(e.atMs)));
        time.setFont(new Font("Consolas", Font.PLAIN, 10));
        time.setForeground(app_theme.muted());
        header.add(time, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);

        JPanel bodyContainer = new JPanel();
        bodyContainer.setLayout(new BoxLayout(bodyContainer, BoxLayout.Y_AXIS));
        bodyContainer.setOpaque(false);
        bodyContainer.setAlignmentX(Component.LEFT_ALIGNMENT);

        String txt = e.body == null ? "" : e.body;
        if (e.streaming) {
            WrappingTextArea body = new WrappingTextArea(txt, false);
            body.setFont(new Font("Consolas", Font.PLAIN, 11));
            body.setForeground(readableOn(app_theme.accent(), bg));
            body.setFont(body.getFont().deriveFont(Font.ITALIC));
            body.setBorder(new EmptyBorder(4,4,4,4));
            body.setAlignmentX(Component.LEFT_ALIGNMENT);
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setOpaque(false);
            wrap.add(body, BorderLayout.CENTER);
            wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
            wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
            bodyContainer.add(wrap);
        } else {
            List<Object> segments = splitMarkdown(txt);
            for (Object seg : segments) {
                if (seg instanceof CodeBlock) {
                    CodeBlock cb = (CodeBlock) seg;
                    JPanel codeBubble = createCodeBubble(cb.code, cb.lang, maxBubbleW);
                    codeBubble.setAlignmentX(Component.LEFT_ALIGNMENT);
                    bodyContainer.add(codeBubble);
                    bodyContainer.add(Box.createVerticalStrut(6));
                } else {
                    String t = (String) seg;
                    if (t.trim().isEmpty()) continue;
                    WrappingTextArea ta = new WrappingTextArea(t, isUser);
                    ta.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                    if (e.type == owlcat_session.AgentEvent.Type.FILE_EDIT || e.type == owlcat_session.AgentEvent.Type.SHELL || e.type == owlcat_session.AgentEvent.Type.TOOL_CALL) {
                        ta.setFont(new Font("Consolas", Font.PLAIN, 11));
                    }
                    ta.setForeground(e.type==owlcat_session.AgentEvent.Type.ERROR ? app_theme.onCard(app_theme.BAD) : app_theme.text());
                    if (e.type==owlcat_session.AgentEvent.Type.SHELL) {
                        ta.setForeground(readableOn(app_theme.accent(), bg));
                        ta.setFont(new Font("Consolas", Font.BOLD, 11));
                    }
                    ta.setEditable(false);
                    ta.setBorder(new EmptyBorder(2,2,2,2));
                    ta.setAlignmentX(Component.LEFT_ALIGNMENT);
                    JPanel w = new JPanel(new BorderLayout());
                    w.setOpaque(false);
                    w.add(ta, BorderLayout.CENTER);
                    w.setAlignmentX(Component.LEFT_ALIGNMENT);
                    w.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
                    bodyContainer.add(w);
                    bodyContainer.add(Box.createVerticalStrut(3));
                }
            }
            if (segments.isEmpty()) {
                WrappingTextArea empty = new WrappingTextArea(txt, isUser);
                empty.setFont(new Font("Consolas", Font.PLAIN, 11));
                empty.setForeground(app_theme.text());
                empty.setBorder(new EmptyBorder(8,10,8,10));
                bodyContainer.add(empty);
            }
        }

        bodyContainer.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        card.add(bodyContainer, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));
        footer.setOpaque(false);
        String dur = "";
        if (e.type==owlcat_session.AgentEvent.Type.DONE && e.body!=null && e.body.contains("step")) {
            dur = e.body;
        }
        if (e.type==owlcat_session.AgentEvent.Type.FILE_EDIT || e.type==owlcat_session.AgentEvent.Type.SHELL) {
            JButton copy = new JButton("Copy");
            copy.setFont(new Font("Segoe UI", Font.PLAIN, 10));
            copy.setMargin(new Insets(2,6,2,6));
            copy.addActionListener(ev-> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(e.body), null);
                main_frame.appendToLog("Copied to clipboard", "debug");
            });
            footer.add(copy);
        }
        // Copy transcript for assistant responses
        if (e.type==owlcat_session.AgentEvent.Type.ASSISTANT_TEXT && e.body!=null && !e.body.trim().isEmpty()) {
            JButton copyTranscript = new JButton("Copy");
            copyTranscript.setFont(new Font("Segoe UI", Font.PLAIN, 10));
            copyTranscript.setMargin(new Insets(2,6,2,6));
            copyTranscript.setToolTipText("Copy this message to clipboard");
            copyTranscript.addActionListener(ev-> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(e.body), null);
                main_frame.appendToLog("Copied assistant message to clipboard", "debug");
            });
            footer.add(copyTranscript);
        }
        if (!dur.isEmpty()) {
            JLabel durLabel = new JLabel(dur);
            durLabel.setFont(new Font("Consolas", Font.ITALIC, 10));
            durLabel.setForeground(app_theme.muted());
            footer.add(durLabel);
        }
        boolean hasFooter = footer.getComponentCount() > 0;
        if (hasFooter) card.add(footer, BorderLayout.SOUTH);
        JPanel wrap = new JPanel(new FlowLayout(isUser ? FlowLayout.RIGHT : FlowLayout.LEFT, 0,0));
        wrap.setOpaque(false);
        wrap.add(card);
        wrap.setBorder(new EmptyBorder(0,0,0,0));
        wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
        wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return wrap;
    }

    private static class CodeBlock { final String lang; final String code; CodeBlock(String l,String c){lang=l==null?"":l;code=c==null?"":c;} }

    private static class WrappingTextArea extends JTextArea {
        private final boolean isUser;
        WrappingTextArea(String text, boolean isUser) {
            super(text);
            this.isUser = isUser;
            setLineWrap(true);
            setWrapStyleWord(false);
            setOpaque(false);
            setBorder(new EmptyBorder(2,2,2,2));
        }
        private int computeMaxW() {
            int vpW = 640;
            try { if (chatScroll != null && chatScroll.getViewport() != null && chatScroll.getViewport().getWidth() > 0) vpW = chatScroll.getViewport().getWidth(); } catch(Exception ignored){}
            int maxW = (int)(vpW * (isUser ? 0.72 : 0.86));
            maxW = Math.max(300, Math.min(maxW, 820)) - 28;
            return Math.max(180, maxW);
        }
        @Override public Dimension getPreferredSize() {
            int maxW = computeMaxW();
            setSize(new Dimension(maxW, Integer.MAX_VALUE));
            Dimension d = super.getPreferredSize();
            String txt = getText();
            if (txt != null && txt.length() < 80 && !txt.contains("\n")) {
                try {
                    FontMetrics fm = getFontMetrics(getFont());
                    int needed = fm.stringWidth(txt) + 16;
                    if (needed < maxW) d.width = Math.max(60, needed);
                    else d.width = maxW;
                } catch(Exception ignored){ d.width = Math.min(d.width, maxW); }
            } else {
                d.width = maxW;
            }
            return d;
        }
        @Override public Dimension getMaximumSize() {
            Dimension d = getPreferredSize();
            int maxW = computeMaxW();
            return new Dimension(maxW, d.height);
        }
    }

    private static List<Object> splitMarkdown(String txt){
        List<Object> out = new ArrayList<>();
        if (txt == null || txt.isEmpty()) return out;
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("```(\\w*)\\s*\\n([\\s\\S]*?)```");
        java.util.regex.Matcher m = p.matcher(txt);
        int last=0;
        while(m.find()){
            if(m.start()>last) out.add(txt.substring(last,m.start()));
            String lang = m.group(1).trim().toLowerCase(java.util.Locale.ROOT);
            String code = m.group(2);
            out.add(new CodeBlock(lang, code));
            last=m.end();
        }
        if(last<txt.length()) out.add(txt.substring(last));
        if(out.isEmpty()) out.add(txt);
        return out;
    }

    private static JPanel createCodeBubble(String code, String lang, int maxBubbleW){
        JPanel bubble = new JPanel(new BorderLayout(0,0)){
            private int computeMaxW() {
                int vpW = 640;
                try { if (chatScroll != null && chatScroll.getViewport() != null && chatScroll.getViewport().getWidth() > 0) vpW = chatScroll.getViewport().getWidth(); } catch(Exception ignored){}
                int m = (int)(vpW * 0.78);
                return Math.max(260, Math.min(m, 580)) - 6;
            }
            @Override public Dimension getMaximumSize() {
                int maxW = computeMaxW();
                Dimension pref = super.getPreferredSize();
                if (pref.width > maxW) pref.width = maxW;
                return new Dimension(maxW, pref.height);
            }
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                int maxW = computeMaxW();
                if (d.width > maxW) d.width = maxW;
                return d;
            }
            @Override protected void paintComponent(Graphics g){
                Graphics2D g2=(Graphics2D)g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(app_theme.glassCardBg());
                g2.fillRoundRect(0,0,getWidth(),getHeight(),10,10);
                g2.setColor(app_theme.withAlpha(app_theme.accent(), 45));
                g2.drawRoundRect(0,0,getWidth()-1,getHeight()-1,10,10);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        bubble.setOpaque(false);
        bubble.setBorder(new EmptyBorder(6,6,6,6));
        JLabel langLabel = new JLabel(lang==null||lang.isEmpty()?"code":lang);
        langLabel.setFont(new Font("Consolas", Font.BOLD, 9));
        langLabel.setForeground(app_theme.muted());
        langLabel.setBorder(new EmptyBorder(0,0,4,0));
        bubble.add(langLabel, BorderLayout.NORTH);
        JTextArea codeArea = new JTextArea(code);
        codeArea.setFont(new Font("Consolas", Font.PLAIN, 11));
        codeArea.setForeground(app_theme.text());
        codeArea.setBackground(app_theme.glassPanelBg());
        codeArea.setEditable(false);
        codeArea.setLineWrap(true);
        codeArea.setWrapStyleWord(true);
        codeArea.setBorder(new EmptyBorder(6,8,6,8));
        JScrollPane sp = new JScrollPane(codeArea);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        bubble.add(sp, BorderLayout.CENTER);
        return bubble;
    }

    /**
     * Bubble fills are derived from the active theme (a tint over the theme card),
     * so a light theme gets pale bubbles with dark text and a dark theme gets deep
     * bubbles with light text.
     */
    private static Color cardBg(owlcat_session.AgentEvent.Type t){
        Color base = app_theme.flatten(app_theme.glassCardBg(), app_theme.panelBg());
        boolean dark = app_theme.isDark();
        float tint = dark ? 0.10f : 0.05f;
        switch(t){
            case USER_PROMPT: return app_theme.blend(base, app_theme.accent2(), tint);
            case ASSISTANT_TEXT: return base;
            case ERROR: return app_theme.blend(base, app_theme.BAD, dark ? 0.16f : 0.10f);
            case FILE_EDIT: case SHELL: case TOOL_CALL: return app_theme.blend(base, app_theme.accent(), tint);
            default: return base;
        }
    }
    private static Color cardBorder(owlcat_session.AgentEvent.Type t){
        switch(t){
            case USER_PROMPT: return app_theme.withAlpha(app_theme.accent2(), 110);
            case ASSISTANT_TEXT: return app_theme.withAlpha(app_theme.accent(), 70);
            case ERROR: return app_theme.withAlpha(app_theme.BAD, 130);
            case FILE_EDIT: case SHELL: case TOOL_CALL: return app_theme.withAlpha(app_theme.accent2(), 90);
            default: return app_theme.withAlpha(app_theme.accent(), 70);
        }
    }
    private static Color cardTitleColor(owlcat_session.AgentEvent.Type t){
        switch(t){
            case USER_PROMPT: return readableOn(app_theme.accent2(), cardBg(t));
            case ASSISTANT_TEXT: return app_theme.text();
            case ERROR: return readableOn(app_theme.BAD, cardBg(t));
            case FILE_EDIT: case SHELL: case TOOL_CALL: return readableOn(app_theme.accent2(), cardBg(t));
            default: return app_theme.text();
        }
    }
}
