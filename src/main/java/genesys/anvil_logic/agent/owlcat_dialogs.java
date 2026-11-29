package genesys.anvil_logic.agent;

import genesys.anvil_logic.activities.settings_activity;
import genesys.memory.local_storage;
import spawner.app_theme;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Locale;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import static spawner.main_frame.appendToLog;

/**
 * OwlCat Dialogs - all dialogs, popups, and UI helpers for the OwlCat Agent.
 * Extracted from owlcat_interface.java for cleaner separation of concerns.
 */
public final class owlcat_dialogs {

    private owlcat_dialogs() { throw new AssertionError("no instances"); }

    // ===================== Slash Command Popup =====================

    public static void showSlashCommandPopup(JTextArea chatInput) {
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
                {"/api",   "AI API settings and keys"},
                {"/workspace", "Memory, permissions and workspaces"},
                {"/mcp",   "MCP servers and skills"},
                {"/skills", "MCP servers and skills"},
        };
        for (String[] c : cmds) {
            JMenuItem item = new JMenuItem(c[0] + "    " + c[1]);
            item.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            item.setForeground(app_theme.text());
            item.setBackground(app_theme.glassPanelBg());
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

    // ===================== AI API settings =====================
    //
    // Exactly one screen owns provider credentials. The chat bar and every other
    // dialog route here instead of growing their own "Add provider" button.

    public static void showAiApiSettings(Component parent, Runnable onProviderChanged) {
        owlcat_logger.info("settings: opening AI API settings");
        settings_activity.show_manage_api_keys_dialog(parent, () -> {
            // Re-read the store so a key saved a second ago is usable immediately.
            owlcat_provider_store.reload();
            if (onProviderChanged != null) onProviderChanged.run();
        });
    }

    // ===================== Settings hub =====================

    /**
     * Small launcher that points at the three independent settings screens:
     * one row, one button, one destination.
     */
    public static void showSettingsHub(Component parent) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = new JDialog(owner, "OwlCat settings", Dialog.ModalityType.MODELESS);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setSize(520, 340);
        dlg.setLayout(new BorderLayout(0, 10));

        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setBorder(new EmptyBorder(16, 20, 6, 20));
        JLabel title = new JLabel("OwlCat settings");
        title.setFont(new Font("Segoe UI", Font.BOLD, 16));
        title.setForeground(app_theme.text());
        JLabel sub = new JLabel("Three focused screens - each one owns its own actions.");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        sub.setForeground(app_theme.muted());
        header.add(title);
        header.add(Box.createVerticalStrut(3));
        header.add(sub);
        dlg.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(new EmptyBorder(4, 16, 4, 16));
        body.add(settingsRow(dlg, "AI API settings",
                "Providers, API keys, model discovery and access verification.",
                () -> owlcat_interface.openAiApiSettings()));
        body.add(Box.createVerticalStrut(8));
        body.add(settingsRow(dlg, "MCPs and Skills",
                "Install Model Context Protocol servers and reusable agent skills.",
                owlcat_interface::openMcpSkillsSettings));
        body.add(Box.createVerticalStrut(8));
        body.add(settingsRow(dlg, "Memory, permissions and workspaces",
                "Workspaces OwlCat remembers, the memory file and outside-project access.",
                owlcat_interface::openWorkspaceSettings));
        dlg.add(body, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        footer.setBorder(new EmptyBorder(0, 12, 4, 12));
        JButton close = new JButton("Close");
        close.addActionListener(e -> dlg.dispose());
        footer.add(close);
        dlg.add(footer, BorderLayout.SOUTH);

        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
    }

    private static JPanel settingsRow(JDialog owner, String title, String detail, Runnable open) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setBackground(app_theme.glassCardBg());
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true),
                new EmptyBorder(10, 12, 10, 12)));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(title);
        t.setFont(new Font("Segoe UI", Font.BOLD, 12));
        t.setForeground(app_theme.text());
        JLabel d = new JLabel(detail);
        d.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        d.setForeground(app_theme.muted());
        text.add(t);
        text.add(Box.createVerticalStrut(3));
        text.add(d);
        row.add(text, BorderLayout.CENTER);
        JButton openBtn = app_theme.outlineButton("Open");
        openBtn.addActionListener(e -> {
            owner.dispose();
            if (open != null) open.run();
        });
        row.add(openBtn, BorderLayout.EAST);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    // ===================== Memory file picker =====================

    public static void showMemoryFilePicker(Component parent) {
        if (owlcat_interface.getCurrentProjectRoot() == null || !owlcat_interface.getCurrentProjectRoot().isDirectory()) {
            JOptionPane.showMessageDialog(parent, "Set a project first");
            return;
        }
        JFileChooser fc = new JFileChooser(owlcat_interface.getCurrentProjectRoot());
        fc.setDialogTitle("Choose memory .md file - saved for this project");
        fc.setFileFilter(new FileNameExtensionFilter("Markdown (.md)", "md"));
        fc.setAcceptAllFileFilterUsed(false);
        File cur = new owlcat_memory_manager(owlcat_interface.getCurrentProjectRoot()).memoryFile();
        if (cur.isFile()) fc.setSelectedFile(cur);
        if (fc.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) {
            File chosen = fc.getSelectedFile();
            if (chosen != null) {
                if (!chosen.getName().toLowerCase(Locale.ROOT).endsWith(".md")) chosen = new File(chosen.getAbsolutePath() + ".md");
                owlcat_memory_manager.saveMemoryFile(owlcat_interface.getCurrentProjectRoot(), chosen);
                if (!chosen.isFile()) {
                    try {
                        chosen.getParentFile().mkdirs();
                        java.nio.file.Files.writeString(chosen.toPath(), "# " + owlcat_interface.getCurrentProjectRoot().getName() + " - Memory\n\n", StandardCharsets.UTF_8);
                    } catch (Exception e) {
                        main_frame.appendToLog("Create md failed: " + e.getMessage(), "warning");
                    }
                }
                main_frame.appendToLog("Memory file set to: " + chosen.getAbsolutePath(), "result");
                JOptionPane.showMessageDialog(parent, "Memory file now:\n" + chosen.getAbsolutePath(), "Memory file set", JOptionPane.INFORMATION_MESSAGE);
            }
        }
    }

    // ===================== Model Selection =====================

    public static void showModelSearchPopup(Component invoker) {
        Window owner = SwingUtilities.getWindowAncestor(invoker);
        JDialog dlg = new JDialog(owner, "Select a model", Dialog.ModalityType.MODELESS);
        dlg.setSize(680, 520);
        dlg.setLocationRelativeTo(invoker);
        dlg.setLayout(new BorderLayout(8, 8));

        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.setBorder(new EmptyBorder(10, 10, 0, 10));
        JTextField search = new JTextField();
        search.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT, "Search model or provider...");
        top.add(search, BorderLayout.NORTH);

        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JComboBox<String> providerFilter = new JComboBox<>();
        providerFilter.addItem("All providers");
        for (owlcat_provider_config c : owlcat_provider_store.all()) providerFilter.addItem(c.label);
        JComboBox<String> availabilityFilter = new JComboBox<>(new String[]{"Any availability", "Verified", "Untested", "Unavailable", "Payment required", "Quota exhausted", "Authentication failed"});
        filters.add(new JLabel("Provider")); filters.add(providerFilter); filters.add(new JLabel("Availability")); filters.add(availabilityFilter);
        top.add(filters, BorderLayout.SOUTH);
        dlg.add(top, BorderLayout.NORTH);

        DefaultListModel<owlcat_interface.ModelEntry> listModel = new DefaultListModel<>();
        JList<owlcat_interface.ModelEntry> list = new JList<>(listModel);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean sel, boolean focus) {
                super.getListCellRendererComponent(l, v, idx, sel, focus);
                if (v instanceof owlcat_interface.ModelEntry) {
                    owlcat_interface.ModelEntry m = (owlcat_interface.ModelEntry) v;
                    String status = owlcat_interface.getModelAvailability().getOrDefault(modelKey(m), owlcat_interface.STATUS_UNTESTED);
                    String icon = "[ ]";
                    if ("VERIFIED".equals(status)) icon = "[OK]";
                    else if (status.startsWith("UNAVAILABLE") || status.contains("FAILED") || status.contains("REQUIRED") || status.contains("EXHAUSTED")) icon = "[X]";
                    setText(icon + "  " + m.modelId + "   |   " + m.providerLabel + "   |   " + status);
                }
                setBorder(new EmptyBorder(7, 9, 7, 9));
                return this;
            }
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        dlg.add(scroll, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setBorder(new EmptyBorder(0, 10, 10, 10));
        JLabel legend = new JLabel("[OK] verified   [ ] not tested   [X] cannot currently send");
        legend.setForeground(app_theme.muted());
        legend.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        footer.add(legend, BorderLayout.WEST);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton test = styledButton("Test access", "Send a small test prompt to this exact model");
        test.addActionListener(e -> {
            owlcat_interface.ModelEntry m = list.getSelectedValue();
            if (m != null) {
                dlg.setVisible(false);
                testModel(m);
            }
        });
        JButton choose = styledButton("Use model", "Select this model for the next run");
        choose.addActionListener(e -> {
            owlcat_interface.ModelEntry m = list.getSelectedValue();
            if (m != null) {
                selectModel(m);
                dlg.dispose();
            }
        });
        JButton close = styledButton("Close", "Close model picker");
        close.addActionListener(e -> dlg.dispose());
        buttons.add(test);
        buttons.add(choose);
        buttons.add(close);
        footer.add(buttons, BorderLayout.EAST);
        dlg.add(footer, BorderLayout.SOUTH);

        Runnable filter = () -> {
            String q = search.getText().trim().toLowerCase(Locale.ROOT);
            String pf = String.valueOf(providerFilter.getSelectedItem());
            String af = String.valueOf(availabilityFilter.getSelectedItem());
            listModel.clear();
            for (owlcat_provider_config c : owlcat_provider_store.all()) {
                if (!"All providers".equals(pf) && !c.label.equals(pf)) continue;
                if (c.cached_models == null) continue;
                for (String id : c.cached_models) {
                    owlcat_interface.ModelEntry m = new owlcat_interface.ModelEntry(c.id, c.label, c.base_url, id);
                    String st = owlcat_interface.getModelAvailability().getOrDefault(modelKey(m), owlcat_interface.STATUS_UNTESTED);
                    if (!q.isEmpty() && !id.toLowerCase(Locale.ROOT).contains(q) && !c.label.toLowerCase(Locale.ROOT).contains(q)) continue;
                    boolean ok = "Any availability".equals(af)
                            || ("Verified".equals(af) && "VERIFIED".equals(st))
                            || ("Untested".equals(af) && owlcat_interface.STATUS_UNTESTED.equals(st))
                            || ("Unavailable".equals(af) && st.startsWith("UNAVAILABLE"))
                            || ("Payment required".equals(af) && st.contains("REQUIRED"))
                            || ("Quota exhausted".equals(af) && st.contains("EXHAUSTED"))
                            || ("Authentication failed".equals(af) && st.contains("AUTH"));
                    if (ok) listModel.addElement(m);
                }
            }
            list.repaint();
        };

        javax.swing.event.DocumentListener dl = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filter.run(); }
        };
        search.getDocument().addDocumentListener(dl);
        providerFilter.addActionListener(e -> filter.run());
        availabilityFilter.addActionListener(e -> filter.run());
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) {
                    selectModel(list.getSelectedValue());
                    dlg.dispose();
                }
            }
        });
        filter.run();
        dlg.setVisible(true);
        search.requestFocusInWindow();
    }

    public static String modelKey(owlcat_interface.ModelEntry m) {
        return m.providerId + "::" + m.modelId;
    }

    public static void testSelectedModel() {
        if (owlcat_interface.getSelectedModelEntry() == null) {
            showModelSearchPopup(owlcat_interface.getModelPickButton());
            return;
        }
        testModel(owlcat_interface.getSelectedModelEntry());
    }

    /** A real, tiny completion request; model-list presence alone is never treated as availability. */
    public static void testModel(owlcat_interface.ModelEntry model) {
        String state = owlcat_interface.getModelAvailability().get(modelKey(model));
        if ("TESTING".equals(state)) {
            main_frame.appendToLog("Model test already running for " + model.modelId, "debug");
            return;
        }
        owlcat_provider_config provider = owlcat_provider_store.byId(model.providerId);
        if (provider == null || !provider.has_key()) {
            owlcat_interface.getModelAvailability().put(modelKey(model), "AUTHENTICATION FAILED");
            JOptionPane.showMessageDialog(owlcat_interface.getOwlcatRootPanel(), "Provider has no API key. Configure it in OwlCat Settings.", "Model test", JOptionPane.WARNING_MESSAGE);
            return;
        }
        owlcat_interface.getModelAvailability().put(modelKey(model), "TESTING");
        main_frame.appendToLog("Testing model access: " + provider.label + " / " + model.modelId, "debug");
        new Thread(() -> {
            String status = "UNAVAILABLE: unknown error";
            String detail = "";
            try {
                List<owlcat_api_connections.Msg> msgs = Collections.singletonList(new owlcat_api_connections.Msg("user", "Reply with exactly: OK"));
                AtomicBoolean cancel = new AtomicBoolean(false);
                owlcat_api_connections.streamChat(provider, model.modelId, msgs, 0.0, 16, cancel, new owlcat_api_connections.StreamListener() {
                    @Override public void onDelta(String delta) { }
                    @Override public void onDone(String full) { }
                });
                status = "VERIFIED";
                detail = "The model accepted a real test prompt.";
            } catch (owlcat_api_connections.ApiException ex) {
                int code = ex.httpCode;
                String raw = (ex.getMessage() + " " + ex.rawBody).toLowerCase(Locale.ROOT);
                if (code == 401 || code == 403 || raw.contains("invalid api key") || raw.contains("unauthorized")) status = "AUTHENTICATION FAILED";
                else if (code == 402 || raw.contains("payment") || raw.contains("credit") || raw.contains("billing")) status = "PAYMENT REQUIRED";
                else if (code == 429 || raw.contains("quota") || raw.contains("rate limit") || raw.contains("insufficient_quota")) status = "QUOTA EXHAUSTED";
                else status = "UNAVAILABLE (HTTP " + code + ")";
                detail = ex.getMessage();
            } catch (Exception ex) {
                status = "UNAVAILABLE";
                detail = ex.getMessage();
            }
            final String result = status, message = detail == null ? "" : detail;
            owlcat_interface.getModelAvailability().put(modelKey(model), result);
            SwingUtilities.invokeLater(() -> {
                if (owlcat_interface.getSelectedModelEntry() != null && modelKey(owlcat_interface.getSelectedModelEntry()).equals(modelKey(model))) {
                    owlcat_interface.getModelPickButton().setText(("VERIFIED".equals(result) ? "[OK] " : "[X] ") + model.display());
                }
                main_frame.appendToLog("Model test " + model.modelId + ": " + result + (message.isEmpty() ? "" : " - " + message), "VERIFIED".equals(result) ? "result" : "warning");
                JOptionPane.showMessageDialog(owlcat_interface.getOwlcatRootPanel(), result + (message.isEmpty() ? "" : "\n" + message), "Model availability", "VERIFIED".equals(result) ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            });
        }, "owlcat-model-test").start();
    }

    public static void selectModel(owlcat_interface.ModelEntry e) {
        // Persist first: changing the provider combo fires onProviderChanged(), which
        // restores the remembered model from the cache.
        owlcat_interface.rememberModel(e);
        if (owlcat_interface.getProviderCombo() != null) {
            for (int i = 0; i < owlcat_interface.getProviderCombo().getItemCount(); i++) {
                if (owlcat_interface.getProviderCombo().getItemAt(i).id.equals(e.providerId)) {
                    owlcat_interface.getProviderCombo().setSelectedIndex(i);
                    break;
                }
            }
        }
        owlcat_interface.setSelectedModelEntry(e);
        String availability = owlcat_interface.getModelAvailability().getOrDefault(modelKey(e), owlcat_interface.STATUS_UNTESTED);
        String icon = "VERIFIED".equals(availability) ? "[OK] " : (availability.equals(owlcat_interface.STATUS_UNTESTED) ? "[ ] " : "[X] ");
        if (owlcat_interface.getModelPickButton() != null) {
            owlcat_interface.getModelPickButton().setText(icon + e.display());
        }
        main_frame.appendToLog("[AI] Model set: " + e.providerLabel + " :: " + e.modelId, "ai");
    }

    // ===================== Helpers =====================

    public static JButton styledButton(String text, String tip) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setPreferredSize(new Dimension(90, 28));
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "arc: 10; borderColor: $Component.accentColor");
        b.setToolTipText(tip);
        b.setFocusPainted(false);
        return b;
    }
}
