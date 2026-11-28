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
    private static JPanel providersListPanel;
    private static JSplitPane centerSplit;
    private static JSplitPane verticalSplit;
    private static boolean streamingCardOpen = false;
    private static JPanel lastStreamingWrapper = null;

    private static final Color GLASS_BG = app_theme.glassPanelBg();
    private static final Color GLASS_BORDER = app_theme.accentBorder();
    private static final Color ACCENT = app_theme.accent();
    private static final Color ACCENT2 = app_theme.accent2();
    private static final Color BG_DARK = app_theme.panelBg();
    private static final Color CARD_BG = app_theme.glassCardBg();

    private static class ModelEntry {
        final String providerId; final String providerLabel; final String baseUrl; final String modelId;
        ModelEntry(String pId, String pLabel, String url, String m) { providerId=pId; providerLabel=pLabel; baseUrl=url; modelId=m; }
        @Override public String toString() { return modelId; }
        String display() { return providerLabel + " - " + (modelId.length()>52?modelId.substring(0,52)+"...":modelId); }
    }

    private static long lastStreamUpdateMs = 0;
    private static String pendingStreamBody = null;
    private static Timer streamThrottleTimer = null;

    private static JPanel harnessRootPanel;
    private static Container harnessOriginalParent;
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
    private static DefaultListModel<String> chatListModel;
    private static JList<String> workspaceList;
    private static JList<String> chatList;
    private static JLabel usageLabel;
    private static JLabel workspaceLabel;
    private static JComboBox<String> modelProviderFilter;
    private static JComboBox<String> modelAvailabilityFilter;
    private static final Map<String, String> modelAvailability = new java.util.concurrent.ConcurrentHashMap<>();
    private static final String STATUS_UNTESTED = "UNTESTED";
    private static String activeChatKey = "";
    private static boolean rebuildingNavigation = false;

    public static JPanel build_panel() {
        owlcat_logger.info("interface: build_panel start - modern workspace UI");
        owlcat_provider_store.load();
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
        root.setBackground(BG_DARK);

        JPanel shell = createGlassPanel();
        shell.setLayout(new BorderLayout(0, 0));
        shell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(GLASS_BORDER, 1, true),
                new EmptyBorder(10, 10, 10, 10)));
        shell.add(buildHeader(), BorderLayout.NORTH);
        shell.add(buildCenter(), BorderLayout.CENTER);
        shell.add(buildBottomArea(), BorderLayout.SOUTH);
        root.add(shell, BorderLayout.CENTER);
        harnessRootPanel = root;

        SwingUtilities.invokeLater(() -> {
            loadWorkspaces();
            refreshProvidersList();
            refreshProviderCombo();
            loadProjectFromCache();
            if (currentProjectRoot != null) bindSession();
            refreshNavigation();
            updateUsageLabel();
        });
        return root;
    }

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
        JButton settings = styledButton("Settings", "Provider, model, workspace, MCP, skill, memory and permission settings");
        settings.setPreferredSize(new Dimension(94, 30));
        settings.addActionListener(e -> showOwlCatSettings());
        JButton detach = styledButton("Detach", "Open OwlCat in a separate window");
        detach.setPreferredSize(new Dimension(76, 30));
        detachBtn = detach;
        detach.addActionListener(e -> toggleDetach());
        right.add(stateChip);
        right.add(usageLabel);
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
        JButton manageWorkspace = styledButton("Manage workspace", "Change path or remove this workspace from the list");
        manageWorkspace.addActionListener(e -> manageWorkspace());
        JButton integrations = styledButton("MCPs and Skills", "Inspect MCP and skill integration settings");
        integrations.addActionListener(e -> showIntegrationSettings());
        JButton memory = styledButton("Project memory", "View or edit workspace memory");
        memory.addActionListener(e -> showMemoryDialog());
        sideActions.add(manageWorkspace);
        sideActions.add(integrations);
        sideActions.add(memory);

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
        chatScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                chatContainer.revalidate();
                chatContainer.repaint();
            }
        });
        conversation.add(chatScroll, BorderLayout.CENTER);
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
        modelPickButton.addActionListener(e -> showModelSearchPopup(modelPickButton));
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
        JLabel reasoningLabel = new JLabel("Reasoning");
        reasoningLabel.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        reasoningLabel.setForeground(app_theme.muted());
        modelBar.add(providerCombo);
        modelBar.add(modelPickButton);
        modelBar.add(reasoningLabel);
        modelBar.add(effortCombo);
        modelBar.add(testModel);
        modelBar.add(refresh);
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
        chatInput.setBackground(new Color(18, 20, 30));
        chatInput.setCaretColor(app_theme.accent());
        chatInput.setLineWrap(true);
        chatInput.setWrapStyleWord(true);
        chatInput.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Message OwlCat. Type / for commands. Shift+Enter for a new line.");
        chatInput.putClientProperty(FlatClientProperties.STYLE, "background: #12141E");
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
                    showSlashCommandPopup();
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
        JLabel hint = new JLabel("/init    /new    /clear    /help    /model    /settings    /workspace    /mcp    /skills");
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
        eyebrow.setForeground(ACCENT);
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
        String raw=UI_PREFS.get("workspaces", "");
        for(String line:raw.split("\n")) { if(line.trim().isEmpty()) continue; File f=new File(line.trim()); if(f.isDirectory()) workspaces.add(f); }
        for(File f:workspaces) workspaceTokenTotals.put(workspaceUsageKey(f), UI_PREFS.getLong(workspaceUsageKey(f),0L));
        if(currentProjectRoot!=null && currentProjectRoot.isDirectory() && !containsWorkspace(currentProjectRoot)) workspaces.add(0,currentProjectRoot);
        if(workspaces.isEmpty()) { String cached=cacheManager()!=null?cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_PROJECT):null; if(cached!=null && new File(cached).isDirectory()) workspaces.add(new File(cached)); }
        persistWorkspaces(); refreshNavigation();
    }
    private static boolean containsWorkspace(File f) { for(File x:workspaces) if(sameWorkspace(x,f)) return true; return false; }
    private static boolean sameWorkspace(File a,File b) { try{return a.getCanonicalPath().equalsIgnoreCase(b.getCanonicalPath());}catch(Exception e){return a.getAbsolutePath().equalsIgnoreCase(b.getAbsolutePath());} }
    private static void persistWorkspaces() { StringBuilder b=new StringBuilder(); for(File f:workspaces) b.append(f.getAbsolutePath()).append('\n'); UI_PREFS.put("workspaces",b.toString()); }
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
        if(name==null)return; for(File f:workspaces) if(f.getName().equals(name)){ if(currentProjectRoot!=null&&sameWorkspace(currentProjectRoot,f))return; projectField.setText(f.getAbsolutePath()); setProjectFromField(); refreshNavigation(); return; }
    }
    private static void addWorkspace() {
        JFileChooser fc=new JFileChooser();fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);fc.setDialogTitle("Add OwlCat workspace folder");
        if(fc.showOpenDialog(harnessRootPanel)==JFileChooser.APPROVE_OPTION){File f=fc.getSelectedFile();if(!f.isDirectory())return;if(!containsWorkspace(f))workspaces.add(f);persistWorkspaces();projectField.setText(f.getAbsolutePath());setProjectFromField();refreshNavigation();}
    }
    private static void manageWorkspace() {
        if(currentProjectRoot==null){addWorkspace();return;}
        String[] options={"Change folder path","Add workspace","Remove from list","Cancel"};
        int choice=JOptionPane.showOptionDialog(harnessRootPanel,"Active workspace: "+currentProjectRoot.getAbsolutePath(),"Manage workspace",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,options,options[0]);
        if(choice==0){JFileChooser fc=new JFileChooser(currentProjectRoot);fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(fc.showOpenDialog(harnessRootPanel)==JFileChooser.APPROVE_OPTION){File f=fc.getSelectedFile();workspaces.removeIf(x->sameWorkspace(x,currentProjectRoot));if(!containsWorkspace(f))workspaces.add(f);persistWorkspaces();projectField.setText(f.getAbsolutePath());setProjectFromField();refreshNavigation();}}
        else if(choice==1)addWorkspace();
        else if(choice==2){int ok=JOptionPane.showConfirmDialog(harnessRootPanel,"Remove this workspace from OwlCat's list? The folder and its files will NOT be deleted.","Remove workspace",JOptionPane.YES_NO_OPTION);if(ok==JOptionPane.YES_OPTION){workspaces.removeIf(x->sameWorkspace(x,currentProjectRoot));persistWorkspaces();if(workspaces.isEmpty()){currentProjectRoot=null;clearChat();}else{projectField.setText(workspaces.get(0).getAbsolutePath());setProjectFromField();}refreshNavigation();}}
    }
    private static void createNewChat() {
        if(currentProjectRoot==null||!currentProjectRoot.isDirectory()){JOptionPane.showMessageDialog(harnessRootPanel,"Select a workspace first.");return;}
        currentSession=owlcat_session.create(currentProjectRoot);currentSession.setListener(createListener());currentSession.setPermissionAsker(ColdHandHarnessPanelPermissionAsker);
        activeChatKey=currentSession.id; String label="Chat "+(++chatCounter); registerChat(currentSession,label); clearChat(); addSystemCard("New conversation","Workspace: "+currentProjectRoot.getName()+"\nReady. Type a prompt or use / for commands.");
        refreshNavigation(); if(chatListModel!=null)chatList.setSelectedValue(label,true); updateUsageLabel();
    }
    private static void registerChat(owlcat_session session, String label) {
        if(session==null)return;
        String existing=chatLabelsById.get(session.id);
        if(existing!=null)return;
        chatSessionsByLabel.put(label,session); chatLabelsById.put(session.id,label);
        chatTokenTotals.putIfAbsent(session.id,0L);
    }
    private static void selectChatByName(String name) {
        if(name==null)return; owlcat_session target=chatSessionsByLabel.get(name); if(target==null||target==currentSession)return;
        currentSession=target; activeChatKey=target.id; currentSession.setListener(createListener()); currentSession.setPermissionAsker(ColdHandHarnessPanelPermissionAsker);
        flushStreamingTimer(); streamingCardOpen=false; lastStreamingWrapper=null; chatContainer.removeAll();
        for(owlcat_session.AgentEvent event:target.getHistory()) if(!(event.type==owlcat_session.AgentEvent.Type.ASSISTANT_TEXT&&event.streaming)) renderEvent(event,false);
        if(chatContainer.getComponentCount()==0)addSystemCard("Conversation restored",name);
        updateStateChip(target.getState()); updateUsageLabel(); scrollToBottom();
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
            case "/help": addSystemCard("Slash commands","/init | initialize this project\n/new | new conversation\n/clear | clear visible transcript\n/model | choose model\n/settings | OwlCat settings\n/workspace | manage workspace\n/mcp | MCP integrations\n/skills | agent skills"); break;
            case "/model": showModelSearchPopup(modelPickButton); break;
            case "/settings": showOwlCatSettings(); break;
            case "/workspace": manageWorkspace(); break;
            case "/mcp": case "/skills": showIntegrationSettings(); break;
            case "/init":
                String initPrompt="Initialize this code workspace for an AI coding agent. Inspect the repository structure, identify languages, build/test commands, important modules, conventions and safety constraints. Create or update an AGENTS.md (or project-appropriate agent instruction file) with concise, verified project guidance. Do not invent facts; inspect files first. Summarize what you discovered."+(arg.isEmpty()?"":"\nAdditional focus: "+arg);
                chatInput.setText(initPrompt); sendPrompt(); break;
            default: addSystemCard("Unknown command", "Unknown slash command: "+command+"\nType /help to see available commands.");
        }
    }

    private static void showSlashCommandPopup() {
        JPopupMenu popup = new JPopupMenu();
        popup.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.accentBorder(), 1),
                new EmptyBorder(6, 6, 6, 6)));
        String[][] cmds = {
                {"/init",  "Initialize this project for AI coding"},
                {"/new",   "Start a new conversation"},
                {"/clear", "Clear the visible transcript"},
                {"/help",  "Show all slash commands"},
                {"/model", "Choose a model"},
                {"/settings", "Open OwlCat settings"},
                {"/workspace", "Manage workspace"},
                {"/mcp",   "MCP integrations"},
                {"/skills", "Agent skills"},
        };
        for (String[] c : cmds) {
            JMenuItem item = new JMenuItem(c[0] + "    " + c[1]);
            item.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            item.setForeground(app_theme.text());
            item.setBackground(new Color(26, 28, 40));
            item.setBorder(new EmptyBorder(4, 10, 4, 10));
            item.setFocusPainted(false);
            item.setOpaque(false);
            final String cmd = c[0];
            item.addActionListener(ev -> {
                popup.setVisible(false);
                chatInput.setText(cmd + " ");
                chatInput.requestFocusInWindow();
            });
            popup.add(item);
        }
        popup.show(chatInput, 0, chatInput.getHeight());
    }

    private static void showOwlCatSettings() {
        JDialog dlg=new JDialog(SwingUtilities.getWindowAncestor(harnessRootPanel),"OwlCat Settings",Dialog.ModalityType.MODELESS);dlg.setSize(820,600);dlg.setLocationRelativeTo(harnessRootPanel);dlg.setLayout(new BorderLayout());
        JTabbedPane tabs=new JTabbedPane();
        JPanel providerTab=new JPanel(new BorderLayout());JLabel providerHint=new JLabel("Provider credentials, model discovery and verification");providerHint.setBorder(new EmptyBorder(10,10,10,10));providerTab.add(providerHint,BorderLayout.NORTH);
        JPanel providerButtons=new JPanel(new FlowLayout(FlowLayout.LEFT));JButton setup=new JButton("Manage providers");setup.addActionListener(e->{dlg.dispose();showProviderSetupDialog();});providerButtons.add(setup);JButton add=new JButton("Add provider");add.addActionListener(e->{dlg.dispose();showAddProviderDialog();});providerButtons.add(add);providerTab.add(providerButtons,BorderLayout.CENTER);
        JPanel workspaceTab=new JPanel(new BorderLayout());workspaceTab.add(new JLabel("Workspace paths are managed from the left sidebar. Removing a workspace never deletes its files."),BorderLayout.NORTH);JButton manage=new JButton("Manage active workspace");manage.addActionListener(e->{dlg.dispose();manageWorkspace();});workspaceTab.add(manage,BorderLayout.CENTER);
        JPanel integrations=new JPanel(new BorderLayout(8,8));integrations.setBorder(new EmptyBorder(12,12,12,12));integrations.add(new JLabel("MCP servers and skills"),BorderLayout.NORTH);JTextArea info=new JTextArea("OwlCat's current agent runtime exposes its built-in file and shell tools. The uploaded implementation does not include an MCP client/registry or a skills loader. This panel is the settings entry point; actual MCP/skill enablement requires those runtime integrations to be implemented and connected. No servers or skills are falsely marked as active.");info.setLineWrap(true);info.setWrapStyleWord(true);info.setEditable(false);info.setOpaque(false);integrations.add(info,BorderLayout.CENTER);
        tabs.addTab("Providers & Models",providerTab);tabs.addTab("Workspaces",workspaceTab);tabs.addTab("MCPs & Skills",integrations);tabs.addTab("Memory",new JLabel("Use Project memory in the navigation rail."));tabs.addTab("Permissions",new JLabel("External file operations continue to use OwlCat's approval dialog."));
        dlg.add(tabs,BorderLayout.CENTER);JButton close=new JButton("Close");close.addActionListener(e->dlg.dispose());JPanel south=new JPanel(new FlowLayout(FlowLayout.RIGHT));south.add(close);dlg.add(south,BorderLayout.SOUTH);dlg.setVisible(true);
    }
    private static void showIntegrationSettings(){showOwlCatSettings();}

    private static JPanel createGlassPanel() {
        return new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D)g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(GLASS_BG);
                g2.fillRoundRect(0,0,getWidth(),getHeight(),18,18);
                g2.setColor(GLASS_BORDER);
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
                g2.setColor(CARD_BG);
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

    private static cache cacheManager() {
        return main_frame.cacheManager;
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
        if (fc.showOpenDialog(projectField) == JFileChooser.APPROVE_OPTION) {
            projectField.setText(fc.getSelectedFile().getAbsolutePath());
            setProjectFromField();
        }
    }

    private static void setProjectFromField() {
        String path = projectField.getText().trim();
        if (path.isEmpty()) {
            currentProjectRoot = null;
            currentSession = null; activeChatKey = "";
            if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROJECT, "");
            refreshNavigation(); updateUsageLabel();
            projectStatus.setText("No project set - select a folder to enable file operations");
            projectStatus.setForeground(app_theme.WARN);
            owlcat_logger.warn("interface: project cleared");
            main_frame.appendToLog("OwlCat project cleared", "warning");
            return;
        }
        File f = new File(path);
        if (!f.exists() || !f.isDirectory()) {
            projectStatus.setText("Invalid folder - not found or not a directory");
            projectStatus.setForeground(app_theme.BAD);
            owlcat_logger.warn("interface: invalid project folder " + path);
            return;
        }
        currentProjectRoot = f;
        workspaceTokenTotals.put(workspaceUsageKey(f), UI_PREFS.getLong(workspaceUsageKey(f), 0L));
        if (!containsWorkspace(f)) { workspaces.add(f); persistWorkspaces(); }
        if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROJECT, f.getAbsolutePath());
        projectStatus.setText("Project: " + f.getAbsolutePath() + " (counting...)");
        projectStatus.setForeground(app_theme.GOOD);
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
                projectStatus.setForeground(app_theme.GOOD);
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

    private static void refreshProviderCombo() {
        if (providerCombo == null) return;
        Object prev = providerCombo.getSelectedItem();
        String prevId = prev instanceof owlcat_provider_config ? ((owlcat_provider_config)prev).id : null;
        providerCombo.removeAllItems();
        List<owlcat_provider_config> enabled = owlcat_provider_store.enabled();
        List<owlcat_provider_config> all = owlcat_provider_store.all();
        List<owlcat_provider_config> toShow = enabled.isEmpty() ? all : enabled;
        for (owlcat_provider_config c : toShow) providerCombo.addItem(c);
        if (providerCombo.getItemCount()==0) {
            modelPickButton.setText("No provider - add in Setup");
            selectedModelEntry = null;
            currentProviderModels.clear();
            return;
        }
        boolean restored = false;
        if (prevId != null) {
            for (int i=0;i<providerCombo.getItemCount();i++) {
                if (providerCombo.getItemAt(i).id.equals(prevId)) { providerCombo.setSelectedIndex(i); restored=true; break; }
            }
        }
        if (!restored) {
            String cachedProv = cacheManager()!=null? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_PROVIDER):null;
            if (cachedProv != null) {
                for (int i=0;i<providerCombo.getItemCount();i++) if (providerCombo.getItemAt(i).id.equals(cachedProv)) { providerCombo.setSelectedIndex(i); restored=true; break; }
            }
        }
        if (!restored) providerCombo.setSelectedIndex(0);
        onProviderChanged();
    }

    private static void onProviderChanged() {
        owlcat_provider_config sel = (owlcat_provider_config) providerCombo.getSelectedItem();
        if (sel == null) {
            currentProviderModels.clear();
            modelPickButton.setText("Select provider first");
            selectedModelEntry = null;
            return;
        }
        if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_PROVIDER, sel.id);
        List<String> models = sel.cached_models != null ? sel.cached_models : new ArrayList<>();
        currentProviderModels.clear();
        for (String m : models) currentProviderModels.add(new ModelEntry(sel.id, sel.label, sel.base_url, m));
        if (currentProviderModels.isEmpty()) {
            modelPickButton.setText(sel.label + " - 0 models (Verify)");
            selectedModelEntry = null;
            return;
        }
        String cachedModel = cacheManager()!=null? cacheManager().read_from_cache(owlcat_constants.CACHE_OWLCAT_MODEL):null;
        ModelEntry toSelect = null;
        if (cachedModel != null) {
            for (ModelEntry e : currentProviderModels) if (e.modelId.equals(cachedModel) && e.providerId.equals(sel.id)) { toSelect = e; break; }
        }
        if (toSelect == null) toSelect = currentProviderModels.get(0);
        selectedModelEntry = toSelect;
        String availability=modelAvailability.getOrDefault(modelKey(toSelect),STATUS_UNTESTED);
        modelPickButton.setText(("VERIFIED".equals(availability)?"[OK] ":"[ ] ")+toSelect.display());
        if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_MODEL, toSelect.modelId);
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
                    refreshProvidersList();
                    main_frame.appendToLog("Refreshed " + sel.label + ": " + models.size() + " models", "result");
                });
            } catch (Exception e) {
                String msg = e.getMessage();
                sel.last_error = msg;
                owlcat_provider_store.upsert(sel);
                SwingUtilities.invokeLater(() -> {
                    refreshProvidersList();
                    main_frame.appendToLog("Refresh failed ("+sel.label+"): "+msg, "error");
                });
            }
        }).start();
    }

    private static void showModelSearchPopup(Component invoker) {
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(invoker), "Select a model", Dialog.ModalityType.MODELESS);
        dlg.setSize(680, 520); dlg.setLocationRelativeTo(invoker); dlg.setLayout(new BorderLayout(8, 8));
        JPanel top = new JPanel(new BorderLayout(8, 8)); top.setBorder(new EmptyBorder(10, 10, 0, 10));
        JTextField search = new JTextField(); search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Search model or provider...");
        top.add(search, BorderLayout.NORTH);
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JComboBox<String> providerFilter = new JComboBox<>(); providerFilter.addItem("All providers");
        for (owlcat_provider_config c : owlcat_provider_store.all()) providerFilter.addItem(c.label);
        JComboBox<String> availabilityFilter = new JComboBox<>(new String[]{"Any availability", "Verified", "Untested", "Unavailable", "Payment required", "Quota exhausted", "Authentication failed"});
        filters.add(new JLabel("Provider")); filters.add(providerFilter); filters.add(new JLabel("Availability")); filters.add(availabilityFilter);
        top.add(filters, BorderLayout.SOUTH); dlg.add(top, BorderLayout.NORTH);

        DefaultListModel<ModelEntry> listModel = new DefaultListModel<>();
        JList<ModelEntry> list = new JList<>(listModel); list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean sel, boolean focus) {
                super.getListCellRendererComponent(l, v, idx, sel, focus);
                if (v instanceof ModelEntry) {
                    ModelEntry m=(ModelEntry)v; String status=modelAvailability.getOrDefault(modelKey(m), STATUS_UNTESTED);
                    String icon = "[ ]";
                    if ("VERIFIED".equals(status)) icon="[OK]";
                    else if (status.startsWith("UNAVAILABLE") || status.contains("FAILED") || status.contains("REQUIRED") || status.contains("EXHAUSTED")) icon="[X]";
                    setText(icon + "  " + m.modelId + "   |   " + m.providerLabel + "   |   " + status);
                }
                setBorder(new EmptyBorder(7, 9, 7, 9)); return this;
            }
        });
        JScrollPane scroll = new JScrollPane(list); scroll.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10)); dlg.add(scroll, BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout()); footer.setBorder(new EmptyBorder(0, 10, 10, 10));
        JLabel legend = new JLabel("[OK] verified   [ ] not tested   [X] cannot currently send"); legend.setForeground(app_theme.muted()); legend.setFont(new Font("Segoe UI", Font.PLAIN, 10)); footer.add(legend, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton test = styledButton("Test access", "Send a small test prompt to this exact model");
        test.addActionListener(e -> { ModelEntry m=list.getSelectedValue(); if(m!=null) { dlg.setVisible(false); testModel(m); } });
        JButton choose = styledButton("Use model", "Select this model for the next run");
        choose.addActionListener(e -> { ModelEntry m=list.getSelectedValue(); if(m!=null){ selectModel(m); dlg.dispose(); } });
        JButton close = styledButton("Close", "Close model picker"); close.addActionListener(e->dlg.dispose());
        buttons.add(test); buttons.add(choose); buttons.add(close); footer.add(buttons, BorderLayout.EAST); dlg.add(footer, BorderLayout.SOUTH);

        Runnable filter = () -> {
            String q=search.getText().trim().toLowerCase(Locale.ROOT); String pf=String.valueOf(providerFilter.getSelectedItem()); String af=String.valueOf(availabilityFilter.getSelectedItem());
            listModel.clear();
            for(owlcat_provider_config c:owlcat_provider_store.all()) {
                if(!"All providers".equals(pf) && !c.label.equals(pf)) continue;
                if(c.cached_models==null) continue;
                for(String id:c.cached_models) {
                    ModelEntry m=new ModelEntry(c.id,c.label,c.base_url,id); String st=modelAvailability.getOrDefault(modelKey(m),STATUS_UNTESTED);
                    if(!q.isEmpty() && !id.toLowerCase(Locale.ROOT).contains(q) && !c.label.toLowerCase(Locale.ROOT).contains(q)) continue;
                    boolean ok = "Any availability".equals(af)
                            || ("Verified".equals(af) && "VERIFIED".equals(st))
                            || ("Untested".equals(af) && STATUS_UNTESTED.equals(st))
                            || ("Unavailable".equals(af) && st.startsWith("UNAVAILABLE"))
                            || ("Payment required".equals(af) && st.contains("REQUIRED"))
                            || ("Quota exhausted".equals(af) && st.contains("EXHAUSTED"))
                            || ("Authentication failed".equals(af) && st.contains("AUTH"));
                    if(ok) listModel.addElement(m);
                }
            }
            list.repaint();
        };
        javax.swing.event.DocumentListener dl=new javax.swing.event.DocumentListener(){public void insertUpdate(javax.swing.event.DocumentEvent e){filter.run();}public void removeUpdate(javax.swing.event.DocumentEvent e){filter.run();}public void changedUpdate(javax.swing.event.DocumentEvent e){filter.run();}};
        search.getDocument().addDocumentListener(dl); providerFilter.addActionListener(e->filter.run()); availabilityFilter.addActionListener(e->filter.run());
        list.addMouseListener(new MouseAdapter(){@Override public void mouseClicked(MouseEvent e){if(e.getClickCount()==2 && list.getSelectedValue()!=null){selectModel(list.getSelectedValue());dlg.dispose();}}});
        filter.run(); dlg.setVisible(true); search.requestFocusInWindow();
    }

    private static String modelKey(ModelEntry m) { return m.providerId + "::" + m.modelId; }

    private static void testSelectedModel() {
        if(selectedModelEntry==null){showModelSearchPopup(modelPickButton);return;}
        testModel(selectedModelEntry);
    }

    /** A real, tiny completion request; model-list presence alone is never treated as availability. */
    private static void testModel(ModelEntry model) {
        owlcat_provider_config provider=owlcat_provider_store.byId(model.providerId);
        if(provider==null || !provider.has_key()) { modelAvailability.put(modelKey(model),"AUTHENTICATION FAILED"); JOptionPane.showMessageDialog(harnessRootPanel,"Provider has no API key. Configure it in OwlCat Settings.","Model test",JOptionPane.WARNING_MESSAGE); return; }
        modelAvailability.put(modelKey(model),"TESTING");
        main_frame.appendToLog("Testing model access: "+provider.label+" / "+model.modelId,"debug");
        new Thread(() -> {
            String status="UNAVAILABLE: unknown error"; String detail="";
            try {
                List<owlcat_api_connections.Msg> msgs=Collections.singletonList(new owlcat_api_connections.Msg("user","Reply with exactly: OK"));
                AtomicBoolean cancel=new AtomicBoolean(false);
                owlcat_api_connections.streamChat(provider,model.modelId,msgs,0.0,16,cancel,new owlcat_api_connections.StreamListener(){
                    @Override public void onDelta(String delta) { }
                    @Override public void onDone(String full) { }
                });
                status="VERIFIED"; detail="The model accepted a real test prompt.";
            } catch(owlcat_api_connections.ApiException ex) {
                int code=ex.httpCode; String raw=(ex.getMessage()+" "+ex.rawBody).toLowerCase(Locale.ROOT);
                if(code==401 || code==403 || raw.contains("invalid api key") || raw.contains("unauthorized")) status="AUTHENTICATION FAILED";
                else if(code==402 || raw.contains("payment") || raw.contains("credit") || raw.contains("billing")) status="PAYMENT REQUIRED";
                else if(code==429 || raw.contains("quota") || raw.contains("rate limit") || raw.contains("insufficient_quota")) status="QUOTA EXHAUSTED";
                else status="UNAVAILABLE (HTTP "+code+")";
                detail=ex.getMessage();
            } catch(Exception ex) { status="UNAVAILABLE"; detail=ex.getMessage(); }
            final String result=status, message=detail==null?"":detail;
            modelAvailability.put(modelKey(model),result);
            SwingUtilities.invokeLater(() -> {
                if(selectedModelEntry!=null && modelKey(selectedModelEntry).equals(modelKey(model))) modelPickButton.setText(("VERIFIED".equals(result)?"[OK] ":"[X] ")+model.display());
                main_frame.appendToLog("Model test "+model.modelId+": "+result+(message.isEmpty()?"":" - "+message),"VERIFIED".equals(result)?"result":"warning");
                JOptionPane.showMessageDialog(harnessRootPanel, result+ (message.isEmpty()?"":"\n"+message), "Model availability", "VERIFIED".equals(result)?JOptionPane.INFORMATION_MESSAGE:JOptionPane.WARNING_MESSAGE);
            });
        },"owlcat-model-test").start();
    }

    private static void selectModel(ModelEntry e) {
        selectedModelEntry = e;
        if (providerCombo != null) for (int i=0;i<providerCombo.getItemCount();i++) if (providerCombo.getItemAt(i).id.equals(e.providerId)) { providerCombo.setSelectedIndex(i); break; }
        String availability=modelAvailability.getOrDefault(modelKey(e),STATUS_UNTESTED);
        String icon="VERIFIED".equals(availability)?"[OK] ":(availability.equals(STATUS_UNTESTED)?"[ ] ":"[X] ");
        modelPickButton.setText(icon+e.display());
        if (cacheManager()!=null) cacheManager().write_to_cache(owlcat_constants.CACHE_OWLCAT_MODEL, e.modelId);
        main_frame.appendToLog("Model selected: " + e.providerLabel + " / " + e.modelId, "debug");
    }

    private static void refreshProvidersList() {
        if (providersListPanel==null) return;
        providersListPanel.removeAll();
        List<owlcat_provider_config> all = owlcat_provider_store.all();
        if (all.isEmpty()) {
            JLabel empty = new JLabel("<html><center>No providers yet.<br>Add OpenRouter, Groq, DeepSeek, etc.</center></html>");
            empty.setFont(new Font("Consolas", Font.ITALIC, 11));
            empty.setForeground(app_theme.muted());
            empty.setHorizontalAlignment(SwingConstants.CENTER);
            providersListPanel.add(empty);
        } else {
            for (owlcat_provider_config p : all) {
                JPanel card = new JPanel(new BorderLayout(6,4));
                card.setOpaque(false);
                card.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.accent(), 40),1,true),
                        new EmptyBorder(6,8,6,8)
                ));
                card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 78));

                JPanel top = new JPanel(new BorderLayout());
                top.setOpaque(false);
                JLabel label = new JLabel(p.label + (p.is_enabled()?"":" (disabled)"));
                label.setFont(new Font("Segoe UI", Font.BOLD, 11));
                label.setForeground(p.is_enabled()? app_theme.text(): app_theme.muted());
                top.add(label, BorderLayout.WEST);
                JLabel cnt = new JLabel(p.cached_models.size()+" models | "+p.key_preview());
                cnt.setFont(new Font("Consolas", Font.PLAIN, 10));
                cnt.setForeground(app_theme.muted());
                top.add(cnt, BorderLayout.EAST);
                card.add(top, BorderLayout.NORTH);

                JLabel url = new JLabel(p.base_url);
                url.setFont(new Font("Consolas", Font.PLAIN, 10));
                url.setForeground(app_theme.muted());
                url.setToolTipText(p.base_url);
                card.add(url, BorderLayout.CENTER);

                JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
                btns.setOpaque(false);
                JCheckBox en = new JCheckBox("Enabled", p.is_enabled());
                en.setFont(new Font("Consolas", Font.PLAIN, 10));
                en.setOpaque(false);
                en.setForeground(app_theme.text());
                en.addActionListener(ev->{ p.enabled=en.isSelected(); owlcat_provider_store.upsert(p); refreshProvidersList(); refreshProviderCombo(); });
                btns.add(en);
                JButton edit = new JButton("Edit");
                styleMini(edit); edit.addActionListener(ev-> showEditProviderDialog(p));
                btns.add(edit);
                JButton test = new JButton("Verify");
                styleMini(test); test.addActionListener(ev-> verifyProvider(p));
                btns.add(test);
                JButton del = new JButton("Del"); del.setForeground(app_theme.BAD);
                del.addActionListener(ev->{ int c=JOptionPane.showConfirmDialog(providersListPanel,"Delete provider '"+p.label+"'?", "Delete", JOptionPane.YES_NO_OPTION); if(c==JOptionPane.YES_OPTION){ owlcat_provider_store.delete(p.id); refreshProvidersList(); refreshProviderCombo(); }});
                btns.add(del);
                if (p.last_error!=null) {
                    JLabel err = new JLabel("err: "+p.last_error);
                    err.setFont(new Font("Consolas", Font.PLAIN, 9));
                    err.setForeground(app_theme.BAD);
                    btns.add(err);
                }
                card.add(btns, BorderLayout.SOUTH);
                providersListPanel.add(card);
                providersListPanel.add(Box.createVerticalStrut(6));
            }
        }
        providersListPanel.revalidate();
        providersListPanel.repaint();
    }

    private static void styleMini(JButton b) {
        b.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        b.setMargin(new Insets(2,6,2,6));
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderColor: $Component.accentColor");
        b.setFocusPainted(false);
    }

    private static void showProviderSetupDialog() {
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(projectField), "OwlCat Agent Setup", Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setSize(900, 620);
        dlg.setLocationRelativeTo(projectField);
        dlg.setLayout(new BorderLayout());

        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(new EmptyBorder(12,16,12,16));
        header.setBackground(app_theme.panelBg());
        JLabel title = new JLabel("Agent Setup - Providers & Models");
        title.setFont(new Font("Segoe UI", Font.BOLD, 16));
        title.setForeground(app_theme.text());
        header.add(title, BorderLayout.WEST);
        JLabel hint = new JLabel("Add OpenRouter, Groq, DeepSeek, Ollama, Together, custom OpenAI-compatible");
        hint.setFont(new Font("Consolas", Font.PLAIN, 11));
        hint.setForeground(app_theme.muted());
        header.add(hint, BorderLayout.SOUTH);
        dlg.add(header, BorderLayout.NORTH);

        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBorder(new EmptyBorder(8,8,8,8));
        JScrollPane scroll = new JScrollPane(list);
        scroll.getVerticalScrollBar().setUnitIncrement(12);
        dlg.add(scroll, BorderLayout.CENTER);

        final AtomicReference<Runnable> refreshRef = new AtomicReference<>();
        Runnable refresh = () -> {
            list.removeAll();
            for (owlcat_provider_config p : owlcat_provider_store.all()) {
                JPanel row = new JPanel(new BorderLayout(8,8));
                row.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(app_theme.withAlpha(app_theme.accent(), 30),1,true),
                        new EmptyBorder(8,10,8,10)
                ));
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90));
                JPanel info = new JPanel(new GridLayout(2,1));
                info.setOpaque(false);
                JLabel l1 = new JLabel(p.label + "  [" + p.base_url + "]  " + p.cached_models.size() + " models");
                l1.setFont(new Font("Segoe UI", Font.BOLD, 11));
                info.add(l1);
                JLabel l2 = new JLabel("key: " + p.key_preview() + (p.is_enabled()?"":" - DISABLED") + (p.last_error!=null?" - "+p.last_error:""));
                l2.setFont(new Font("Consolas", Font.PLAIN, 10));
                l2.setForeground(app_theme.muted());
                info.add(l2);
                row.add(info, BorderLayout.CENTER);

                JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT,6,0));
                btns.setOpaque(false);

                JButton eBtn = new JButton("Edit");
                eBtn.addActionListener(ev->{ showEditProviderDialog(p); dlg.dispose(); showProviderSetupDialog(); });
                btns.add(eBtn);

                JButton vBtn = new JButton("Verify");
                vBtn.addActionListener(ev->{ new Thread(()->
                        verifyProvider(p)).start(); }); btns.add(vBtn);

                JButton dBtn = new JButton("Delete"); dBtn.addActionListener(ev->{
                    owlcat_provider_store.delete(p.id);
                    Runnable r = refreshRef.get();
                    if (r != null) r.run();
                    refreshProviderCombo();
                    refreshProvidersList();
                });
                btns.add(dBtn);

                row.add(btns, BorderLayout.EAST);
                list.add(row);
                list.add(Box.createVerticalStrut(6));
            }
            list.revalidate(); list.repaint();
        };
        refreshRef.set(refresh);
        refresh.run();

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT,8,8));
        JButton add = new JButton("+ Add Provider");
        add.setFont(new Font("Segoe UI", Font.BOLD, 11));
        add.putClientProperty(FlatClientProperties.STYLE, "background: $Component.accentColor; foreground: #FFFFFF");
        add.addActionListener(e->{ showAddProviderDialog(); refresh.run(); refreshProviderCombo(); refreshProvidersList(); });
        footer.add(add);
        JButton imp = new JButton("Import JSON");
        imp.addActionListener(e->{ importProviders(); refresh.run(); refreshProviderCombo(); refreshProvidersList(); });
        footer.add(imp);
        JButton close = new JButton("Close"); close.addActionListener(e-> dlg.dispose()); footer.add(close);
        dlg.add(footer, BorderLayout.SOUTH);

        dlg.setVisible(true);
    }

    private static void showAddProviderDialog() {
        String[] presets = {"OpenRouter","Groq","DeepSeek","Gemini","Together AI","Ollama (local)","Custom"};
        String choice = (String) JOptionPane.showInputDialog(projectField, "Choose preset", "Add Provider", JOptionPane.QUESTION_MESSAGE, null, presets, presets[0]);
        if (choice==null) return;
        owlcat_provider_config c;
        switch(choice){
            case "OpenRouter": c=owlcat_provider_store.presetOpenRouter(); break;
            case "Groq": c=owlcat_provider_store.presetGroq(); break;
            case "DeepSeek": c=owlcat_provider_store.presetDeepSeek(); break;
            case "Gemini": c=owlcat_provider_store.presetGemini(); break;
            case "Together AI": c=owlcat_provider_config.preset("Together AI","https://api.together.xyz/v1"); break;
            case "Ollama (local)": c=owlcat_provider_store.presetOllama(); break;
            default: c=owlcat_provider_config.preset("Custom OpenAI-compatible",""); break;
        }
        showEditProviderDialog(c);
    }

    private static void showEditProviderDialog(owlcat_provider_config p) {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc=new GridBagConstraints(); gbc.insets=new Insets(6,6,6,6); gbc.fill=GridBagConstraints.HORIZONTAL;
        gbc.gridx=0; gbc.gridy=0; gbc.weightx=0; form.add(new JLabel("Label:"), gbc);
        JTextField labelF=new JTextField(p.label, 30); gbc.gridx=1; gbc.weightx=1.0; form.add(labelF, gbc);
        gbc.gridx=0; gbc.gridy=1; gbc.weightx=0; form.add(new JLabel("Base URL:"), gbc);
        JTextField urlF=new JTextField(p.base_url, 30); gbc.gridx=1; gbc.weightx=1.0; form.add(urlF, gbc);
        gbc.gridx=0; gbc.gridy=2; gbc.weightx=0; form.add(new JLabel("API Key:"), gbc);
        JPasswordField keyF=new JPasswordField(p.get_api_key(), 30); gbc.gridx=1; gbc.weightx=1.0; form.add(keyF, gbc);
        gbc.gridx=0; gbc.gridy=3; gbc.gridwidth=2; JCheckBox en=new JCheckBox("Enabled", p.is_enabled()); form.add(en, gbc);

        int res = JOptionPane.showConfirmDialog(projectField, form, (p.id==null?"Add":"Edit")+" Provider", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res==JOptionPane.OK_OPTION) {
            p.label=labelF.getText().trim();
            p.base_url=urlF.getText().trim().replaceAll("/+$","");
            String key=new String(keyF.getPassword()).trim();
            if (!key.isEmpty()) p.set_api_key(key);
            p.enabled=en.isSelected();
            p.normalize();
            owlcat_provider_store.upsert(p);
            refreshProviderCombo();
            refreshProvidersList();
            main_frame.appendToLog("Provider saved: "+p.label+" -> "+p.base_url, "result");
            new Thread(()-> verifyProvider(p)).start();
        }
    }

    private static void verifyProvider(owlcat_provider_config p) {
        p.testing=true; p.last_error=null;
        SwingUtilities.invokeLater(()-> refreshProvidersList());
        main_frame.appendToLog("Verifying provider: "+p.label+" ("+p.base_url+")", "debug");
        try {
            List<String> models = owlcat_api_connections.listModels(p);
            p.cached_models = models;
            p.model_count = models.size();
            p.last_verified_ms = System.currentTimeMillis();
            p.last_error = null;
            p.testing=false;
            owlcat_provider_store.upsert(p);
            SwingUtilities.invokeLater(()-> { refreshProvidersList(); refreshProviderCombo(); });
            main_frame.appendToLog("Provider verified: "+p.label+" - "+models.size()+" models", "result");
            if (models.isEmpty()) main_frame.appendToLog("Provider "+p.label+" returned 0 models - check base URL", "warning");
        } catch (Exception e) {
            p.testing=false;
            p.last_error = e.getMessage();
            main_frame.appendToLog("Provider verify failed ("+p.label+"): "+e.getMessage(), "error");
            SwingUtilities.invokeLater(()-> refreshProvidersList());
        }
    }

    private static void importProviders() {
        JFileChooser fc= local_storage.chooser(projectField.getText(), JFileChooser.FILES_ONLY, "Import providers.json or opencode auth");
        if(fc.showOpenDialog(projectField)==JFileChooser.APPROVE_OPTION){
            try { String json = java.nio.file.Files.readString(fc.getSelectedFile().toPath()); String res = owlcat_provider_store.importJson(json); main_frame.appendToLog(res, "result"); refreshProviderCombo(); refreshProvidersList(); JOptionPane.showMessageDialog(projectField, res); } catch(Exception e){ main_frame.appendToLog("Import failed: "+e.getMessage(), "error"); }
        }
    }

    private static void showMemoryDialog() {
        if (currentProjectRoot==null || !currentProjectRoot.isDirectory()) { JOptionPane.showMessageDialog(projectField,"Set a project first"); return; }
        owlcat_memory_manager mm=new owlcat_memory_manager(currentProjectRoot);
        File mf = mm.memoryFile();
        String content = mm.readPersistent();
        JTextArea area=new JTextArea(content, 24, 80);
        area.setFont(new Font("Consolas", Font.PLAIN, 11));
        area.setCaretPosition(0);
        JScrollPane sp=new JScrollPane(area);
        sp.setBorder(BorderFactory.createTitledBorder(mf.getName() + " - " + mf.getAbsolutePath()));
        int res=JOptionPane.showConfirmDialog(projectField, sp, mf.getName() + " - "+currentProjectRoot.getName(), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if(res==JOptionPane.OK_OPTION){ if(mm.writePersistent(area.getText())) { main_frame.appendToLog(mf.getName()+" saved to " + mf.getAbsolutePath(), "result"); owlcat_logger.info("interface: memory saved " + mf.getAbsolutePath()); } else main_frame.appendToLog("Failed to save memory", "error"); }
    }
    private static void showMemoryFilePicker() {
        if (currentProjectRoot==null || !currentProjectRoot.isDirectory()) { JOptionPane.showMessageDialog(projectField,"Set a project first"); return; }
        JFileChooser fc = new JFileChooser(currentProjectRoot);
        fc.setDialogTitle("Choose memory .md file - saved for this project");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Markdown (.md)", "md"));
        fc.setAcceptAllFileFilterUsed(false);
        File cur = new owlcat_memory_manager(currentProjectRoot).memoryFile();
        if (cur.isFile()) fc.setSelectedFile(cur);
        if (fc.showOpenDialog(projectField) == JFileChooser.APPROVE_OPTION) {
            File chosen = fc.getSelectedFile();
            if (chosen != null) {
                if (!chosen.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".md")) chosen = new File(chosen.getAbsolutePath() + ".md");
                owlcat_memory_manager.saveMemoryFile(currentProjectRoot, chosen);
                if (!chosen.isFile()) {
                    try { chosen.getParentFile().mkdirs(); java.nio.file.Files.writeString(chosen.toPath(), "# " + currentProjectRoot.getName() + " - Memory\n\n", java.nio.charset.StandardCharsets.UTF_8); } catch(Exception e){ owlcat_logger.warn("interface: create md failed " + e.getMessage()); }
                }
                main_frame.appendToLog("Memory file set to: " + chosen.getAbsolutePath(), "result");
                owlcat_logger.info("interface: memory file picked " + chosen.getAbsolutePath());
                JOptionPane.showMessageDialog(projectField, "Memory file now:\n" + chosen.getAbsolutePath(), "Memory file set", JOptionPane.INFORMATION_MESSAGE);
            }
        }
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

    private static void toggleDetach() {
        try {
            if (!isDetached) {
                if (harnessRootPanel == null || harnessRootPanel.getParent() == null) {
                    JOptionPane.showMessageDialog(harnessRootPanel, "Panel not yet ready to detach", "Detach", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                harnessOriginalParent = harnessRootPanel.getParent();
                harnessOriginalParent.remove(harnessRootPanel);
                try { harnessOriginalParent.setVisible(false); } catch(Exception ignored){}
                Container grand = harnessOriginalParent.getParent();
                if (grand != null) { grand.revalidate(); grand.repaint(); }
                harnessOriginalParent.revalidate(); harnessOriginalParent.repaint();
                detachedFrame = new JFrame("OwlCat Harness - Detached");
                detachedFrame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
                detachedFrame.addWindowListener(new WindowAdapter(){
                    @Override public void windowClosing(WindowEvent e){ toggleDetach(); }
                });
                detachedFrame.setLayout(new BorderLayout());
                detachedFrame.add(harnessRootPanel, BorderLayout.CENTER);
                detachedFrame.setSize(1100, 800);
                detachedFrame.setLocationRelativeTo(harnessRootPanel);
                detachedFrame.setVisible(true);
                isDetached = true;
                if (detachBtn != null) { detachBtn.setText("Re-attach Window"); detachBtn.setToolTipText("Return panel to Application Box"); }
                owlcat_logger.info("interface: detached to separate window");
                main_frame.appendToLog("Harness detached to separate window", "info");
            } else {
                if (detachedFrame != null) {
                    detachedFrame.remove(harnessRootPanel);
                    detachedFrame.dispose();
                    detachedFrame = null;
                }
                Container target = harnessOriginalParent;
                if (target == null) {
                    try { target = spawner.main_frame.topPanelContainer; } catch(Exception ex){ target = null; }
                }
                if (target != null) {
                    try { target.setVisible(true); } catch(Exception ignored){}
                    target.add(harnessRootPanel, BorderLayout.CENTER);
                    target.revalidate(); target.repaint();
                    Container grand2 = target.getParent();
                    if (grand2 != null) { grand2.revalidate(); grand2.repaint(); }
                }
                isDetached = false;
                if (detachBtn != null) { detachBtn.setText("Detach Window"); detachBtn.setToolTipText("Pop this panel into separate window"); }
                owlcat_logger.info("interface: re-attached");
                main_frame.appendToLog("Harness re-attached", "info");
            }
        } catch (Exception e) {
            owlcat_logger.error("interface: toggleDetach failed", e);
            JOptionPane.showMessageDialog(harnessRootPanel, "Detach failed: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static void clearChat() {
        flushStreamingTimer();
        chatContainer.removeAll();
        if (emptyStatePanel != null) {
            chatContainer.add(emptyStatePanel);
            chatContainer.add(Box.createVerticalGlue());
        }
        streamingCardOpen = false;
        lastStreamingWrapper = null;
        pendingStreamBody = null;
        chatContainer.revalidate(); chatContainer.repaint();
        owlcat_logger.info("interface: chat cleared");
        main_frame.appendToLog("Chat cleared", "debug");
    }

    private static void bindSession() {
        streamingCardOpen = false;
        lastStreamingWrapper = null;
        if (currentProjectRoot==null) {
            addSystemCard("No project set", "Choose a project folder above to start a harness session. Edits outside the project will ask for permission.");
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
            currentSession.setPermissionAsker(ColdHandHarnessPanelPermissionAsker);
            owlcat_memory_manager mm = currentSession.getMemory();
            mm.ensurePersistent(currentProjectRoot.getName());
            addSystemCard("Agent ready", "Project: "+currentProjectRoot.getAbsolutePath()+"\nReady to help with smali, java, c++, rust and more. Pick a provider and model below.");
            updateStateChip(owlcat_session.State.IDLE);
        }
        currentSession.setPermissionAsker(ColdHandHarnessPanelPermissionAsker);
        if (workspaceTokenTotals.containsKey(workspaceUsageKey(currentProjectRoot)) == false) workspaceTokenTotals.put(workspaceUsageKey(currentProjectRoot), UI_PREFS.getLong(workspaceUsageKey(currentProjectRoot), 0L));
        refreshNavigation();
        updateUsageLabel();
    }

    private static boolean showModernPermissionDialog(String absPath) {
        final String pr = currentProjectRoot != null ? currentProjectRoot.getAbsolutePath() : "(no project set)";
        Window owner = SwingUtilities.getWindowAncestor(projectField);
        JDialog dlg = new JDialog(owner, owlcat_constants.PERMISSION_TITLE, Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setSize(560, 380);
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
        icon.setForeground(app_theme.WARN);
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
        pathArea.setForeground(new Color(255,220,120));
        pathArea.setBackground(new Color(38,34,60));
        pathArea.setCaretColor(Color.WHITE);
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
        infoIcon.setForeground(app_theme.accent2());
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
        allow.addActionListener(e->{ res.set(true); dlg.dispose(); });
        btns.add(deny); btns.add(allow);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.getRootPane().setDefaultButton(allow);
        dlg.setVisible(true);
        return res.get();
    }

    private static final owlcat_toolbox.PermissionAsker ColdHandHarnessPanelPermissionAsker = absPath -> {
        AtomicBoolean result = new AtomicBoolean(false);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        Runnable ask = () -> {
            try {
                boolean v = showModernPermissionDialog(absPath);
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
        return result.get();
    };

    private static void removeEmptyState() {
        if (chatContainer == null || emptyStatePanel == null) return;
        chatContainer.remove(emptyStatePanel);
        for (Component c : chatContainer.getComponents()) {
            if (c instanceof Box.Filler) { chatContainer.remove(c); break; }
        }
    }

    private static void addSystemCard(String title, String body) {
        removeEmptyState();
        JPanel wrapper = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        wrapper.setOpaque(false);
        wrapper.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel card = new JPanel(new BorderLayout(6,6));
        card.setOpaque(false);
        card.setBackground(new Color(20,24,40));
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
        return new owlcat_session.EventListener() {
            @Override public void onEvent(owlcat_session.AgentEvent event) {
                if (!event.streaming) owlcat_logger.debug("interface: onEvent " + event.type + " streaming=" + event.streaming + " title=" + event.title);
                SwingUtilities.invokeLater(() -> {
                    if (event.type == owlcat_session.AgentEvent.Type.ASSISTANT_TEXT) {
                        if (event.streaming) {
                            if (streamingCardOpen && lastStreamingWrapper != null) {
                                scheduleStreamingUpdate(event.body);
                            } else {
                                lastStreamingWrapper = renderEvent(event, true);
                                streamingCardOpen = true;
                                lastStreamUpdateMs = System.currentTimeMillis();
                                pendingStreamBody = event.body;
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
                        } else {
                            flushStreamingTimer();
                            if (streamingCardOpen && lastStreamingWrapper != null) {
                                updateStreamingCardBody(lastStreamingWrapper, event.body);
                                lastStreamingWrapper.putClientProperty("streaming", Boolean.FALSE);
                                lastStreamingWrapper.revalidate();
                                lastStreamingWrapper.repaint();
                                streamingCardOpen = false;
                                lastStreamingWrapper = null;
                                scrollToBottom();
                            } else {
                                renderEvent(event, true);
                            }
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                        }
                    } else {
                        if (streamingCardOpen) {
                            flushStreamingTimer();
                            streamingCardOpen = false;
                            lastStreamingWrapper = null;
                        }
                        renderEvent(event, true);
                    }
                    if (event.type==owlcat_session.AgentEvent.Type.ASSISTANT_TEXT && !event.streaming && event.body!=null) {
                        long t=estimateTokens(event.body); if(!activeChatKey.isEmpty()) chatTokenTotals.put(activeChatKey,chatTokenTotals.getOrDefault(activeChatKey,0L)+t);
                        if(currentProjectRoot!=null){String k=workspaceUsageKey(currentProjectRoot);long total=workspaceTokenTotals.getOrDefault(k,0L)+t;workspaceTokenTotals.put(k,total);UI_PREFS.putLong(k,total);}
                        updateUsageLabel();
                    }
                    if (event.type==owlcat_session.AgentEvent.Type.DONE || event.type==owlcat_session.AgentEvent.Type.ERROR) {
                        flushStreamingTimer();
                        streamingCardOpen = false;
                        lastStreamingWrapper = null;
                        owlcat_logger.info("interface: session done/error " + event.type);
                        updateStateChip(owlcat_session.State.DONE);
                        setBusy(false);
                    }
                });
            }
            @Override public void onStateChanged(owlcat_session.State newState) {
                owlcat_logger.debug("interface: onStateChanged " + newState);
                SwingUtilities.invokeLater(() -> updateStateChip(newState));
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
            case THINKING: case WAITING_MODEL: text="THINKING"; col=app_theme.WARN; running=true; break;
            case TOOL_EXEC: text="EDITING"; col=app_theme.BAD; running=true; break;
            case DONE: text="DONE"; col=app_theme.GOOD; break;
            case ERROR: text="ERROR"; col=app_theme.BAD; break;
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
    }

    private static void sendPrompt() {
        String text = chatInput.getText().trim();
        if (text.startsWith("/")) { chatInput.setText(""); handleSlashCommand(text); return; }
        if (text.isEmpty()) { owlcat_logger.warn("interface: sendPrompt empty"); main_frame.appendToLog("Type a prompt first", "warning"); return; }
        if (currentProjectRoot==null || !currentProjectRoot.isDirectory()) { owlcat_logger.warn("interface: sendPrompt no project"); JOptionPane.showMessageDialog(projectField,"Set a valid project folder first"); return; }
        owlcat_provider_config prov = (owlcat_provider_config) providerCombo.getSelectedItem();
        if (prov==null) { owlcat_logger.warn("interface: sendPrompt no provider"); JOptionPane.showMessageDialog(projectField,"Select a provider first"); return; }
        if (selectedModelEntry==null) { owlcat_logger.warn("interface: sendPrompt no model"); JOptionPane.showMessageDialog(projectField,"Pick a model from the model dropdown (search inside)"); showModelSearchPopup(modelPickButton); return; }
        if (!prov.id.equals(selectedModelEntry.providerId)) { prov = owlcat_provider_store.byId(selectedModelEntry.providerId); }
        if (prov==null || !prov.has_key()) { owlcat_logger.warn("interface: sendPrompt provider has no key"); JOptionPane.showMessageDialog(projectField,"Selected provider has no API key"); return; }
        if (currentSession==null) bindSession();
        currentSession.setModel(selectedModelEntry.providerId, selectedModelEntry.providerLabel, selectedModelEntry.modelId);
        String effort = (String)effortCombo.getSelectedItem();
        currentSession.setReasoningEffort(effort);
        currentSession.setMaxTokens(4096);
        switch(effort){
            case "minimal": currentSession.setTemperature(0.1); currentSession.setMaxTokens(2048); break;
            case "low": currentSession.setTemperature(0.15); currentSession.setMaxTokens(3072); break;
            case "high": currentSession.setTemperature(0.3); currentSession.setMaxTokens(8192); break;
            default: currentSession.setTemperature(0.2); break;
        }
        currentSession.setPermissionAsker(ColdHandHarnessPanelPermissionAsker);
        long start = System.currentTimeMillis();
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault());
        String ts = sdf.format(new Date(start));
        String logLine = "OwlCat prompt ["+ts+"]: "+text+" ["+prov.label+" / "+selectedModelEntry.modelId+" / "+effort+"]";
        owlcat_logger.info("interface: " + logLine);
        main_frame.appendToLog(logLine, "ai");
        if(activeChatKey.isEmpty() && currentSession!=null) activeChatKey=currentSession.id;
        long promptTokens=estimateTokens(text);
        chatTokenTotals.put(activeChatKey,chatTokenTotals.getOrDefault(activeChatKey,0L)+promptTokens);
        String usageKey=workspaceUsageKey(currentProjectRoot);
        long workspaceTotal=workspaceTokenTotals.getOrDefault(usageKey,0L)+promptTokens;
        workspaceTokenTotals.put(usageKey,workspaceTotal); UI_PREFS.putLong(usageKey,workspaceTotal);
        chatInput.setText("");
        updateUsageLabel();
        setBusy(true);
        String apiKey = prov.get_api_key();
        String baseUrl = prov.base_url;
        owlcat_session.submit(currentSession, text, apiKey, baseUrl);
    }

    private static void stopAgent() {
        owlcat_logger.warn("interface: stopAgent requested");
        if (currentSession!=null) currentSession.cancel();
        flushStreamingTimer();
        setBusy(false);
        main_frame.appendToLog("OwlCat stop requested", "warning");
    }

    private static JPanel renderEvent(owlcat_session.AgentEvent e, boolean autoScroll) {
        removeEmptyState();
        if (chatContainer.getComponentCount() > 520) {
            for (int i = 0; i < 40 && chatContainer.getComponentCount() > 0; i++) chatContainer.remove(0);
            owlcat_logger.debug("interface: chat history capped, removed oldest");
        }
        JPanel wrapper = createEventCard(e);
        chatContainer.add(wrapper);
        chatContainer.add(Box.createVerticalStrut(8));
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
            body.setForeground(app_theme.accent());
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
                    ta.setForeground(e.type==owlcat_session.AgentEvent.Type.ERROR ? app_theme.BAD : app_theme.text());
                    if (e.type==owlcat_session.AgentEvent.Type.SHELL) {
                        ta.setForeground(app_theme.accent());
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
        codeArea.setBackground(new Color(18,22,38));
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

    private static Color cardBg(owlcat_session.AgentEvent.Type t){
        switch(t){
            case USER_PROMPT: return new Color(37,49,72);
            case ASSISTANT_TEXT: return new Color(26,32,52);
            case ERROR: return new Color(56,24,30);
            case FILE_EDIT: case SHELL: case TOOL_CALL: return new Color(30,42,56);
            default: return new Color(26,32,52);
        }
    }
    private static Color cardBorder(owlcat_session.AgentEvent.Type t){
        switch(t){
            case USER_PROMPT: return app_theme.withAlpha(app_theme.accent2(), 60);
            case ASSISTANT_TEXT: return app_theme.withAlpha(app_theme.accent(), 40);
            case ERROR: return app_theme.withAlpha(app_theme.BAD, 80);
            case FILE_EDIT: case SHELL: case TOOL_CALL: return app_theme.withAlpha(app_theme.accent2(), 40);
            default: return app_theme.withAlpha(app_theme.accent(), 40);
        }
    }
    private static Color cardTitleColor(owlcat_session.AgentEvent.Type t){
        switch(t){
            case USER_PROMPT: return app_theme.accent2();
            case ASSISTANT_TEXT: return app_theme.text();
            case ERROR: return app_theme.BAD;
            case FILE_EDIT: case SHELL: case TOOL_CALL: return app_theme.accent2();
            default: return app_theme.text();
        }
    }
}
