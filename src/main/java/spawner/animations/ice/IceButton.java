package spawner.animations.ice;

import spawner.app_theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static genesys.tools.utility_tools.areAnimationsEnabled;

/**
 * A JButton that looks like it is frozen into an ice block.
 *
 * The button is painted normally first (FlatLaf styling preserved), then a
 * crystalline ice effect is layered on top: growing frost crystals from the
 * edges, crack lines spreading across the face, and a translucent frozen
 * overlay. The animation only runs while {@link #start()} is active and stops
 * on {@link #stop()}.
 *
 * Usage:
 *   JButton btn = new ice.IceButton("Recompile");
 *   btn.start();   // when recompile operation begins
 *   btn.stop();    // when operation completes/fails/cancelled
 */
public class IceButton extends JButton {

    private static final long serialVersionUID = 1L;

    private static final Random RNG = new Random();
    private static final int CRYSTAL_LIFE = 45;

    private final List<Crystal> crystals = new ArrayList<>(36);
    private final Timer anim = new Timer(33, null);
    private int frame = 0;
    private boolean active = false;

    public IceButton(String text) {
        super(text);
        setOpaque(false);
        setFocusPainted(false);

        anim.addActionListener((ActionEvent e) -> {
            if (!areAnimationsEnabled()) {
                anim.stop();
                return;
            }
            frame++;

            // Nucleate new crystals at edges
            int spawn = 1 + frame / 22;
            int w = getWidth();
            int h = getHeight();
            Color[] palette = {
                new Color(0xe0f7ff), new Color(0xb2ebf2), new Color(0x80deea),
                new Color(0xffffff), new Color(0x80d8ff), new Color(0xafd9f9)
            };
            for (int i = 0; i < spawn; i++) {
                boolean fromEdge = RNG.nextFloat() < 0.75f;
                float x, y, vx, vy;
                if (fromEdge) {
                    int side = RNG.nextInt(4);
                    switch (side) {
                        case 0: // top
                            x = RNG.nextFloat() * w; y = 0;
                            vx = (RNG.nextFloat() - 0.5f) * 0.4f; vy = 1f + RNG.nextFloat() * 0.6f;
                            break;
                        case 1: // bottom
                            x = RNG.nextFloat() * w; y = h;
                            vx = (RNG.nextFloat() - 0.5f) * 0.4f; vy = -(1f + RNG.nextFloat() * 0.6f);
                            break;
                        case 2: // left
                            x = 0; y = RNG.nextFloat() * h;
                            vx = 1f + RNG.nextFloat() * 0.6f; vy = (RNG.nextFloat() - 0.5f) * 0.4f;
                            break;
                        case 3: // right
                            x = w; y = RNG.nextFloat() * h;
                            vx = -(1f + RNG.nextFloat() * 0.6f); vy = (RNG.nextFloat() - 0.5f) * 0.4f;
                            break;
                            default: x = 0; y = 0; vx = 1f; vy = 1f;
                    }
                } else {
                    x = RNG.nextFloat() * w;
                    y = RNG.nextFloat() * h;
                    vx = (RNG.nextFloat() - 0.5f) * 0.25f;
                    vy = (RNG.nextFloat() - 0.5f) * 0.25f;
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
                if (s.life % 17 == 0 && RNG.nextFloat() < 0.25f) s.cracked = true;
                if (s.life > 0) any = true;
            }
            crystals.removeIf(s -> s.life <= 0);

            if (!any) {
                anim.stop();
            }
            repaint();
        });
    }

    /** Start the ice animation. Call when the recompile operation begins. */
    public void start() {
        if (!areAnimationsEnabled()) return;
        active = true;
        if (!anim.isRunning()) {
            frame = 0;
            crystals.clear();
            anim.start();
        }
        repaint();
    }

    /** Stop the ice animation. Call when the recompile operation completes,
     *  fails, or is cancelled. */
    public void stop() {
        active = false;
        anim.stop();
        crystals.clear();
        repaint();
    }

    /** Returns true while the ice animation is running. */
    public boolean isAnimating() {
        return active && anim.isRunning();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);

        if (!areAnimationsEnabled() || !active) return;

        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();
        int cx = w / 2;
        int cy = h / 2;

        // Subtle blue-white frost glow behind the button face
        float pulse = 0.4f + 0.3f * (float) Math.sin(frame * 0.1f);
        int glowSize = (int) (w * 0.5f + pulse * 10f);
        for (int i = 2; i > 0; i--) {
            float alpha = 0.12f * pulse / i;
            g2.setColor(new Color(170, 230, 255, (int) (alpha * 200)));
            g2.fillOval(cx - glowSize / 2 + i, cy - glowSize / 2 + i,
                    glowSize - i * 2, glowSize - i * 2);
        }

        // Frost crystal bodies
        for (Crystal s : crystals) {
            float a = s.life / (float) CRYSTAL_LIFE;
            float alpha = Math.min(1f, a * 1.1f);
            float sz = s.size * (1f + 0.3f * (1f - a));
            int isz = Math.max(1, (int) Math.round(sz));
            int cx0 = (int) Math.round(s.x);
            int cy0 = (int) Math.round(s.y);

            // Diamond crystal shape
            int[] px = {cx0, cx0 + (int) (sz * 0.5f), cx0, cx0 - (int) (sz * 0.5f)};
            int[] py = {cy0 - (int) (sz * 0.6f), cy0, cy0 + (int) (sz * 0.6f), cy0};
            g2.setColor(new Color(
                    s.color.getRed(), s.color.getGreen(), s.color.getBlue(),
                    (int) (alpha * 200)
            ));
            g2.fillPolygon(px, py, 4);

            // Crack lines for older crystals
            if (s.cracked) {
                g2.setColor(new Color(220, 245, 255, (int) (alpha * 140)));
                g2.drawLine(cx0 - 1, cy0, cx0 + 1, cy0);
                g2.drawLine(cx0, cy0 - 1, cx0, cy0 + 1);
                if (RNG.nextFloat() < 0.3f) {
                    g2.drawLine(cx0 - (int) (sz * 0.4f), cy0 - (int) (sz * 0.4f),
                            cx0 + (int) (sz * 0.4f), cy0 + (int) (sz * 0.4f));
                }
            }
        }

        g2.dispose();
    }

    /** A single growing ice crystal. */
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
            this.grow = RNG.nextFloat() * 0.35f + 0.12f;
            this.cracked = false;
        }
    }
}
