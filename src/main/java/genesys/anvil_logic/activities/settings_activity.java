package genesys.anvil_logic.activities;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.dependencies.ensure_my_tools_exist;
import genesys.anvil_logic.agent.owlcat_provider_catalog;
import genesys.anvil_logic.agent.owlcat_provider_config;
import genesys.anvil_logic.agent.owlcat_provider_store;
import genesys.anvil_logic.agent.owlcat_api_connections;
import genesys.memory.local_storage;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.Dialog;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

/**
 * Full-screen settings area shown in place of the panels area when the
 * toolbox SETTINGS button is toggled. Rebuilt fresh on every show so all
 * tables reflect current state. Sections: Appearance, AI and Access Keys, Manage
 * Caches, Tools, Workspace, Links.
 *
 * All custom painting resolves colors from spawner.app_theme at paint time,
 * so every widget follows the active flatlaf theme without a rebuild.
 */
@SuppressWarnings({"serial", "unused"})
public class settings_activity {

    private static final Logger log = Logger.getLogger(settings_activity.class.getName());

    private static final String[] sections = {
            "Appearance", "AI and Access Keys", "Manage Caches", "Tools", "Workspace", "Links"
    };
    private static final String[] workspace_folders = {"Decompiled", "Compiled", "Extracted", "Resources", "Logs"};
    private static final String[] provider_columns = {"Provider", "Base URL", "Key", "Models", "Enabled"};
    /** Shared by OwlCat chat, OwlCat Video and every AI feature. */
    private static final String[][] provider_presets = owlcat_provider_catalog.PRESETS;
    private static final String cache_file_name = "anvil_memory_cache.dat";
    private static final String font_ui = "Segoe UI";
    private static final String font_mono = "Consolas";
    private static final String dot = "\u00b7";

    public static JComponent build_panel() {
        JPanel root = new JPanel(new BorderLayout(8, 0));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        DefaultListModel<String> nav_model = new DefaultListModel<>();
        for (String s : sections) nav_model.addElement(s);
        JList<String> nav = new JList<>(nav_model);
        nav.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        nav.setFont(ui_font(Font.PLAIN, 13));
        nav.setFixedCellHeight(34);
        nav.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        nav.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, selected, false);
                l.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 8));
                return l;
            }
        });

        CardLayout cards = new CardLayout();
        JPanel content = new JPanel(cards);
        content.add(wrap_scroll(safe_build(sections[0], settings_activity::build_appearance)), sections[0]);
        content.add(wrap_scroll(safe_build(sections[1], settings_activity::build_keys)), sections[1]);
        content.add(wrap_scroll(safe_build(sections[2], settings_activity::build_caches)), sections[2]);
        content.add(wrap_scroll(safe_build(sections[3], settings_activity::build_tools)), sections[3]);
        content.add(wrap_scroll(safe_build(sections[4], settings_activity::build_workspace)), sections[4]);
        content.add(wrap_scroll(safe_build(sections[5], settings_activity::build_links)), sections[5]);

        nav.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && nav.getSelectedValue() != null) {
                cards.show(content, nav.getSelectedValue());
            }
        });
        nav.setSelectedIndex(0);

        JScrollPane nav_scroll = new JScrollPane(nav);
        nav_scroll.setPreferredSize(new Dimension(160, 0));
        nav_scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        root.add(nav_scroll, BorderLayout.WEST);
        root.add(content, BorderLayout.CENTER);
        return root;
    }

    // ===================== logging and safety =====================

    private static void log_ui(String message, String level) {
        try {
            appendToLog(message + "\n", level);
        } catch (Throwable t) {
            log.log(Level.WARNING, "ui log failed: " + message, t);
        }
    }

    private static void log_error(String context, Throwable t) {
        log.log(Level.SEVERE, context, t);
        String detail = t == null ? "unknown" : t.getClass().getSimpleName() + ": " + t.getMessage();
        log_ui(context + " - " + detail, "error");
    }

    private static void run_safe(String context, Runnable action) {
        try {
            action.run();
        } catch (VirtualMachineError err) {
            log.log(Level.SEVERE, context, err);
            throw err;
        } catch (Throwable t) {
            log_error(context, t);
        }
    }

    private static ActionListener safe(String context, Runnable action) {
        return e -> run_safe(context, action);
    }

    private static JComponent safe_build(String name, Supplier<JComponent> builder) {
        try {
            long started = System.nanoTime();
            JComponent c = builder.get();
            log.info("settings section '" + name + "' built in " + (System.nanoTime() - started) / 1_000_000 + " ms");
            return c;
        } catch (Throwable t) {
            log_error("Settings section '" + name + "' failed to build", t);
            JPanel p = section(name, "This section failed to load. See the console log for details.");
            p.add(themed_label(String.valueOf(t), mono_font(11), true));
            return p;
        }
    }

    private static String cache_read(String key) {
        try {
            return cacheManager != null ? cacheManager.read_from_cache(key) : null;
        } catch (Exception ex) {
            log_error("Cache read failed for key '" + key + "'", ex);
            return null;
        }
    }

    private static void cache_write(String key, String value) {
        try {
            if (cacheManager != null) cacheManager.write_to_cache(key, value);
        } catch (Exception ex) {
            log_error("Cache write failed for key '" + key + "'", ex);
        }
    }

    private static void cache_remove(String key) {
        try {
            if (cacheManager != null) cacheManager.remove(key);
        } catch (Exception ex) {
            log_error("Cache remove failed for key '" + key + "'", ex);
        }
    }

    // ===================== fonts and small helpers =====================

    private static Font ui_font(int style, int size) {
        return new Font(font_ui, style, size);
    }

    private static Font mono_font(int size) {
        return new Font(font_mono, Font.PLAIN, size);
    }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    private static JLabel themed_label(String text, Font font, boolean muted) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        if (muted) {
            l.setForeground(spawner.app_theme.muted());
            l.putClientProperty(spawner.app_theme.PROP_LABEL_KIND, spawner.app_theme.LABEL_MUTED);
        } else {
            l.setForeground(spawner.app_theme.text());
            l.putClientProperty(spawner.app_theme.PROP_LABEL_KIND, spawner.app_theme.LABEL_TEXT);
        }
        return l;
    }

    private static JLabel mono_label(String text) {
        return themed_label(text, mono_font(12), false);
    }

    private static JButton primary(String text) {
        return spawner.app_theme.primaryButton(text);
    }

    private static JButton danger(String text) {
        return spawner.app_theme.dangerButton(text);
    }

    private static JButton outline(String text) {
        return spawner.app_theme.outlineButton(text);
    }

    private static String mask_middle(String v) {
        if (v == null || v.isEmpty()) return "none";
        if (v.length() <= 4) return "****";
        return "****" + v.substring(v.length() - 2);
    }

    private static String format_bytes(long total) {
        if (total >= 1073741824L) return String.format(Locale.ROOT, "%.1f GB", total / 1073741824.0);
        if (total >= 1048576L) return String.format(Locale.ROOT, "%.1f MB", total / 1048576.0);
        if (total >= 1024L) return String.format(Locale.ROOT, "%.1f KB", total / 1024.0);
        return total + " B";
    }

    private static boolean is_secret_key(String key) {
        String lk = key.toLowerCase(Locale.ROOT);
        return lk.contains("token") || lk.contains("secret") || lk.contains("auth")
                || lk.contains("password") || (lk.contains("key") && !lk.startsWith("chk_"));
    }

    private static String display_value(String key, String value) {
        if (value == null) return "";
        if (is_secret_key(key)) return mask_middle(value);
        if (value.length() > 100) return value.substring(0, 100) + "...";
        return value;
    }

    private static String full_display(String key, String value) {
        if (value == null) return "";
        return is_secret_key(key) ? mask_middle(value) : value;
    }

    private static void copy_to_clipboard(String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            log.info("copied " + text.length() + " chars to clipboard");
        } catch (Exception ex) {
            log_error("Clipboard copy failed", ex);
        }
    }

    private static void open_directory(File dir, String label, Runnable after) {
        Thread t = new Thread(() -> {
            try {
                if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
                    log_ui("Cannot create folder: " + dir.getAbsolutePath(), "error");
                    return;
                }
                if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    log_ui("Opening folders is not supported on this platform.", "error");
                    return;
                }
                Desktop.getDesktop().open(dir);
                log.info("opened " + label + " -> " + dir.getAbsolutePath());
            } catch (Exception ex) {
                log_error("Cannot open " + label + " folder", ex);
            } finally {
                if (after != null) SwingUtilities.invokeLater(() -> run_safe("open folder callback", after));
            }
        }, "open-folder");
        t.setDaemon(true);
        t.start();
    }

    private static void show_error(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "Error", JOptionPane.ERROR_MESSAGE);
    }

    private static void install_escape_close(JDialog d) {
        d.getRootPane().registerKeyboardAction(e -> d.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /** Returns an error message, or null when the url is acceptable. */
    private static String validate_base_url(String url) {
        try {
            URI u = new URI(url);
            String scheme = u.getScheme();
            String host = u.getHost();
            log.info("base url parsed: scheme=" + scheme + " host=" + host + " port=" + u.getPort() + " path=" + u.getPath());
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                return "Base URL must start with http:// or https://";
            }
            if (host == null || host.isEmpty()) return "Base URL must include a host name.";
            return null;
        } catch (URISyntaxException ex) {
            log.log(Level.WARNING, "base url rejected: " + url, ex);
            return "Base URL is not valid: " + ex.getReason();
        }
    }

    // ===================== layout primitives =====================

    private static JComponent wrap_scroll(JComponent inner) {
        JScrollPane sp = new JScrollPane(new scroll_host(inner));
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setBorder(null);
        return sp;
    }

    /** Viewport view that tracks the viewport width so long paths never force a horizontal scrollbar. */
    private static final class scroll_host extends JPanel implements Scrollable {
        scroll_host(JComponent inner) {
            super(new BorderLayout());
            setOpaque(false);
            add(inner, BorderLayout.CENTER);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return Math.max(16, (o == SwingConstants.VERTICAL ? r.height : r.width) - 16);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && ((JViewport) getParent()).getHeight() > getPreferredSize().height;
        }
    }

    /** Transparent panel that spans the full width but never absorbs vertical space. */
    private static final class flat_panel extends JPanel {
        flat_panel(LayoutManager lm) {
            super(lm);
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    /** Hairline border resolved from the theme at paint time. */
    private static final class line_border extends AbstractBorder {
        private final boolean bottom_only;

        line_border(boolean bottom_only) { this.bottom_only = bottom_only; }

        @Override public Insets getBorderInsets(Component c) {
            return bottom_only ? new Insets(0, 0, 1, 0) : new Insets(1, 1, 1, 1);
        }

        @Override public Insets getBorderInsets(Component c, Insets insets) {
            Insets i = getBorderInsets(c);
            insets.set(i.top, i.left, i.bottom, i.right);
            return insets;
        }

        @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(alpha(spawner.app_theme.separator(), bottom_only ? 110 : 255));
                if (bottom_only) g2.drawLine(x, y + h - 1, x + w - 1, y + h - 1);
                else g2.drawRect(x, y, w - 1, h - 1);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class rule extends JComponent {
        rule() { setPreferredSize(new Dimension(10, 10)); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(alpha(spawner.app_theme.separator(), 160));
                int y = getHeight() / 2;
                g2.drawLine(0, y, getWidth(), y);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class chip extends JComponent {
        private String text;
        private boolean accent;

        chip(String text, boolean accent) {
            this.text = text;
            this.accent = accent;
            setFont(ui_font(Font.BOLD, 10));
            setOpaque(false);
        }

        void set_state(String text, boolean accent) {
            this.text = text;
            this.accent = accent;
            revalidate();
            repaint();
        }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(text) + 20, fm.getHeight() + 6);
        }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Color c = accent ? spawner.app_theme.brand2() : spawner.app_theme.muted();
                int w = getWidth(), h = getHeight();
                g2.setColor(alpha(c, 28));
                g2.fillRoundRect(0, 0, w - 1, h - 1, h, h);
                g2.setColor(alpha(c, 120));
                g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);
                g2.setColor(c);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, (w - fm.stringWidth(text)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class stat_tile extends JPanel {
        private final JLabel value_label;

        stat_tile(String caption, String initial) {
            super(new BorderLayout(0, 2));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(11, 16, 11, 16));
            value_label = themed_label(initial, ui_font(Font.BOLD, 18), false);
            add(value_label, BorderLayout.CENTER);
            add(themed_label(caption, ui_font(Font.PLAIN, 11), true), BorderLayout.SOUTH);
        }

        void set_value(String v) { value_label.setText(v); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth(), h = getHeight();
                g2.setColor(alpha(spawner.app_theme.text(), 12));
                g2.fillRoundRect(0, 0, w - 1, h - 1, 12, 12);
                g2.setColor(alpha(spawner.app_theme.separator(), 200));
                g2.drawRoundRect(0, 0, w - 1, h - 1, 12, 12);
            } finally {
                g2.dispose();
            }
        }
    }

    // ===================== section builders =====================

    private static JPanel section(String title, String hint) {
        // OwlCat-style inner glass card: theme-tinted fill + faint accent
        // border, so settings matches every other panel in any theme.
        JPanel p = spawner.app_theme.glassCard();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(title);
        t.setFont(ui_font(Font.BOLD, 13));
        t.setForeground(spawner.app_theme.text());
        t.putClientProperty(spawner.app_theme.PROP_LABEL_KIND, spawner.app_theme.LABEL_TEXT);
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(t);
        if (hint != null && !hint.isEmpty()) {
            JLabel h = new JLabel(hint);
            h.setFont(ui_font(Font.PLAIN, 11));
            h.setForeground(spawner.app_theme.muted());
            h.putClientProperty(spawner.app_theme.PROP_LABEL_KIND, spawner.app_theme.LABEL_MUTED);
            h.setAlignmentX(Component.LEFT_ALIGNMENT);
            h.setMaximumSize(new Dimension(Integer.MAX_VALUE, h.getPreferredSize().height + 4));
            p.add(h);
            p.add(Box.createVerticalStrut(4));
        } else {
            p.add(Box.createVerticalStrut(4));
        }
        return p;
    }

    private static JPanel row(Component... parts) {
        JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2)) {
            // Span full width but never absorb vertical space (tables do that).
            @Override public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (Component c : parts) r.add(c);
        return r;
    }

    /** Scroll pane that stretches to absorb leftover vertical space in a section. */
    private static JScrollPane growing_scroll(JComponent inner, int pref_h) {
        JScrollPane sp = new JScrollPane(inner);
        sp.setAlignmentX(Component.LEFT_ALIGNMENT);
        sp.setPreferredSize(new Dimension(0, pref_h));
        sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        sp.setBorder(new line_border(false));
        return sp;
    }

    private static JComponent sub_heading(String text) {
        flat_panel p = new flat_panel(new BorderLayout(10, 0));
        p.setBorder(BorderFactory.createEmptyBorder(16, 0, 6, 0));
        p.add(themed_label(text.toUpperCase(Locale.ROOT), ui_font(Font.BOLD, 10), true), BorderLayout.WEST);
        p.add(new rule(), BorderLayout.CENTER);
        return p;
    }

    private static JComponent center_v(JComponent c) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        p.add(c);
        return p;
    }

    private static JComponent info_row(String label, JComponent value, JComponent... actions) {
        flat_panel r = new flat_panel(new BorderLayout(12, 0));
        r.setBorder(BorderFactory.createCompoundBorder(new line_border(true),
                BorderFactory.createEmptyBorder(8, 0, 8, 0)));
        JLabel l = themed_label(label, ui_font(Font.PLAIN, 12), true);
        l.setPreferredSize(new Dimension(150, l.getPreferredSize().height));
        r.add(l, BorderLayout.WEST);
        r.add(value, BorderLayout.CENTER);
        if (actions.length > 0) {
            JPanel a = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            a.setOpaque(false);
            for (JComponent c : actions) a.add(c);
            r.add(a, BorderLayout.EAST);
        }
        return r;
    }

    private static JComponent action_row(String title, String description, JButton button) {
        flat_panel r = new flat_panel(new BorderLayout(12, 0));
        r.setBorder(BorderFactory.createCompoundBorder(new line_border(true),
                BorderFactory.createEmptyBorder(8, 0, 8, 0)));
        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.setOpaque(false);
        JLabel t = themed_label(title, ui_font(Font.BOLD, 12), false);
        JLabel d = themed_label(description, ui_font(Font.PLAIN, 11), true);
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        d.setAlignmentX(Component.LEFT_ALIGNMENT);
        text.add(t);
        text.add(d);
        r.add(text, BorderLayout.CENTER);
        r.add(center_v(button), BorderLayout.EAST);
        return r;
    }

    private static JComponent button_bar(Component[] left, Component[] right) {
        flat_panel bar = new flat_panel(new BorderLayout(10, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
        JPanel l = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        l.setOpaque(false);
        for (Component c : left) l.add(c);
        JPanel r = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        r.setOpaque(false);
        for (Component c : right) r.add(c);
        bar.add(l, BorderLayout.WEST);
        bar.add(r, BorderLayout.EAST);
        return bar;
    }

    private static JComponent tile_row(stat_tile... tiles) {
        flat_panel r = new flat_panel(new GridLayout(1, tiles.length, 10, 0));
        r.setBorder(BorderFactory.createEmptyBorder(8, 0, 2, 0));
        for (stat_tile t : tiles) r.add(t);
        return r;
    }

    // ===================== table kit =====================

    private static final class themed_table extends JTable {
        private String empty_text;

        themed_table(TableModel model, String empty_text) {
            super(model);
            this.empty_text = empty_text;
        }

        void set_empty_text(String text) { this.empty_text = text; }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() != 0 || empty_text == null) return;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(ui_font(Font.PLAIN, 12));
                g2.setColor(spawner.app_theme.muted());
                FontMetrics fm = g2.getFontMetrics();
                int x = Math.max(10, (getWidth() - fm.stringWidth(empty_text)) / 2);
                int y = Math.min(getHeight() / 2, 70) + fm.getAscent() / 2;
                g2.drawString(empty_text, x, y);
            } finally {
                g2.dispose();
            }
        }
    }

    private static void paint_row_rule(JComponent c, Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setColor(alpha(spawner.app_theme.separator(), 90));
            g2.drawLine(0, c.getHeight() - 1, c.getWidth(), c.getHeight() - 1);
        } finally {
            g2.dispose();
        }
    }

    private static final class provider_cell_renderer extends DefaultTableCellRenderer {
        private final javax.swing.border.Border pad = BorderFactory.createEmptyBorder(0, 10, 0, 10);

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            String text = v == null ? "" : String.valueOf(v);
            setBorder(pad);
            setFont(ui_font(Font.PLAIN, 12));
            setHorizontalAlignment(SwingConstants.LEADING);
            setToolTipText(null);
            switch (c) {
                case 1:
                    setFont(mono_font(11));
                    if (!sel) setForeground(spawner.app_theme.muted());
                    setToolTipText(text.isEmpty() ? null : text);
                    break;
                case 2:
                    setFont(mono_font(11));
                    break;
                case 3:
                    setHorizontalAlignment(SwingConstants.CENTER);
                    break;
                case 4:
                    boolean on = "yes".equalsIgnoreCase(text);
                    setText(on ? "\u25cf  Enabled" : "\u25cb  Disabled");
                    if (!sel) setForeground(on ? spawner.app_theme.brand2() : spawner.app_theme.muted());
                    break;
                default:
                    break;
            }
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            paint_row_rule(this, g);
        }
    }

    private static final class cache_cell_renderer extends DefaultTableCellRenderer {
        private final javax.swing.border.Border pad = BorderFactory.createEmptyBorder(0, 10, 0, 10);

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            String text = v == null ? "" : String.valueOf(v);
            setBorder(pad);
            setHorizontalAlignment(SwingConstants.LEADING);
            setToolTipText(text.isEmpty() ? null : text);
            if (c == 0) {
                setFont(mono_font(12));
            } else {
                boolean secret = is_secret_key(String.valueOf(t.getValueAt(r, 0)));
                setFont(mono_font(11));
                if (!sel) setForeground(secret ? spawner.app_theme.brand2() : spawner.app_theme.muted());
            }
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            paint_row_rule(this, g);
        }
    }

    private static void style_table(themed_table table, int row_height, int[] aligns) {
        table.setRowHeight(row_height);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JTableHeader header = table.getTableHeader();
        header.setReorderingAllowed(false);
        header.setPreferredSize(new Dimension(header.getPreferredSize().width, 30));
        TableCellRenderer base = header.getDefaultRenderer();
        header.setDefaultRenderer((t, v, sel, foc, r, c) -> {
            Component comp = base.getTableCellRendererComponent(t,
                    v == null ? null : v.toString().toUpperCase(Locale.ROOT), sel, foc, r, c);
            if (comp instanceof JLabel) {
                JLabel l = (JLabel) comp;
                l.setFont(ui_font(Font.BOLD, 10));
                l.setForeground(spawner.app_theme.muted());
                l.setHorizontalAlignment(c < aligns.length ? aligns[c] : SwingConstants.LEADING);
            }
            return comp;
        });
    }

    private static themed_table build_provider_table(DefaultTableModel model, int row_height, String empty_text) {
        themed_table table = new themed_table(model, empty_text);
        style_table(table, row_height, new int[]{
                SwingConstants.LEADING, SwingConstants.LEADING, SwingConstants.LEADING,
                SwingConstants.CENTER, SwingConstants.LEADING});
        table.setDefaultRenderer(Object.class, new provider_cell_renderer());
        TableColumnModel cm = table.getColumnModel();
        int[] widths = {150, 320, 110, 70, 100};
        for (int i = 0; i < widths.length && i < cm.getColumnCount(); i++) {
            cm.getColumn(i).setPreferredWidth(widths[i]);
        }
        cm.getColumn(3).setMinWidth(60);
        cm.getColumn(4).setMinWidth(90);
        return table;
    }

    // ===================== provider state =====================

    /** Mirrors the provider store for one table so every view shares identical row logic. */
    private static final class provider_state {
        final List<owlcat_provider_config> all = new ArrayList<>();
        final DefaultTableModel model;

        provider_state() {
            model = new DefaultTableModel(provider_columns, 0) {
                @Override public boolean isCellEditable(int r, int c) { return false; }
            };
            reload();
        }

        void reload() {
            all.clear();
            try {
                // Read from disk every time so providers added by OwlCat Agent
                // chat (same file, different in-memory store) show up here.
                owlcat_provider_store.load();
                List<owlcat_provider_config> loaded = owlcat_provider_store.all();
                if (loaded != null) all.addAll(loaded);
            } catch (Exception ex) {
                log_error("Provider store load failed", ex);
            }
            model.setRowCount(0);
            for (owlcat_provider_config c : all) {
                try {
                    model.addRow(to_row(c));
                } catch (Exception ex) {
                    log_error("Provider row build failed", ex);
                }
            }
            log.info("providers loaded: " + all.size());
        }

        static Object[] to_row(owlcat_provider_config c) {
            return new Object[]{
                    c.label, c.base_url, c.key_preview(),
                    c.cached_models != null ? c.cached_models.size() : 0,
                    c.is_enabled() ? "yes" : "no"};
        }

        owlcat_provider_config at(int row) {
            return row >= 0 && row < all.size() ? all.get(row) : null;
        }

        String summary() {
            int enabled = 0, keyed = 0;
            for (owlcat_provider_config c : all) {
                if (c.is_enabled()) enabled++;
                if (c.has_key()) keyed++;
            }
            return all.size() + (all.size() == 1 ? " provider" : " providers")
                    + "  " + dot + "  " + enabled + " enabled  " + dot + "  " + keyed + " with key";
        }

        void add(owlcat_provider_config c) {
            all.add(c);
            model.addRow(to_row(c));
        }

        void refresh_row(int row) {
            owlcat_provider_config c = at(row);
            if (c == null) return;
            Object[] v = to_row(c);
            for (int i = 0; i < v.length; i++) model.setValueAt(v[i], row, i);
        }

        void toggle(int row) {
            owlcat_provider_config c = at(row);
            if (c == null) return;
            boolean previous = c.is_enabled();
            try {
                c.enabled = !previous;
                owlcat_provider_store.upsert(c);
                model.setValueAt(c.is_enabled() ? "yes" : "no", row, 4);
                log_ui("Provider " + c.label + " " + (c.is_enabled() ? "enabled" : "disabled") + ".", "info");
            } catch (Exception ex) {
                c.enabled = previous;
                log_error("Provider toggle failed for " + c.label, ex);
            }
        }

        void remove_key(Component parent, int row) {
            owlcat_provider_config c = at(row);
            if (c == null) return;
            int ok = JOptionPane.showConfirmDialog(parent, "Remove the stored API key from \"" + c.label + "\"?",
                    "Remove Key", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            try {
                c.set_api_key("");
                owlcat_provider_store.upsert(c);
                model.setValueAt(c.key_preview(), row, 2);
                log_ui("API key removed from " + c.label + ".", "warning");
            } catch (Exception ex) {
                log_error("Key removal failed for " + c.label, ex);
            }
        }

        void delete(Component parent, int row) {
            owlcat_provider_config c = at(row);
            if (c == null) return;
            int ok = JOptionPane.showConfirmDialog(parent, "Delete provider \"" + c.label + "\"?",
                    "Delete Provider", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            try {
                owlcat_provider_store.delete(c.id);
                all.remove(row);
                model.removeRow(row);
                log_ui("Provider " + c.label + " deleted.", "warning");
            } catch (Exception ex) {
                log_error("Provider delete failed for " + c.label, ex);
            }
        }
    }

    // ===================== Appearance =====================

    private static JComponent build_appearance() {
        JPanel p = section("Appearance", "Theme applies instantly and is remembered for the next launch.");
        JComboBox<String> theme_box = new JComboBox<>();
        try {
            for (UIManager.LookAndFeelInfo info : spawner.flatlaf.colors.flatlaf_themes) {
                theme_box.addItem(info.getName());
            }
        } catch (Exception ex) {
            log_error("Theme list load failed", ex);
        }
        String current = UIManager.getLookAndFeel() != null ? UIManager.getLookAndFeel().getName() : "";
        for (int i = 0; i < theme_box.getItemCount(); i++) {
            if (theme_box.getItemAt(i).equalsIgnoreCase(current)) { theme_box.setSelectedIndex(i); break; }
        }
        log.info("current look and feel: " + current + " themes available: " + theme_box.getItemCount());
        JButton apply = primary("Apply Theme");
        apply.addActionListener(safe("apply theme", () -> apply_theme((String) theme_box.getSelectedItem())));
        p.add(row(new JLabel("Theme:"), theme_box, apply));

        p.add(Box.createVerticalStrut(4));
        p.add(toggle_option("Share anonymous usage events (opt-in, no identifiers)",
                "telemetry_opt_in", "Anonymous usage events"));

        p.add(Box.createVerticalStrut(10));
        JLabel sa_title = new JLabel("Sound & Animations");
        sa_title.setFont(ui_font(Font.BOLD, 12));
        sa_title.setForeground(spawner.app_theme.text());
        sa_title.putClientProperty(spawner.app_theme.PROP_LABEL_KIND, spawner.app_theme.LABEL_TEXT);
        sa_title.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(sa_title);

        p.add(Box.createVerticalStrut(4));
        p.add(toggle_option("Sound effects (success, error, ADB connect, Screen Share, critical heap)",
                "sound_enabled", "Sound effects"));
        p.add(Box.createVerticalStrut(4));
        p.add(toggle_option("Animations (press effects, loader, thinking overlay, critical heap volcano)",
                "animations_enabled", "Animations", true));
        return p;
    }

    private static JCheckBox toggle_option(String text, String cache_key, String log_name) {
        return toggle_option(text, cache_key, log_name, false);
    }

    private static JCheckBox toggle_option(String text, String cache_key, String log_name, boolean default_on) {
        JCheckBox box = new JCheckBox(text);
        String saved = cache_read(cache_key);
        box.setSelected(saved == null || saved.trim().isEmpty() ? default_on : "true".equalsIgnoreCase(saved));
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.putClientProperty(spawner.app_theme.PROP_LABEL_KIND, spawner.app_theme.LABEL_TEXT);
        box.addItemListener(e -> run_safe(log_name + " toggle", () -> {
            cache_write(cache_key, String.valueOf(box.isSelected()));
            log_ui(log_name + " " + (box.isSelected() ? "enabled" : "disabled") + ".", "info");
        }));
        return box;
    }

    private static void apply_theme(String name) {
        if (name == null) return;
        try {
            String class_name = null;
            for (UIManager.LookAndFeelInfo info : spawner.flatlaf.colors.flatlaf_themes) {
                if (info.getName().equals(name)) { class_name = info.getClassName(); break; }
            }
            log.info("theme requested: " + name + " class=" + class_name);
            if (class_name == null) return;
            UIManager.setLookAndFeel(class_name);
            com.formdev.flatlaf.FlatLaf.updateUI();
            if (main_frame.mainFrameInstance != null) {
                SwingUtilities.updateComponentTreeUI(main_frame.mainFrameInstance);
                spawner.app_theme.refreshTheme(main_frame.mainFrameInstance);
                main_frame.refreshVisibilityMenuTheme();
            }
            cache_write("ui_theme", class_name);
            log_ui("Theme applied: " + name, "result");
        } catch (Exception ex) {
            log_error("Theme apply failed", ex);
        }
    }

    // ===================== Manage Keys =====================

    private static JComponent build_keys() {
        JPanel p = section("AI and Access Keys", "Read-only overview. Keys are entered in one place: AI API Settings.");

        // --- application access ---
        p.add(sub_heading("Application access"));
        JLabel access_value = mono_label(mask_middle(cache_read("access_key_used")));
        JButton clear_access = outline("Clear Record");
        clear_access.setToolTipText("Forget the saved application unlock key on this machine");
        clear_access.addActionListener(safe("clear access record", () -> {
            cache_remove("access_key_used");
            access_value.setText("none");
            log_ui("Saved app-access record cleared.", "warning");
        }));
        p.add(info_row("Application unlock", access_value, clear_access));

        // --- ai providers (read-only; editing happens in AI API Settings) ---
        p.add(sub_heading("OwlCat AI providers"));
        provider_state state = new provider_state();
        themed_table table = build_provider_table(state.model, 30, "No providers yet. Open AI API Settings to add one.");
        JLabel summary = themed_label(state.summary(), ui_font(Font.PLAIN, 11), true);

        JButton open_settings = primary("Open AI API Settings");
        open_settings.setToolTipText("Add providers, edit keys, verify access - the single place that owns AI credentials");
        open_settings.addActionListener(safe("open ai api settings", () -> {
            show_manage_api_keys_dialog(p, state::reload);
            state.reload();
            summary.setText(state.summary());
        }));
        p.add(button_bar(new Component[]{summary}, new Component[]{open_settings}));
        p.add(Box.createVerticalStrut(4));
        p.add(growing_scroll(table, 170));

        // --- discord wiper ---
        p.add(sub_heading("Discord wiper"));
        String w_token = cache_read("wiper_token");
        String w_chan = cache_read("wiper_channel");
        log.info("discord wiper credentials: token_present=" + (w_token != null && !w_token.isEmpty())
                + " channel=" + w_chan);
        JLabel w_token_label = mono_label(mask_middle(w_token));
        JLabel w_chan_label = mono_label(w_chan == null || w_chan.isEmpty() ? "none" : w_chan);
        p.add(info_row("Bot token", w_token_label));
        p.add(info_row("Channel ID", w_chan_label));
        JButton clear_w = outline("Clear Discord Credentials");
        clear_w.addActionListener(safe("clear discord credentials", () -> {
            cache_remove("wiper_token");
            cache_remove("wiper_channel");
            w_token_label.setText("none");
            w_chan_label.setText("none");
            log_ui("Discord wiper credentials cleared.", "warning");
        }));
        JButton open_w = outline("Open Wiper Panel");
        open_w.addActionListener(safe("open wiper panel", () -> {
            main_frame.ensurePanelVisible("Discord Channel Message Wiper");
            main_frame.setSettingsVisible(false);
        }));
        p.add(button_bar(new Component[]{clear_w, open_w}, new Component[0]));
        return p;
    }

    // ===================== Manage Caches =====================

    private static final class cache_table_model extends AbstractTableModel {
        private static final String[] cols = {"Key", "Value"};
        private final List<String[]> rows = new ArrayList<>();

        void set_rows(List<String[]> next) {
            rows.clear();
            rows.addAll(next);
            fireTableDataChanged();
        }

        String key_at(int i) { return rows.get(i)[0]; }
        String full_at(int i) { return rows.get(i)[2]; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) { return rows.get(r)[c]; }
    }

    private static JComponent build_caches() {
        JPanel p = section("Manage Caches", "Backed by " + cache_file_name + " next to the JAR. Values with secrets are masked.");

        stat_tile entries_tile = new stat_tile("Stored entries", "0");
        stat_tile secrets_tile = new stat_tile("Masked secrets", "0");
        stat_tile file_tile = new stat_tile("Cache file size", "-");
        p.add(tile_row(entries_tile, secrets_tile, file_tile));

        p.add(sub_heading("Stored entries"));
        JTextField search = new JTextField(24);
        search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Filter keys...");
        search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        JLabel count_label = themed_label("", ui_font(Font.PLAIN, 11), true);
        JButton refresh = outline("Refresh");
        p.add(button_bar(new Component[]{search}, new Component[]{count_label, refresh}));
        p.add(Box.createVerticalStrut(4));

        cache_table_model model = new cache_table_model();
        themed_table table = new themed_table(model, "Cache is empty.");
        style_table(table, 26, new int[]{SwingConstants.LEADING, SwingConstants.LEADING});
        table.setDefaultRenderer(Object.class, new cache_cell_renderer());
        table.getColumnModel().getColumn(0).setPreferredWidth(240);
        table.getColumnModel().getColumn(1).setPreferredWidth(420);
        TableRowSorter<cache_table_model> sorter = new TableRowSorter<>(model);
        sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
        table.setRowSorter(sorter);
        p.add(growing_scroll(table, 240));

        final String detail_hint = "Select an entry to inspect its full value.";
        JTextArea detail = new JTextArea(2, 40);
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setFont(mono_font(11));
        detail.setOpaque(false);
        detail.setText(detail_hint);
        JScrollPane detail_scroll = new JScrollPane(detail);
        detail_scroll.setBorder(new line_border(false));
        detail_scroll.setOpaque(false);
        detail_scroll.getViewport().setOpaque(false);
        detail_scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        detail_scroll.setPreferredSize(new Dimension(0, 58));
        detail_scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 58));
        p.add(Box.createVerticalStrut(6));
        p.add(detail_scroll);

        JButton del = outline("Delete Selected");
        JButton copy_key = outline("Copy Key");
        del.setEnabled(false);
        copy_key.setEnabled(false);
        p.add(button_bar(new Component[]{del, copy_key}, new Component[0]));

        Runnable reload = () -> run_safe("cache reload", () -> {
            long started = System.nanoTime();
            String q = search.getText().trim().toLowerCase(Locale.ROOT);
            List<String[]> rows = new ArrayList<>();
            int total = 0, secrets = 0;
            if (cacheManager != null) {
                for (String k : cacheManager.keys()) {
                    if (k == null) continue;
                    total++;
                    boolean secret = is_secret_key(k);
                    if (secret) secrets++;
                    if (!q.isEmpty() && !k.toLowerCase(Locale.ROOT).contains(q)) continue;
                    String raw = cacheManager.read_from_cache(k);
                    rows.add(new String[]{k, display_value(k, raw), full_display(k, raw)});
                }
            }
            model.set_rows(rows);
            table.set_empty_text(q.isEmpty() ? "Cache is empty." : "No keys match \"" + q + "\".");
            entries_tile.set_value(String.valueOf(total));
            secrets_tile.set_value(String.valueOf(secrets));
            count_label.setText("Showing " + rows.size() + " of " + total);
            File f = new File(cache_file_path());
            file_tile.set_value(f.isFile() ? format_bytes(f.length()) : "not found");
            log.info("cache reload: total=" + total + " shown=" + rows.size() + " secrets=" + secrets
                    + " filter='" + q + "' ms=" + (System.nanoTime() - started) / 1_000_000);
        });

        javax.swing.Timer debounce = new javax.swing.Timer(150, e -> reload.run());
        debounce.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { debounce.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { debounce.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { debounce.restart(); }
        });
        refresh.addActionListener(safe("cache refresh", reload));

        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int vr = table.getSelectedRow();
            boolean has = vr >= 0 && vr < table.getRowCount();
            del.setEnabled(has);
            copy_key.setEnabled(has);
            if (!has) { detail.setText(detail_hint); return; }
            int mr = table.convertRowIndexToModel(vr);
            detail.setText(model.key_at(mr) + "\n" + model.full_at(mr));
            detail.setCaretPosition(0);
        });

        del.addActionListener(safe("delete cache key", () -> {
            int vr = table.getSelectedRow();
            if (vr < 0 || cacheManager == null) return;
            String k = model.key_at(table.convertRowIndexToModel(vr));
            cache_remove(k);
            reload.run();
            log_ui("Cache key removed: " + k, "warning");
        }));
        copy_key.addActionListener(safe("copy cache key", () -> {
            int vr = table.getSelectedRow();
            if (vr >= 0) copy_to_clipboard(model.key_at(table.convertRowIndexToModel(vr)));
        }));

        // --- maintenance ---
        p.add(sub_heading("Maintenance"));
        JButton reset_panels = outline("Reset Panel Layout");
        reset_panels.setToolTipText("Clears saved panel visibility so defaults apply on next launch");
        reset_panels.addActionListener(safe("reset panel layout", () -> {
            if (cacheManager == null) return;
            int ok = JOptionPane.showConfirmDialog(p, "Reset saved panel layout to defaults? Takes effect on restart.",
                    "Reset Panels", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            int removed = 0;
            for (String k : new ArrayList<>(cacheManager.keys())) {
                if (k != null && (k.startsWith("PANEL_VISIBILITY_") || k.equals("PANEL_SETUP_DONE"))) {
                    cache_remove(k);
                    removed++;
                }
            }
            reload.run();
            log_ui("Panel layout reset (" + removed + " keys) - restart to apply.", "result");
        }));
        p.add(action_row("Panel layout", "Restore default panel visibility on the next launch.", reset_panels));

        JButton reset_div = outline("Reset Log Divider");
        reset_div.addActionListener(safe("reset log divider", () -> {
            cache_remove("SPLIT_DIVIDER_LOCATION");
            reload.run();
            log_ui("Log divider position reset - restart to apply.", "result");
        }));
        p.add(action_row("Log divider", "Restore the console split position on the next launch.", reset_div));

        JButton clear_all = danger("Clear ALL Caches");
        clear_all.addActionListener(safe("clear all caches", () -> {
            if (cacheManager == null) return;
            int ok = JOptionPane.showConfirmDialog(p, "Delete every cached value (keys, paths, layout, session)?",
                    "Clear All", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
            cacheManager.clearCache();
            reload.run();
            log_ui("All caches cleared.", "warning");
        }));
        p.add(action_row("Clear everything", "Deletes every cached value: keys, paths, layout and session. Cannot be undone.", clear_all));

        reload.run();
        return p;
    }

    private static String cache_file_path() {
        try {
            return local_storage.get_default_path() + cache_file_name;
        } catch (Exception ex) {
            log_error("Cache file path resolution failed", ex);
            return cache_file_name;
        }
    }

    // ===================== Tools =====================

    private static JComponent build_tools() {
        JPanel p = section("Tools", "External binaries the app shells out to. Missing required tools break builds.");
        String resources_home = "";
        try { resources_home = ensure_my_tools_exist.resourcesHome(); }
        catch (Exception ex) { log_error("Resources path resolution failed", ex); }
        final String res_dir = resources_home;
        JLabel res_label = new JLabel("Resources: " + res_dir);
        res_label.setFont(mono_font(11));
        res_label.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(res_label);
        JLabel groups = new JLabel("Groups: reverse_engineering | networking/adb | networking/scrcpy | networking/pentest | media_tools | downloaders | compression | ui");
        groups.setFont(mono_font(10));
        groups.setForeground(spawner.app_theme.muted());
        groups.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(groups);
        p.add(Box.createVerticalStrut(6));
        JButton verify = primary("Re-run Tool Verification");
        verify.setToolTipText("Logs the full [OK]/[MISS] tool table to the console");
        verify.addActionListener(e -> {
            Thread t = new Thread(() -> {
                try { ensure_my_tools_exist.verifyAndLog(); }
                catch (Exception ex) { log_error("Tool verification failed", ex); }
            }, "tool-verify");
            t.setDaemon(true);
            t.start();
        });
        JButton open_res = outline("Open Resources Folder");
        open_res.addActionListener(safe("open resources folder", () -> open_directory(new File(res_dir), "Resources", null)));
        p.add(row(verify, open_res));
        return p;
    }

    // ===================== Workspace =====================

    private static final class scan_result {
        long total;
        long files;
        long errors;
        final long[] per_folder;

        scan_result(int n) { per_folder = new long[n]; }
    }

    private static scan_result scan_tree(Path root, Path[] folders, AtomicInteger generation, int my_generation)
            throws IOException {
        scan_result result = new scan_result(folders.length);
        if (!Files.isDirectory(root)) return result;
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                if (generation.get() != my_generation) return FileVisitResult.TERMINATE;
                if (a.isRegularFile()) {
                    long s = a.size();
                    result.total += s;
                    result.files++;
                    for (int i = 0; i < folders.length; i++) {
                        if (f.startsWith(folders[i])) { result.per_folder[i] += s; break; }
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult visitFileFailed(Path f, IOException e) {
                result.errors++;
                return FileVisitResult.CONTINUE;
            }
        });
        return result;
    }

    private static final class folder_row {
        final File dir;
        final JLabel size_label = themed_label("...", ui_font(Font.PLAIN, 11), true);
        final chip status = new chip("...", false);
        final JComponent component;

        folder_row(String name, String path, Runnable on_change) {
            dir = new File(path);
            flat_panel r = new flat_panel(new BorderLayout(12, 0));
            r.setBorder(BorderFactory.createCompoundBorder(new line_border(true),
                    BorderFactory.createEmptyBorder(7, 0, 7, 0)));
            JLabel n = themed_label(name, ui_font(Font.BOLD, 12), false);
            n.setPreferredSize(new Dimension(100, n.getPreferredSize().height));
            JLabel pl = themed_label(path, mono_font(11), true);
            pl.setToolTipText(path);
            size_label.setPreferredSize(new Dimension(72, size_label.getPreferredSize().height));
            size_label.setHorizontalAlignment(SwingConstants.RIGHT);
            JButton open = outline("Open");
            open.setToolTipText("Open " + path + " (created if missing)");
            open.addActionListener(safe("open " + name, () -> open_directory(dir, name, () -> {
                refresh_status();
                on_change.run();
            })));
            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            east.setOpaque(false);
            east.add(center_v(status));
            east.add(size_label);
            east.add(open);
            r.add(n, BorderLayout.WEST);
            r.add(pl, BorderLayout.CENTER);
            r.add(east, BorderLayout.EAST);
            component = r;
            refresh_status();
        }

        boolean ready() { return dir.isDirectory(); }

        void refresh_status() {
            boolean ok = ready();
            status.set_state(ok ? "Ready" : "Not created", ok);
        }
    }

    private static JComponent build_workspace() {
        JPanel p = section("Workspace", "ApkBox_Environment folders beside the JAR.");

        String default_path = "";
        String base = "";
        try {
            default_path = local_storage.get_default_path();
            base = default_path + "ApkBox_Environment" + File.separator;
        } catch (Exception ex) {
            log_error("Workspace path resolution failed", ex);
        }
        final String root_dir = default_path;
        final String env_base = base;
        log.info("workspace paths: root='" + root_dir + "' env='" + env_base + "'");

        stat_tile size_tile = new stat_tile("Workspace size", "Calculating...");
        stat_tile ready_tile = new stat_tile("Folders ready", "-");
        p.add(tile_row(size_tile, ready_tile));

        // --- environment root ---
        p.add(sub_heading("Environment root"));
        File env_root = new File(env_base);
        JLabel root_label = themed_label(env_root.getPath(), mono_label("").getFont(), true);
        root_label.setToolTipText(env_root.getPath());
        JButton open_root = outline("Open");
        open_root.addActionListener(safe("open workspace root", () -> open_directory(env_root, "Workspace", null)));
        JButton copy_path = outline("Copy Path");
        copy_path.addActionListener(safe("copy workspace path", () -> copy_to_clipboard(env_root.getPath())));
        p.add(info_row("ApkBox_Environment", root_label, copy_path, open_root));

        // --- folders ---
        p.add(sub_heading("Folders"));
        List<folder_row> folder_rows = new ArrayList<>();
        Runnable update_ready = () -> {
            int ready = 0;
            for (folder_row fr : folder_rows) if (fr.ready()) ready++;
            ready_tile.set_value(ready + " / " + folder_rows.size());
        };
        for (String n : workspace_folders) {
            folder_row fr = new folder_row(n, env_base + n, update_ready);
            folder_rows.add(fr);
            p.add(fr.component);
        }
        update_ready.run();

        // --- scan ---
        JLabel scan_info = themed_label("", ui_font(Font.PLAIN, 11), true);
        JButton recompute = outline("Recompute Size");
        p.add(Box.createVerticalStrut(4));
        p.add(button_bar(new Component[]{scan_info}, new Component[]{recompute}));

        AtomicInteger generation = new AtomicInteger();
        Runnable rescan = () -> {
            int my_generation = generation.incrementAndGet();
            size_tile.set_value("Calculating...");
            scan_info.setText("Scanning...");
            for (folder_row fr : folder_rows) fr.size_label.setText("...");
            recompute.setEnabled(false);

            Thread t = new Thread(() -> {
                long started = System.nanoTime();
                try {
                    Path root = Paths.get(root_dir).toAbsolutePath().normalize();
                    Path[] folders = new Path[workspace_folders.length];
                    for (int i = 0; i < folders.length; i++) {
                        folders[i] = Paths.get(env_base + workspace_folders[i]).toAbsolutePath().normalize();
                    }
                    scan_result r = scan_tree(root, folders, generation, my_generation);
                    long ms = (System.nanoTime() - started) / 1_000_000;
                    log.info("workspace scan: root=" + root + " total=" + r.total + " files=" + r.files
                            + " errors=" + r.errors + " ms=" + ms + " per_folder=" + Arrays.toString(r.per_folder));
                    SwingUtilities.invokeLater(() -> {
                        if (my_generation != generation.get()) return;
                        size_tile.set_value(format_bytes(r.total));
                        for (int i = 0; i < folder_rows.size(); i++) {
                            folder_rows.get(i).size_label.setText(format_bytes(r.per_folder[i]));
                        }
                        scan_info.setText(String.format(Locale.ROOT, "%,d files %s scanned in %.1f s%s",
                                r.files, dot, ms / 1000.0, r.errors > 0 ? " " + dot + " " + r.errors + " unreadable" : ""));
                        update_ready.run();
                        recompute.setEnabled(true);
                    });
                } catch (Exception ex) {
                    log_error("Workspace size scan failed", ex);
                    SwingUtilities.invokeLater(() -> {
                        if (my_generation != generation.get()) return;
                        size_tile.set_value("unavailable");
                        scan_info.setText("Scan failed - see console log.");
                        for (folder_row fr : folder_rows) fr.size_label.setText("-");
                        recompute.setEnabled(true);
                    });
                }
            }, "ws-size");
            t.setDaemon(true);
            t.start();
        };
        recompute.addActionListener(safe("recompute workspace size", rescan));
        rescan.run();
        return p;
    }

    // ===================== Links =====================

    private static JComponent build_links() {
        JPanel p = section("Links", "Support, source and credits.");

        JLabel intro = new JLabel("<html>Questions, feature requests and updates.</html>");
        intro.setFont(ui_font(Font.PLAIN, 12));
        intro.setForeground(spawner.app_theme.text());
        intro.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(intro);
        p.add(Box.createVerticalStrut(6));

        JButton discord = primary("Visit Discord");
        discord.setToolTipText(genesys.constants.DISCORD_URL);
        discord.addActionListener(safe("open discord", () -> genesys.tools.utility_tools.open_in_browser(genesys.constants.DISCORD_URL)));

        JButton source = outline("Source Code");
        source.addActionListener(safe("open source", () -> genesys.tools.utility_tools.open_in_browser(genesys.constants.SOURCE_URL)));

        JButton credits = outline("Credits & Licences");
        credits.addActionListener(safe("show credits", main_frame::showCredits));

        p.add(row(discord, source, credits));
        return p;
    }

    // ===================== About =====================

    private static JComponent build_about() {
        JPanel p = section("About", genesys.constants.APP_LONG_NAME + " - " + genesys.constants.APP_CREDIT);

        String title = main_frame.mainFrameInstance != null ? main_frame.mainFrameInstance.getTitle() : genesys.constants.APP_NAME;
        String sess = cache_read("lsc");

        p.add(row(new JLabel("Build: " + title)));
        p.add(row(new JLabel("Version: " + genesys.constants.APP_VERSION + "  |  " + genesys.constants.APP_CREDIT)));
        p.add(row(new JLabel("Session #" + (sess != null ? sess : "?"))));
        p.add(row(new JLabel("Cache file: " + cache_file_path())));

        JButton discord = primary("Visit Discord");
        discord.addActionListener(safe("open discord", () -> genesys.tools.utility_tools.open_in_browser(genesys.constants.DISCORD_URL)));
        JButton credits = outline("Credits & Licences");
        credits.addActionListener(safe("show credits", main_frame::showCredits));
        p.add(row(discord, credits));

        JButton exit = danger("Exit Application");
        exit.addActionListener(e -> {
            log.info("exit requested from settings");
            System.exit(0);
        });
        p.add(row(exit));
        return p;
    }

    // ===================== Manage API Keys dialog =====================

    /**
     * Centralized API key management dialog for all AI providers.
     * Used by OwlCat Agent, Grok console features, WiFi Grok Vulns, etc.
     */
    public static void show_manage_api_keys_dialog(Component parent, Runnable on_close) {
        Window owner = SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, "AI API Settings", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setResizable(true);

        provider_state state = new provider_state();

        JPanel main = new JPanel(new BorderLayout(0, 12));
        main.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));

        // header
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.setOpaque(false);
        JLabel title = themed_label("AI API Settings", ui_font(Font.BOLD, 16), false);
        JLabel subtitle = themed_label("The one place that owns provider keys for OwlCat, OwlCat Video, Grok helpers and every AI feature.",
                ui_font(Font.PLAIN, 12), true);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(title);
        titles.add(Box.createVerticalStrut(2));
        titles.add(subtitle);
        JLabel summary = themed_label(state.summary(), ui_font(Font.PLAIN, 11), true);
        header.add(titles, BorderLayout.CENTER);
        header.add(center_v(summary), BorderLayout.EAST);
        main.add(header, BorderLayout.NORTH);

        // table
        themed_table table = build_provider_table(state.model, 34,
                "No providers yet. Click Add Provider to get started.");
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(new line_border(false));
        main.add(scroll, BorderLayout.CENTER);

        // actions
        JButton add_btn = primary("Add provider");
        add_btn.setToolTipText("Add a new AI provider (NVIDIA NIM, AgentRouter, Google Gemini, FreeLLMAPI, TokenRaa, custom)");
        add_btn.addActionListener(safe("add provider", () -> provider_form_dialog(dialog, state, -1)));

        JButton edit_btn = outline("Edit provider");
        edit_btn.setToolTipText("Edit the selected provider's API key and settings (double-click a row)");
        edit_btn.addActionListener(safe("edit provider", () -> provider_form_dialog(dialog, state, table.getSelectedRow())));

        JButton test_btn = outline("Test / Verify");
        test_btn.setToolTipText("Verify the selected provider's key by fetching models");
        test_btn.addActionListener(safe("verify provider", () -> test_provider_key(dialog, state, table.getSelectedRow())));

        JButton toggle_btn = outline("Enable / Disable");
        toggle_btn.addActionListener(safe("toggle provider", () -> state.toggle(table.getSelectedRow())));

        JButton delete_btn = danger("Delete Provider");
        delete_btn.addActionListener(safe("delete provider", () -> state.delete(dialog, table.getSelectedRow())));

        JButton import_btn = outline("Import JSON...");
        import_btn.setToolTipText("Import providers from a providers.json, opencode auth file or MCP-style key map");
        import_btn.addActionListener(safe("import providers", () -> {
            JFileChooser fc = local_storage.chooser("", JFileChooser.FILES_ONLY, "Import providers JSON");
            if (fc.showOpenDialog(dialog) != JFileChooser.APPROVE_OPTION) return;
            try {
                String json = java.nio.file.Files.readString(fc.getSelectedFile().toPath(), java.nio.charset.StandardCharsets.UTF_8);
                String result = owlcat_provider_store.importJson(json);
                state.reload();
                log_ui("Import: " + result, result.toLowerCase(Locale.ROOT).contains("imported") ? "result" : "warning");
            } catch (Exception ex) {
                log_error("Provider import failed", ex);
                show_error(dialog, "Import failed: " + ex.getMessage());
            }
        }));

        JButton close_btn = outline("Close");
        close_btn.addActionListener(e -> dialog.dispose());

        main.add(button_bar(new Component[]{add_btn, edit_btn, test_btn, toggle_btn, import_btn},
                new Component[]{delete_btn, close_btn}), BorderLayout.SOUTH);

        JButton[] needs_selection = {edit_btn, test_btn, toggle_btn, delete_btn};
        Runnable sync = () -> {
            boolean has = table.getSelectedRow() >= 0;
            for (JButton b : needs_selection) b.setEnabled(has);
        };
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) sync.run(); });
        state.model.addTableModelListener(e -> {
            summary.setText(state.summary());
            sync.run();
        });
        sync.run();

        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) return;
                int r = table.rowAtPoint(e.getPoint());
                if (r >= 0) run_safe("edit provider (double click)", () -> provider_form_dialog(dialog, state, r));
            }
        });

        dialog.setContentPane(main);
        install_escape_close(dialog);
        dialog.setSize(880, 560);
        dialog.setMinimumSize(new Dimension(700, 420));
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);

        if (on_close != null) run_safe("refresh providers after dialog", on_close);
    }

    private static JComponent form_field(String label, JComponent field) {
        JPanel f = new JPanel();
        f.setLayout(new BoxLayout(f, BoxLayout.Y_AXIS));
        f.setOpaque(false);
        f.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel l = themed_label(label, ui_font(Font.PLAIN, 11), true);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, Math.max(30, field.getPreferredSize().height)));
        f.add(l);
        f.add(field);
        f.add(Box.createVerticalStrut(10));
        return f;
    }

    /** Add (edit_row = -1) or edit a provider through one shared form. */
    private static void provider_form_dialog(Window owner, provider_state state, int edit_row) {
        final boolean editing = edit_row >= 0;
        final owlcat_provider_config existing = editing ? state.at(edit_row) : null;
        if (editing && existing == null) {
            log_ui("Edit requested without a valid selection (row " + edit_row + ").", "warning");
            return;
        }

        JDialog d = new JDialog(owner, editing ? "Edit Provider: " + existing.label : "Add AI Provider",
                Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        d.setResizable(false);

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(20, 24, 18, 24));

        JLabel title = themed_label(editing ? "Edit provider" : "Add AI provider", ui_font(Font.BOLD, 15), false);
        JLabel subtitle = themed_label(editing
                        ? "Update the connection details. Leave the key blank to keep the current one."
                        : "Pick a preset or choose Custom to enter your own endpoint.",
                ui_font(Font.PLAIN, 11), true);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        subtitle.setBorder(BorderFactory.createEmptyBorder(2, 0, 14, 0));
        form.add(title);
        form.add(subtitle);

        JTextField label_field = new JTextField(editing ? existing.label : "", 34);
        JTextField url_field = new JTextField(editing ? existing.base_url : "", 34);
        JPasswordField key_field = new JPasswordField(34);
        label_field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "e.g. Groq");
        url_field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "https://api.example.com/v1");
        key_field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                editing ? "Leave blank to keep the current key" : "Paste your API key");

        if (!editing) {
            String[] items = new String[provider_presets.length];
            for (int i = 0; i < provider_presets.length; i++) {
                String preset_url = provider_presets[i][1];
                String note = owlcat_provider_catalog.noteAt(i);
                items[i] = provider_presets[i][0]
                        + (preset_url == null || preset_url.isEmpty()
                                ? "  - " + note
                                : "  (" + preset_url + ")");
            }
            JComboBox<String> preset_box = new JComboBox<>(items);
            preset_box.setToolTipText("NVIDIA NIM, AgentRouter, Google Gemini, FreeLLMAPI, TokenRaa and more");
            preset_box.addActionListener(e -> run_safe("provider preset select", () -> {
                int idx = preset_box.getSelectedIndex();
                if (idx >= 0 && idx < provider_presets.length) {
                    String preset_url = provider_presets[idx][1];
                    label_field.setText(provider_presets[idx][0]);
                    url_field.setText(preset_url == null ? "" : preset_url);
                    if (preset_url == null || preset_url.trim().isEmpty()) {
                        url_field.requestFocusInWindow();
                    }
                    log.info("preset selected: " + provider_presets[idx][0] + " -> " + preset_url);
                }
            }));
            label_field.setText(provider_presets[0][0]);
            url_field.setText(provider_presets[0][1]);
            form.add(form_field("Preset", preset_box));
        }

        form.add(form_field("Display name", label_field));
        form.add(form_field("Base URL", url_field));

        JPanel key_row = new JPanel(new BorderLayout(10, 0));
        key_row.setOpaque(false);
        key_row.add(key_field, BorderLayout.CENTER);
        JCheckBox show_key = new JCheckBox("Show");
        char default_echo = key_field.getEchoChar();
        show_key.addItemListener(e -> key_field.setEchoChar(show_key.isSelected() ? (char) 0 : default_echo));
        key_row.add(show_key, BorderLayout.EAST);
        form.add(form_field(editing ? "API key (leave blank to keep current)" : "API key", key_row));

        JCheckBox enabled_box = new JCheckBox("Enabled");
        enabled_box.setSelected(editing ? existing.is_enabled() : true);
        enabled_box.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(enabled_box);
        form.add(Box.createVerticalStrut(14));

        JButton save = primary(editing ? "Save Changes" : "Save");
        JButton cancel = outline("Cancel");
        cancel.addActionListener(e -> d.dispose());
        form.add(button_bar(new Component[0], new Component[]{cancel, save}));

        save.addActionListener(e -> run_safe("save provider", () -> {
            String label = label_field.getText().trim();
            String url = url_field.getText().trim();
            char[] pw = key_field.getPassword();
            String key = new String(pw).trim();
            Arrays.fill(pw, '\0');
            if (label.isEmpty() || url.isEmpty()) {
                show_error(d, "Label and Base URL are required.");
                return;
            }
            String url_error = validate_base_url(url);
            if (url_error != null) {
                show_error(d, url_error);
                return;
            }
            log.info((editing ? "edit" : "add") + " provider: label='" + label + "' url='" + url
                    + "' key_length=" + key.length() + " enabled=" + enabled_box.isSelected());
            if (editing) {
                existing.label = label;
                existing.base_url = url;
                if (!key.isEmpty()) existing.set_api_key(key);
                existing.enabled = enabled_box.isSelected();
                owlcat_provider_store.upsert(existing);
                state.refresh_row(edit_row);
                log_ui("Updated provider: " + label, "result");
            } else {
                owlcat_provider_config c = new owlcat_provider_config();
                c.label = label;
                c.base_url = url;
                c.set_api_key(key);
                c.enabled = enabled_box.isSelected();
                owlcat_provider_store.upsert(c);
                state.add(c);
                log_ui("Added provider: " + label, "result");
            }
            d.dispose();
        }));

        d.setContentPane(form);
        d.getRootPane().setDefaultButton(save);
        install_escape_close(d);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    private static void test_provider_key(Window owner, provider_state state, int row) {
        owlcat_provider_config c = state.at(row);
        if (c == null) {
            log_ui("Verify requested without a valid selection (row " + row + ").", "warning");
            return;
        }
        if (!c.has_key()) {
            JOptionPane.showMessageDialog(owner, "No API key set for " + c.label + ".\nEdit the provider to add a key first.",
                    "No Key", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JDialog d = new JDialog(owner, "Verifying: " + c.label, Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        d.setResizable(false);

        JPanel p = new JPanel(new BorderLayout(0, 12));
        p.setBorder(BorderFactory.createEmptyBorder(20, 24, 16, 24));
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        JLabel head = themed_label("Verifying " + c.label, ui_font(Font.BOLD, 14), false);
        JLabel status = themed_label("Fetching models...", ui_font(Font.PLAIN, 12), true);
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        status.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(head);
        top.add(Box.createVerticalStrut(4));
        top.add(status);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JButton close = outline("Close");
        close.setEnabled(false);
        close.addActionListener(e -> d.dispose());
        p.add(top, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        p.add(button_bar(new Component[0], new Component[]{close}), BorderLayout.SOUTH);
        d.setContentPane(p);
        install_escape_close(d);
        d.setSize(440, 210);
        d.setLocationRelativeTo(owner);

        Runnable finish = () -> {
            bar.setIndeterminate(false);
            close.setEnabled(true);
        };

        Thread worker = new Thread(() -> {
            try {
                owlcat_provider_store.load(); // ensure up to date
                List<String> models = owlcat_api_connections.listModels(c);
                if (models != null && !models.isEmpty()) {
                    final int cnt = models.size();
                    final String msg = "Verified " + c.label + " - " + cnt + " models available";
                    c.cached_models = models;
                    c.model_count = cnt;
                    c.last_verified_ms = System.currentTimeMillis();
                    owlcat_provider_store.upsert(c);
                    log.info("verify ok: provider=" + c.label + " models=" + cnt);
                    SwingUtilities.invokeLater(() -> {
                        status.setText(msg);
                        bar.setValue(100);
                        state.model.setValueAt(cnt, row, 3);
                        log_ui("[Verify] " + msg, "result");
                        finish.run();
                    });
                } else {
                    log.warning("verify returned no models: provider=" + c.label);
                    SwingUtilities.invokeLater(() -> {
                        status.setText("Failed: no models returned");
                        log_ui("[Verify] " + c.label + " returned no models", "error");
                        finish.run();
                    });
                }
            } catch (Exception ex) {
                log.log(Level.SEVERE, "verify failed: provider=" + c.label, ex);
                SwingUtilities.invokeLater(() -> {
                    status.setText("Error: " + ex.getMessage());
                    log_ui("[Verify] " + c.label + " failed: " + ex.getMessage(), "error");
                    finish.run();
                });
            }
        }, "verify-" + c.id);
        worker.setDaemon(true);
        worker.start();

        d.setVisible(true);
    }
}