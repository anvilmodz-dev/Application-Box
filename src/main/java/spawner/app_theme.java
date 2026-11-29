package spawner;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;

/**
 * Single source of truth for the Android Reverse Engineering Kit UI theme.
 *
 * Design principles:
 *  - Every token resolves from the active FlatLaf theme at call time, so
 *    switching themes never leaves unreadable hardcoded pairs behind.
 *  - Structural containers ({@link RoundedCard}, {@link GlassPanel}) and
 *    filled buttons are *refreshable*: {@link #refreshTheme(Container)}
 *    walks the tree and repaints them with the new tokens, so a theme
 *    change applies immediately with no restart.
 *  - A fixed spacing scale keeps margins, gaps and paddings consistent
 *    across every panel so nothing touches a border or gets clipped.
 *  - Layered background depths simulate subtle elevation:
 *      surface (app background) -> panel -> card -> elevated card -> inner card
 *    Cards paint a soft drop-shadow beneath them for immersion.
 *
 * Rule: panels and chrome must use these tokens - never raw
 * `new Color(...)` for foregrounds, backgrounds, or borders.
 */
public final class app_theme {

    private app_theme() { throw new AssertionError("no instances"); }

    // ===================== spacing scale =====================
    public static final int SPACE_4   = 4;
    public static final int SPACE_6   = 6;
    public static final int SPACE_8   = 8;
    public static final int SPACE_10  = 10;
    public static final int SPACE_12  = 12;
    public static final int SPACE_16  = 16;
    public static final int SPACE_18  = 18;
    public static final int SPACE_20  = 20;
    public static final int SPACE_24  = 24;
    public static final int SPACE_28  = 28;
    public static final int SPACE_32  = 32;
    public static final int SPACE_40  = 40;

    public static final Insets CARD_PAD = new Insets(SPACE_16, SPACE_20, SPACE_16, SPACE_20);

    // ===================== brand accents =====================
    public static final Color ACCENT  = new Color(0x7367F0);
    public static final Color ACCENT2 = new Color(0x00CFE8);

    public static final Color GOOD = new Color(0x00C57A);
    public static final Color WARN = new Color(0xE58E00);
    public static final Color BAD  = new Color(0xE5484D);

    public static final String PROP_LABEL_KIND  = "KIT.label.kind";
    public static final String PROP_BUTTON_KIND = "KIT.button.kind";
    public static final String LABEL_TEXT       = "text";
    public static final String LABEL_MUTED      = "muted";
    public static final String LABEL_BRAND      = "brand";
    public static final String LABEL_BRAND2     = "brand2";
    public static final String LABEL_GOOD       = "good";
    public static final String LABEL_WARN       = "warn";
    public static final String LABEL_BAD        = "bad";
    public static final String BTN_PRIMARY      = "primary";
    public static final String BTN_DANGER       = "danger";

    public static Color ui(String key, Color fallback) {
        try {
            Color c = UIManager.getColor(key);
            return c != null ? c : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    // ===================== contrast helpers =====================

    public static double luminance(Color c) {
        if (c == null) return 0.0;
        double r = channel(c.getRed());
        double g = channel(c.getGreen());
        double b = channel(c.getBlue());
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    public static double contrast(Color a, Color b) {
        if (a == null || b == null) return 1.0;
        double la = luminance(a);
        double lb = luminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    public static Color readable(Color fg, Color bg, double minRatio) {
        if (fg == null) return text();
        if (bg == null) return fg;
        Color out = fg;
        Color target = luminance(bg) < 0.5 ? Color.WHITE : Color.BLACK;
        for (int i = 0; i < 20 && contrast(out, bg) < minRatio; i++) {
            out = blend(out, target, 0.12f);
        }
        return out;
    }

    public static Color onSurface(Color c) {
        return readable(c, panelBg(), 4.5);
    }

    /** Contrast-safe variant of a colour drawn on a card/panel surface. */
    public static Color onCard(Color c) {
        return readable(c, cardBg(), 4.5);
    }

    /** Flattens a translucent colour over an opaque one (what the eye actually sees). */
    public static Color flatten(Color c, Color bg) {
        if (c == null) return bg == null ? surfaceBg() : bg;
        if (bg == null) bg = surfaceBg();
        float a = Math.max(0f, Math.min(1f, c.getAlpha() / 255f));
        return new Color(
                Math.round(c.getRed() * a + bg.getRed() * (1 - a)),
                Math.round(c.getGreen() * a + bg.getGreen() * (1 - a)),
                Math.round(c.getBlue() * a + bg.getBlue() * (1 - a)));
    }

    /** A "neutral" colour is grey/white/black - safe to swap for a theme token. */
    public static boolean isNeutral(Color c) {
        if (c == null) return false;
        float[] hsb = Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null);
        return hsb[1] <= 0.14f;
    }

    // ===================== contrast normalisation =====================

    /**
     * The background the user actually sees behind {@code c}: the first opaque
     * ancestor (including non-opaque cards that paint their own fill), falling
     * back to the panel surface.
     */
    public static Color effectiveBackground(Component c) {
        Component cursor = c;
        int guard = 0;
        while (cursor != null && guard++ < 32) {
            if (cursor instanceof RoundedCard rc && rc.bgColor != null) return flatten(rc.bgColor, surfaceBg());
            if (cursor instanceof GlassPanel gp && gp.fill != null) return flatten(gp.fill, surfaceBg());
            if (cursor instanceof JComponent jc && jc.isOpaque() && jc.getBackground() != null) {
                return flatten(jc.getBackground(), surfaceFallback(jc));
            }
            cursor = cursor.getParent();
        }
        return panelBg();
    }

    private static Color surfaceFallback(JComponent c) {
        Color bg = c.getBackground();
        return bg == null || bg.getAlpha() < 255 ? panelBg() : bg;
    }

    /**
     * Repairs low-contrast *neutral* text (greys, white, black) anywhere in the
     * tree. Brand/semantic colours are left alone so intentional accents keep
     * their hue; disabled components are skipped because low contrast is their
     * meaning. Returns the number of colours repaired.
     *
     * <p>Runs after every theme switch and whenever a panel is presented, so text
     * always meets the contrast floor of the active theme.</p>
     */
    public static int normalizeContrast(Container root) {
        if (root == null) return 0;
        return normalizeContrast(root, 0);
    }

    private static int normalizeContrast(Component c, int depth) {
        if (c == null || depth > 40) return 0;
        int fixed = 0;
        if (canHoldText(c) && c.isEnabled() && !Boolean.TRUE.equals(
                c instanceof JComponent jc0 ? jc0.getClientProperty(PROP_KEEP_COLOR) : null)) {
            Color fg = c.getForeground();
            if (fg != null && isNeutral(fg)) {
                Color bg = effectiveBackground(c);
                double ratio = contrast(fg, bg);
                if (ratio < MIN_TEXT_CONTRAST) {
                    // Prefer the theme's own text tokens: a hardcoded grey almost always
                    // means "normal" or "muted" text, and the tokens are already calibrated.
                    Color repaired = nearestToken(fg);
                    if (contrast(repaired, bg) < TARGET_TEXT_CONTRAST) {
                        repaired = readable(fg, bg, TARGET_TEXT_CONTRAST);
                    }
                    if (contrast(repaired, bg) < MIN_TEXT_CONTRAST) {
                        repaired = luminance(bg) < 0.5 ? Color.WHITE : new Color(0x101014);
                    }
                    c.setForeground(repaired);
                    fixed++;
                }
            }
        }
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) fixed += normalizeContrast(child, depth + 1);
        }
        return fixed;
    }

    private static boolean canHoldText(Component c) {
        return c instanceof JLabel || c instanceof AbstractButton || c instanceof javax.swing.text.JTextComponent
                || c instanceof JTabbedPane || c instanceof JToolTip;
    }

    /**
     * The theme token closest to a given colour: muted() for "secondary" greys,
     * text() for everything else. Keeps the repair looking like the theme instead
     * of a random mid-grey.
     */
    private static Color nearestToken(Color fg) {
        Color mutedToken = muted();
        Color textToken = text();
        double mutedDelta = Math.abs(luminance(fg) - luminance(mutedToken));
        double textDelta = Math.abs(luminance(fg) - luminance(textToken));
        return mutedDelta <= textDelta ? mutedToken : textToken;
    }

    /** WCAG body-text floor/ceiling used by the normaliser. */
    public static final double MIN_TEXT_CONTRAST = 4.0;
    public static final double TARGET_TEXT_CONTRAST = 4.5;
    public static final String PROP_KEEP_COLOR = "KIT.keep.color";

    /** Logs every remaining low-contrast text pair (developer colour sanity pass). */
    public static int auditContrast(Container root, String tag) {
        return auditContrast(root, tag, 0);
    }

    private static int auditContrast(Component c, String tag, int depth) {
        if (c == null || depth > 40) return 0;
        int bad = 0;
        if (canHoldText(c) && c.isEnabled() && c.isVisible()) {
            Color fg = c.getForeground();
            if (fg != null) {
                Color bg = effectiveBackground(c);
                double ratio = contrast(fg, bg);
                if (ratio < MIN_TEXT_CONTRAST) {
                    bad++;
                    if (bad <= 12) {
                        System.out.println("[color] " + tag + ": " + c.getClass().getSimpleName()
                                + " fg=" + hex(fg) + " bg=" + hex(bg)
                                + " contrast=" + String.format(java.util.Locale.ROOT, "%.2f", ratio));
                    }
                }
            }
        }
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) bad += auditContrast(child, tag, depth + 1);
        }
        return bad;
    }

    // ===================== layered background depths =====================

    public static Color surfaceBg() {
        return ui("Panel.background", new Color(22, 24, 32));
    }

    public static Color panelBg() {
        Color base = ui("Panel.background", new Color(22, 24, 32));
        return isDark() ? blend(base, new Color(10, 12, 18), 0.10f)
                        : blend(base, Color.WHITE, 0.06f);
    }

    public static Color cardBg() {
        Color base = UIManager.getColor("TextField.background");
        if (base == null) base = panelBg();
        return isDark() ? blend(base, new Color(10, 12, 18), 0.14f)
                        : blend(base, Color.WHITE, 0.10f);
    }

    public static Color elevatedBg() {
        return isDark() ? blend(cardBg(), new Color(10, 12, 18), 0.08f)
                        : blend(cardBg(), Color.WHITE, 0.05f);
    }

    public static Color innerCardBg() {
        Color base = UIManager.getColor("TextField.background");
        if (base == null) base = cardBg();
        return isDark() ? blend(base, new Color(10, 12, 18), 0.06f)
                        : blend(base, Color.WHITE, 0.04f);
    }

    public static Color separator() {
        return ui("Separator.foreground", new Color(60, 63, 65));
    }

    public static Color shadowColor() {
        return new Color(0, 0, 0, isDark() ? 70 : 45);
    }

    public static Color withAlpha(Color c, int alpha) {
        if (c == null) return new Color(108, 92, 231, alpha);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(),
                Math.max(0, Math.min(255, alpha)));
    }

    public static Color accentBorder() {
        return withAlpha(accent(), 55);
    }

    public static Color innerBorder() {
        return withAlpha(accent(), 28);
    }

    public static Color strongBorder() {
        return withAlpha(accent(), 100);
    }

    public static Color glassPanelBg() {
        return withAlpha(panelBg(), 205);
    }

    public static Color glassCardBg() {
        Color base = UIManager.getColor("TextField.background");
        if (base == null) base = cardBg();
        return withAlpha(base, 225);
    }

    public static Color blend(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    public static boolean isDark() {
        try {
            Color bg = UIManager.getColor("Panel.background");
            Color fg = UIManager.getColor("Label.foreground");
            if (bg == null || fg == null) return true;
            return luminance(bg) < luminance(fg);
        } catch (Exception e) {
            return true;
        }
    }

    public static Color brand() {
        return onSurface(accent());
    }

    public static Color brand2() {
        return onSurface(accent2());
    }

    public static Color good() { return onSurface(GOOD); }
    public static Color warn() { return onSurface(WARN); }
    public static Color bad()  { return onSurface(BAD); }

    // ===================== console palette =====================

    private static Color logSurface() {
        Color c = UIManager.getColor("TextPane.background");
        if (c == null) c = UIManager.getColor("TextField.background");
        return c == null ? surfaceBg() : c;
    }

    private static Color logColor(Color c, double min) {
        return readable(c, logSurface(), min);
    }

    public static Color logDebug()     { return logColor(new Color(0x9AA0A6), 4.5); }
    public static Color logImportant() { return logColor(WARN, 4.5); }
    public static Color logResult()    { return logColor(GOOD, 4.5); }
    public static Color logWarning()   { return logColor(new Color(0xF0A020), 4.5); }
    public static Color logError()     { return logColor(BAD, 4.5); }
    public static Color logAi()        { return logColor(ACCENT2, 4.5); }
    public static Color logInfo()      { return logColor(new Color(0x4F8EF7), 4.5); }
    public static Color logNote()      { return logColor(new Color(0x8C8C96), 4.5); }

    // ===================== theme refresh =====================

    public static void refreshTheme(Container root) {
        if (root == null) return;
        for (Component c : root.getComponents()) {
            if (c instanceof RoundedCard rc) {
                rc.refreshColors();
            } else if (c instanceof GlassPanel gp) {
                gp.refreshColors();
            } else if (c instanceof JLabel lbl) {
                String kind = (String) lbl.getClientProperty(PROP_LABEL_KIND);
                if (kind != null) {
                    lbl.setForeground(resolveLabelColor(kind));
                }
            } else if (c instanceof JButton btn) {
                String kind = (String) btn.getClientProperty(PROP_BUTTON_KIND);
                if (BTN_PRIMARY.equals(kind)) {
                    applyPrimaryStyle(btn, btn.getText());
                } else if (BTN_DANGER.equals(kind)) {
                    applyDangerStyle(btn, btn.getText());
                }
            }
            if (c instanceof Container) {
                refreshTheme((Container) c);
            }
        }
        // Second pass: repair any neutral text that would be unreadable on the new theme.
        int repaired = normalizeContrast(root);
        if (repaired > 0) System.out.println("[color] normalized " + repaired + " low-contrast text colour(s) after theme change");
        root.revalidate();
        root.repaint();
    }

    private static Color resolveLabelColor(String kind) {
        return switch (kind) {
            case LABEL_MUTED  -> muted();
            case LABEL_BRAND  -> brand();
            case LABEL_BRAND2 -> brand2();
            case LABEL_GOOD   -> good();
            case LABEL_WARN   -> warn();
            case LABEL_BAD    -> bad();
            default           -> text();
        };
    }

    public static Color text() {
        return readable(ui("Label.foreground", new Color(220, 225, 235)), panelBg(), 7.0);
    }

    /**
     * Secondary text at WCAG AA body contrast on every theme, so hints and
     * labels stay readable on both light and dark surfaces.
     */
    public static Color muted() {
        return readable(ui("Label.disabledForeground", new Color(130, 135, 160)), panelBg(), 4.5);
    }

    public static Color accent() {
        Color c = quietColor("Component.accentColor");
        if (c == null) c = quietColor("Button.default.background");
        return c != null ? c : ACCENT;
    }

    public static Color accent2() {
        Color c = quietColor("TabbedPane.underlineColor");
        if (c == null) c = quietColor("ProgressBar.foreground");
        if (c == null) c = quietColor("Slider.thumbColor");
        return c != null ? c : ACCENT2;
    }

    private static Color quietColor(String key) {
        try {
            return UIManager.getColor(key);
        } catch (Exception e) {
            return null;
        }
    }

    public static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static void applyPrimaryStyle(JButton b, String text) {
        Color bg = accent();
        Color fg = isDark() ? Color.WHITE : new Color(0x101014);
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 10; background: " + hex(bg) + "; foreground: " + hex(fg) + "; focusWidth: 0");
        b.setFocusPainted(false);
    }

    private static void applyDangerStyle(JButton b, String text) {
        Color bg = BAD;
        Color fg = isDark() ? Color.WHITE : new Color(0x101014);
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 10; background: " + hex(bg) + "; foreground: " + hex(fg) + "; focusWidth: 0");
        b.setFocusPainted(false);
    }

    // ===================== shared components =====================

    public static class RoundedCard extends JPanel {
        private final int arc;
        private Color bgColor;
        private Color borderColor;
        private boolean elevated;

        public RoundedCard(int arc, Color bgColor, Color borderColor) {
            this(arc, bgColor, borderColor, false, CARD_PAD);
        }

        public RoundedCard(int arc, Color bgColor, Color borderColor, boolean elevated) {
            this(arc, bgColor, borderColor, elevated, CARD_PAD);
        }

        public RoundedCard(int arc, Color bgColor, Color borderColor, int padTop,
                           int padLeft, int padBottom, int padRight) {
            this(arc, bgColor, borderColor, false,
                    new Insets(padTop, padLeft, padBottom, padRight));
        }

        public RoundedCard(int arc, Color bgColor, Color borderColor, boolean elevated, Insets pad) {
            super(new BorderLayout(SPACE_10, SPACE_10));
            this.arc = arc;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
            this.elevated = elevated;
            setOpaque(false);
            setBackground(bgColor);
            setBorder(new EmptyBorder(pad.top, pad.left, pad.bottom, pad.right));
        }

        public void setElevated(boolean elevated) {
            this.elevated = elevated;
            repaint();
        }

        public void refreshColors() {
            this.bgColor = cardBg();
            this.borderColor = accentBorder();
            setBackground(bgColor);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            if (elevated) {
                g2.setColor(shadowColor());
                int shadowOffset = 2;
                g2.fillRoundRect(shadowOffset, shadowOffset,
                        getWidth() - shadowOffset, getHeight() - shadowOffset, arc, arc);
            }

            g2.setColor(getBackground());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.setStroke(new BasicStroke(1.2f));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class GlassPanel extends JPanel {
        private final int arc;
        private Color fill;
        private Color border;

        public GlassPanel(Color fill, Color border, int arc, int pad) {
            this.arc = arc;
            this.fill = fill;
            this.border = border;
            setOpaque(false);
            setBorder(new EmptyBorder(pad, pad, pad, pad));
        }

        public void refreshColors() {
            this.fill = glassCardBg();
            this.border = innerBorder();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            if (border != null) {
                g2.setColor(border);
                g2.setStroke(new BasicStroke(1.0f));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static RoundedCard card(String title, JComponent inner) {
        try { inner.setOpaque(false); } catch (Exception ignored) {}
        RoundedCard frame = new RoundedCard(16, cardBg(), accentBorder(), true, CARD_PAD);
        JLabel frameTitle = new JLabel(title);
        frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 17));
        frameTitle.setForeground(text());
        frameTitle.putClientProperty(PROP_LABEL_KIND, LABEL_TEXT);
        frameTitle.setBorder(new EmptyBorder(0, 0, SPACE_8, 0));
        frame.add(frameTitle, BorderLayout.NORTH);
        frame.add(inner, BorderLayout.CENTER);
        return frame;
    }

    public static RoundedCard elevatedCard(String title, JComponent inner) {
        RoundedCard c = card(title, inner);
        c.setElevated(true);
        c.setBorder(new EmptyBorder(SPACE_20, SPACE_24, SPACE_20, SPACE_24));
        return c;
    }

    public static RoundedCard innerCard(String title, JComponent inner) {
        try { inner.setOpaque(false); } catch (Exception ignored) {}
        RoundedCard frame = new RoundedCard(12, innerCardBg(), innerBorder(), false, CARD_PAD);
        if (title != null && !title.isEmpty()) {
            JLabel frameTitle = new JLabel(title);
            frameTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
            frameTitle.setForeground(text());
            frameTitle.putClientProperty(PROP_LABEL_KIND, LABEL_TEXT);
            frameTitle.setBorder(new EmptyBorder(0, 0, SPACE_6, 0));
            frame.add(frameTitle, BorderLayout.NORTH);
        }
        frame.add(inner, BorderLayout.CENTER);
        return frame;
    }

    public static JLabel titleLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("Segoe UI", Font.BOLD, 17));
        l.setForeground(text());
        l.putClientProperty(PROP_LABEL_KIND, LABEL_TEXT);
        return l;
    }

    public static JLabel hintLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        l.setForeground(muted());
        l.putClientProperty(PROP_LABEL_KIND, LABEL_MUTED);
        return l;
    }

    public static JLabel sectionTitle(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        l.setForeground(text());
        l.putClientProperty(PROP_LABEL_KIND, LABEL_TEXT);
        return l;
    }

    public static JComponent divider() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(0, 1));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        p.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, separator()));
        return p;
    }

    public static GlassPanel glassPanel() {
        return new GlassPanel(glassPanelBg(), accentBorder(), 18, SPACE_12);
    }

    public static GlassPanel glassCard() {
        return new GlassPanel(glassCardBg(), innerBorder(), 14, SPACE_8);
    }

    public static JPanel titledGlassCard(String title) {
        GlassPanel p = glassCard();
        p.setLayout(new BorderLayout(0, SPACE_6));
        JLabel t = sectionTitle(title);
        p.add(t, BorderLayout.NORTH);
        return p;
    }

    public static JButton outlineButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setMargin(new Insets(SPACE_6, SPACE_16, SPACE_6, SPACE_16));
        // FlatButtonUI style keys: arc, borderWidth, borderColor, foreground, focusWidth, background.
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE, "arc: 10; borderWidth: 2; borderColor: $Component.accentColor; foreground: $Component.accentColor; focusWidth: 0; background: null;");
        b.setFocusPainted(false);
        return b;
    }

    public static JButton miniButton(String text) {
        JButton b = outlineButton(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        b.setMargin(new Insets(SPACE_4, SPACE_10, SPACE_4, SPACE_10));
        return b;
    }

    public static JButton primaryButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.BOLD, 11));
        b.setMargin(new Insets(SPACE_6, SPACE_18, SPACE_6, SPACE_18));
        b.putClientProperty(PROP_BUTTON_KIND, BTN_PRIMARY);
        applyPrimaryStyle(b, text);
        b.setFocusPainted(false);
        return b;
    }

    public static JButton dangerButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setMargin(new Insets(SPACE_6, SPACE_18, SPACE_6, SPACE_18));
        b.putClientProperty(PROP_BUTTON_KIND, BTN_DANGER);
        applyDangerStyle(b, text);
        b.setFocusPainted(false);
        return b;
    }
}
