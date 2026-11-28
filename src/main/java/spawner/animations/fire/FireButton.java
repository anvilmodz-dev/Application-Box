package spawner.animations.fire;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

import static genesys.tools.utility_tools.areAnimationsEnabled;

/**
 * Full-surface animated fire treatment for the Decompile JButton.
 *
 * The installed Swing/FlatLaf UI delegate paints the normal button first.
 * This class then layers a clipped, animated fire surface over the entire face:
 * molten colour, rolling flame bands, individual flame tongues, heat shimmer,
 * glowing embers and a hot rim. The label is redrawn above the effect.
 *
 * Start the animation when decompilation begins; stop it when the operation
 * completes, fails or is cancelled.
 */
public class FireButton extends JButton {
    private static final long serialVersionUID = 1L;

    private static final int TIMER_DELAY_MS = 30;
    private static final int MAX_EMBERS = 110;
    private static final int EMBER_LIFETIME = 58;
    private static final float CORNER_RADIUS = 12f;
    private static final Random RANDOM = new Random();

    private static final class Ember {
        float x, y, vx, vy, size;
        int age, life;
        final Color color;
        final float phase;

        Ember(float x, float y, float vx, float vy, float size, Color color) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.size = size;
            this.color = color;
            this.phase = RANDOM.nextFloat() * (float) (Math.PI * 2);
            this.life = EMBER_LIFETIME + RANDOM.nextInt(20);
        }
    }

    private final Timer animationTimer;
    private final List<Ember> embers = new ArrayList<>(MAX_EMBERS);
    private boolean active;
    private int frame;

    public FireButton(String text) {
        super(text);
        setOpaque(false);
        setFocusPainted(false);
        setRolloverEnabled(true);

        animationTimer = new Timer(TIMER_DELAY_MS, (ActionEvent e) -> tick());
        animationTimer.setCoalesce(true);
    }

    /** Begin the continuous burning animation. Safe to call from any thread. */
    public void start() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::start);
            return;
        }
        if (!areAnimationsEnabled()) {
            repaint();
            return;
        }
        active = true;
        if (!animationTimer.isRunning()) {
            frame = 0;
            embers.clear();
            animationTimer.start();
        }
        repaint();
    }

    /** Stop the animation and clear its particles. Safe to call from any thread. */
    public void stop() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::stop);
            return;
        }
        active = false;
        animationTimer.stop();
        embers.clear();
        repaint();
    }

    public boolean isAnimating() {
        return active && animationTimer.isRunning();
    }

    private void tick() {
        if (!active || !areAnimationsEnabled()) {
            animationTimer.stop();
            repaint();
            return;
        }

        frame++;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Spawn across the full width so the fire never collapses to one spot.
        int count = Math.max(2, Math.min(7, w / 90));
        for (int i = 0; i < count && embers.size() < MAX_EMBERS; i++) {
            float x = RANDOM.nextFloat() * w;
            float y = h * (0.20f + RANDOM.nextFloat() * 0.80f);
            float vx = (RANDOM.nextFloat() - 0.5f) * 1.1f;
            float vy = -(0.7f + RANDOM.nextFloat() * 1.8f);
            float size = 1.5f + RANDOM.nextFloat() * 3.5f;
            Color c = RANDOM.nextBoolean()
                    ? new Color(255, 205, 75) : new Color(255, 105, 20);
            embers.add(new Ember(x, y, vx, vy, size, c));
        }

        Iterator<Ember> it = embers.iterator();
        while (it.hasNext()) {
            Ember p = it.next();
            p.age++;
            p.x += p.vx + (float) Math.sin(frame * 0.12f + p.phase) * 0.4f;
            p.y += p.vy;
            p.vy -= 0.012f;
            p.size *= 0.986f;
            if (p.age >= p.life || p.size < 0.45f || p.y < -8) it.remove();
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (!active || !areAnimationsEnabled() || getWidth() < 2 || getHeight() < 2) return;

        Graphics2D g = (Graphics2D) graphics.create();
        try {
            configure(g);
            int w = getWidth();
            int h = getHeight();
            float pulse = 0.5f + 0.5f * (float) Math.sin(frame * 0.105f);

            Shape face = new RoundRectangle2D.Float(
                    1.5f, 1.5f, w - 3f, h - 3f, CORNER_RADIUS, CORNER_RADIUS);
            g.clip(face);

            paintMoltenSurface(g, w, h, pulse);
            paintFlameWaves(g, w, h, pulse);
            paintFlameTongues(g, w, h, pulse);
            paintHeatShimmer(g, w, h);
            paintEmbers(g);

            // Uniform inset rim: the stroke remains inside the rounded clip.
            g.setComposite(AlphaComposite.SrcOver);
            g.setStroke(new java.awt.BasicStroke(1.25f));
            g.setColor(new Color(255, 185, 70, 155 + (int) (65 * pulse)));
            g.draw(new RoundRectangle2D.Float(
                    2f, 2f, w - 4f, h - 4f, CORNER_RADIUS - 1, CORNER_RADIUS - 1));
        } finally {
            g.dispose();
        }

        // Keep the label crisp and above the animated fire.
        Graphics2D label = (Graphics2D) graphics.create();
        try {
            configure(label);
            paintLabel(label);
        } finally {
            label.dispose();
        }
    }

    private static void configure(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private void paintMoltenSurface(Graphics2D g, int w, int h, float pulse) {
        // A continuous, translucent hot surface across the complete button face.
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.84f));
        g.setPaint(new GradientPaint(
                0, 0, new Color(105, 16, 3, 238),
                0, h, new Color(35, 7, 3, 245)));
        g.fillRect(0, 0, w, h);

        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.50f));
        g.setPaint(new GradientPaint(
                0, 0, new Color(255, 54, 0, 80),
                0, h, new Color(255, 148, 12, 210)));
        g.fillRect(0, 0, w, h);

        // Subtle, moving bands make the face look incandescent rather than flat.
        for (int band = 0; band < 3; band++) {
            float y = h * (0.22f + band * 0.25f)
                    + (float) Math.sin(frame * 0.075f + band * 2.2f) * h * 0.06f;
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.13f));
            g.setPaint(new GradientPaint(
                    0, y - h * 0.12f, new Color(255, 225, 95, 0),
                    0, y + h * 0.12f, new Color(255, 180, 25, 190)));
            g.fillRect(0, Math.max(0, (int) (y - h * 0.12f)), w,
                    Math.max(1, (int) (h * 0.24f)));
        }

        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.16f + 0.08f * pulse));
        g.setPaint(new GradientPaint(0, 0, new Color(255, 110, 0, 0),
                0, h, new Color(255, 205, 55, 190)));
        g.fillRect(0, 0, w, h);
    }

    private void paintFlameWaves(Graphics2D g, int w, int h, float pulse) {
        // Four broad, independently moving flame layers span the whole width.
        for (int layer = 0; layer < 4; layer++) {
            float amplitude = h * (0.15f + layer * 0.035f);
            float baseY = h * (0.78f - layer * 0.075f);
            float speed = 0.065f + layer * 0.021f;

            Path2D wave = new Path2D.Float();
            wave.moveTo(0, h);
            for (int x = 0; x <= w + 8; x += 8) {
                float a = (float) Math.sin(x * (0.024f + layer * 0.003f)
                        + frame * speed + layer);
                float b = (float) Math.sin(x * 0.069f - frame * speed * 1.8f + layer * 2.1f);
                float y = baseY - amplitude * (0.55f * a + 0.25f * b + 0.25f);
                y -= pulse * h * 0.035f;
                wave.lineTo(x, y);
            }
            wave.lineTo(w, h);
            wave.closePath();

            Color upper = layer == 0 ? new Color(255, 207, 50, 225)
                    : layer == 1 ? new Color(255, 126, 12, 205)
                    : layer == 2 ? new Color(238, 52, 3, 180)
                    : new Color(255, 235, 135, 135);
            Color lower = new Color(115, 8, 0, 25);

            g.setComposite(AlphaComposite.SrcOver);
            g.setPaint(new GradientPaint(0, baseY - amplitude, upper, 0, h, lower));
            g.fill(wave);
        }
    }

    private void paintFlameTongues(Graphics2D g, int w, int h, float pulse) {
        // Individually flickering tongues are distributed edge-to-edge.
        int spacing = Math.max(12, w / 27);
        for (int x = -spacing; x < w + spacing; x += spacing) {
            float phase = x * 0.17f;
            float flicker = 0.5f + 0.5f * (float) Math.sin(frame * 0.19f + phase);
            float flameHeight = h * (0.22f + 0.34f * flicker + 0.05f * pulse);
            float flameWidth = spacing * (0.42f + 0.28f * flicker);
            float lean = (float) Math.sin(frame * 0.13f + phase) * spacing * 0.34f;
            float baseY = h * (0.94f - 0.10f * flicker);

            Path2D flame = new Path2D.Float();
            flame.moveTo(x - flameWidth * 0.5f, baseY);
            flame.curveTo(x - flameWidth * 0.95f, baseY - flameHeight * 0.36f,
                    x + lean - flameWidth * 0.18f, baseY - flameHeight * 0.77f,
                    x + lean, baseY - flameHeight);
            flame.curveTo(x + lean + flameWidth * 0.42f, baseY - flameHeight * 0.70f,
                    x + flameWidth * 0.90f, baseY - flameHeight * 0.35f,
                    x + flameWidth * 0.5f, baseY);
            flame.closePath();

            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                    0.32f + 0.30f * flicker));
            g.setPaint(new GradientPaint(x, baseY, new Color(245, 43, 0, 230),
                    x + lean, baseY - flameHeight, new Color(255, 218, 80, 190)));
            g.fill(flame);

            Path2D core = new Path2D.Float();
            core.moveTo(x - flameWidth * 0.18f, baseY);
            core.curveTo(x - flameWidth * 0.25f, baseY - flameHeight * 0.30f,
                    x + lean - flameWidth * 0.06f, baseY - flameHeight * 0.62f,
                    x + lean, baseY - flameHeight * 0.78f);
            core.curveTo(x + lean + flameWidth * 0.20f, baseY - flameHeight * 0.50f,
                    x + flameWidth * 0.25f, baseY - flameHeight * 0.23f,
                    x + flameWidth * 0.18f, baseY);
            core.closePath();

            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                    0.20f + 0.25f * flicker));
            g.setPaint(new GradientPaint(0, baseY, new Color(255, 183, 24, 220),
                    0, baseY - flameHeight, new Color(255, 250, 185, 150)));
            g.fill(core);
        }
    }

    private void paintHeatShimmer(Graphics2D g, int w, int h) {
        g.setStroke(new java.awt.BasicStroke(1f));
        for (int i = 0; i < 7; i++) {
            float phase = frame * 0.11f + i * 1.7f;
            int y = (int) (h * (0.15f + i * 0.11f)
                    + Math.sin(phase) * Math.max(1, h * 0.035f));
            int offset = (int) (Math.sin(phase * 0.7f) * 5);
            int alpha = 18 + (int) (20 * (0.5 + 0.5 * Math.sin(phase)));
            g.setComposite(AlphaComposite.SrcOver);
            g.setColor(new Color(255, 218, 135, alpha));
            g.drawLine(offset, y, w - offset, y);
        }
    }

    private void paintEmbers(Graphics2D g) {
        for (Ember p : embers) {
            float fade = Math.max(0f, 1f - p.age / (float) p.life);
            float radius = p.size * (0.65f + 0.35f * fade);

            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, fade * 0.24f));
            g.setColor(new Color(255, 90, 8));
            g.fill(new Ellipse2D.Float(p.x - radius, p.y + radius,
                    radius * 2.2f, radius * 4f));

            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, fade));
            g.setColor(p.color);
            g.fill(new Ellipse2D.Float(p.x - radius / 2f, p.y - radius / 2f,
                    radius, radius));

            g.setColor(new Color(255, 245, 185, (int) (fade * 190)));
            g.fill(new Ellipse2D.Float(p.x - radius * 0.16f, p.y - radius * 0.16f,
                    Math.max(1f, radius * 0.32f), Math.max(1f, radius * 0.32f)));
        }
    }

    /** Redraw a crisp label above the translucent animated surface. */
    private void paintLabel(Graphics2D g) {
        String text = getText();
        if (text == null || text.isEmpty() || text.regionMatches(true, 0, "<html>", 0, 6)) {
            return;
        }

        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        int textWidth = fm.stringWidth(text);
        int x;
        switch (getHorizontalAlignment()) {
            case CENTER:
                x = (getWidth() - textWidth) / 2;
                break;
            case RIGHT:
            case TRAILING:
                x = getWidth() - getInsets().right - textWidth;
                break;
            default:
                x = getInsets().left;
        }

        int y;
        switch (getVerticalAlignment()) {
            case TOP:
                y = getInsets().top + fm.getAscent();
                break;
            case BOTTOM:
                y = getHeight() - getInsets().bottom - fm.getDescent();
                break;
            default:
                y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
        }

        g.setColor(new Color(45, 5, 0, 225));
        g.drawString(text, x + 1, y + 1);
        g.setColor(getForeground() != null ? getForeground() : Color.WHITE);
        g.drawString(text, x, y);
    }

    @Override
    public void removeNotify() {
        animationTimer.stop();
        super.removeNotify();
    }
}
