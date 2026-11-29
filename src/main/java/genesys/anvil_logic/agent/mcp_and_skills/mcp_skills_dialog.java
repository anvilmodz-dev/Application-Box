package genesys.anvil_logic.agent.mcp_and_skills;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.agent.owlcat_logger;
import genesys.memory.local_storage;
import spawner.app_theme;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The "MCPs and Skills" settings dialog.
 *
 * <p>One add button per tab - installing, previewing, enabling and removing
 * live here; each settings screen owns only its own actions.</p>
 */
public final class mcp_skills_dialog {

    private mcp_skills_dialog() { throw new AssertionError("no instances"); }

    public static void show(Component parent) {
        owlcat_logger.info("mcp_and_skills: opening settings dialog");
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = new JDialog(owner, "MCPs and Skills", Dialog.ModalityType.MODELESS);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setSize(920, 620);
        dlg.setMinimumSize(new Dimension(760, 480));
        dlg.setLayout(new BorderLayout(0, 0));

        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.setBorder(new EmptyBorder(16, 20, 12, 20));
        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.setOpaque(false);
        JLabel title = new JLabel("MCPs and Skills");
        title.setFont(new Font("Segoe UI", Font.BOLD, 17));
        title.setForeground(app_theme.text());
        JLabel sub = new JLabel("Install Model Context Protocol servers and reusable agent skills. Files stay in the OwlCat folder.");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        sub.setForeground(app_theme.muted());
        titles.add(title);
        titles.add(Box.createVerticalStrut(3));
        titles.add(sub);
        header.add(titles, BorderLayout.CENTER);
        dlg.add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setBorder(new EmptyBorder(0, 14, 0, 14));
        tabs.addTab("MCP servers", buildMcpTab(dlg));
        tabs.addTab("Skills", buildSkillsTab(dlg));
        dlg.add(tabs, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setBorder(new EmptyBorder(10, 20, 14, 20));
        JLabel paths = new JLabel("<html>MCP: " + escape(local_storage.get_owlcat_mcp_dir().getAbsolutePath())
                + "<br>Skills: " + escape(local_storage.get_owlcat_skills_dir().getAbsolutePath()) + "</html>");
        paths.setFont(new Font("Consolas", Font.PLAIN, 10));
        paths.setForeground(app_theme.muted());
        footer.add(paths, BorderLayout.WEST);
        JButton close = app_theme.outlineButton("Close");
        close.addActionListener(e -> dlg.dispose());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(close);
        footer.add(right, BorderLayout.EAST);
        dlg.add(footer, BorderLayout.SOUTH);

        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
    }

    // ===================== MCP tab =====================

    private static JPanel buildMcpTab(JDialog owner) {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 6, 8, 6));

        DefaultListModel<mcp_server_spec> model = new DefaultListModel<>();
        JList<mcp_server_spec> list = new JList<>(model);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean sel, boolean focus) {
                super.getListCellRendererComponent(l, v, idx, sel, focus);
                if (v instanceof mcp_server_spec) {
                    mcp_server_spec s = (mcp_server_spec) v;
                    String flag = s.enabled ? "[on] " : "[off] ";
                    String tools = s.tools == null || s.tools.isEmpty() ? "no tools cached" : s.tools.size() + " tools";
                    setText(flag + s.name + "   |   " + tools);
                    setToolTipText(s.commandLine());
                }
                setBorder(new EmptyBorder(7, 9, 7, 9));
                return this;
            }
        });
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));

        JTextArea detail = new JTextArea("Select a server to see its command and tools.");
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setFont(new Font("Consolas", Font.PLAIN, 11));
        detail.setBackground(app_theme.glassCardBg());
        detail.setForeground(app_theme.text());
        detail.setBorder(new EmptyBorder(10, 12, 10, 12));
        JScrollPane detailScroll = new JScrollPane(detail);
        detailScroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));
        detailScroll.setPreferredSize(new Dimension(380, 0));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, detailScroll);
        split.setResizeWeight(0.52);
        split.setDividerSize(6);
        split.setBorder(null);
        root.add(split, BorderLayout.CENTER);

        JLabel status = new JLabel(" ");
        status.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        status.setForeground(app_theme.muted());

        Runnable[] refresh = new Runnable[1];
        Runnable showDetail = () -> {
            mcp_server_spec s = list.getSelectedValue();
            if (s == null) {
                detail.setText("Select a server to see its command and tools.");
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append(s.name).append('\n');
            if (s.description != null && !s.description.isEmpty()) sb.append(s.description).append('\n');
            sb.append('\n').append("Command: ").append(s.commandLine()).append('\n');
            sb.append("Folder : ").append(mcp_registry.serverDir(s).getAbsolutePath()).append('\n');
            sb.append("State  : ").append(s.enabled ? "enabled" : "disabled").append('\n');
            if (s.last_connected_ms > 0) sb.append("Last connected: ").append(new java.util.Date(s.last_connected_ms)).append('\n');
            if (s.last_error != null && !s.last_error.isEmpty()) sb.append("Last error: ").append(s.last_error).append('\n');
            sb.append('\n').append("Tools:\n");
            if (s.tools == null || s.tools.isEmpty()) sb.append("  (not fetched yet - press Fetch tools)\n");
            else for (mcp_server_spec.McpTool t : s.tools) sb.append("  - ").append(t.summary()).append('\n');
            detail.setText(sb.toString());
            detail.setCaretPosition(0);
        };

        refresh[0] = () -> {
            mcp_server_spec keep = list.getSelectedValue();
            model.clear();
            for (mcp_server_spec s : mcp_registry.all()) model.addElement(s);
            if (keep != null) {
                for (int i = 0; i < model.size(); i++) if (model.get(i).id.equals(keep.id)) list.setSelectedIndex(i);
            }
            if (list.getSelectedIndex() < 0 && model.size() > 0) list.setSelectedIndex(0);
            status.setText(mcp_registry.summaryLine());
            showDetail.run();
        };

        list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showDetail.run(); });

        // One install entry point. JSON import lives inside the install form.
        JButton install = app_theme.primaryButton("Install server");
        install.addActionListener(e -> showInstallServerDialog(owner, refresh[0]));

        JButton fetch = app_theme.outlineButton("Fetch tools");
        fetch.addActionListener(e -> {
            mcp_server_spec s = list.getSelectedValue();
            if (s == null) return;
            fetch.setEnabled(false);
            status.setText("Connecting to " + s.name + "...");
            new Thread(() -> {
                String report;
                try {
                    mcp_client.listTools(s);
                    mcp_registry.update(s);
                    report = s.name + ": " + s.tools.size() + " tool(s)";
                } catch (Exception ex) {
                    mcp_registry.update(s);
                    report = "Failed: " + ex.getMessage();
                }
                final String r = report;
                SwingUtilities.invokeLater(() -> {
                    fetch.setEnabled(true);
                    refresh[0].run();
                    status.setText(r);
                    main_frame.appendToLog("MCP " + r, r.startsWith("Failed") ? "warning" : "result");
                });
            }, "mcp-probe").start();
        });

        JButton toggle = app_theme.outlineButton("Enable / Disable");
        toggle.addActionListener(e -> {
            mcp_server_spec s = list.getSelectedValue();
            if (s == null) return;
            mcp_registry.setEnabled(s, !s.enabled);
            refresh[0].run();
        });

        JButton remove = app_theme.dangerButton("Remove");
        remove.addActionListener(e -> {
            mcp_server_spec s = list.getSelectedValue();
            if (s == null) return;
            int ok = JOptionPane.showConfirmDialog(owner,
                    "Remove the server \"" + s.name + "\"?\nIts folder " + mcp_registry.serverDir(s).getName()
                            + " inside mcp/ is deleted. Nothing outside OwlCat is touched.",
                    "Remove MCP server", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok == JOptionPane.YES_OPTION) {
                mcp_registry.delete(s);
                refresh[0].run();
            }
        });

        JButton edit = app_theme.outlineButton("Edit");
        edit.addActionListener(e -> showEditServerDialog(owner, list.getSelectedValue(), refresh[0]));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(install);
        actions.add(edit);
        actions.add(fetch);
        actions.add(toggle);
        actions.add(remove);

        JPanel bottom = new JPanel(new BorderLayout(0, 6));
        bottom.setOpaque(false);
        bottom.add(actions, BorderLayout.NORTH);
        bottom.add(status, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);

        refresh[0].run();
        mcp_registry.addListener(refresh[0]);
        owner.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { mcp_registry.removeListener(refresh[0]); }
        });
        return root;
    }

    private static void showInstallServerDialog(JDialog owner, Runnable onDone) {
        JTextField nameF = new JTextField();
        JTextField commandF = new JTextField("npx");
        JTextField argsF = new JTextField();
        JTextArea envF = new JTextArea(3, 30);
        envF.setFont(new Font("Consolas", Font.PLAIN, 11));
        envF.setToolTipText("One KEY=value per line");
        JComboBox<String> preset = new JComboBox<>();
        preset.addItem("Custom command");
        for (String[] s : mcp_registry.suggestions()) preset.addItem(s[0] + " - " + s[1]);
        List<String[]> presets = mcp_registry.suggestions();
        preset.addActionListener(e -> {
            int idx = preset.getSelectedIndex();
            if (idx <= 0) return;
            String[] s = presets.get(idx - 1);
            nameF.setText(s[0]);
            commandF.setText(s[1]);
            argsF.setText(s[2]);
        });

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.weightx = 0; form.add(new JLabel("Preset"), g);
        g.gridx = 1; g.weightx = 1; form.add(preset, g);
        g.gridx = 0; g.gridy = 1; g.weightx = 0; form.add(new JLabel("Name"), g);
        g.gridx = 1; g.weightx = 1; form.add(nameF, g);
        g.gridx = 0; g.gridy = 2; g.weightx = 0; form.add(new JLabel("Command"), g);
        g.gridx = 1; g.weightx = 1; form.add(commandF, g);
        g.gridx = 0; g.gridy = 3; g.weightx = 0; form.add(new JLabel("Arguments"), g);
        g.gridx = 1; g.weightx = 1; form.add(argsF, g);
        g.gridx = 0; g.gridy = 4; g.weightx = 0; g.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("Environment"), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.BOTH; form.add(new JScrollPane(envF), g);
        g.gridx = 0; g.gridy = 5; g.gridwidth = 2; g.fill = GridBagConstraints.HORIZONTAL;
        JLabel hint = new JLabel("<html>Server processes start inside <b>ApkBox_Environment/OwlCat/mcp/&lt;name&gt;</b>. "
                + "Use \"Import from JSON\" for a ready-made definition file.</html>");
        hint.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        hint.setForeground(app_theme.muted());
        form.add(hint, g);

        JButton importJson = new JButton("Import from JSON...");
        importJson.addActionListener(e -> {
            JFileChooser fc = local_storage.chooser("", JFileChooser.FILES_ONLY, "Install MCP server from JSON");
            if (fc.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return;
            try {
                String json = Files.readString(fc.getSelectedFile().toPath(), StandardCharsets.UTF_8);
                String res = mcp_registry.installFromJson(json, stripExt(fc.getSelectedFile().getName()));
                main_frame.appendToLog("MCP: " + res, res.toLowerCase().contains("install") ? "result" : "warning");
                onDone.run();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(owner, "Could not read file: " + ex.getMessage(), "MCP", JOptionPane.ERROR_MESSAGE);
            }
        });

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.add(form, BorderLayout.CENTER);
        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        south.add(importJson);
        content.add(south, BorderLayout.SOUTH);

        int res = JOptionPane.showConfirmDialog(owner, content, "Install MCP server", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        mcp_server_spec spec = new mcp_server_spec();
        spec.name = nameF.getText().trim();
        spec.command = commandF.getText().trim();
        spec.args = splitArgs(argsF.getText());
        spec.env = parseEnv(envF.getText());
        if (spec.command.isEmpty()) {
            JOptionPane.showMessageDialog(owner, "A command is required (for example npx).", "MCP", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (spec.name.isEmpty()) spec.name = new File(spec.command).getName();
        mcp_server_spec added = mcp_registry.add(spec);
        if (added == null) {
            JOptionPane.showMessageDialog(owner, "Could not install - the name already exists.", "MCP", JOptionPane.WARNING_MESSAGE);
            return;
        }
        onDone.run();
        main_frame.appendToLog("MCP installed: " + added.name + " -> " + added.commandLine(), "result");
    }

    private static void showEditServerDialog(JDialog owner, mcp_server_spec spec, Runnable onDone) {
        if (spec == null) return;
        JTextField nameF = new JTextField(spec.name);
        JTextField commandF = new JTextField(spec.command);
        JTextField argsF = new JTextField(String.join(" ", spec.args));
        JTextArea envF = new JTextArea(3, 30);
        envF.setFont(new Font("Consolas", Font.PLAIN, 11));
        StringBuilder env = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : spec.env.entrySet()) env.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        envF.setText(env.toString());

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.weightx = 0; form.add(new JLabel("Name"), g);
        g.gridx = 1; g.weightx = 1; form.add(nameF, g);
        g.gridx = 0; g.gridy = 1; g.weightx = 0; form.add(new JLabel("Command"), g);
        g.gridx = 1; g.weightx = 1; form.add(commandF, g);
        g.gridx = 0; g.gridy = 2; g.weightx = 0; form.add(new JLabel("Arguments"), g);
        g.gridx = 1; g.weightx = 1; form.add(argsF, g);
        g.gridx = 0; g.gridy = 3; g.weightx = 0; g.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel("Environment"), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.BOTH; form.add(new JScrollPane(envF), g);

        int res = JOptionPane.showConfirmDialog(owner, form, "Edit " + spec.name, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        spec.name = nameF.getText().trim().isEmpty() ? spec.name : nameF.getText().trim();
        spec.command = commandF.getText().trim();
        spec.args = splitArgs(argsF.getText());
        spec.env = parseEnv(envF.getText());
        spec.normalize();
        mcp_registry.update(spec);
        onDone.run();
        main_frame.appendToLog("MCP updated: " + spec.name, "result");
    }

    // ===================== Skills tab =====================

    private static JPanel buildSkillsTab(JDialog owner) {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 6, 8, 6));

        DefaultListModel<skills_registry.Skill> model = new DefaultListModel<>();
        JList<skills_registry.Skill> list = new JList<>(model);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean sel, boolean focus) {
                super.getListCellRendererComponent(l, v, idx, sel, focus);
                if (v instanceof skills_registry.Skill) {
                    skills_registry.Skill s = (skills_registry.Skill) v;
                    setText((s.enabled ? "[on] " : "[off] ") + s.name + "   |   " + (s.description == null ? "" : s.description));
                    setToolTipText(s.file == null ? "" : s.file.getAbsolutePath());
                }
                setBorder(new EmptyBorder(7, 9, 7, 9));
                return this;
            }
        });
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));

        JTextArea preview = new JTextArea("Select a skill to preview it.");
        preview.setEditable(false);
        preview.setLineWrap(true);
        preview.setWrapStyleWord(true);
        preview.setFont(new Font("Consolas", Font.PLAIN, 11));
        preview.setBackground(app_theme.glassCardBg());
        preview.setForeground(app_theme.text());
        preview.setBorder(new EmptyBorder(10, 12, 10, 12));
        JScrollPane previewScroll = new JScrollPane(preview);
        previewScroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));
        previewScroll.setPreferredSize(new Dimension(420, 0));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, previewScroll);
        split.setResizeWeight(0.46);
        split.setDividerSize(6);
        split.setBorder(null);
        root.add(split, BorderLayout.CENTER);

        JLabel status = new JLabel(" ");
        status.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        status.setForeground(app_theme.muted());

        Runnable[] refresh = new Runnable[1];
        Runnable showPreview = () -> {
            skills_registry.Skill s = list.getSelectedValue();
            if (s == null) { preview.setText("Select a skill to preview it."); return; }
            String body = skills_registry.readBody(s.name);
            StringBuilder sb = new StringBuilder();
            sb.append(s.name).append('\n');
            if (s.file != null) sb.append(s.file.getAbsolutePath()).append('\n');
            sb.append('\n');
            sb.append(body == null || body.isEmpty() ? "(no content)" : body);
            preview.setText(sb.toString());
            preview.setCaretPosition(0);
        };
        refresh[0] = () -> {
            skills_registry.Skill keep = list.getSelectedValue();
            model.clear();
            for (skills_registry.Skill s : skills_registry.all()) model.addElement(s);
            if (keep != null) {
                for (int i = 0; i < model.size(); i++) if (model.get(i).name.equalsIgnoreCase(keep.name)) list.setSelectedIndex(i);
            }
            if (list.getSelectedIndex() < 0 && model.size() > 0) list.setSelectedIndex(0);
            status.setText(skills_registry.summaryLine());
            showPreview.run();
        };
        list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showPreview.run(); });

        JButton add = app_theme.primaryButton("Add skill");
        add.addActionListener(e -> showAddSkillDialog(owner, refresh[0]));

        JButton toggle = app_theme.outlineButton("Enable / Disable");
        toggle.addActionListener(e -> {
            skills_registry.Skill s = list.getSelectedValue();
            if (s == null) return;
            skills_registry.setEnabled(s, !s.enabled);
            refresh[0].run();
        });

        JButton remove = app_theme.dangerButton("Remove");
        remove.addActionListener(e -> {
            skills_registry.Skill s = list.getSelectedValue();
            if (s == null) return;
            int ok = JOptionPane.showConfirmDialog(owner, "Remove the skill \"" + s.name + "\"?", "Remove skill",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok == JOptionPane.YES_OPTION) {
                skills_registry.delete(s);
                refresh[0].run();
            }
        });

        JButton reload = app_theme.outlineButton("Rescan folder");
        reload.addActionListener(e -> {
            skills_registry.load();
            refresh[0].run();
            main_frame.appendToLog("Skills rescanned: " + skills_registry.summaryLine(), "debug");
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(add);
        actions.add(toggle);
        actions.add(remove);
        actions.add(reload);

        JPanel bottom = new JPanel(new BorderLayout(0, 6));
        bottom.setOpaque(false);
        bottom.add(actions, BorderLayout.NORTH);
        bottom.add(status, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);

        refresh[0].run();
        skills_registry.addListener(refresh[0]);
        owner.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { skills_registry.removeListener(refresh[0]); }
        });
        return root;
    }

    private static void showAddSkillDialog(JDialog owner, Runnable onDone) {
        JTextField nameF = new JTextField();
        JTextField descF = new JTextField();
        JTextArea bodyF = new JTextArea(12, 60);
        bodyF.setFont(new Font("Consolas", Font.PLAIN, 11));
        bodyF.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Write the skill instructions here...");

        JPanel form = new JPanel(new BorderLayout(0, 8));
        JPanel fields = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.weightx = 0; fields.add(new JLabel("Name"), g);
        g.gridx = 1; g.weightx = 1; fields.add(nameF, g);
        g.gridx = 0; g.gridy = 1; g.weightx = 0; fields.add(new JLabel("Description"), g);
        g.gridx = 1; g.weightx = 1; fields.add(descF, g);
        form.add(fields, BorderLayout.NORTH);
        form.add(new JScrollPane(bodyF), BorderLayout.CENTER);

        JButton fromFile = new JButton("Load from .md file...");
        fromFile.addActionListener(e -> {
            JFileChooser fc = local_storage.chooser("", JFileChooser.FILES_ONLY, "Install skill from markdown");
            if (fc.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return;
            File f = fc.getSelectedFile();
            try {
                String text = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                bodyF.setText(text);
                if (nameF.getText().trim().isEmpty()) nameF.setText(stripExt(f.getName()));
                if (descF.getText().trim().isEmpty()) descF.setText(f.getName());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(owner, "Could not read file: " + ex.getMessage(), "Skills", JOptionPane.ERROR_MESSAGE);
            }
        });
        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        south.add(fromFile);
        form.add(south, BorderLayout.SOUTH);

        int res = JOptionPane.showConfirmDialog(owner, form, "Add skill", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;

        String name = nameF.getText().trim();
        String desc = descF.getText().trim();
        String body = bodyF.getText();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(owner, "A skill name is required.", "Skills", JOptionPane.WARNING_MESSAGE);
            return;
        }
        StringBuilder md = new StringBuilder();
        if (!body.startsWith("---")) {
            md.append("---\n").append("name: ").append(name).append('\n');
            if (!desc.isEmpty()) md.append("description: ").append(desc).append('\n');
            md.append("---\n\n");
        }
        md.append(body);
        String result = skills_registry.installText(md.toString(), name);
        main_frame.appendToLog("Skills: " + result, result.startsWith("Installed") ? "result" : "warning");
        if (!result.startsWith("Installed")) {
            JOptionPane.showMessageDialog(owner, result, "Skills", JOptionPane.WARNING_MESSAGE);
            return;
        }
        skills_registry.Skill created = skills_registry.byName(name);
        if (created != null) skills_registry.setEnabled(created, true);
        onDone.run();
    }

    // ===================== helpers =====================

    private static List<String> splitArgs(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        for (String part : text.trim().split("\\s+")) if (!part.isEmpty()) out.add(part);
        return out;
    }

    private static java.util.Map<String, String> parseEnv(String text) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            if (!k.isEmpty()) out.put(k, v);
        }
        return out;
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
