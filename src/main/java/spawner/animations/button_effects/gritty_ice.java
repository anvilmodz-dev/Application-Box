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
 * Gritty ice animation for the Recompile button.
 *
 * Ice crystals nucleate on the button edges and grow inward, with crack
 * lines spreading across the face. The effect shows progression: crystals
 * grow larger and more numerous as the recompile runs longer.
 *
 * Only active when animations are enabled in Settings.
 */
public final class gritty_ice {

    private gritty_ice() {}

    private static final Random RNG = new Random();
    private static final int CRYSTAL_LIFE = 60;

    /** A single ice crystal that grows on the button face. */
    private static class Crystal {
        float x, y;
        float vx, vy;
        int life;
        Color color;
        float size;
        float grow;
        boolean cracked;

        Crystal(float x, float y, float vx, float vy, Color color, float size) {
            this.x = x; this.y = y;
            this.vx = vx; this.vy = vy;
            this.life = CRYSTAL_LIFE;
            this.color = color;
            this.size = size;
            this.grow = RNG.nextFloat() * 0.3f + 0.1f;
            this.cracked = false;
        }
    }

    /** JButton subclass that paints growing ice crystals on top of itself. */
    public static class gritty_ice_button extends JButton {
        private final List<Crystal> crystals = new ArrayList<>();
        private final Timer burst = new Timer(30, null);
        private int frame = 0;

        public gritty_ice_button(String text) {
            super(text);
            setOpaque(false);
            burst.addActionListener((ActionEvent e) -> {
                if (!areAnimationsEnabled()) {
                    burst.stop();
                    return;
                }
                frame++;
                // Nucleate new crystals at random edges
                int spawn = 1 + frame / 25;
                int w = getWidth();
                int h = getHeight();
                Color[] palette = {
                    new Color(0xe0f7ff), new Color(0xb2ebf2), new Color(0x80deea),
                    new Color(0xffffff), new Color(0x80d8ff)
                };
                for (int i = 0; i < spawn; i++) {
                    boolean fromEdge = RNG.nextFloat() < 0.7f;
                    float x, y, vx, vy;
                    if (fromEdge) {
                        int side = RNG.nextInt(4);
                        switch (side) {
                            case 0: // top
                                x = RNG.nextFloat() * w; y = 0;
                                vx = (RNG.nextFloat() - 0.5f) * 0.5f; vy = 1f + RNG.nextFloat();
                                break;
                            case 1: // bottom
                                x = RNG.nextFloat() * w; y = h;
                                vx = (RNG.nextFloat() - 0.5f) * 0.5f; vy = -(1f + RNG.nextFloat());
                                break;
                            case 2: // left
                                x = 0; y = RNG.nextFloat() * h;
                                vx = 1f + RNG.nextFloat(); vy = (RNG.nextFloat() - 0.5f) * 0.5f;
                                break;
                            case 3: // right
                                x = w; y = RNG.nextFloat() * h;
                                vx = -(1f + RNG.nextFloat()); vy = (RNG.nextFloat() - 0.5f) * 0.5f;
                                break;
                            default: x = 0; y = 0; vx = 1f; vy = 1f;
                        }
                    } else {
                        x = RNG.nextFloat() * w;
                        y = RNG.nextFloat() * h;
                        vx = (RNG.nextFloat() - 0.5f) * 0.3f;
                        vy = (RNG.nextFloat() - 0.5f) * 0.3f;
                    }
                    crystals.add(new Crystal(x, y, vx, vy,
                        palette[RNG.nextInt(palette.length)],
                        2f + RNG.nextFloat() * 3f));
                }
                // Update existing crystals
                boolean any = false;
                for (Crystal s : crystals) {
                    s.x += s.vx;
                    s.y += s.vy;
                    s.size += s.grow;
                    s.life--;
                    // Occasionally crack a crystal
                    if (s.life % 15 == 0 && RNG.nextFloat() < 0.3f) s.cracked = true;
                    if (s.life > 0) any = true;
                }
                crystals.removeIf(s -> s.life <= 0);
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
            if (crystals.isEmpty()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            for (Crystal s : crystals) {
                float a = s.life / (float) CRYSTAL_LIFE;
                float alpha = Math.min(1f, a * 1.2f);
                // Ice grows: larger crystals = older
                float size = s.size * (1f + (1f - a));
                g2.setColor(new Color(
                    s.color.getRed(), s.color.getGreen(), s.color.getBlue(),
                    (int) (alpha * 220)
                ));
                // Draw crystal as a small diamond
                int sz = Math.max(1, (int) Math.round(size));
                int cx = (int) Math.round(s.x);
                int cy = (int) Math.round(s.y);
                g2.fillRect(cx - sz / 2, cy - sz / 2, sz, sz);
                // Crack lines for older crystals
                if (s.cracked) {
                    g2.setColor(new Color(255, 255, 255, (int) (alpha * 150)));
                    g2.drawLine(cx - 1, cy, cx + 1, cy);
                    g2.drawLine(cx, cy - 1, cx, cy + 1);
                }
            }
            g2.dispose();
        }
    }

    /** Convenience: create an ice-animated outline button. */
    public static JButton grittyIceButton(String text) {
        JButton b = new gritty_ice_button(text);
        b.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        b.setMargin(new Insets(app_theme.SPACE_6, app_theme.SPACE_16, app_theme.SPACE_6, app_theme.SPACE_16));
        Color ac = app_theme.accent2();
        b.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,
                "arc: 10; foreground: $Component.accentColor; focusWidth: 0; background: null;");
        b.setFocusPainted(false);
        return b;
    }
}
