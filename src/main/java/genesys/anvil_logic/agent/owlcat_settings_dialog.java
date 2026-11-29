package genesys.anvil_logic.agent;

import genesys.memory.local_storage;
import spawner.app_theme;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.util.List;

/**
 * "Memory, permissions and workspaces" settings dialog.
 *
 * <p>Owns everything about *where* OwlCat works: the workspace list, the project
 * memory file, and which paths the agent may touch without asking. API keys and
 * MCP/skills live in their own dialogs so no action appears twice.</p>
 */
public final class owlcat_settings_dialog {

    private owlcat_settings_dialog() { throw new AssertionError("no instances"); }

    public static void show(Component parent) {
        owlcat_logger.info("settings: opening memory, permissions and workspaces dialog");
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = new JDialog(owner, "OwlCat Memory, Permissions and Workspaces", Dialog.ModalityType.MODELESS);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setSize(860, 640);
        dlg.setMinimumSize(new Dimension(720, 500));
        dlg.setLayout(new BorderLayout());

        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.setBorder(new EmptyBorder(16, 20, 12, 20));
        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.setOpaque(false);
        JLabel title = new JLabel("Memory, permissions and workspaces");
        title.setFont(new Font("Segoe UI", Font.BOLD, 17));
        title.setForeground(app_theme.text());
        JLabel sub = new JLabel("Workspaces OwlCat remembers, the memory file it reads, and what it may touch without asking.");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        sub.setForeground(app_theme.muted());
        titles.add(title);
        titles.add(Box.createVerticalStrut(3));
        titles.add(sub);
        header.add(titles, BorderLayout.CENTER);
        dlg.add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setBorder(new EmptyBorder(0, 14, 0, 14));
        tabs.addTab("Workspaces", buildWorkspacesTab(dlg));
        tabs.addTab("Memory", buildMemoryTab(dlg));
        tabs.addTab("Permissions", buildPermissionsTab(dlg));
        dlg.add(tabs, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        footer.setBorder(new EmptyBorder(0, 14, 6, 14));
        JButton close = app_theme.outlineButton("Close");
        close.addActionListener(e -> dlg.dispose());
        footer.add(close);
        dlg.add(footer, BorderLayout.SOUTH);

        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
    }

    // ===================== workspaces =====================

    private static JPanel buildWorkspacesTab(JDialog owner) {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 6, 8, 6));

        DefaultListModel<File> model = new DefaultListModel<>();
        JList<File> list = new JList<>(model);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean sel, boolean focus) {
                super.getListCellRendererComponent(l, v, idx, sel, focus);
                if (v instanceof File) {
                    File f = (File) v;
                    boolean active = owlcat_interface.isActiveWorkspace(f);
                    setText((active ? "* " : "  ") + f.getName() + "   -   " + f.getAbsolutePath());
                }
                setBorder(new EmptyBorder(7, 9, 7, 9));
                return this;
            }
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));
        root.add(scroll, BorderLayout.CENTER);

        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            model.clear();
            for (File f : owlcat_interface.getWorkspaces()) model.addElement(f);
        };

        JButton add = app_theme.primaryButton("Add workspace");
        add.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle("Add OwlCat workspace folder");
            if (fc.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return;
            owlcat_interface.addWorkspaceFolder(fc.getSelectedFile());
            refresh[0].run();
        });

        JButton open = app_theme.outlineButton("Open");
        open.addActionListener(e -> {
            File f = list.getSelectedValue();
            if (f == null) return;
            owlcat_interface.activateWorkspace(f);
            refresh[0].run();
        });

        JButton remove = app_theme.dangerButton("Remove from list");
        remove.addActionListener(e -> {
            File f = list.getSelectedValue();
            if (f == null) return;
            int ok = JOptionPane.showConfirmDialog(owner,
                    "Remove " + f.getAbsolutePath() + " from the workspace list?\nThe folder and its files are not deleted.",
                    "Remove workspace", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            owlcat_interface.removeWorkspaceFolder(f);
            refresh[0].run();
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(add);
        actions.add(open);
        actions.add(remove);
        root.add(actions, BorderLayout.SOUTH);

        JLabel hint = new JLabel("* marks the active workspace. The last opened workspace is restored on the next launch.");
        hint.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        hint.setForeground(app_theme.muted());
        root.add(hint, BorderLayout.NORTH);

        refresh[0].run();
        return root;
    }

    // ===================== memory =====================

    private static JPanel buildMemoryTab(JDialog owner) {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 6, 8, 6));

        File project = owlcat_interface.getCurrentProjectRoot();
        JLabel path = new JLabel(project == null ? "No active workspace." : "Workspace: " + project.getAbsolutePath());
        path.setFont(new Font("Consolas", Font.PLAIN, 11));
        path.setForeground(app_theme.muted());
        root.add(path, BorderLayout.NORTH);

        JTextArea area = new JTextArea();
        area.setFont(new Font("Consolas", Font.PLAIN, 12));
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));
        root.add(scroll, BorderLayout.CENTER);

        owlcat_memory_manager mm = project == null ? null : new owlcat_memory_manager(project);
        if (mm != null) {
            area.setText(mm.readPersistent());
            area.setCaretPosition(0);
        } else {
            area.setText("Select a workspace to view its memory file.");
            area.setEnabled(false);
        }

        JButton save = app_theme.primaryButton("Save memory");
        save.addActionListener(e -> {
            owlcat_memory_manager m = owlcat_interface.getCurrentProjectRoot() == null ? null
                    : new owlcat_memory_manager(owlcat_interface.getCurrentProjectRoot());
            if (m == null) return;
            boolean ok = m.writePersistent(area.getText());
            main_frame.appendToLog(ok ? "Memory saved to " + m.memoryFile().getAbsolutePath()
                    : "Could not save memory", ok ? "result" : "error");
        });

        JButton choose = app_theme.outlineButton("Use another .md file");
        choose.addActionListener(e -> {
            owlcat_dialogs.showMemoryFilePicker(owner);
            if (owlcat_interface.getCurrentProjectRoot() != null) {
                owlcat_memory_manager m = new owlcat_memory_manager(owlcat_interface.getCurrentProjectRoot());
                area.setText(m.readPersistent());
            }
        });

        JButton reset = app_theme.outlineButton("Forget custom file");
        reset.addActionListener(e -> {
            if (owlcat_interface.getCurrentProjectRoot() == null) return;
            owlcat_memory_manager.clearSavedMemoryFile(owlcat_interface.getCurrentProjectRoot());
            owlcat_memory_manager m = new owlcat_memory_manager(owlcat_interface.getCurrentProjectRoot());
            area.setText(m.readPersistent());
            main_frame.appendToLog("Memory file reset to the workspace default", "info");
        });

        JButton openFolder = app_theme.outlineButton("Open memory folder");
        openFolder.addActionListener(e -> {
            File target = mm == null ? local_storage.get_owlcat_dir() : mm.memoryFile().getParentFile();
            try {
                Desktop.getDesktop().open(target);
            } catch (Exception ex) {
                main_frame.appendToLog("Could not open " + target + " - " + ex.getMessage(), "warning");
            }
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(save);
        actions.add(choose);
        actions.add(reset);
        actions.add(openFolder);
        root.add(actions, BorderLayout.SOUTH);
        return root;
    }

    // ===================== permissions =====================

    private static JPanel buildPermissionsTab(JDialog owner) {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 6, 8, 6));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        JCheckBox ask = new JCheckBox("Ask before touching anything outside the workspace");
        ask.setSelected(owlcat_permissions.askEnabled());
        ask.setOpaque(false);
        ask.setForeground(app_theme.text());
        ask.addActionListener(e -> {
            owlcat_permissions.setAskEnabled(ask.isSelected());
            main_frame.appendToLog("Outside-project prompt " + (ask.isSelected() ? "enabled" : "disabled"),
                    ask.isSelected() ? "info" : "warning");
        });
        JLabel explain = new JLabel("<html>When the prompt is on, the agent asks before reading or writing outside the workspace. "
                + "Paths you allowed with \"allow always\" are listed below and skip the prompt.</html>");
        explain.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        explain.setForeground(app_theme.muted());
        explain.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(ask);
        top.add(Box.createVerticalStrut(4));
        top.add(explain);
        root.add(top, BorderLayout.NORTH);

        DefaultListModel<String> model = new DefaultListModel<>();
        JList<String> list = new JList<>(model);
        list.setFont(new Font("Consolas", Font.PLAIN, 11));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createLineBorder(app_theme.innerBorder(), 1, true));
        root.add(scroll, BorderLayout.CENTER);

        Runnable refresh = () -> {
            model.clear();
            List<String> paths = owlcat_permissions.allowedPaths();
            if (paths.isEmpty()) model.addElement("(no paths allowed yet)");
            else for (String p : paths) model.addElement(p);
        };
        refresh.run();

        JButton revoke = app_theme.outlineButton("Revoke selected");
        revoke.addActionListener(e -> {
            String p = list.getSelectedValue();
            if (p == null || p.startsWith("(")) return;
            owlcat_permissions.revoke(p);
            refresh.run();
            main_frame.appendToLog("Permission revoked for " + p, "warning");
        });

        JButton clear = app_theme.dangerButton("Clear all");
        clear.addActionListener(e -> {
            int ok = JOptionPane.showConfirmDialog(owner, "Remove every allow-always path?", "Permissions",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            owlcat_permissions.clear();
            refresh.run();
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(revoke);
        actions.add(clear);
        root.add(actions, BorderLayout.SOUTH);
        return root;
    }
}
