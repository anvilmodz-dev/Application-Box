package genesys.anvil_logic.activities;

import com.formdev.flatlaf.FlatClientProperties;
import spawner.app_theme;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

import static spawner.main_frame.appendToLog;

/**
 * About view: what the kit is, its full feature list, every external tool and
 * library it depends on (as clickable cards to the official pages), and the
 * community links. Shown from the pinned toolbar next to Settings.
 *
 * Vivid accents are painted as translucent tints; all text resolves from
 * spawner.app_theme at paint time so every flatlaf theme stays readable.
 */
@SuppressWarnings({"serial", "unused"})
public class about_activity {

    private static final Logger log = Logger.getLogger(about_activity.class.getName());

    private static final String discord_invite_url = "https://discord.com/invite/azHyaRSXX3";
    private static final String github_url = "https://github.com/anvilmodz-dev/Application-Box";
    private static final String font_ui = "Segoe UI";
    private static final String font_mono = "Consolas";
    private static final String arrow = "\u2197";

    private static final Color[] palette = {
            new Color(0x22D3EE), // 0 cyan
            new Color(0x8B5CF6), // 1 violet
            new Color(0xEC4899), // 2 pink
            new Color(0xF59E0B), // 3 amber
            new Color(0x10B981), // 4 green
            new Color(0x3B82F6), // 5 blue
            new Color(0xF43F5E), // 6 rose
            new Color(0xFB923C)  // 7 orange
    };

    private static final String[] tool_categories = {
            "APK toolchain", "Device & ADB", "Instrumentation", "Media", "Runtimes", "Utilities", "Pentest", "App stack"
    };
    private static final int[] tool_category_accent = {1, 0, 6, 2, 4, 3, 7, 5};

    // ===================== data =====================

    private static final class feature_def {
        final String title, desc, tag, glyph;
        final int accent;

        feature_def(String title, String desc, String tag, String glyph, int accent) {
            this.title = title;
            this.desc = desc;
            this.tag = tag;
            this.glyph = glyph;
            this.accent = accent;
        }
    }

    private static final class tool_def {
        final String name, role, url, category, kind, haystack;

        tool_def(String name, String role, String url, String category, String kind) {
            this.name = name;
            this.role = role;
            this.url = url;
            this.category = category;
            this.kind = kind;
            this.haystack = (name + " " + role + " " + category + " " + kind).toLowerCase(Locale.ROOT);
        }
    }

    private static final feature_def[] features = {
            new feature_def("APK Tool",
                    "Decompile, edit and rebuild APKs. Recompile builds every queued target, then offers an optional Deep Scan.",
                    "Reverse engineering", "AT", 1),
            new feature_def("SourcePack Injector",
                    "Smali, JNI and .so injection across multiple decompiled targets in one run.",
                    "Reverse engineering", "SP", 1),
            new feature_def("SmaliScanner / Sauron",
                    "Detects 20+ ad SDKs and protections, and scores how moddable an app is.",
                    "Analysis", "SS", 6),
            new feature_def("ADB Connector / Explorer",
                    "USB, TCP/IP and QR pairing, plus a file explorer for managing device storage.",
                    "Device", "AD", 0),
            new feature_def("Screen Share",
                    "One-click scrcpy mirroring and control straight from the pinned toolbar.",
                    "Device", "SC", 0),
            new feature_def("AVD Workshop",
                    "Create emulators and use integrity-bypass helpers for testing.",
                    "Device", "AV", 5),
            new feature_def("Frida Toolkit",
                    "PID scan, script execution, plus gadget and server workflows for native instrumentation.",
                    "Instrumentation", "FR", 6),
            new feature_def("Media Tools",
                    "YouTube and Instagram downloaders, an FFmpeg utility and audio mastering.",
                    "Media", "MT", 2),
            new feature_def("OwlCat AI",
                    "Bring-your-own-key assistant for analysis and batch scripting.",
                    "AI", "OC", 3),
            new feature_def("Task Manager",
                    "Live process list with elapsed time and CPU stats; end or restart tasks.",
                    "System", "TM", 4),
            new feature_def("Pentest Toolbox",
                    "Bundled aircrack-ng, hashcat and hcxdumptool for authorized wireless auditing.",
                    "Pentest", "PT", 7),
            new feature_def("Discord Channel Wiper",
                    "Clear a Discord channel's messages using your own bot token and channel ID.",
                    "Utility", "DW", 5),
            new feature_def("Themes & Settings",
                    "Instant FlatLaf themes, key and cache management, workspace and tool verification.",
                    "System", "TS", 4),
            new feature_def("Credits",
                    "Every open-source dependency, licence and project link, available in-app.",
                    "Community", "CR", 2),
            new feature_def("Privacy First",
                    "No telemetry by default. Optional anonymous events carry only an action label and version.",
                    "Privacy", "PV", 0)
    };

    private static final tool_def[] tools = {
            new tool_def("Java (OpenJDK)", "Runtime for the app and the apktool, apksigner and APKEditor jars.",
                    "https://openjdk.org/", "Runtimes", "System"),
            new tool_def("apktool", "Decode resources and smali, then rebuild APKs.",
                    "https://apktool.org/", "APK toolchain", "Bundled"),
            new tool_def("apksigner", "Sign and verify APKs with the Android signature schemes.",
                    "https://developer.android.com/tools/apksigner", "APK toolchain", "Bundled"),
            new tool_def("aapt2", "Android asset packaging tool: compiles and links resources.",
                    "https://developer.android.com/tools/aapt2", "APK toolchain", "Bundled"),
            new tool_def("zipalign", "Aligns APK contents for efficient memory mapping.",
                    "https://developer.android.com/tools/zipalign", "APK toolchain", "Bundled"),
            new tool_def("APKEditor", "Merge, edit and refactor APKs and split bundles.",
                    "https://github.com/REAndroid/APKEditor", "APK toolchain", "Bundled"),
            new tool_def("apkeep", "Download APKs from app stores for analysis.",
                    "https://github.com/EFForg/apkeep", "APK toolchain", "Bundled"),
            new tool_def("adb", "Android Debug Bridge for device control and file transfer.",
                    "https://developer.android.com/tools/adb", "Device & ADB", "Bundled"),
            new tool_def("scrcpy", "Low-latency screen mirroring and control for Android.",
                    "https://github.com/Genymobile/scrcpy", "Device & ADB", "Bundled"),
            new tool_def("Android SDK (avdmanager)", "Provides avdmanager and the emulator for the AVD workshop.",
                    "https://developer.android.com/tools/avdmanager", "Device & ADB", "System"),
            new tool_def("libusb", "Cross-platform USB access library used by device tooling.",
                    "https://libusb.info/", "Device & ADB", "Bundled"),
            new tool_def("Frida", "Dynamic instrumentation toolkit (frida-tools and frida-ps).",
                    "https://frida.re/", "Instrumentation", "System"),
            new tool_def("FFmpeg", "Audio and video conversion, mastering and muxing.",
                    "https://ffmpeg.org/", "Media", "Bundled"),
            new tool_def("yt-dlp", "Feature-rich media downloader for video sites.",
                    "https://github.com/yt-dlp/yt-dlp", "Media", "Bundled"),
            new tool_def("Python", "Runs the Frida tooling and helper scripts.",
                    "https://www.python.org/", "Runtimes", "System"),
            new tool_def("pip", "Package installer used to fetch frida-tools.",
                    "https://pip.pypa.io/", "Runtimes", "System"),
            new tool_def("Node.js", "JavaScript runtime for JS-based tooling.",
                    "https://nodejs.org/", "Runtimes", "System"),
            new tool_def("7-Zip", "High-ratio archiver used for extraction and packaging.",
                    "https://www.7-zip.org/", "Utilities", "Bundled"),
            new tool_def("Notepad++", "Optional external editor for quick smali and manifest edits.",
                    "https://notepad-plus-plus.org/", "Utilities", "System"),
            new tool_def("aircrack-ng", "Wi-Fi security auditing suite.",
                    "https://www.aircrack-ng.org/", "Pentest", "Bundled"),
            new tool_def("hashcat", "GPU-accelerated password recovery.",
                    "https://hashcat.net/hashcat/", "Pentest", "Bundled"),
            new tool_def("hcxdumptool", "Capture packets from WLAN devices.",
                    "https://github.com/ZerBea/hcxdumptool", "Pentest", "Bundled"),
            new tool_def("FlatLaf", "Modern flat look and feel for Swing; powers every theme.",
                    "https://www.formdev.com/flatlaf/", "App stack", "Built-in"),
            new tool_def("OpenJFX", "JavaFX UI toolkit used alongside Swing.",
                    "https://openjfx.io/", "App stack", "Built-in"),
            new tool_def("Gradle", "Build and run automation (needs JDK 21).",
                    "https://gradle.org/", "App stack", "Built-in")
    };

    // ===================== entry point =====================

    public static JComponent build_panel() {
        try {
            long started = System.nanoTime();
            JPanel page = new JPanel();
            page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
            page.setOpaque(false);
            page.setBorder(BorderFactory.createEmptyBorder(12, 14, 16, 14));

            add_block(page, build_hero(), 12);
            add_block(page, build_stats(), 12);
            add_block(page, build_features_section(), 12);
            add_block(page, build_dependencies_section(), 12);
            add_block(page, build_community_section(), 10);
            add_block(page, build_footer(), 0);

            JScrollPane sp = new JScrollPane(new scroll_host(page));
            sp.setBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUnitIncrement(18);
            JPanel root = new JPanel(new BorderLayout());
            root.setOpaque(false);
            root.add(sp, BorderLayout.CENTER);
            log.info("about view built: features=" + features.length + " dependencies=" + tools.length
                    + " ms=" + (System.nanoTime() - started) / 1_000_000);
            return root;
        } catch (Throwable t) {
            log_error("About view failed to build", t);
            JPanel p = new JPanel(new BorderLayout());
            p.setOpaque(false);
            p.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
            p.add(themed_label("The About view failed to load. See the console log for details.", ui_font(Font.PLAIN, 13), true),
                    BorderLayout.NORTH);
            return p;
        }
    }

    private static void add_block(JPanel page, JComponent c, int gap_after) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        page.add(c);
        if (gap_after > 0) page.add(Box.createVerticalStrut(gap_after));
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
        log_ui(context + " - " + (t == null ? "unknown" : t.getClass().getSimpleName() + ": " + t.getMessage()), "error");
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

    private static void open_link(String url) {
        run_safe("open link " + url, () -> {
            if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
                log_ui("Refused to open a non-http link: " + url, "error");
                return;
            }
            genesys.tools.utility_tools.open_in_browser(url);
            log.info("opened link: " + url);
            log_ui("Opening " + url, "info");
        });
    }

    private static void copy_link(String url) {
        run_safe("copy link", () -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(url), null);
            log_ui("Copied link: " + url, "info");
        });
    }

    private static String host_of(String url) {
        try {
            String h = new URI(url).getHost();
            if (h == null) return url;
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception ex) {
            log.log(Level.WARNING, "url parse failed: " + url, ex);
            return url;
        }
    }

    // ===================== paint helpers =====================

    private static Font ui_font(int style, int size) { return new Font(font_ui, style, size); }
    private static Font mono_font(int size) { return new Font(font_mono, Font.PLAIN, size); }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    private static Color blend(Color a, Color b, double t) {
        double k = Math.max(0, Math.min(1, t));
        return new Color(
                (int) Math.round(a.getRed() * (1 - k) + b.getRed() * k),
                (int) Math.round(a.getGreen() * (1 - k) + b.getGreen() * k),
                (int) Math.round(a.getBlue() * (1 - k) + b.getBlue() * k));
    }

    private static Color accent(int i) { return palette[Math.floorMod(i, palette.length)]; }

    private static Graphics2D quality(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    private static JLabel themed_label(String text, Font font, boolean muted) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        l.setForeground(muted ? app_theme.muted() : app_theme.text());
        l.putClientProperty(app_theme.PROP_LABEL_KIND, muted ? app_theme.LABEL_MUTED : app_theme.LABEL_TEXT);
        return l;
    }

    private static int chip_width(String text) {
        Canvas c = new Canvas();
        return c.getFontMetrics(ui_font(Font.BOLD, 10)).stringWidth(text) + 16;
    }

    /** Draws a pill chip at (x, y) and returns its width. */
    private static int draw_chip(Graphics2D g2, String text, int x, int y, Color tint) {
        g2.setFont(ui_font(Font.BOLD, 10));
        FontMetrics fm = g2.getFontMetrics();
        int w = fm.stringWidth(text) + 16, h = 18;
        g2.setColor(alpha(tint, 42));
        g2.fillRoundRect(x, y, w, h, h, h);
        g2.setColor(alpha(tint, 150));
        g2.drawRoundRect(x, y, w - 1, h - 1, h, h);
        g2.setColor(blend(tint, app_theme.text(), 0.55));
        g2.drawString(text, x + 8, y + (h - fm.getHeight()) / 2 + fm.getAscent());
        return w;
    }

    private static String fit_ellipsis(FontMetrics fm, String s, int width) {
        if (fm.stringWidth(s) <= width) return s;
        int dw = fm.stringWidth("...");
        int end = s.length();
        while (end > 0 && fm.stringWidth(s.substring(0, end)) + dw > width) end--;
        return s.substring(0, Math.max(0, end)).trim() + "...";
    }

    private static List<String> wrap_lines(String text, FontMetrics fm, int width, int max_lines) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty() || width <= 0 || max_lines <= 0) return out;
        String[] words = text.trim().split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String trial = cur.length() == 0 ? words[i] : cur + " " + words[i];
            if (cur.length() == 0 || fm.stringWidth(trial) <= width) {
                cur = new StringBuilder(trial);
                continue;
            }
            if (out.size() == max_lines - 1) {
                StringBuilder rest = new StringBuilder(cur);
                for (int j = i; j < words.length; j++) rest.append(' ').append(words[j]);
                out.add(fit_ellipsis(fm, rest.toString(), width));
                return out;
            }
            out.add(fit_ellipsis(fm, cur.toString(), width));
            cur = new StringBuilder(words[i]);
        }
        if (cur.length() > 0) out.add(fit_ellipsis(fm, cur.toString(), width));
        return out;
    }

    private static void bind_activate(JComponent c, Runnable action) {
        c.setFocusable(true);
        c.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "activate");
        c.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "activate");
        c.getActionMap().put("activate", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { run_safe("activate", action); }
        });
        c.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { c.repaint(); }
            @Override public void focusLost(FocusEvent e) { c.repaint(); }
        });
    }

    // ===================== layout primitives =====================

    /** Viewport view pinned to the top that tracks the viewport width. */
    private static final class scroll_host extends JPanel implements Scrollable {
        scroll_host(JComponent inner) {
            super(new BorderLayout());
            setOpaque(false);
            add(inner, BorderLayout.NORTH);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return Math.max(18, (o == SwingConstants.VERTICAL ? r.height : r.width) - 18);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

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

    /** Responsive equal-width grid: column count follows the available width. */
    private static final class wrap_grid_layout implements LayoutManager {
        private final int min_w, gap;
        private int last_w = 0, last_h = -1;

        wrap_grid_layout(int min_w, int gap) {
            this.min_w = min_w;
            this.gap = gap;
        }

        private int avail(Container p) {
            Insets in = p.getInsets();
            int w = p.getWidth() > 0 ? p.getWidth() : (last_w > 0 ? last_w : 900);
            return Math.max(min_w, w - in.left - in.right);
        }

        private int cols(int avail) { return Math.max(1, (avail + gap) / (min_w + gap)); }

        private List<Component> visible(Container p) {
            List<Component> out = new ArrayList<>();
            for (Component c : p.getComponents()) if (c.isVisible()) out.add(c);
            return out;
        }

        private int needed_height(Container p, List<Component> items, int cols) {
            if (items.isEmpty()) return 0;
            int cell_h = 0;
            for (Component c : items) cell_h = Math.max(cell_h, c.getPreferredSize().height);
            int rows = (items.size() + cols - 1) / cols;
            return rows * cell_h + (rows - 1) * gap;
        }

        @Override public void addLayoutComponent(String name, Component comp) { }
        @Override public void removeLayoutComponent(Component comp) { }

        @Override public Dimension preferredLayoutSize(Container p) {
            Insets in = p.getInsets();
            List<Component> items = visible(p);
            int cols = cols(avail(p));
            return new Dimension(min_w + in.left + in.right, needed_height(p, items, cols) + in.top + in.bottom);
        }

        @Override public Dimension minimumLayoutSize(Container p) { return preferredLayoutSize(p); }

        @Override public void layoutContainer(Container p) {
            Insets in = p.getInsets();
            List<Component> items = visible(p);
            int avail = avail(p);
            int cols = cols(avail);
            int cell_w = (avail - gap * (cols - 1)) / cols;
            int cell_h = 0;
            for (Component c : items) cell_h = Math.max(cell_h, c.getPreferredSize().height);
            for (int i = 0; i < items.size(); i++) {
                int r = i / cols, c = i % cols;
                items.get(i).setBounds(in.left + c * (cell_w + gap), in.top + r * (cell_h + gap), cell_w, cell_h);
            }
            last_w = p.getWidth();
            int need = needed_height(p, items, cols);
            if (need != last_h) {
                last_h = need;
                SwingUtilities.invokeLater(p::revalidate);
            }
        }
    }

    private static final class hairline_border extends AbstractBorder {
        @Override public Insets getBorderInsets(Component c) { return new Insets(0, 0, 1, 0); }
        @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setColor(alpha(app_theme.separator(), 110));
                g2.drawLine(x, y + h - 1, x + w - 1, y + h - 1);
            } finally {
                g2.dispose();
            }
        }
    }

    // ===================== custom components =====================

    /** Wrapping text whose height follows its width. */
    private static final class wrap_text extends JComponent {
        private final String text;
        private final Font font;
        private final boolean muted;
        private int shown_lines = -1;

        wrap_text(String text, int size, boolean muted) {
            this.text = text;
            this.font = ui_font(Font.PLAIN, size);
            this.muted = muted;
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        private List<String> lines(int w) {
            return wrap_lines(text, getFontMetrics(font), Math.max(80, w), 1000);
        }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(font);
            int w = getWidth() > 0 ? getWidth() : 640;
            return new Dimension(240, Math.max(1, lines(w).size()) * (fm.getHeight() + 3));
        }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                g2.setFont(font);
                g2.setColor(muted ? app_theme.muted() : app_theme.text());
                FontMetrics fm = g2.getFontMetrics();
                List<String> ls = lines(getWidth());
                int y = fm.getAscent();
                for (String s : ls) {
                    g2.drawString(s, 0, y);
                    y += fm.getHeight() + 3;
                }
                if (ls.size() != shown_lines) {
                    shown_lines = ls.size();
                    SwingUtilities.invokeLater(this::revalidate);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class tag_chip extends JComponent {
        private final String text;
        private final Color tint;

        tag_chip(String text, Color tint) {
            this.text = text;
            this.tint = tint;
            setOpaque(false);
        }

        @Override public Dimension getPreferredSize() { return new Dimension(chip_width(text), 18); }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                draw_chip(g2, text, 0, 0, tint);
            } finally {
                g2.dispose();
            }
        }
    }

    /** Big gradient wordmark. */
    private static final class gradient_title extends JComponent {
        private final String text;
        private final Font font = ui_font(Font.BOLD, 40);

        gradient_title(String text) {
            this.text = text;
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(font);
            return new Dimension(fm.stringWidth(text) + 4, fm.getHeight());
        }
        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                g2.setFont(font);
                FontMetrics fm = g2.getFontMetrics();
                int w = Math.max(1, fm.stringWidth(text));
                g2.setPaint(new LinearGradientPaint(0, 0, w, 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{palette[0], palette[1], palette[2]}));
                g2.drawString(text, 0, fm.getAscent());
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class hero_panel extends JPanel {
        private Dimension cachedPref;

        hero_panel() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        }

        @Override public Dimension getPreferredSize() {
            if (cachedPref == null) {
                Dimension d = super.getPreferredSize();
                cachedPref = new Dimension(Math.max(400, d.width), Math.max(260, d.height));
            }
            return cachedPref;
        }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                int w = getWidth(), h = getHeight();
                RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 2, h - 2, 22, 22);
                Shape old = g2.getClip();
                g2.setColor(alpha(app_theme.text(), 8));
                g2.fill(shape);
                g2.clip(shape);
                g2.setPaint(new LinearGradientPaint(0, 0, w, h, new float[]{0f, 0.5f, 1f},
                        new Color[]{alpha(palette[0], 70), alpha(palette[1], 66), alpha(palette[2], 70)}));
                g2.fillRect(0, 0, w, h);
                float r1 = Math.max(180f, w * 0.35f);
                g2.setPaint(new RadialGradientPaint(w * 0.88f, 0f, r1, new float[]{0f, 1f},
                        new Color[]{alpha(palette[1], 110), alpha(palette[1], 0)}));
                g2.fillRect(0, 0, w, h);
                g2.setPaint(new RadialGradientPaint(w * 0.08f, h, r1 * 0.8f, new float[]{0f, 1f},
                        new Color[]{alpha(palette[0], 90), alpha(palette[0], 0)}));
                g2.fillRect(0, 0, w, h);
                g2.setClip(old);
                g2.setStroke(new BasicStroke(1.4f));
                g2.setPaint(new LinearGradientPaint(0, 0, w, 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{alpha(palette[0], 190), alpha(palette[1], 190), alpha(palette[2], 190)}));
                g2.draw(shape);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class section_heading extends JComponent {
        private final String title, subtitle;
        private final Color a, b;
        private String badge;

        section_heading(String title, String subtitle, int accent_a, int accent_b) {
            this.title = title;
            this.subtitle = subtitle;
            this.a = accent(accent_a);
            this.b = accent(accent_b);
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        void set_badge(String s) {
            badge = s;
            repaint();
        }

        @Override public Dimension getPreferredSize() { return new Dimension(200, 46); }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, 46); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                g2.setPaint(new GradientPaint(0, 4, a, 0, 42, b));
                g2.fillRoundRect(0, 4, 5, 38, 5, 5);
                g2.setFont(ui_font(Font.BOLD, 17));
                g2.setColor(app_theme.text());
                g2.drawString(title, 16, 22);
                g2.setFont(ui_font(Font.PLAIN, 11));
                g2.setColor(app_theme.muted());
                g2.drawString(subtitle, 16, 39);
                if (badge != null) {
                    g2.setFont(ui_font(Font.BOLD, 10));
                    int w = chip_width(badge);
                    draw_chip(g2, badge, getWidth() - w - 2, 10, a);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class stat_tile extends JComponent {
        private final String value, caption;
        private final Color a, b;

        stat_tile(String value, String caption, int accent_a, int accent_b) {
            this.value = value;
            this.caption = caption;
            this.a = accent(accent_a);
            this.b = accent(accent_b);
            setOpaque(false);
        }

        @Override public Dimension getPreferredSize() { return new Dimension(180, 82); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                int w = getWidth(), h = getHeight();
                RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 2, h - 2, 16, 16);
                g2.setColor(alpha(app_theme.text(), 9));
                g2.fill(shape);
                g2.setPaint(new GradientPaint(0, 0, alpha(a, 46), w, h, alpha(b, 12)));
                g2.fill(shape);
                Shape old = g2.getClip();
                g2.clip(shape);
                g2.setPaint(new GradientPaint(0, 0, a, w, 0, b));
                g2.fillRect(0, 0, w, 4);
                g2.setClip(old);
                g2.setColor(alpha(a, 100));
                g2.setStroke(new BasicStroke(1f));
                g2.draw(shape);
                g2.setFont(ui_font(Font.BOLD, 28));
                g2.setColor(blend(a, app_theme.text(), 0.3));
                g2.drawString(value, 18, 44);
                g2.setFont(ui_font(Font.PLAIN, 11));
                g2.setColor(app_theme.muted());
                g2.drawString(caption, 18, 64);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class chip_def {
        final String text;
        final Color tint;

        chip_def(String text, Color tint) {
            this.text = text;
            this.tint = tint;
        }
    }

    /** Fixed-height card with badge, title, wrapped description, chips and an optional link. */
    private static final class info_card extends JComponent {
        private final String title, desc, glyph, footer, url;
        private final Color a, b;
        private final int max_lines, card_h;
        private final List<chip_def> chips;
        private boolean hover;
        private List<String> lines_cache = Collections.emptyList();
        private int lines_w = -1;

        info_card(String title, String desc, String glyph, int accent_a, int accent_b, int max_lines,
                  List<chip_def> chips, String footer, String url, String tip) {
            this.title = title;
            this.desc = desc;
            this.glyph = glyph;
            this.a = accent(accent_a);
            this.b = accent(accent_b);
            this.max_lines = max_lines;
            this.chips = chips;
            this.footer = footer;
            this.url = url;
            this.card_h = 82 + 16 * max_lines;
            setOpaque(false);
            setToolTipText(tip);
            if (url != null) {
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                    @Override public void mousePressed(MouseEvent e) { requestFocusInWindow(); }
                    @Override public void mouseClicked(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) open_link(url);
                    }
                });
                bind_activate(this, () -> open_link(url));
            }
        }

        @Override public Dimension getPreferredSize() { return new Dimension(300, card_h); }
        @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, card_h); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                int w = getWidth(), h = getHeight();
                boolean active = hover || (url != null && isFocusOwner());
                Color text = app_theme.text(), muted = app_theme.muted();
                RoundRectangle2D shape = new RoundRectangle2D.Float(1f, 1f, w - 3, h - 3, 18, 18);

                g2.setColor(alpha(text, 9));
                g2.fill(shape);
                g2.setPaint(new GradientPaint(0, 0, alpha(a, active ? 66 : 40), w, h, alpha(b, active ? 30 : 12)));
                g2.fill(shape);
                Shape old = g2.getClip();
                g2.clip(shape);
                g2.setPaint(new GradientPaint(0, 0, a, w, 0, b));
                g2.fillRect(0, 0, w, 4);
                g2.setClip(old);
                g2.setStroke(new BasicStroke(active ? 2f : 1f));
                g2.setColor(alpha(a, active ? 235 : 95));
                g2.draw(shape);

                // badge
                int bx = 16, by = 20, bs = 40;
                g2.setPaint(new GradientPaint(bx, by, a, bx + bs, by + bs, blend(b, Color.BLACK, 0.15)));
                g2.fillRoundRect(bx, by, bs, bs, 12, 12);
                g2.setFont(ui_font(Font.BOLD, glyph.length() > 1 ? 14 : 18));
                g2.setColor(Color.WHITE);
                FontMetrics gfm = g2.getFontMetrics();
                g2.drawString(glyph, bx + (bs - gfm.stringWidth(glyph)) / 2, by + (bs - gfm.getHeight()) / 2 + gfm.getAscent());

                int tx = bx + bs + 12, tw = w - tx - 16;
                g2.setFont(ui_font(Font.BOLD, 13));
                g2.setColor(text);
                FontMetrics tfm = g2.getFontMetrics();
                g2.drawString(fit_ellipsis(tfm, title, tw), tx, 34);

                Font df = ui_font(Font.PLAIN, 12);
                FontMetrics dfm = g2.getFontMetrics(df);
                if (lines_w != tw) {
                    lines_cache = wrap_lines(desc, dfm, tw, max_lines);
                    lines_w = tw;
                }
                g2.setFont(df);
                g2.setColor(muted);
                int y = 54;
                for (String s : lines_cache) {
                    g2.drawString(s, tx, y);
                    y += 16;
                }

                int row_y = h - 14 - 18;
                int cx = tx;
                for (chip_def c : chips) {
                    int cw = chip_width(c.text);
                    if (cx + cw > w - 12) break;
                    cx += draw_chip(g2, c.text, cx, row_y, c.tint) + 6;
                }
                if (footer != null) {
                    g2.setFont(ui_font(Font.BOLD, 11));
                    FontMetrics ffm = g2.getFontMetrics();
                    String f = footer + " " + arrow;
                    int fw = ffm.stringWidth(f);
                    if (w - 16 - fw > cx) {
                        g2.setColor(blend(a, text, 0.35));
                        g2.drawString(f, w - 16 - fw, row_y + (18 - ffm.getHeight()) / 2 + ffm.getAscent());
                    }
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class filter_chip extends JComponent {
        private final String label;
        private final Color tint;
        private boolean selected;

        filter_chip(String label, Color tint, Runnable on_click) {
            this.label = label;
            this.tint = tint;
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) run_safe("filter chip " + label, on_click);
                }
            });
            bind_activate(this, on_click);
        }

        void set_selected(boolean s) {
            selected = s;
            repaint();
        }

        @Override public Dimension getPreferredSize() { return new Dimension(116, 28); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            try {
                int w = getWidth(), h = getHeight();
                if (selected) {
                    g2.setPaint(new GradientPaint(0, 0, blend(tint, Color.BLACK, 0.1), w, h, blend(tint, Color.BLACK, 0.35)));
                    g2.fillRoundRect(0, 0, w - 1, h - 1, h, h);
                } else {
                    g2.setColor(alpha(tint, 30));
                    g2.fillRoundRect(0, 0, w - 1, h - 1, h, h);
                    g2.setColor(alpha(tint, isFocusOwner() ? 255 : 130));
                    g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);
                }
                g2.setFont(ui_font(Font.BOLD, 11));
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(selected ? Color.WHITE : app_theme.text());
                String s = fit_ellipsis(fm, label, w - 16);
                g2.drawString(s, (w - fm.stringWidth(s)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
            } finally {
                g2.dispose();
            }
        }
    }

    // ===================== sections =====================

    private static String app_version() {
        try {
            return String.valueOf(genesys.constants.APP_VERSION);
        } catch (Throwable t) {
            log_error("Version lookup failed", t);
            return "";
        }
    }

    private static JComponent build_hero() {
        hero_panel hero = new hero_panel();

        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        chips.setOpaque(false);
        chips.setAlignmentX(Component.LEFT_ALIGNMENT);
        String version = app_version();
        if (!version.isEmpty()) chips.add(new tag_chip("v" + version.replaceFirst("^[vV]", ""), palette[0]));
        chips.add(new tag_chip("OPEN SOURCE", palette[4]));
        chips.add(new tag_chip("WINDOWS", palette[5]));
        chips.add(new tag_chip("COMMUNITY RUN", palette[2]));
        chips.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        hero.add(chips);
        hero.add(Box.createVerticalStrut(10));

        hero.add(new gradient_title("A.R.E.K"));
        JLabel sub = themed_label("Windows Android Reverse Engineering Kit", ui_font(Font.BOLD, 15), false);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        hero.add(sub);
        JLabel by = themed_label("by the anvil community", ui_font(Font.PLAIN, 12), true);
        by.setAlignmentX(Component.LEFT_ALIGNMENT);
        hero.add(by);
        hero.add(Box.createVerticalStrut(12));

        hero.add(new wrap_text("An open-source desktop toolkit that puts the whole Android reverse engineering workflow in one "
                + "app: APK decompilation and rebuild, smali/JNI/.so injection, ad and protection scanning, device management, "
                + "native instrumentation and media tooling.", 13, false));
        hero.add(Box.createVerticalStrut(16));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton discord = app_theme.primaryButton("Join Discord");
        discord.setToolTipText(discord_invite_url);
        discord.addActionListener(e -> open_link(discord_invite_url));
        JButton github = app_theme.outlineButton("GitHub");
        github.setToolTipText(github_url);
        github.addActionListener(e -> open_link(github_url));
        JButton credits = app_theme.outlineButton("Credits & Licences");
        credits.addActionListener(e -> run_safe("show credits", main_frame::showCredits));
        actions.add(discord);
        actions.add(github);
        actions.add(credits);
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, actions.getPreferredSize().height + 4));
        hero.add(actions);
        return hero;
    }

    private static JComponent build_stats() {
        int bundled = 0, system = 0;
        for (tool_def t : tools) {
            if ("Bundled".equals(t.kind)) bundled++;
            else if ("System".equals(t.kind)) system++;
        }
        log.info("stats: features=" + features.length + " dependencies=" + tools.length + " bundled=" + bundled + " system=" + system);
        flat_panel grid = new flat_panel(new wrap_grid_layout(170, 10));
        grid.add(new stat_tile(String.valueOf(features.length), "Features", 0, 1));
        grid.add(new stat_tile(String.valueOf(tools.length), "Dependencies", 1, 2));
        grid.add(new stat_tile(String.valueOf(bundled), "Bundled tools", 4, 0));
        grid.add(new stat_tile(String.valueOf(system), "System installs", 3, 7));
        return grid;
    }

    private static JPanel section_card() {
        app_theme.GlassPanel p = new app_theme.GlassPanel(app_theme.glassCardBg(), app_theme.innerBorder(), 14, app_theme.SPACE_8) {
            @Override public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private static JComponent fact_row(String label, String value) {
        JPanel r = new JPanel(new BorderLayout(14, 0)) {
            @Override public Dimension getMaximumSize() { return getPreferredSize(); }
        };
        r.setOpaque(false);
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        r.setBorder(BorderFactory.createCompoundBorder(new hairline_border(), BorderFactory.createEmptyBorder(8, 0, 8, 0)));
        JLabel l = themed_label(label, ui_font(Font.BOLD, 12), true);
        l.setPreferredSize(new Dimension(130, l.getPreferredSize().height));
        l.setVerticalAlignment(SwingConstants.TOP);
        r.add(l, BorderLayout.WEST);
        r.add(new wrap_text(value, 12, false), BorderLayout.CENTER);
        return r;
    }

    private static JComponent build_features_section() {
        JPanel p = section_card();
        section_heading head = new section_heading("Features", "Everything built into the kit", 1, 2);
        head.set_badge(features.length + " FEATURES");
        p.add(head);
        p.add(Box.createVerticalStrut(8));

        flat_panel grid = new flat_panel(new wrap_grid_layout(330, 12));
        for (feature_def f : features) {
            List<chip_def> chips = new ArrayList<>();
            chips.add(new chip_def(f.tag.toUpperCase(Locale.ROOT), accent(f.accent)));
            grid.add(new info_card(f.title, f.desc, f.glyph, f.accent, f.accent + 1, 3, chips, null, null, f.desc));
        }
        p.add(grid);
        return p;
    }

    private static Color install_tint(String kind) {
        switch (kind) {
            case "Bundled": return palette[4];
            case "System": return palette[3];
            default: return palette[5];
        }
    }

    private static int category_accent(String category) {
        for (int i = 0; i < tool_categories.length; i++) {
            if (tool_categories[i].equals(category)) return tool_category_accent[i];
        }
        log.warning("unknown tool category: " + category);
        return 0;
    }

    private static JComponent build_dependencies_section() {
        JPanel p = section_card();
        section_heading head = new section_heading("Dependencies & tools",
                "Every tool and library A.R.E.K relies on - click a card to open its official page", 0, 5);
        head.set_badge(tools.length + " TOOLS");
        p.add(head);
        p.add(Box.createVerticalStrut(8));

        // filter row
        JTextField search = new JTextField(24);
        search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Search tools...");
        search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        JLabel count_label = themed_label("", ui_font(Font.PLAIN, 11), true);
        flat_panel bar = new flat_panel(new BorderLayout(10, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(search);
        bar.add(left, BorderLayout.WEST);
        bar.add(count_label, BorderLayout.EAST);
        p.add(bar);

        String[] selected = {"All"};
        List<filter_chip> chips = new ArrayList<>();
        flat_panel chip_grid = new flat_panel(new wrap_grid_layout(112, 6));
        chip_grid.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));

        flat_panel grid = new flat_panel(new wrap_grid_layout(300, 12));
        List<info_card> cards = new ArrayList<>();
        for (tool_def t : tools) {
            int ca = category_accent(t.category);
            List<chip_def> cd = new ArrayList<>();
            cd.add(new chip_def(t.category.toUpperCase(Locale.ROOT), accent(ca)));
            cd.add(new chip_def(t.kind.toUpperCase(Locale.ROOT), install_tint(t.kind)));
            String host = host_of(t.url);
            cards.add(new info_card(t.name, t.role, t.name.substring(0, 1).toUpperCase(Locale.ROOT), ca, ca + 1, 2,
                    cd, host, t.url, t.name + " - " + t.url));
        }

        JLabel empty = themed_label("No dependencies match your filter.", ui_font(Font.PLAIN, 12), true);
        empty.setAlignmentX(Component.LEFT_ALIGNMENT);
        empty.setBorder(BorderFactory.createEmptyBorder(8, 2, 8, 2));
        empty.setVisible(false);

        Runnable apply = () -> run_safe("filter dependencies", () -> {
            String q = search.getText().trim().toLowerCase(Locale.ROOT);
            String cat = selected[0];
            grid.removeAll();
            int shown = 0;
            for (int i = 0; i < tools.length; i++) {
                boolean cat_ok = "All".equals(cat) || tools[i].category.equals(cat);
                boolean q_ok = q.isEmpty() || tools[i].haystack.contains(q);
                if (cat_ok && q_ok) {
                    grid.add(cards.get(i));
                    shown++;
                }
            }
            count_label.setText(shown + " of " + tools.length);
            empty.setVisible(shown == 0);
            grid.revalidate();
            grid.repaint();
            log.info("dependency filter: category='" + cat + "' query='" + q + "' shown=" + shown);
        });

        List<String> names = new ArrayList<>();
        names.add("All");
        Collections.addAll(names, tool_categories);
        for (String n : names) {
            Color tint = "All".equals(n) ? palette[0] : accent(category_accent(n));
            filter_chip[] holder = new filter_chip[1];
            holder[0] = new filter_chip(n, tint, () -> {
                selected[0] = n;
                for (filter_chip c : chips) c.set_selected(c == holder[0]);
                apply.run();
            });
            holder[0].set_selected("All".equals(n));
            chips.add(holder[0]);
            chip_grid.add(holder[0]);
        }
        p.add(chip_grid);

        Timer debounce = new Timer(120, e -> apply.run());
        debounce.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { debounce.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { debounce.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { debounce.restart(); }
        });

        p.add(grid);
        p.add(empty);
        p.add(Box.createVerticalStrut(10));
        JLabel note = themed_label("Bundled tools ship in ApkBox_Environment/Resources, System tools are detected on your machine, "
                + "Built-in libraries are part of the app. Licences are listed in Credits & Licences.", ui_font(Font.PLAIN, 11), true);
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(note);

        apply.run();
        return p;
    }

    private static JComponent link_row(String label, String url) {
        JPanel r = new JPanel(new BorderLayout(12, 0)) {
            @Override public Dimension getMaximumSize() { return getPreferredSize(); }
        };
        r.setOpaque(false);
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        r.setBorder(BorderFactory.createCompoundBorder(new hairline_border(), BorderFactory.createEmptyBorder(8, 0, 8, 0)));
        JLabel l = themed_label(label, ui_font(Font.BOLD, 12), true);
        l.setPreferredSize(new Dimension(130, l.getPreferredSize().height));
        JLabel u = themed_label(url, mono_font(12), false);
        u.setToolTipText(url);
        JButton copy = app_theme.outlineButton("Copy");
        copy.addActionListener(e -> copy_link(url));
        JButton open = app_theme.outlineButton("Open");
        open.addActionListener(e -> open_link(url));
        JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        east.setOpaque(false);
        east.add(copy);
        east.add(open);
        r.add(l, BorderLayout.WEST);
        r.add(u, BorderLayout.CENTER);
        r.add(east, BorderLayout.EAST);
        return r;
    }

    private static JComponent build_community_section() {
        JPanel p = section_card();
        p.add(new section_heading("Community", "Questions, keys, feature requests and release news", 2, 3));
        p.add(Box.createVerticalStrut(8));

        flat_panel grid = new flat_panel(new wrap_grid_layout(380, 12));
        List<chip_def> dc = new ArrayList<>();
        dc.add(new chip_def("COMMUNITY", palette[2]));
        dc.add(new chip_def("SUPPORT", palette[1]));
        grid.add(new info_card("Join the Discord",
                "Get help, share findings and hear about releases first. Everyone is welcome.",
                "D", 1, 5, 2, dc, host_of(discord_invite_url), discord_invite_url, discord_invite_url));
        List<chip_def> gc = new ArrayList<>();
        gc.add(new chip_def("OPEN SOURCE", palette[4]));
        gc.add(new chip_def("ISSUES & PRS", palette[0]));
        grid.add(new info_card("Source on GitHub",
                "Browse the code, report issues and open pull requests. Contributions are welcome.",
                "G", 4, 0, 2, gc, host_of(github_url), github_url, github_url));
        p.add(grid);
        p.add(Box.createVerticalStrut(10));
        p.add(link_row("Discord invite", discord_invite_url));
        p.add(link_row("GitHub", github_url));
        return p;
    }

    private static JComponent build_footer() {
        String v = app_version();
        JLabel l = themed_label("A.R.E.K" + (v.isEmpty() ? "" : " " + v) + "  \u00b7  by the anvil community  \u00b7  "
                + "every bundled project keeps its own licence", ui_font(Font.PLAIN, 11), true);
        l.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4));
        return l;
    }
}