package spawner.animations;

import spawner.app_theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Gritty hiphop / Dark Souls style press effect for buttons.
 *
 * Wraps a JButton in a custom subclass that, on press, spawns a short burst of
 * dark pixel shards scattering outward with gravity and jitter. The effect
 * paints over the button face so it never clips outside the card.
 *
 * Usage:
 *   JButton b = gritty_button("Decompile");
 *   gritty_press.apply(b);   // optional: re-apply / configure
 */
public final class gritty_press {

    private gritty_press() {}

    private static final Random RNG = new Random();
    private static final int PARTICLE_LIFE = 14;

    /** A single scattering pixel shard. */
    private static class Shard {
        float x, y;
        float vx, vy;
        int life;
        Color color;

        Shard(float x, float y, float vx, float vy, Color color) {
            this.x = x; this.y = y;
            this.vx = vx; this.vy = vy;
            this.life = PARTICLE_LIFE;
            this.color = color;
        }
    }

    /** JButton subclass that paints a gritty press burst on top of itself. */
    public static class gritty_button extends JButton {
        private final List<Shard> shards = new ArrayList<>();
        private final Timer burst = new Timer(16, null);

        public gritty_button(String text) {
            super(text);
            setOpaque(false);
            burst.addActionListener((ActionEvent e) -> {
                boolean any = false;
                for (Shard s : shards) {
                    s.x += s.vx;
                    s.y += s.vy;
                    s.vy += 0.18f;
                    s.life--;
                    if (s.life > 0) any = true;
                }
                shards.removeIf(s -> s.life <= 0);
                if (!any) burst.stop();
                repaint();
            });
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) {
                    if (!isEnabled()) return;
                    int cx = e.getX();
                    int cy = e.getY();
                    Color[] palette = {
                        new Color(0x5b3a96), new Color(0x8e44ad), new Color(0x6c3483),
                        new Color(0x7f8c8d), new Color(0x95a5a6), new Color(0xbdc3c7),
                        new Color(0xf1c40f), new Color(0xf39c12)
                    };
                    int count = 12 + RNG.nextInt(10);
                    for (int i = 0; i < count; i++) {
                        float angle = RNG.nextFloat() * (float) Math.PI * 2f;
                        float speed = 2f + RNG.nextFloat() * 6f;
                        shards.add(new Shard(
                                cx, cy,
                                (float) Math.cos(angle) * speed,
                                (float) Math.sin(angle) * speed,
                                palette[RNG.nextInt(palette.length)]
                        ));
                    }
                    if (!burst.isRunning()) burst.start();
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Draw the accent border inset by half the stroke width so the
            // full stroke thickness fits inside the component bounds and is
            // not clipped on any side (bottom especially).
            float strokeW = 2f;
            float inset = strokeW / 2f;
            int w = getWidth();
            int h = getHeight();
            float arc = 10f;
            float x = inset;
            float y = inset;
            float rw = w - 2f * inset;
            float rh = h - 2f * inset;
            float rad = arc - inset * 2f;
            if (rad < 0f) rad = 0f;

            g2.setColor(app_theme.accent());
            g2.setStroke(new BasicStroke(strokeW));
            g2.drawRoundRect((int) Math.round(x), (int) Math.round(y),
                    (int) Math.round(rw), (int) Math.round(rh),
                    (int) Math.round(rad), (int) Math.round(rad));

            // Gritty press particles on top.
            if (!shards.isEmpty()) {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                for (Shard s : shards) {
                    float alpha = s.life / (float) PARTICLE_LIFE;
                    g2.setColor(new Color(
                            s.color.getRed(), s.color.getGreen(), s.color.getBlue(),
                            (int) (alpha * 255)));
                    g2.fillRect((int) s.x, (int) s.y, 3, 3);
                }
            }
            g2.dispose();
        }
    }

    /**
     * Convenience: create a gritty-styled outline button with the press burst.
     */
    public static JButton grittyOutlineButton(String text) {
        JButton b = new gritty_button(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setMargin(new Insets(app_theme.SPACE_6, app_theme.SPACE_16, app_theme.SPACE_6, app_theme.SPACE_16));
        // Match outlineButton so all outline buttons share one consistent look.
        Color ac = app_theme.accent();
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 10; foreground: $Component.accentColor; focusWidth: 0; background: null;");
        b.setFocusPainted(false);
        return b;
    }
}
