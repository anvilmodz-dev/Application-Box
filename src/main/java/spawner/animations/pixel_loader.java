package spawner.animations;

import spawner.app_theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Random;

/**
 * Pixel-art gritty loader animation.
 *
 * Renders a low-resolution, animated pixel field inside a fixed-size square.
 * Each frame jitters the pixels (glitch/grit) and advances a traveling "pulse"
 * block, giving the feel of an old terminal booting up or a gritty machine
 * warming up. Sized small (default 48x48) so it can sit inside log areas,
 * progress bars, or panel loading spinners without clipping anything.
 *
 * Use {@link #start()} / {@link #stop()} to drive it from panel loaders.
 */
public class pixel_loader extends JPanel {

    private static final int CELL = 4;            // pixel cell size
    private static final int GRID = 12;           // 12x12 logical grid => 48x48 px
    private final boolean[][] grid = new boolean[GRID][GRID];
    private final Random rng = new Random();
    private int pulseX = 0;
    private int pulseY = 0;
    private int frame = 0;

    private final Timer timer = new Timer(40, new ActionListener() {
        @Override public void actionPerformed(ActionEvent e) {
            tick();
            repaint();
        }
    });

    public pixel_loader() {
        setPreferredSize(new Dimension(GRID * CELL, GRID * CELL));
        setMinimumSize(getPreferredSize());
        setMaximumSize(getPreferredSize());
        setOpaque(false);
        seed();
    }

    public void start() {
        if (!timer.isRunning()) timer.start();
    }

    public void stop() {
        timer.stop();
    }

    private void seed() {
        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID; x++) {
                grid[x][y] = rng.nextBoolean();
            }
        }
    }

    private void tick() {
        frame++;
        // Grit: randomly flip a small % of cells each frame for a noisy glitch feel.
        for (int i = 0; i < GRID * GRID / 6; i++) {
            int x = rng.nextInt(GRID);
            int y = rng.nextInt(GRID);
            grid[x][y] = !grid[x][y];
        }
        // Traveling pulse block.
        pulseX = (pulseX + 1) % GRID;
        if (pulseX == 0) pulseY = (pulseY + 1) % GRID;
        for (int dy = 0; dy < 2; dy++) {
            for (int dx = 0; dx < 2; dx++) {
                int x = (pulseX + dx) % GRID;
                int y = (pulseY + dy) % GRID;
                grid[x][y] = true;
            }
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

        Color c = app_theme.brand();
        g2.setColor(c);

        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID; x++) {
                if (grid[x][y]) {
                    // Slight per-pixel jitter offset for grit.
                    int jx = (frame + x * 7 + y * 3) % 3 - 1;
                    int jy = (frame * 2 + x * 5) % 3 - 1;
                    g2.fillRect(x * CELL + jx, y * CELL + jy, CELL, CELL);
                }
            }
        }
        g2.dispose();
    }
}
