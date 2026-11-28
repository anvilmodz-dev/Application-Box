package genesys.anvil_logic.modules.avd_emulator_workshop.avd_integrity_bypass;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.adb_shell_util;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.avd_integrity_config;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.emulator_controller;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static spawner.main_frame.appendToLog;

public class avd_config_explorer {

    // IntelliJ IDEA New UI Theme Palette
    private static final Color BG_MAIN = new Color(43, 45, 48);       // #2B2D30 - Main window background
    private static final Color BG_PANELS = new Color(30, 31, 34);     // #1E1F22 - Tree and Editor background
    private static final Color TEXT_MAIN = new Color(169, 183, 198);  // #A9B7C6 - Standard text
    private static final Color TEXT_DIM = new Color(119, 122, 129);   // #777A81 - Secondary text
    private static final Color BORDER = new Color(76, 80, 82);        // #4C5052 - Splitters and borders
    private static final Color ACCENT = new Color(53, 116, 240);      // #3574F0 - IntelliJ Blue Accent
    private static final Color DIR_COLOR = new Color(108, 149, 235);  // Folder blue tint

    private static final String PLACEHOLDER = "Loading...";

    private static final String[][] JUMPS = {
            {"Home", "/"},
            {"Tmp", "/data/local/tmp"},
            {"ADB Root", "/data/adb"},
            {"Modules", "/data/adb/modules"},
            {"service.d", "/data/adb/service.d"},
            {"post-fs-data", "/data/adb/post-fs-data.d"},
            {"TrickyStore", "/data/adb/tricky_store"},
            {"Magisk", "/debug_ramdisk/.magisk"}
    };

    private static final class Entry {
        final String name;
        final String fullPath;
        final boolean isDir;
        final String perms;
        final long size;

        Entry(String name, String fullPath, boolean isDir, String perms, long size) {
            this.name = name;
            this.fullPath = fullPath;
            this.isDir = isDir;
            this.perms = perms;
            this.size = size;
        }

        Color displayColor() {
            if (isDir) return DIR_COLOR;
            if (perms.contains("x")) return new Color(98, 181, 67); // Executable green
            return TEXT_MAIN;
        }
    }

    // Custom TreeNode to handle persistent lazy loading
    private static class LazyNode extends DefaultMutableTreeNode {
        boolean isLoaded = false;
        boolean isLoading = false;

        public LazyNode(Object userObject) {
            super(userObject);
        }
    }

    public static void show(emulator_controller controller, avd_integrity_config cfg, adb_shell_util adb) {
        String serial = controller == null ? null : controller.deviceSerial();
        if (serial == null) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance, "No AVD online.\nLaunch the rooted emulator first.", "No device", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JDialog dlg = new JDialog(main_frame.mainFrameInstance, "Explorer [AVD: " + serial + "]", false);
        dlg.setSize(1280, 800);
        dlg.setLocationRelativeTo(main_frame.mainFrameInstance);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setLayout(new BorderLayout());
        dlg.getContentPane().setBackground(BG_MAIN);

        // --- Top Navigation Bar (IntelliJ Toolbar Style) ---
        JPanel topWrap = new JPanel(new BorderLayout(8, 8));
        topWrap.setBackground(BG_MAIN);
        topWrap.setBorder(new EmptyBorder(10, 12, 10, 12));

        JPanel pathRow = new JPanel(new BorderLayout(8, 0));
        pathRow.setOpaque(false);

        JTextField pathField = new JTextField("/data/adb");
        pathField.setFont(new Font("JetBrains Mono", Font.PLAIN, 13));
        pathField.setBackground(BG_PANELS);
        pathField.setForeground(TEXT_MAIN);
        pathField.setCaretColor(TEXT_MAIN);
        pathField.putClientProperty(FlatClientProperties.STYLE, "arc: 6; padding: 4,8,4,8; borderWidth: 1; borderColor: #4C5052; focusColor: #3574F0;");
        pathRow.add(pathField, BorderLayout.CENTER);

        JButton goBtn = createButton("Navigate", true);
        pathRow.add(goBtn, BorderLayout.EAST);
        topWrap.add(pathRow, BorderLayout.NORTH);

        JPanel quick = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        quick.setOpaque(false);
        for (String[] j : JUMPS) {
            JButton b = createGhostButton(j[0]);
            b.setToolTipText(j[1]);
            quick.add(b);
        }
        topWrap.add(quick, BorderLayout.SOUTH);
        dlg.add(topWrap, BorderLayout.NORTH);

        // --- Main Workspace ---
        LazyNode rootNode = new LazyNode(new Entry("/", "/", true, "drwxr-xr-x", 0));
        rootNode.add(new DefaultMutableTreeNode(PLACEHOLDER));
        DefaultTreeModel treeModel = new DefaultTreeModel(rootNode);

        JTree tree = new JTree(treeModel);
        setupIntelliJTree(tree);

        JScrollPane treeScroll = new JScrollPane(tree);
        treeScroll.setBorder(BorderFactory.createMatteBorder(1, 1, 1, 1, BORDER));
        treeScroll.putClientProperty(FlatClientProperties.STYLE, "background: #1E1F22;");
        treeScroll.setPreferredSize(new Dimension(350, 600));

        JPanel editCard = new JPanel(new BorderLayout(0, 0));
        editCard.setBackground(BG_PANELS);
        editCard.setBorder(BorderFactory.createMatteBorder(1, 1, 1, 1, BORDER));

        JPanel fileHeaderPanel = new JPanel(new BorderLayout());
        fileHeaderPanel.setBackground(BG_MAIN);
        fileHeaderPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                new EmptyBorder(6, 12, 6, 12)
        ));

        JLabel fileHeader = new JLabel("No file selected");
        fileHeader.setFont(new Font("Segoe UI", Font.BOLD, 12));
        fileHeader.setForeground(TEXT_MAIN);
        fileHeaderPanel.add(fileHeader, BorderLayout.CENTER);
        editCard.add(fileHeaderPanel, BorderLayout.NORTH);

        JTextArea editor = new JTextArea();
        editor.setFont(new Font("JetBrains Mono", Font.PLAIN, 13));
        editor.setBackground(BG_PANELS);
        editor.setForeground(TEXT_MAIN);
        editor.setCaretColor(TEXT_MAIN);
        editor.setLineWrap(false);
        editor.setMargin(new Insets(8, 12, 8, 12));

        JScrollPane editorScroll = new JScrollPane(editor);
        editorScroll.setBorder(BorderFactory.createEmptyBorder());
        editCard.add(editorScroll, BorderLayout.CENTER);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeScroll, editCard);
        mainSplit.setResizeWeight(0.25);
        mainSplit.setDividerSize(5);
        mainSplit.setBorder(new EmptyBorder(0, 12, 0, 12));
        mainSplit.setBackground(BG_MAIN);
        mainSplit.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI() {
            public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
                return new javax.swing.plaf.basic.BasicSplitPaneDivider(this) {
                    public void paint(Graphics g) {
                        g.setColor(BG_MAIN);
                        g.fillRect(0, 0, getSize().width, getSize().height);
                        super.paint(g);
                    }
                };
            }
        });
        dlg.add(mainSplit, BorderLayout.CENTER);

        // --- Bottom Status & Actions ---
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.setBackground(BG_MAIN);
        bottom.setBorder(new EmptyBorder(10, 12, 10, 12));

        JLabel status = new JLabel("Ready");
        status.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        status.setForeground(TEXT_DIM);
        bottom.add(status, BorderLayout.WEST);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btns.setOpaque(false);

        JButton refreshBtn = createGhostButton("Refresh Dir");
        JButton deleteBtn = createGhostButton("Delete");
        JButton uploadBtn = createGhostButton("Upload");
        JButton saveBtn = createButton("Save File", true);

        btns.add(refreshBtn);
        btns.add(deleteBtn);
        btns.add(uploadBtn);
        btns.add(Box.createHorizontalStrut(10));
        btns.add(saveBtn);

        bottom.add(btns, BorderLayout.EAST);
        dlg.add(bottom, BorderLayout.SOUTH);

        // --- Core State ---
        final String[] currentDir = {"/data/adb"};
        final String[] currentFile = {null};
        final long[] readSeq = {0};

        // --- Core Fetching Logic (Lightning Fast parsing) ---
        java.util.function.Consumer<LazyNode> loadDirectoryContents = (LazyNode node) -> {
            if (node.isLoading) return;
            node.isLoading = true;
            Entry dirEntry = (Entry) node.getUserObject();
            String dir = dirEntry.fullPath;

            // Set animation state
            SwingUtilities.invokeLater(() -> {
                node.removeAllChildren();
                node.add(new DefaultMutableTreeNode("Loading " + dirEntry.name + "... \u231B")); // Hourglass symbol
                treeModel.reload(node);
                status.setText("Fetching " + dir + "...");
            });

            new Thread(() -> {
                List<Entry> entries = fetchFast(serial, adb, dir);

                SwingUtilities.invokeLater(() -> {
                    node.removeAllChildren();
                    if (entries == null || entries.isEmpty()) {
                        node.add(new DefaultMutableTreeNode("Empty or Access Denied"));
                    } else {
                        for (Entry en : entries) {
                            LazyNode child = new LazyNode(en);
                            if (en.isDir) child.add(new DefaultMutableTreeNode(PLACEHOLDER)); // Lazy trigger
                            node.add(child);
                        }
                    }
                    node.isLoaded = true;
                    node.isLoading = false;
                    treeModel.reload(node);
                    status.setText("Loaded " + (entries != null ? entries.size() : 0) + " items in " + dir);
                });
            }, "avd-fast-ls").start();
        };

        // --- Listeners ---
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override public void treeWillExpand(TreeExpansionEvent e) {
                if (e.getPath().getLastPathComponent() instanceof LazyNode node) {
                    if (!node.isLoaded) {
                        loadDirectoryContents.accept(node);
                    }
                }
            }
            @Override public void treeWillCollapse(TreeExpansionEvent e) {}
        });

        // Single click loads files instantly like IntelliJ
        tree.addTreeSelectionListener((TreeSelectionEvent e) -> {
            TreePath p = e.getPath();
            if (p == null) return;
            if (!(p.getLastPathComponent() instanceof LazyNode node)) return;
            if (!(node.getUserObject() instanceof Entry en)) return;

            if (en.isDir) {
                currentDir[0] = en.fullPath;
                pathField.setText(en.fullPath);
                // Ensure it loads if not loaded
                if (!node.isLoaded) loadDirectoryContents.accept(node);
            } else {
                currentDir[0] = parentOf(en.fullPath);
                pathField.setText(currentDir[0]);
                loadFileIntoEditor(serial, adb, status, fileHeader, editor, currentFile, readSeq, en);
            }
        });

        // Navigation logic
        java.util.function.Consumer<String> navigateTo = (String dest) -> {
            String clean = sanitizePath(dest);
            currentDir[0] = clean;
            pathField.setText(clean);

            new Thread(() -> {
                String[] segs = clean.equals("/") ? new String[0] : clean.substring(1).split("/");
                final LazyNode[] cur = {rootNode};

                for (String seg : segs) {
                    if (seg.isEmpty()) continue;
                    try {
                        SwingUtilities.invokeAndWait(() -> {
                            if (!cur[0].isLoaded) {
                                loadDirectoryContents.accept(cur[0]);
                            }
                        });

                        // Wait for async load to finish
                        long deadline = System.currentTimeMillis() + 5000;
                        while (cur[0].isLoading && System.currentTimeMillis() < deadline) {
                            Thread.sleep(50);
                        }

                        SwingUtilities.invokeAndWait(() -> {
                            LazyNode found = null;
                            for (int i = 0; i < cur[0].getChildCount(); i++) {
                                TreeNode ch = cur[0].getChildAt(i);
                                if (ch instanceof LazyNode ln && ln.getUserObject() instanceof Entry ce && ce.name.equals(seg)) {
                                    found = ln;
                                    break;
                                }
                            }
                            if (found == null) {
                                // Force inject node if adb shell couldn't find it but user typed it
                                String base = ((Entry) cur[0].getUserObject()).fullPath;
                                String fp = base.equals("/") ? "/" + seg : base + "/" + seg;
                                found = new LazyNode(new Entry(seg, fp, true, "drwxr-xr-x", 0));
                                found.add(new DefaultMutableTreeNode(PLACEHOLDER));
                                cur[0].add(found);
                                treeModel.reload(cur[0]);
                            }
                            cur[0] = found;
                            tree.expandPath(new TreePath(cur[0].getPath()));
                        });
                    } catch (Exception ex) { break; }
                }
                SwingUtilities.invokeLater(() -> {
                    TreePath tp = new TreePath(cur[0].getPath());
                    tree.setSelectionPath(tp);
                    tree.scrollPathToVisible(tp);
                });
            }, "avd-nav").start();
        };

        for (Component c : quick.getComponents()) {
            if (c instanceof JButton b) b.addActionListener(e -> navigateTo.accept(b.getToolTipText()));
        }
        goBtn.addActionListener(e -> navigateTo.accept(pathField.getText().trim()));
        pathField.addActionListener(e -> navigateTo.accept(pathField.getText().trim()));

        // --- Actions ---
        refreshBtn.addActionListener(e -> {
            LazyNode node = selectedDirNode(tree, rootNode);
            node.isLoaded = false;
            loadDirectoryContents.accept(node);
        });

        saveBtn.addActionListener(e -> {
            String target = currentFile[0];
            if (target == null) {
                String name = JOptionPane.showInputDialog(dlg, "Create new file as:", "new_script.sh");
                if (name == null || name.trim().isEmpty()) return;
                target = currentDir[0].equals("/") ? "/" + name.trim() : currentDir[0] + "/" + name.trim();
                currentFile[0] = target;
            }
            String content = editor.getText();
            String finalTarget = target;
            status.setText("Saving " + finalTarget + "...");

            try {
                File tmp = File.createTempFile("avd_write_", ".tmp");
                tmp.deleteOnExit();
                Files.writeString(tmp.toPath(), content, StandardCharsets.UTF_8);

                new Thread(() -> {
                    String tmpRemote = "/data/local/tmp/edit_" + System.currentTimeMillis() + ".tmp";
                    adb_shell_util.AdbResult pr = adb.runOn(serial, List.of("push", tmp.getAbsolutePath(), tmpRemote), 30, false);
                    if (!pr.success()) {
                        SwingUtilities.invokeLater(() -> status.setText("Push to device failed: " + pr.output));
                        tmp.delete();
                        return;
                    }

                    String escTmp = escapePath(tmpRemote), escDst = escapePath(finalTarget), escDir = escapePath(parentOf(finalTarget));
                    // One filesystem write per su call: this device flakes EACCES on the
                    // second write inside a single compound su command.
                    adb_shell_util.AdbResult r1 = adb.suOn(serial, "mkdir -p \"" + escDir + "\"", 20, false);
                    adb_shell_util.AdbResult r2 = r1.success() ? adb.suOn(serial, "cat \"" + escTmp + "\" > \"" + escDst + "\"", 30, false) : r1;
                    adb_shell_util.AdbResult r3 = r2.success() ? adb.suOn(serial, "chmod 644 \"" + escDst + "\"", 20, false) : r2;
                    adb_shell_util.AdbResult r = r3.success() ? adb.suOn(serial, "rm \"" + escTmp + "\" && echo ok", 20, false) : r3;
                    tmp.delete();

                    SwingUtilities.invokeLater(() -> {
                        if (r.success() && r.output.contains("ok")) {
                            status.setText("Saved successfully: " + finalTarget);
                            fileHeader.setText(finalTarget + " (Saved)");

                            // Auto refresh parent directory
                            LazyNode pNode = selectedDirNode(tree, rootNode);
                            if (pNode != null) {
                                pNode.isLoaded = false;
                                loadDirectoryContents.accept(pNode);
                            }
                        } else {
                            status.setText("Failed to save: " + r.output);
                        }
                    });
                }, "avd-save").start();

            } catch (IOException ex) {
                status.setText("IO Error: " + ex.getMessage());
            }
        });

        deleteBtn.addActionListener(e -> {
            LazyNode node = selectedNode(tree);
            if (node == null || !(node.getUserObject() instanceof Entry en)) return;
            if (en.fullPath.equals("/")) return;

            if (JOptionPane.showConfirmDialog(dlg, "Delete " + en.fullPath + "?", "Confirm", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;

            final LazyNode target = node;
            new Thread(() -> {
                String cmd = en.isDir ? "rm -rf \"" + escapePath(en.fullPath) + "\"" : "rm -f \"" + escapePath(en.fullPath) + "\"";
                adb_shell_util.AdbResult r = adb.suOn(serial, cmd + " && echo ok", 20, false);
                SwingUtilities.invokeLater(() -> {
                    if (r.success()) {
                        status.setText("Deleted " + en.fullPath);
                        if (target.getParent() instanceof LazyNode p) {
                            p.isLoaded = false;
                            loadDirectoryContents.accept(p);
                        }
                    }
                });
            }, "avd-delete").start();
        });

        // Initial navigation
        navigateTo.accept("/data/adb");
        dlg.setVisible(true);
    }

    // --- Fast Network / Parsing Logic ---
    private static List<Entry> fetchFast(String serial, adb_shell_util adb, String dir) {
        // ls -lA outputs standard block: drwxr-xr-x 2 root root 4096 2026-09-10 12:00 name
        String cmd = "ls -lA \"" + escapePath(dir) + "\"";
        adb_shell_util.AdbResult r = adb.suOn(serial, cmd, 10, false);
        if (!r.success()) r = adb.shellOn(serial, cmd, 10, false);

        if (r.output == null || r.output.contains("Permission denied")) return null;

        List<Entry> out = new ArrayList<>();
        String[] lines = r.output.split("\n");

        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("total ")) continue;

            String[] parts = t.split("\\s+", 8);
            if (parts.length < 8) continue;

            String perms = parts[0];
            boolean isDir = perms.startsWith("d");
            long size = 0;
            try { size = Long.parseLong(parts[4]); } catch (Exception ignored) {}

            String nameRaw = parts[7];
            // Handle symlinks (e.g. "magisk -> /data/adb/magisk")
            if (nameRaw.contains(" -> ")) {
                nameRaw = nameRaw.split(" -> ")[0];
            }
            if (nameRaw.equals(".") || nameRaw.equals("..")) continue;

            String full = dir.equals("/") ? "/" + nameRaw : dir + "/" + nameRaw;
            out.add(new Entry(nameRaw, full, isDir, perms, size));
        }

        out.sort((a, b) -> {
            if (a.isDir && !b.isDir) return -1;
            if (!a.isDir && b.isDir) return 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return out;
    }

    private static void loadFileIntoEditor(String serial, adb_shell_util adb, JLabel status, JLabel fileHeader, JTextArea editor, String[] currentFile, long[] readSeq, Entry en) {
        final long mySeq = ++readSeq[0];

        // Prevent hanging on massive binaries
        if (en.size > 2000000 || !isTextFile(en.name)) {
            fileHeader.setText(en.fullPath + " (Binary or Too Large - " + (en.size / 1024) + " KB)");
            editor.setText("// Binary file preview disabled to prevent memory overflow.\n// Size: " + en.size + " bytes");
            currentFile[0] = null;
            return;
        }

        status.setText("Reading " + en.fullPath + "...");
        fileHeader.setText(en.fullPath + " (Loading...)");

        new Thread(() -> {
            adb_shell_util.AdbResult r = adb.suOn(serial, "cat \"" + escapePath(en.fullPath) + "\"", 15, false);
            final String content = r.success() ? r.output : "// Failed to read file or permission denied.";

            SwingUtilities.invokeLater(() -> {
                if (mySeq != readSeq[0]) return; // Obsolete request
                editor.setText(content);
                editor.setCaretPosition(0);
                currentFile[0] = en.fullPath;
                fileHeader.setText(en.fullPath + " (" + content.length() + " bytes)");
                status.setText("Loaded " + en.name);
            });
        }, "avd-read").start();
    }

    // --- Modern UI Components ---
    private static JButton createButton(String text, boolean primary) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        if (primary) {
            btn.putClientProperty(FlatClientProperties.STYLE, "arc: 6; background: #3574F0; foreground: #FFFFFF; hoverBackground: #4A84F4; focusWidth: 0;");
        }
        return btn;
    }

    private static JButton createGhostButton(String text) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE, "arc: 6; background: #313335; foreground: #A9B7C6; hoverBackground: #4C5052; borderWidth: 1; borderColor: #4C5052; focusWidth: 0;");
        return btn;
    }

    private static void setupIntelliJTree(JTree tree) {
        tree.setShowsRootHandles(true);
        tree.setRootVisible(true);
        tree.setFont(new Font("JetBrains Mono", Font.PLAIN, 13));
        tree.setRowHeight(24);
        tree.setBackground(BG_PANELS);
        tree.putClientProperty("JTree.lineStyle", "none");
        tree.putClientProperty("Tree.paintSelection", true);
        tree.putClientProperty(FlatClientProperties.STYLE, "selectionBackground: #2F65CA; selectionInactiveBackground: #2D2F32; selectionForeground: #FFFFFF;");

        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean leaf, int row, boolean hasFocus) {
                super.getTreeCellRendererComponent(t, v, sel, exp, leaf, row, hasFocus);
                setBorder(new EmptyBorder(0, 4, 0, 4));
                if (v instanceof LazyNode n) {
                    if (n.getUserObject() instanceof Entry e) {
                        setIcon(e.isDir ? UIManager.getIcon("FileView.directoryIcon") : UIManager.getIcon("FileView.fileIcon"));
                        setText(e.isDir && e.name.equals("/") ? "/" : e.name);
                        setForeground(sel ? Color.WHITE : e.displayColor());
                    } else if (n.getUserObject() instanceof String s) {
                        setText(s);
                        setForeground(TEXT_DIM);
                        setIcon(null);
                    }
                } else if (v instanceof DefaultMutableTreeNode m && m.getUserObject() instanceof String s) {
                    setText(s);
                    setForeground(TEXT_DIM);
                    setIcon(null);
                }
                return this;
            }
        });
    }

    // --- Utilities ---
    private static LazyNode selectedNode(JTree tree) {
        TreePath p = tree.getSelectionPath();
        if (p == null) return null;
        return p.getLastPathComponent() instanceof LazyNode ln ? ln : null;
    }

    private static LazyNode selectedDirNode(JTree tree, LazyNode root) {
        LazyNode n = selectedNode(tree);
        if (n == null) return root;
        if (n.getUserObject() instanceof Entry en && !en.isDir && n.getParent() instanceof LazyNode pn) return pn;
        return n;
    }

    private static String parentOf(String p) {
        if (p == null || p.isEmpty() || p.equals("/")) return "/";
        int i = p.lastIndexOf('/');
        return i <= 0 ? "/" : p.substring(0, i);
    }

    private static String sanitizePath(String p) {
        String t = (p == null || p.isEmpty()) ? "/" : (!p.startsWith("/") ? "/" + p : p);
        t = t.replaceAll("//+", "/");
        return t.length() > 1 && t.endsWith("/") ? t.substring(0, t.length() - 1) : t;
    }

    private static boolean isTextFile(String n) {
        String l = n.toLowerCase();
        return l.endsWith(".txt") || l.endsWith(".prop") || l.endsWith(".conf") || l.endsWith(".json")
                || l.endsWith(".xml") || l.endsWith(".sh") || l.endsWith(".rc") || l.endsWith(".ini")
                || !l.contains(".");
    }

    private static String escapePath(String p) {
        return p.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("`", "\\`");
    }
}