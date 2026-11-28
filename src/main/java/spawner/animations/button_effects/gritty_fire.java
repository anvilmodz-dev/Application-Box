package spawner.animations.button_effects;

import spawner.app_theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static genesys.tools.utility_tools.areAnimationsEnabled;

/**
 * Gritty fire animation for the Decompile button.
 *
 * Embers rise from the bottom of the button, flickering and drifting upward,
 * with occasional sparks bursting. The effect shows progression: as the
 * decompile runs longer, more embers spawn and they rise higher.
 *
 * Only active when animations are enabled in Settings.
 */
public final class gritty_fire {

    private gritty_fire() {}

    private static final Random RNG = new Random();
    private static final int PARTICLE_LIFE = 40;

    /** A single fire ember particle that drifts upward and flickers. */
    private static class Ember {
        float x, y;
        float vx, vy;
        int life;
        Color color;
        float size;
        float flicker;

        Ember(float x, float y, float vx, float vy, Color color, float size) {
            this.x = x; this.y = y;
            this.vx = vx; this.vy = vy;
            this.life = PARTICLE_LIFE;
            this.color = color;
            this.size = size;
            this.flicker = RNG.nextFloat();
        }
    }

    /** JButton subclass that paints rising fire embers on top of itself. */
    public static class gritty_fire_button extends JButton {
        private final List<Ember> embers = new ArrayList<>();
        private final Timer burst = new Timer(25, null);
        private int frame = 0;

        public gritty_fire_button(String text) {
            super(text);
            setOpaque(false);
            burst.addActionListener((ActionEvent e) -> {
                if (!areAnimationsEnabled()) {
                    burst.stop();
                    return;
                }
                frame++;
                // Spawn new embers from bottom center, more as time passes
                int spawn = 1 + frame / 20;
                int cx = getWidth() / 2;
                int cy = getHeight() - 2;
                Color[] palette = {
                    new Color(0xff4500), new Color(0xff8c00), new Color(0xffff00),
                    new Color(0xffffaa), new Color(0xff0000)
                };
                for (int i = 0; i < spawn; i++) {
                    float angle = (RNG.nextFloat() - 0.5f) * 0.6f; // -0.3 to 0.3 rad
                    float speed = 1.5f + RNG.nextFloat() * 2.5f;
                    embers.add(new Ember(
                        cx + RNG.nextFloat() * 6f - 3f,
                        cy,
                        (float) Math.sin(angle) * speed,
                        -(float) Math.cos(angle) * speed - 1f,
                        palette[RNG.nextInt(palette.length)],
                        3f + RNG.nextFloat() * 4f
                    ));
                }
                // Update existing embers
                boolean any = false;
                for (Ember s : embers) {
                    s.x += s.vx;
                    s.y += s.vy;
                    s.vy -= 0.15f; // float upward
                    s.x += s.vx * 0.5f; // slight drift
                    s.life--;
                    s.size *= 0.97f; // shrink as it rises
                    if (s.life > 0 && s.y > 0) any = true;
                }
                embers.removeIf(s -> s.life <= 0 || s.y < 0 || s.size < 0.5f);
                if (!any) burst.stop();
                repaint();
            });
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) {
                    if (!isEnabled() || !areAnimationsEnabled()) return;
                    burst.setRepeats(true);
                    burst.start();
                }
                @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                    burst.stop();
                }
                @Override public void mouseExited(java.awt.event.MouseEvent e) {
                    burst.stop();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (embers.isEmpty()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            for (Ember s : embers) {
                float a = s.life / (float) PARTICLE_LIFE;
                float alpha = s.flicker * 0.5f + 0.5f * a;
                g2.setColor(new Color(
                    s.color.getRed(), s.color.getGreen(), s.color.getBlue(),
                    (int) (alpha * 255 * s.size / 6f)
                ));
                int sz = Math.max(1, (int) Math.round(s.size));
                g2.fillOval((int) Math.round(s.x), (int) Math.round(s.y), sz, sz);
            }
            g2.dispose();
        }
    }

    /** Convenience: create a fire-animated outline button. */
    public static JButton grittyFireButton(String text) {
        JButton b = new gritty_fire_button(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setMargin(new Insets(app_theme.SPACE_6, app_theme.SPACE_16, app_theme.SPACE_6, app_theme.SPACE_16));
        Color ac = app_theme.accent();
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 10; foreground: $Component.accentColor; focusWidth: 0; background: null;");
        b.setFocusPainted(false);
        return b;
    }
}
