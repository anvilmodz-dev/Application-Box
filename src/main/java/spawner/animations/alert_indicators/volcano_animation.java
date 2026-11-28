package spawner.animations.alert_indicators;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Gritty volcano eruption animation shown when the JVM heap goes critical.
 *
 * Paints a dark cone with a glowing crater, dripping lava, and erupting
 * magma particles that arc upward and fall back down. Sized to fit inside a
 * dialog so it grabs attention without blocking the rest of the UI.
 */
public class volcano_animation extends JPanel {

    private static final Random RNG = new Random();
    private final Timer timer = new Timer(35, null);
    private final List<Particle> particles = new ArrayList<>();
    private int pulse = 0;

    public volcano_animation() {
        setPreferredSize(new Dimension(420, 300));
        setMinimumSize(getPreferredSize());
        setMaximumSize(getPreferredSize());
        setOpaque(false);
        timer.addActionListener((ActionEvent e) -> {
            pulse++;
            if (RNG.nextFloat() < 0.45f) spawnParticle();
            for (Particle p : particles) {
                p.x += p.vx;
                p.y += p.vy;
                p.vy += 0.12f; // gravity
                p.life--;
                p.size *= 0.96f;
            }
            particles.removeIf(p -> p.life <= 0 || p.size < 1f);
            repaint();
        });
        timer.setRepeats(true);
    }

    public void start() {
        if (!timer.isRunning()) timer.start();
    }

    public void stop() {
        timer.stop();
        particles.clear();
    }

    private void spawnParticle() {
        int cx = getWidth() / 2;
        int cy = 110; // crater
        double angle = (Math.PI / 2) + (RNG.nextFloat() - 0.5f) * 0.9f;
        float speed = 2f + RNG.nextFloat() * 5f;
        particles.add(new Particle(cx, cy,
                (float) (Math.cos(angle) * speed),
                (float) (Math.sin(angle) * speed),
                30 + RNG.nextInt(40),
                RNG.nextFloat() < 0.6f ? new Color(0xff4500) // orange-red lava
                        : new Color(0xff8c00), // dark orange
                4f + RNG.nextFloat() * 4f));
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();
        int cx = w / 2;

        // Dark smoke background puffs
        g2.setColor(new Color(40, 30, 35, 120));
        g2.fillOval(cx - 130, 90, 260, 100);

        // Volcano cone (dark brown / black)
        g2.setColor(new Color(0x3a2a2a));
        int[] cxp = {cx - 150, cx, cx + 150};
        int[] cyp = {h - 30, 100, h - 30};
        g2.fillPolygon(cxp, cyp, 3);
        g2.setColor(new Color(0x2a1f1f));
        g2.setStroke(new BasicStroke(2f));
        g2.drawPolygon(cxp, cyp, 3);

        // Glowing crater
        int glow = (int) (120 + 60 * Math.sin(pulse * 0.2f));
        g2.setColor(new Color(0xff, 0x45, 0x00, Math.min(255, glow)));
        g2.fillOval(cx - 30, 95, 60, 20);
        g2.setColor(new Color(0xff, 0xd7, 0x00, 150));
        g2.fillOval(cx - 14, 102, 28, 6);

        // Dripping lava on the sides
        g2.setColor(new Color(0x8b, 0x00, 0x00, 200));
        g2.fillArc(cx - 130, h - 60, 60, 40, 0, 180);
        g2.fillArc(cx + 70, h - 60, 60, 40, 180, 180);

        // Particles (lava)
        for (Particle p : particles) {
            float a = p.life / 30f;
            g2.setColor(new Color(p.color.getRed(), p.color.getGreen(), p.color.getBlue(),
                    (int) (a * 220)));
            g2.fillOval((int) p.x, (int) p.y, (int) p.size, (int) p.size);
        }

        // Ground line
        g2.setColor(new Color(0x1a, 0x1a, 0x1a));
        g2.fillRect(0, h - 25, w, 25);
        g2.setColor(new Color(0x8b, 0x00, 0x00, 100));
        g2.fillRect(0, h - 25, w, 6);

        g2.dispose();
    }

    private static class Particle {
        float x, y, vx, vy, size;
        int life;
        Color color;

        Particle(float x, float y, float vx, float vy, int life, Color color, float size) {
            this.x = x; this.y = y;
            this.vx = vx; this.vy = vy;
            this.life = life;
            this.color = color;
            this.size = size;
        }
    }
}
