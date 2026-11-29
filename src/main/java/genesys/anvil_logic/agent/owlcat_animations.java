package genesys.anvil_logic.agent;

import spawner.app_theme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * OwlCat pixel-art thinking animations.
 *
 * The rgb pixel field is the common loading animation: a snappy led-matrix style
 * grid of cells flowing through the full colour wheel with scan sweeps, ripples
 * and glitch flashes. Two rare easter eggs show a robot cutting down a tree and
 * a green digital Pac-Man eating Android robots.
 * All scenes are rendered on a logical pixel canvas and enlarged with
 * nearest-neighbour interpolation to preserve crisp pixel-art edges.
 *
 * Public nested classes and public methods are retained for compatibility.
 *
 * ===========================================================================
 * AGENT INTEGRATION GUIDE: moods and error overlay of the rgb pixel field
 * ===========================================================================
 * The animation mirrors what the AI agent is doing right now. There are three
 * base moods (set_mood) and one independent error overlay (report_error and
 * clear_error). Every call is thread safe and non-blocking: it only writes
 * volatile state that the animation timer picks up on its next frame (16 ms),
 * so agent worker threads can call it directly, no invokeLater needed.
 *
 * <pre>
 * state       colour   what the user sees               wire it to
 * ----------  -------  -------------------------------  -------------------------------------
 * thinking    rainbow  colour wheel flowing through     default. model reasoning, planning,
 *                      the grid, scan sweep, ripple,    streaming tokens, waiting on the model
 *                      random glitch flashes
 * command     cyan     terminal screen: output lines    any tool that executes something:
 *                      scrolling up, blinking cursor,   shell or bash, process exec, build,
 *                      crt scan line                    test run, script, git, package install
 * finishing   green    rings contract and lock cells    final verification, writing the final
 *                      to green, then a check mark      answer, summarising, last step before
 *                      draws in                         done
 * error       red      hazard stripes, "!" glyph,       tool or command failure, exception,
 *  (overlay)           heartbeat strobe, row tearing,   timeout, non-zero exit, api failure,
 *                      screen shake, white-hot shock    anything the agent cannot instantly
 *                      on every new error               work around
 * </pre>
 *
 * Typical wiring:
 * <pre>
 * overlay.showAnimation();                   thinking starts
 * overlay.set_mood(thinking_mood.command);   a shell or tool call began
 * overlay.report_error();                    that call failed, screen goes red
 * overlay.clear_error();                     retry or fix worked, red dissolves over about 2.8 s
 * overlay.set_mood(thinking_mood.thinking);  tool finished, back to reasoning
 * overlay.set_mood(thinking_mood.finishing); writing the final answer
 * overlay.hideAnimation();                   done
 * </pre>
 *
 * Rules:
 * 1. Call set_mood and report_error after start or showAnimation. Starting
 *    always resets to thinking (or the mood passed to start) and clears errors.
 * 2. The error overlay is independent of the mood. set_mood keeps working
 *    underneath while red is showing, and the mood is visible again as red fades.
 * 3. Red stays until clear_error. If the agent gives up, leave it red until the
 *    animation is hidden. Do not call clear_error on a timer.
 * 4. Calling report_error again while red replays the shock (escalation). Shock
 *    flashes are rate limited to under 3 per second for photosensitivity safety.
 * 5. The rare easter eggs only play during plain thinking. Any command,
 *    finishing or error signal takes over immediately so state is never hidden.
 * 6. Wire set_reduced_motion to the user accessibility setting. It disables
 *    screen shake, row tearing and the sharp strobe and replaces them with a
 *    slow smooth pulse.
 */
public final class owlcat_animations {
    private static final Logger log = Logger.getLogger("owlcat_animations");
    private owlcat_animations() { throw new AssertionError("no instances"); }

    private enum thinking_variant { rgb_pixel_field, robot_tree, pixel_pacman }

    /** Base agent activity moods. See the integration guide in the class comment. */
    public enum thinking_mood {
        /** Rainbow field. Model is reasoning, planning or streaming. Default. */
        thinking,
        /** Cyan terminal matrix. A shell command or tool is executing. */
        command,
        /** Green converge and check mark. Agent is wrapping up before done. */
        finishing
    }
    private static final int roll_ceiling = 10_000;
    private static final int robot_tree_weight = 100;   // 1%
    private static final int pixel_pacman_weight = 200; // 2%

    private static thinking_variant roll_variant() {
        int roll = ThreadLocalRandom.current().nextInt(roll_ceiling);
        if (roll < robot_tree_weight) return thinking_variant.robot_tree;
        if (roll < robot_tree_weight + pixel_pacman_weight) return thinking_variant.pixel_pacman;
        return thinking_variant.rgb_pixel_field;
    }

    private static final int canvas_width = 120, canvas_height = 140;
    private static final int panel_width = 120, panel_height = 140;
    private static final int frame_delay_ms = 16;
    private static final int max_consecutive_failures = 5;

    private static final Color ink = new Color(17, 20, 24);
    private static final Color ink_soft = new Color(31, 36, 42);
    private static final Color steel_dark = new Color(67, 75, 86);
    private static final Color steel_mid = new Color(119, 132, 146);
    private static final Color steel_light = new Color(190, 202, 211);
    private static final Color wood_dark = new Color(91, 55, 30);
    private static final Color wood_mid = new Color(143, 91, 49);
    private static final Color wood_light = new Color(190, 132, 73);
    private static final Color leaf_dark = new Color(35, 105, 57);
    private static final Color leaf_mid = new Color(55, 151, 76);
    private static final Color leaf_light = new Color(104, 190, 91);
    private static final Color matrix_bg = new Color(5, 13, 10);
    private static final Color matrix_dim = new Color(20, 94, 52);
    private static final Color matrix_mid = new Color(34, 170, 83);
    private static final Color matrix_bright = new Color(105, 255, 145);
    private static final Color android_green = new Color(64, 210, 105);
    private static final Color android_shadow = new Color(28, 128, 65);

    private static Color accent() {
        Color c = app_theme.accent();
        return c == null ? new Color(238, 157, 58) : c;
    }

    private static Color text_color() {
        Color c = app_theme.text();
        return c == null ? new Color(225, 230, 235) : c;
    }

    private static int clamp(int n, int lo, int hi) { return Math.max(lo, Math.min(hi, n)); }
    private static float clamp01(float n) { return Math.max(0f, Math.min(1f, n)); }
    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    private static float ease_in(float t) { t = clamp01(t); return t * t * t; }
    private static float ease_out(float t) { t = clamp01(t); return 1f - (float)Math.pow(1f - t, 3); }
    private static float ease_in_out(float t) {
        t = clamp01(t);
        return t < .5f ? 4f*t*t*t : 1f - (float)Math.pow(-2f*t + 2f, 3)/2f;
    }
    private static void px(Graphics2D g, Color c, int x, int y, int w, int h) {
        g.setColor(c); g.fillRect(x, y, w, h);
    }

    // Rgb pixel field geometry, palette tiers and lookup tables, built once at class load.
    private static final int grid_size = 16, grid_cells = grid_size * grid_size;
    private static final int grid_mask = grid_size - 1; // grid_size must stay a power of two
    private static final int cell_pitch = 6, cell_fill = 5;
    private static final int grid_pixels = grid_size * cell_pitch;
    private static final int grid_origin_x = (canvas_width - grid_pixels) / 2;
    private static final int grid_origin_y = 14;
    private static final int hue_steps = 256, hue_mask = hue_steps - 1;
    private static final int tier_ember = 0, tier_dim = 1, tier_mid = 2;
    private static final int tier_full = 3, tier_bright = 4, tier_hot = 5;
    private static final int hue_red = 0, hue_amber = 14, hue_green = 85, hue_cyan = 128;

    private static final float hue_speed = 150f, shimmer_speed = 260f;
    private static final float scan_speed = 38f, scan_wrap = grid_size * 2 + 4f;
    private static final float ripple_speed = 17f, ripple_wrap = 16f;
    private static final float mood_blend_s = .28f;
    private static final float glitch_decay_per_sec = 5.5f;
    private static final int glitch_max_per_frame = 6;
    private static final float err_rise_per_sec = 7f, err_fall_per_sec = .36f;
    private static final float shock_decay_per_sec = 2.9f, heartbeat_period_s = 1.15f;
    private static final long shock_min_gap_ns = 350_000_000L;
    private static final int stripe_period = 6;
    private static final float term_scan_speed = 24f;
    private static final float finish_ring_spacing = 5.5f, finish_ring_speed = 9f;
    private static final float finish_ring_period = finish_ring_spacing / finish_ring_speed;
    private static final float check_delay_s = .25f, check_reveal_s = .4f;
    private static final int frame_stats_interval = 600;

    private static final Font label_font = new Font("Monospaced", Font.BOLD, 8);
    private static final Color label_box = new Color(0, 0, 0, 115);
    private static final Color label_shadow = new Color(0, 0, 0, 160);

    private static final float[] sin_lut = build_sin_lut();
    private static final float[] cell_radius = build_cell_radius();
    private static final Color[][] hue_palette = build_hue_palette();
    private static final int[] exclaim_mask = build_glyph_mask(new int[][] {
            {6, 2, 4, 4}, {7, 6, 2, 4}, {7, 11, 2, 2}});
    private static final int[] check_mask = build_glyph_mask(new int[][] {
            {3, 7, 1, 1}, {4, 8, 1, 1}, {5, 9, 1, 1}, {6, 10, 1, 1},
            {3, 8, 1, 1}, {4, 9, 1, 1}, {5, 10, 1, 1}, {6, 11, 1, 1},
            {7, 9, 1, 1}, {8, 8, 1, 1}, {9, 7, 1, 1}, {10, 6, 1, 1}, {11, 5, 1, 1}, {12, 4, 1, 1},
            {7, 10, 1, 1}, {8, 9, 1, 1}, {9, 8, 1, 1}, {10, 7, 1, 1}, {11, 6, 1, 1}, {12, 5, 1, 1}});

    private static float[] build_sin_lut() {
        float[] lut = new float[hue_steps];
        try {
            for (int i = 0; i < hue_steps; i++) lut[i] = (float)Math.sin(i * (Math.PI * 2.0 / hue_steps));
        } catch (Throwable failure) {
            log.log(Level.SEVERE, "sin lut build failed steps=" + hue_steps, failure);
        }
        return lut;
    }

    private static float[] build_cell_radius() {
        float[] radius = new float[grid_cells];
        try {
            float center = (grid_size - 1) / 2f;
            for (int y = 0; y < grid_size; y++) {
                for (int x = 0; x < grid_size; x++) {
                    float dx = x - center, dy = y - center;
                    radius[y * grid_size + x] = (float)Math.sqrt(dx * dx + dy * dy);
                }
            }
        } catch (Throwable failure) {
            log.log(Level.SEVERE, "cell radius build failed grid=" + grid_size, failure);
        }
        return radius;
    }

    // Brightness tiers per hue: 0 ember, 1 dim, 2 mid, 3 full, 4 bright (pastel), 5 hot (near white).
    private static Color[][] build_hue_palette() {
        final float[] sat = {1f, 1f, 1f, 1f, .5f, .22f};
        final float[] val = {.16f, .32f, .6f, 1f, 1f, 1f};
        Color[][] palette = new Color[sat.length][hue_steps];
        try {
            for (int t = 0; t < sat.length; t++) {
                for (int h = 0; h < hue_steps; h++) {
                    palette[t][h] = Color.getHSBColor(h / (float)hue_steps, sat[t], val[t]);
                }
            }
            log.fine("rgb palette built tiers=" + sat.length + " steps=" + hue_steps);
        } catch (Throwable failure) {
            log.log(Level.SEVERE, "rgb palette build failed, using fallback colour", failure);
            Color fallback = new Color(238, 157, 58);
            for (Color[] row : palette) Arrays.fill(row, fallback);
        }
        return palette;
    }

    // Glyph rects are {x, y, w, h}. Result: 1 = glyph cell, 2 = one cell halo around it, 0 = empty.
    private static int[] build_glyph_mask(int[][] rects) {
        int[] mask = new int[grid_cells];
        try {
            for (int[] r : rects) {
                for (int y = r[1]; y < r[1] + r[3]; y++) {
                    for (int x = r[0]; x < r[0] + r[2]; x++) {
                        if (x < 0 || y < 0 || x >= grid_size || y >= grid_size) {
                            log.warning("glyph cell out of range x=" + x + " y=" + y);
                            continue;
                        }
                        mask[y * grid_size + x] = 1;
                    }
                }
            }
            for (int y = 0; y < grid_size; y++) {
                for (int x = 0; x < grid_size; x++) {
                    if (mask[y * grid_size + x] != 0) continue;
                    boolean near = false;
                    for (int dy = -1; dy <= 1 && !near; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx, ny = y + dy;
                            if (nx < 0 || ny < 0 || nx >= grid_size || ny >= grid_size) continue;
                            if (mask[ny * grid_size + nx] == 1) { near = true; break; }
                        }
                    }
                    if (near) mask[y * grid_size + x] = 2;
                }
            }
        } catch (Throwable failure) {
            log.log(Level.SEVERE, "glyph mask build failed", failure);
        }
        return mask;
    }

    // Fixed-size particle pool: no object creation during normal frame updates.
    private static final class pixel_particle_pool {
        final int capacity;
        final float[] x, y, vx, vy, life, max_life;
        final int[] size;
        final Color[] colors;
        final boolean[] alive;
        int cursor;

        pixel_particle_pool(int capacity) {
            this.capacity = capacity;
            x = new float[capacity]; y = new float[capacity];
            vx = new float[capacity]; vy = new float[capacity];
            life = new float[capacity]; max_life = new float[capacity];
            size = new int[capacity]; colors = new Color[capacity];
            alive = new boolean[capacity];
        }
        void clear() { Arrays.fill(alive, false); cursor = 0; }
        void spawn(float ox, float oy, float dx, float dy, float duration, int pixel_size, Color color) {
            int i = cursor; cursor = (cursor + 1) % capacity;
            x[i] = ox; y[i] = oy; vx[i] = dx; vy[i] = dy;
            life[i] = duration; max_life[i] = duration; size[i] = pixel_size;
            colors[i] = color; alive[i] = true;
        }
        void update(float dt, float gravity) {
            for (int i = 0; i < capacity; i++) if (alive[i]) {
                life[i] -= dt;
                if (life[i] <= 0f) { alive[i] = false; continue; }
                vy[i] += gravity * dt; x[i] += vx[i] * dt; y[i] += vy[i] * dt;
            }
        }
        void render(Graphics2D g) {
            for (int i = 0; i < capacity; i++) if (alive[i]) {
                int alpha = clamp(Math.round(255f * life[i] / max_life[i]), 0, 255);
                Color c = colors[i];
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
                int s = Math.max(1, Math.round(size[i] * (.55f + .45f * life[i] / max_life[i])));
                g.fillRect(Math.round(x[i]), Math.round(y[i]), s, s);
            }
        }
    }

    public static class AnvilThinkingAnimation extends JPanel {
        private static final long tree_cycle_ns = 6_400_000_000L;
        private final BufferedImage pixel_canvas =
                new BufferedImage(canvas_width, canvas_height, BufferedImage.TYPE_INT_ARGB);
        private final pixel_particle_pool particles = new pixel_particle_pool(96);
        private final Timer animation_timer;

        private volatile boolean running;
        private int consecutive_tick_failures;
        private thinking_variant current_variant = thinking_variant.rgb_pixel_field;
        private long last_frame_ns, elapsed_ns;

        // Rgb pixel field: request flags are written by any thread, everything else by the timer thread
        private volatile thinking_mood requested_mood = thinking_mood.thinking;
        private volatile boolean requested_error, reduced_motion;
        private final AtomicInteger error_shock_seq = new AtomicInteger();
        private final float[] glitch_energy = new float[grid_cells];
        private final int[] glitch_hue = new int[grid_cells];
        private final int[] cell_phase = new int[grid_cells];
        private final float[] cell_noise_a = new float[grid_cells];
        private final float[] cell_noise_b = new float[grid_cells];
        private final int[] row_warp = new int[grid_size];
        private final int[] row_shift = new int[grid_size];
        private final int[] term_rows = new int[grid_size];
        private thinking_mood target_mood = thinking_mood.thinking, prev_mood = thinking_mood.thinking;
        private float hue_phase, shimmer_phase, scan_pos, ripple_pos, glitch_accum, intro_s;
        private float mood_mix = 1f, mood_time, prev_mood_time;
        private float err_level, err_time, err_beat, shock_energy, stripe_scroll, tear_timer;
        private float term_accum, term_interval = .08f, term_scan, frame_time_sum;
        private int term_cursor_x, shake_x, shake_y, seen_shock_seq, frame_hue_base, frame_shimmer;
        private boolean err_active;
        private long frame_count, last_shock_ns;
        // Tree state
        private float saw_phase, tree_cut, tree_fall;
        private int last_tree_chip_frame = -1;
        // Digital Pac-Man state
        private float pacman_progress, pacman_mouth;
        private final float[] matrix_y = new float[9];
        private final float[] matrix_speed = new float[9];
        private final int[] matrix_seed = new int[9];
        private boolean[] android_eaten = new boolean[5];
        private static final float[][] android_positions = {
                {28f, 51f}, {60f, 38f}, {91f, 53f}, {43f, 83f}, {78f, 91f}
        };

        public AnvilThinkingAnimation() {
            setOpaque(false);
            setPreferredSize(new Dimension(panel_width, panel_height));
            setMinimumSize(new Dimension(100, 120));
            animation_timer = new Timer(frame_delay_ms, this::on_timer);
            animation_timer.setCoalesce(true);
        }

        public void start() { start(thinking_mood.thinking); }

        public void start(thinking_mood initial_mood) {
            if (running) return;
            running = true;
            thinking_mood initial = initial_mood == null ? thinking_mood.thinking : initial_mood;
            requested_mood = initial;
            requested_error = false;
            current_variant = roll_variant();
            elapsed_ns = 0L;
            last_frame_ns = System.nanoTime();
            consecutive_tick_failures = 0;
            reset_rgb_field(initial);
            saw_phase = tree_cut = tree_fall = 0f;
            last_tree_chip_frame = -1;
            pacman_progress = pacman_mouth = 0f;
            particles.clear();
            init_matrix();
            animation_timer.start();
            repaint();
            log.fine("OwlCat animation started: " + current_variant + " mood=" + initial);
        }

        public void stop() {
            if (!running) return;
            running = false;
            animation_timer.stop();
            particles.clear();
            // Wipe the last frame: a stopped animation must never leave a frozen
            // picture behind if anything repaints this component afterwards.
            try {
                Graphics2D g = pixel_canvas.createGraphics();
                try {
                    g.setComposite(AlphaComposite.Clear);
                    g.fillRect(0, 0, canvas_width, canvas_height);
                } finally { g.dispose(); }
            } catch (Throwable ignored) { }
            repaint();
            log.fine("OwlCat animation stopped: " + current_variant);
        }

        public boolean isRunning() { return running; }

        private void on_timer(ActionEvent event) {
            if (!running) return;
            try {
                long now = System.nanoTime();
                float dt = (float)((now - last_frame_ns) / 1_000_000_000.0);
                last_frame_ns = now;
                dt = Math.min(.05f, Math.max(.001f, dt));
                elapsed_ns += (long)(dt * 1_000_000_000L);
                update_scene(dt);
                consecutive_tick_failures = 0;
                repaint();
            } catch (Throwable failure) {
                consecutive_tick_failures++;
                log.log(Level.SEVERE, "OwlCat animation tick failed (" + consecutive_tick_failures + ")", failure);
                if (consecutive_tick_failures >= max_consecutive_failures) stop();
            }
        }

        private void update_scene(float dt) {
            if (current_variant != thinking_variant.rgb_pixel_field
                    && (requested_mood != thinking_mood.thinking || requested_error)) {
                log.fine("state signal during easter egg " + current_variant + ", switching to rgb pixel field"
                        + " mood=" + requested_mood + " error=" + requested_error);
                reset_rgb_field(requested_mood);
                current_variant = thinking_variant.rgb_pixel_field;
            }
            switch (current_variant) {
                case rgb_pixel_field: update_rgb_field(dt); break;
                case robot_tree: update_tree(dt); break;
                case pixel_pacman: update_pacman(dt); break;
            }
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (!running) return;
            Graphics2D screen = (Graphics2D)graphics.create();
            try {
                Graphics2D g = pixel_canvas.createGraphics();
                try {
                    g.setComposite(AlphaComposite.Clear);
                    g.fillRect(0, 0, canvas_width, canvas_height);
                    g.setComposite(AlphaComposite.SrcOver);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    switch (current_variant) {
                        case rgb_pixel_field: render_rgb_field(g); break;
                        case robot_tree: render_tree(g); break;
                        case pixel_pacman: render_pacman(g); break;
                    }
                } finally { g.dispose(); }
                screen.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                screen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                screen.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
                screen.drawImage(pixel_canvas, 0, 0, getWidth(), getHeight(), null);
            } catch (Throwable failure) {
                log.log(Level.SEVERE, "OwlCat animation paint failed: " + current_variant, failure);
            } finally { screen.dispose(); }
        }

        // -----------------------------------------------------------------
        // 1. Rgb pixel field: mood matrices (thinking, command, finishing) + error overlay
        // -----------------------------------------------------------------

        /** Switches the base mood. Any thread. Takes effect within one frame with a 0.28 s dissolve. */
        public void set_mood(thinking_mood mood) {
            if (mood == null) {
                log.warning("set_mood ignored: mood is null");
                return;
            }
            thinking_mood previous = requested_mood;
            requested_mood = mood;
            if (previous != mood) log.fine("set_mood " + previous + " to " + mood + " running=" + running);
        }

        public thinking_mood get_mood() { return requested_mood; }

        /** Raises the red error overlay (about 0.15 s) and plays a shock. Any thread. Stays until clear_error. */
        public void report_error() {
            boolean was_active = requested_error;
            requested_error = true;
            int seq = error_shock_seq.incrementAndGet();
            log.log(was_active ? Level.FINE : Level.INFO,
                    "report_error seq=" + seq + " repeat=" + was_active + " mood=" + requested_mood + " running=" + running);
        }

        /** The agent got past the problem: red dissolves cell by cell back to the mood over about 2.8 s. Any thread. */
        public void clear_error() {
            boolean was_active = requested_error;
            requested_error = false;
            if (was_active) log.info("clear_error mood=" + requested_mood + " running=" + running);
        }

        public boolean is_error_active() { return requested_error; }

        public void set_reduced_motion(boolean enabled) {
            reduced_motion = enabled;
            log.fine("reduced_motion=" + enabled);
        }

        private void reset_rgb_field(thinking_mood initial) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            Arrays.fill(glitch_energy, 0f);
            Arrays.fill(row_shift, 0);
            for (int i = 0; i < grid_cells; i++) {
                cell_phase[i] = r.nextInt(hue_steps);
                glitch_hue[i] = r.nextInt(hue_steps);
                cell_noise_a[i] = r.nextFloat();
                cell_noise_b[i] = r.nextFloat();
            }
            seen_shock_seq = error_shock_seq.get();
            target_mood = prev_mood = initial;
            mood_mix = 1f;
            mood_time = prev_mood_time = 0f;
            err_active = false;
            err_level = err_time = err_beat = shock_energy = stripe_scroll = tear_timer = 0f;
            shake_x = shake_y = 0;
            last_shock_ns = System.nanoTime() - shock_min_gap_ns;
            hue_phase = r.nextInt(hue_steps);
            shimmer_phase = scan_pos = ripple_pos = glitch_accum = intro_s = 0f;
            term_accum = term_scan = 0f;
            term_interval = .08f;
            prefill_terminal();
            frame_time_sum = 0f;
            frame_count = 0L;
        }

        private void update_rgb_field(float dt) {
            apply_state_requests();
            hue_phase = (hue_phase + dt * hue_speed) % hue_steps;
            shimmer_phase = (shimmer_phase + dt * shimmer_speed) % hue_steps;
            scan_pos = (scan_pos + dt * scan_speed) % scan_wrap;
            ripple_pos = (ripple_pos + dt * ripple_speed) % ripple_wrap;
            intro_s += dt;
            mood_time += dt;
            prev_mood_time += dt;
            if (mood_mix < 1f) mood_mix = Math.min(1f, mood_mix + dt / mood_blend_s);
            if (target_mood == thinking_mood.command
                    || (mood_mix < 1f && prev_mood == thinking_mood.command)) update_terminal(dt);
            update_error_overlay(dt);
            update_glitch(dt);
            log_frame_stats(dt);
        }

        private void apply_state_requests() {
            thinking_mood want = requested_mood;
            if (want != target_mood) {
                prev_mood = target_mood;
                prev_mood_time = mood_time;
                target_mood = want;
                mood_time = 0f;
                mood_mix = 0f;
                if (want == thinking_mood.command) prefill_terminal();
                log.fine("mood " + prev_mood + " to " + target_mood + " err_level=" + err_level);
            }
            boolean want_error = requested_error;
            boolean shock = false;
            if (want_error != err_active) {
                err_active = want_error;
                if (err_active) { err_time = 0f; shock = true; }
                log.fine("error overlay " + (err_active ? "raised" : "recovering") + " err_level=" + err_level);
            }
            int seq = error_shock_seq.get();
            if (seq != seen_shock_seq) {
                seen_shock_seq = seq;
                if (err_active) shock = true;
            }
            if (shock) trigger_shock();
        }

        private void trigger_shock() {
            long now = System.nanoTime();
            if (now - last_shock_ns < shock_min_gap_ns) {
                log.fine("shock suppressed by rate limit gap_ms=" + (now - last_shock_ns) / 1_000_000L);
                return;
            }
            last_shock_ns = now;
            shock_energy = 1f;
        }

        private void update_error_overlay(float dt) {
            float target = err_active ? 1f : 0f;
            if (err_level < target) err_level = Math.min(target, err_level + dt * err_rise_per_sec);
            else if (err_level > target) err_level = Math.max(target, err_level - dt * err_fall_per_sec);
            if (err_level <= 0f && !err_active) {
                shock_energy = err_time = err_beat = 0f;
                shake_x = shake_y = 0;
                Arrays.fill(row_shift, 0);
                return;
            }
            err_time += dt;
            shock_energy = Math.max(0f, shock_energy - dt * shock_decay_per_sec);
            err_beat = compute_beat();
            if (!err_active) err_beat *= err_level;
            stripe_scroll = (stripe_scroll + dt * (err_active ? 14f : 5f)) % stripe_period;

            ThreadLocalRandom r = ThreadLocalRandom.current();
            boolean calm = reduced_motion;
            tear_timer -= dt;
            if (tear_timer <= 0f) {
                tear_timer = .05f + r.nextFloat() * .07f;
                Arrays.fill(row_shift, 0);
                int tears = calm ? 0 : err_active ? 1 + r.nextInt(3) : (err_level > .5f ? 1 : 0);
                for (int n = 0; n < tears; n++) {
                    row_shift[r.nextInt(grid_size)] = (r.nextBoolean() ? 1 : -1) * (1 + r.nextInt(3));
                }
            }
            boolean shaking = !calm && err_level > .6f
                    && (shock_energy > .05f || (err_active && r.nextInt(100) < 5));
            shake_x = shaking ? r.nextInt(3) - 1 : 0;
            shake_y = shaking ? r.nextInt(3) - 1 : 0;
        }

        // Double pulse (lub-dub) about 1.7 flashes per second. Reduced motion uses a slow sine instead.
        private float compute_beat() {
            if (reduced_motion) return .5f + .5f * sin_lut[(int)(err_time * (hue_steps / 2.2f)) & hue_mask];
            float t = err_time % heartbeat_period_s;
            float lub = (float)Math.exp(-t * 13f);
            float d = t - .22f;
            float dub = d < 0f ? 0f : .7f * (float)Math.exp(-d * 13f);
            return Math.max(lub, dub);
        }

        private void update_glitch(float dt) {
            float decay = dt * glitch_decay_per_sec;
            for (int i = 0; i < grid_cells; i++) {
                float e = glitch_energy[i];
                if (e > 0f) glitch_energy[i] = Math.max(0f, e - decay);
            }
            float rate;
            int lo, span;
            if (err_level > .5f) { rate = 55f; lo = hue_red - 6; span = 14; }
            else if (target_mood == thinking_mood.command) { rate = 14f; lo = hue_cyan - 8; span = 16; }
            else if (target_mood == thinking_mood.finishing) { rate = 22f; lo = hue_green - 7; span = 14; }
            else { rate = 70f; lo = 0; span = hue_steps; }
            glitch_accum += dt * rate;
            int flips = (int)glitch_accum;
            glitch_accum -= flips;
            if (flips > glitch_max_per_frame) flips = glitch_max_per_frame;
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int n = 0; n < flips; n++) {
                int i = r.nextInt(grid_cells);
                glitch_energy[i] = 1f;
                glitch_hue[i] = (lo + r.nextInt(span)) & hue_mask;
            }
        }

        private void log_frame_stats(float dt) {
            frame_count++;
            frame_time_sum += dt;
            if (frame_count % frame_stats_interval != 0) return;
            if (log.isLoggable(Level.FINE)) {
                float avg_ms = frame_time_sum * 1000f / frame_stats_interval;
                log.fine(String.format("rgb field frames=%d avg_frame_ms=%.2f fps=%.1f mood=%s err_level=%.2f",
                        frame_count, avg_ms, 1000f / Math.max(.001f, avg_ms), target_mood, err_level));
            }
            frame_time_sum = 0f;
        }

        // Terminal matrix: every row is a 16 bit mask of lit cells that scrolls up in bursts.
        private int next_terminal_line() {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            if (r.nextInt(100) < 14) return 0;
            int bits = 0, pos = r.nextInt(3), max_end = grid_size - r.nextInt(4);
            while (pos < max_end) {
                int word = 2 + r.nextInt(5);
                for (int k = 0; k < word && pos + k < max_end; k++) bits |= 1 << (pos + k);
                pos += word + 1 + r.nextInt(2);
            }
            return bits;
        }

        private static int cursor_column(int bits) {
            return Math.min(grid_size - 1, 32 - Integer.numberOfLeadingZeros(bits));
        }

        private void prefill_terminal() {
            for (int y = 0; y < grid_size; y++) term_rows[y] = next_terminal_line();
            term_cursor_x = cursor_column(term_rows[grid_size - 1]);
        }

        private void update_terminal(float dt) {
            term_scan = (term_scan + dt * term_scan_speed) % (grid_size + 8);
            term_accum += dt;
            int guard = 0;
            while (term_accum >= term_interval && guard++ < 3) {
                term_accum -= term_interval;
                System.arraycopy(term_rows, 1, term_rows, 0, grid_size - 1);
                int bits = next_terminal_line();
                term_rows[grid_size - 1] = bits;
                term_cursor_x = cursor_column(bits);
                term_interval = .055f + ThreadLocalRandom.current().nextFloat() * .075f;
            }
            if (term_accum > term_interval) term_accum = 0f;
        }

        private Color mood_color(thinking_mood mood, float clock, int x, int y, int i) {
            if (mood == thinking_mood.command) return terminal_color(x, y, i);
            if (mood == thinking_mood.finishing) return finish_color(x, clock, i);
            return rainbow_color(x, y, i);
        }

        private Color rainbow_color(int x, int y, int i) {
            int hue = (frame_hue_base + x * 10 + y * 8 + row_warp[y]) & hue_mask;
            float scan_d = (x + y) - scan_pos;
            int tier;
            if ((scan_d >= 0f && scan_d < 2.2f) || Math.abs(cell_radius[i] - ripple_pos) < .8f) tier = tier_hot;
            else tier = sin_lut[(cell_phase[i] + frame_shimmer) & hue_mask] > -.15f ? tier_full : tier_dim;
            return hue_palette[tier][hue];
        }

        private Color terminal_color(int x, int y, int i) {
            int hue = (hue_cyan + (cell_phase[i] >> 5) - 4) & hue_mask;
            if (y == grid_size - 1 && x == term_cursor_x && ((elapsed_ns / 250_000_000L) & 1L) == 0L) {
                return hue_palette[tier_hot][hue];
            }
            int tier;
            if (((term_rows[y] >> x) & 1) != 0) {
                tier = y > 11 ? tier_bright : y > 6 ? tier_full : y > 2 ? tier_mid : tier_dim;
            } else {
                tier = tier_ember;
            }
            if (y == (int)term_scan) tier = Math.min(tier_hot, tier + 1);
            return hue_palette[tier][hue];
        }

        private Color finish_color(int x, float clock, int i) {
            int hue = (hue_green + (cell_phase[i] >> 5) - 4) & hue_mask;
            float reveal = clamp01((clock - check_delay_s) / check_reveal_s);
            if (reveal > 0f) {
                int glyph = check_mask[i];
                if (glyph != 0 && x <= 2f + reveal * 10.5f + (glyph == 2 ? 1f : 0f)) {
                    return hue_palette[glyph == 1 ? tier_hot : tier_ember][hue];
                }
            }
            float b = ((cell_radius[i] + (clock % finish_ring_period) * finish_ring_speed) / finish_ring_spacing) % 1f;
            int tier;
            if (b < .14f) tier = tier_hot;
            else if (b < .26f || b > .93f) tier = tier_bright;
            else if (b < .5f) tier = tier_full;
            else tier = sin_lut[(cell_phase[i] + frame_shimmer) & hue_mask] > .1f ? tier_full : tier_mid;
            return hue_palette[tier][hue];
        }

        private Color glitch_color(int i) {
            int low = target_mood == thinking_mood.thinking ? tier_full : tier_bright;
            return hue_palette[glitch_energy[i] > .55f ? tier_hot : low][glitch_hue[i]];
        }

        // Danger matrix: scrolling hazard stripes, tearing rows, heartbeat pulse and a "!" glyph.
        private Color error_color(int x, int y, int i) {
            int hue = (hue_red + (cell_phase[i] >> 5) - 4) & hue_mask;
            if (shock_energy > .02f && cell_noise_a[i] < shock_energy) return hue_palette[tier_hot][hue];
            if (glitch_energy[i] > .02f) return hue_palette[glitch_energy[i] > .5f ? tier_bright : tier_full][hue];
            int sx = (x - row_shift[y]) & grid_mask;
            if (err_level > .5f) {
                int glyph = exclaim_mask[y * grid_size + sx];
                if (glyph == 1) return hue_palette[err_active ? tier_hot : tier_full][hue];
                if (glyph == 2) return hue_palette[tier_ember][hue];
            }
            boolean on = (sx + y + (int)stripe_scroll) % stripe_period < stripe_period / 2;
            int tier;
            if (err_active) {
                if (on) tier = err_beat > .55f ? tier_bright : tier_full;
                else tier = err_beat > .3f ? tier_mid : tier_ember;
            } else {
                tier = on ? (err_level > .6f ? tier_full : err_level > .3f ? tier_mid : tier_dim) : tier_ember;
            }
            return hue_palette[tier][hue];
        }

        private Color border_color() {
            if (err_level > .5f) return hue_palette[!err_active ? tier_mid : err_beat > .4f ? tier_hot : tier_full][hue_red];
            thinking_mood m = mood_mix >= .5f ? target_mood : prev_mood;
            if (m == thinking_mood.command) return hue_palette[tier_full][hue_cyan];
            if (m == thinking_mood.finishing) return hue_palette[tier_full][hue_green];
            return hue_palette[tier_full][frame_hue_base];
        }

        private void draw_status_label(Graphics2D g) {
            String text;
            Color color;
            boolean dots = true;
            if (err_level > .5f) {
                if (err_active) {
                    text = "ERROR";
                    color = hue_palette[err_beat > .3f ? tier_hot : tier_bright][hue_red];
                    dots = false;
                } else {
                    text = "RECOVERING";
                    color = hue_palette[tier_bright][hue_amber];
                }
            } else if (target_mood == thinking_mood.command) {
                text = "EXECUTING";
                color = hue_palette[tier_bright][hue_cyan];
            } else if (target_mood == thinking_mood.finishing) {
                text = "FINALIZING";
                color = hue_palette[tier_bright][hue_green];
            } else {
                text = "THINKING";
                color = text_color();
            }
            draw_label(g, text, canvas_width / 2, 132, color, dots);
        }

        private void render_rgb_field(Graphics2D g) {
            frame_hue_base = (int)hue_phase & hue_mask;
            frame_shimmer = (int)shimmer_phase & hue_mask;
            for (int y = 0; y < grid_size; y++) {
                row_warp[y] = (int)(sin_lut[(y * 26 + frame_shimmer) & hue_mask] * 20f);
            }
            int ox = grid_origin_x + shake_x, oy = grid_origin_y + shake_y;
            px(g, border_color(), ox - 4, oy - 4, grid_pixels + 8, grid_pixels + 8);
            px(g, ink, ox - 3, oy - 3, grid_pixels + 6, grid_pixels + 6);

            boolean blending = mood_mix < 1f;
            boolean overlay = err_level > 0f;
            for (int y = 0; y < grid_size; y++) {
                int row = y * grid_size;
                int cell_y = oy + y * cell_pitch;
                for (int x = 0; x < grid_size; x++) {
                    int i = row + x;
                    float age = intro_s - (x + y) * .012f;
                    Color c;
                    if (age < 0f) {
                        c = ink_soft;
                    } else {
                        c = mood_color(target_mood, mood_time, x, y, i);
                        if (blending && cell_noise_a[i] >= mood_mix) c = mood_color(prev_mood, prev_mood_time, x, y, i);
                        if (glitch_energy[i] > .02f) c = glitch_color(i);
                        if (overlay && cell_noise_b[i] < err_level) c = error_color(x, y, i);
                        else if (age < .07f) c = hue_palette[tier_hot][frame_hue_base];
                    }
                    g.setColor(c);
                    g.fillRect(ox + x * cell_pitch, cell_y, cell_fill, cell_fill);
                }
            }
            draw_status_label(g);
        }

        // -----------------------------------------------------------------
        // 2. Robot cutting a tree: progressive notch, chips, fall and reset
        // -----------------------------------------------------------------
        private void update_tree(float dt) {
            float cycle = (elapsed_ns % tree_cycle_ns) / (float)tree_cycle_ns;
            saw_phase = (float)Math.sin(elapsed_ns / 55_000_000.0) * .5f + .5f;
            if (cycle < .58f) {
                tree_cut = ease_in_out(cycle / .58f); tree_fall = 0f;
            } else if (cycle < .78f) {
                tree_cut = 1f; tree_fall = ease_in((cycle - .58f) / .20f);
            } else {
                tree_cut = 1f - ease_out((cycle - .78f) / .22f);
                tree_fall = 1f - ease_out((cycle - .78f) / .22f);
            }
            int frame = (int)(elapsed_ns / 95_000_000L);
            if (tree_cut > .08f && tree_cut < .94f && frame != last_tree_chip_frame) {
                spawn_wood_chips(); last_tree_chip_frame = frame;
            }
            particles.update(dt,88f);
        }

        private void spawn_wood_chips() {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int i=0;i<3;i++) particles.spawn(43f+r.nextInt(-2,4),84f+r.nextInt(-2,3),
                    -18f+r.nextFloat()*40f,-35f-r.nextFloat()*30f,
                    .48f+r.nextFloat()*.32f,r.nextInt(1,3),r.nextBoolean()?wood_light:leaf_light);
        }

        private void render_tree(Graphics2D g) {
            // A data-centre silhouette in the distance, kept secondary to the story.
            px(g,new Color(13,28,21),7,111,106,2); px(g,new Color(18,43,31),9,113,102,1);
            px(g,new Color(26,43,38),84,69,20,39); px(g,new Color(42,61,53),87,72,14,2);
            px(g,new Color(10,18,17),89,78,2,25); px(g,new Color(10,18,17),95,78,2,25);
            for(int i=0;i<3;i++){ px(g,new Color(64,174,113),88,82+i*7,2,2); px(g,new Color(64,174,113),94,82+i*7,2,2); }

            Graphics2D tree=(Graphics2D)g.create();
            try { tree.translate(42,91); tree.rotate(tree_fall*.92); draw_tree_sprite(tree); }
            finally { tree.dispose(); }
            draw_robot(g);
            particles.render(g);
            draw_label(g,"THINKING",70,132);
        }

        private void draw_tree_sprite(Graphics2D g) {
            px(g,wood_dark,-5,-2,11,24); px(g,wood_mid,-3,-1,7,22); px(g,wood_light,-2,0,2,18);
            px(g,wood_dark,-6,18,13,5);
            int notch=Math.round(tree_cut*8f);
            px(g,ink,-5,7,notch,4);
            px(g,new Color(205,151,83),-5,7,Math.max(0,notch-2),1);
            // Distinct pixel clusters make the canopy read as a tree, not a blob.
            px(g,leaf_dark,-22,-34,15,17); px(g,leaf_mid,-17,-42,20,20);
            px(g,leaf_dark,1,-39,19,18); px(g,leaf_mid,8,-31,15,16);
            px(g,leaf_dark,-13,-25,29,15); px(g,leaf_light,-12,-38,8,5);
            px(g,leaf_light,3,-31,8,4); px(g,new Color(126,207,105),-3,-42,4,3);
            px(g,new Color(28,85,48),-23,-25,7,5); px(g,new Color(28,85,48),16,-25,7,5);
        }

        private void draw_robot(Graphics2D g) {
            // Tank treads and chassis
            px(g,ink,68,99,27,8); px(g,steel_dark,70,98,23,7); px(g,steel_mid,73,100,17,3);
            px(g,steel_light,75,99,7,1);
            for(int i=0;i<4;i++) px(g,ink,73+i*5,104,2,2);
            // Body, status light and head
            px(g,ink,73,77,19,20); px(g,steel_dark,75,78,15,17); px(g,steel_mid,77,80,11,12);
            px(g,steel_light,78,80,3,3); px(g,accent(),84,84,4,4); px(g,new Color(255,232,151),85,85,2,2);
            px(g,steel_dark,75,65,17,13); px(g,steel_mid,77,66,13,10); px(g,steel_light,78,66,8,2);
            px(g,ink,85,70,4,4); px(g,new Color(108,230,255),86,71,2,2);
            px(g,steel_dark,82,61,2,5); px(g,accent(),81,59,4,2);
            // Extended arm and reciprocating saw
            px(g,steel_dark,69,82,7,4); px(g,steel_mid,63,82,8,3);
            int sx=53+Math.round(saw_phase*3f);
            px(g,ink,sx,80,13,7); px(g,steel_mid,sx+1,81,11,4);
            px(g,steel_light,sx+2,80,9,1);
            for(int i=0;i<5;i++) px(g,steel_light,sx+2+i*2,85,1,2);
            px(g,new Color(255,188,68),sx+10,82,2,2);
        }

        // -----------------------------------------------------------------
        // 3. Matrix Pac-Man: consumes classic Android bot silhouettes
        // -----------------------------------------------------------------
        private void init_matrix() {
            ThreadLocalRandom r=ThreadLocalRandom.current();
            for(int i=0;i<matrix_y.length;i++){
                matrix_y[i]=r.nextFloat()*canvas_height;
                matrix_speed[i]=18f+r.nextFloat()*35f;
                matrix_seed[i]=r.nextInt(2);
            }
            android_eaten=new boolean[android_positions.length];
        }

        private void update_pacman(float dt) {
            pacman_progress+=dt*.72f;
            pacman_mouth=(float)(.5+.5*Math.sin(elapsed_ns/72_000_000.0));
            float path=pacman_progress%android_positions.length;
            int target=(int)path;
            if(path-target>.78f) android_eaten[target]=true;
            boolean all=true;
            for(boolean eaten:android_eaten) all &= eaten;
            if(all){ Arrays.fill(android_eaten,false); pacman_progress=(float)Math.ceil(pacman_progress); }
            for(int i=0;i<matrix_y.length;i++){
                matrix_y[i]+=matrix_speed[i]*dt;
                if(matrix_y[i]>canvas_height+8){
                    matrix_y[i]=-8f; matrix_seed[i]=ThreadLocalRandom.current().nextInt(2);
                }
            }
        }

        private void render_pacman(Graphics2D g) {
            px(g,matrix_bg,5,8,110,111);
            for(int y=13;y<116;y+=8) px(g,new Color(11,34,22),7,y,106,1);
            for(int i=0;i<matrix_y.length;i++){
                int x=10+i*12, y=Math.round(matrix_y[i]);
                for(int row=0;row<4;row++){
                    int digit=(matrix_seed[i]+row+(int)(elapsed_ns/210_000_000L))&1;
                    draw_digit(g,digit,x,y+row*8,row==0?matrix_bright:row==1?matrix_mid:matrix_dim);
                }
            }
            for(int i=0;i<android_positions.length;i++){
                int x=Math.round(android_positions[i][0]), y=Math.round(android_positions[i][1]);
                if(!android_eaten[i]) draw_android(g,x,y);
                else {
                    int blink=(int)((elapsed_ns/80_000_000L+i)%3);
                    px(g,matrix_bright,x-3,y-2,2+blink,2);
                    px(g,matrix_mid,x+3,y+3,2,2);
                }
            }
            draw_pacman(g);
            draw_label(g,"THINKING",70,132);
        }

        private void draw_digit(Graphics2D g,int digit,int x,int y,Color c) {
            if(digit==0){
                px(g,c,x,y,4,1); px(g,c,x,y+1,1,3); px(g,c,x+3,y+1,1,3); px(g,c,x,y+4,4,1);
            } else {
                px(g,c,x+1,y,2,1); px(g,c,x+2,y+1,1,4); px(g,c,x,y+4,4,1);
            }
        }

        private void draw_android(Graphics2D g,int cx,int cy) {
            int s=2, w=10*s, h=6*s, left=cx-w/2, top=cy-8*s;
            // Antennae and unmistakable rounded/domed Android head, pixel-built.
            px(g,android_shadow,left+s,top-2*s,s,3*s);
            px(g,android_shadow,left+w-2*s,top-2*s,s,3*s);
            px(g,android_green,left+s,top,w-2*s,h);
            px(g,android_green,left+2*s,top-s,w-4*s,2*s);
            px(g,new Color(111,244,145),left+2*s,top,w-4*s,s);
            px(g,matrix_bg,left+3*s,top+2*s,s,s); px(g,matrix_bg,left+6*s,top+2*s,s,s);
            // Torso, separate arms, and two legs match the standard robot mark.
            px(g,android_green,left+s,top+h+s,w-2*s,5*s);
            px(g,android_shadow,left+s,top+h+5*s,w-2*s,s);
            px(g,android_green,left-s,top+h+s,s,5*s);
            px(g,android_green,left+w,top+h+s,s,5*s);
            px(g,android_green,left+2*s,top+h+6*s,2*s,3*s);
            px(g,android_green,left+6*s,top+h+6*s,2*s,3*s);
        }

        private void draw_pacman(Graphics2D g) {
            float p=pacman_progress%android_positions.length;
            int segment=(int)p;
            float t=ease_in_out(p-segment);
            float[] a=android_positions[segment], b=android_positions[(segment+1)%android_positions.length];
            int x=Math.round(lerp(a[0],b[0],t)), y=Math.round(lerp(a[1],b[1],t));
            int mouth=Math.round(2f+pacman_mouth*5f);
            // Pixel-disc body, then a dark angular bite which opens and closes.
            px(g,matrix_bright,x-2,y-7,5,1); px(g,matrix_bright,x-5,y-6,11,2);
            px(g,matrix_bright,x-7,y-4,14,7); px(g,matrix_bright,x-5,y+3,11,2);
            px(g,matrix_bright,x-2,y+5,5,1);
            int direction=Math.abs(b[0]-a[0])>=Math.abs(b[1]-a[1])
                    ? (b[0]>=a[0]?1:-1) : (b[1]>=a[1]?2:-2);
            if(direction==1) px(g,matrix_bg,x+1,y-2,7,mouth);
            else if(direction==-1) px(g,matrix_bg,x-8,y-2,7,mouth);
            else if(direction==2) px(g,matrix_bg,x-2,y+1,mouth,7);
            else px(g,matrix_bg,x-2,y-8,mouth,7);
            px(g,new Color(226,255,231),x-2,y-2,2,2);
        }

        private void draw_label(Graphics2D g,String label,int center_x,int baseline_y) {
            draw_label(g,label,center_x,baseline_y,text_color(),true);
        }

        private void draw_label(Graphics2D g,String label,int center_x,int baseline_y,Color color,boolean animate_dots) {
            String value=label;
            if(animate_dots){
                int phase=(int)((elapsed_ns/330_000_000L)%4);
                value=label+(phase==0?"":phase==1?".":phase==2?"..":"...");
            }
            g.setFont(label_font);
            FontMetrics fm=g.getFontMetrics();
            int width=fm.stringWidth(value), x=center_x-width/2;
            px(g,label_box,x-4,baseline_y-10,width+8,14);
            g.setColor(label_shadow); g.drawString(value,x+1,baseline_y+1);
            g.setColor(color); g.drawString(value,x,baseline_y);
        }

        @Override public Dimension getPreferredSize(){ return new Dimension(panel_width,panel_height); }
        @Override public Dimension getMinimumSize(){ return new Dimension(100,120); }
        @Override public void removeNotify(){ stop(); super.removeNotify(); }
    }

    // Overlay wrapper. Existing public API retained.
    public static class ThinkingOverlay extends JPanel {
        private final AnvilThinkingAnimation animation;
        private final JComponent target;
        private boolean visible;

        public ThinkingOverlay(JComponent target) {
            this.target=target;
            animation=new AnvilThinkingAnimation();
            setLayout(null); setOpaque(false); setVisible(false); add(animation);
        }
        @Override public void doLayout() {
            Dimension d=animation.getPreferredSize();
            animation.setBounds((getWidth()-d.width)/2,(getHeight()-d.height)/2,d.width,d.height);
        }
        public void showAnimation() { showAnimation(thinking_mood.thinking); }

        public void showAnimation(thinking_mood initial_mood) {
            if(visible) return;
            try {
                visible=true; animation.setVisible(true); setVisible(true); animation.start(initial_mood); revalidate(); repaint();
            } catch(Throwable failure) {
                log.log(Level.SEVERE,"ThinkingOverlay show failed",failure);
                visible=false; setVisible(false);
            }
        }
        /**
         * Hides the overlay and clears the area it occupied. The overlay lives in a
         * JLayeredPane above the chat, so simply calling setVisible(false) can leave
         * the last frame painted on screen ("animation stops but stays in place").
         */
        public void hideAnimation() {
            boolean onScreen = visible || isVisible();
            visible = false;
            animation.stop();
            animation.setVisible(false);
            setVisible(false);
            if (!onScreen) return;
            Container parent = getParent();
            if (parent != null) {
                Rectangle r = getBounds();
                parent.repaint(r.x, r.y, r.width, r.height);
                parent.revalidate();
                // Paint the vacated region right now; a deferred repaint can leave the
                // last frame visible for a moment on slower machines.
                try {
                    if (parent.isShowing() && parent instanceof JComponent jparent) {
                        jparent.paintImmediately(r.x, r.y, r.width, r.height);
                    }
                } catch (Exception ignored) { }
            }
            repaint();
            if (target != null) target.repaint();
        }
        public boolean isShowing(){ return visible && animation.isRunning(); }

        public void set_mood(thinking_mood mood) { animation.set_mood(mood); }
        public void report_error() { animation.report_error(); }
        public void clear_error() { animation.clear_error(); }
        public boolean is_error_active() { return animation.is_error_active(); }
        public void set_reduced_motion(boolean enabled) { animation.set_reduced_motion(enabled); }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if(!visible || !animation.isRunning()) return;
            Graphics2D g=(Graphics2D)graphics.create();
            try { g.setColor(new Color(0,0,0,112)); g.fillRect(0,0,getWidth(),getHeight()); }
            finally { g.dispose(); }
        }
        @Override public void removeNotify(){ animation.stop(); super.removeNotify(); }
    }

    // Compatibility component for older call sites.
    public static class PulsingDots extends JPanel {
        private static final int dot_count=3, dot_size=8, spacing=14;
        private final Timer timer;
        private float phase;

        public PulsingDots() {
            setOpaque(false);
            setPreferredSize(new Dimension(dot_count*(dot_size+spacing),dot_size+4));
            timer=new Timer(40,event->{ phase+=.12f; repaint(); });
        }
        public void start(){ if(!timer.isRunning()) timer.start(); }
        public void stop(){ timer.stop(); }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_OFF);
                Color base=accent(); int cy=getHeight()/2;
                for(int i=0;i<dot_count;i++){
                    float wave=.5f+.5f*(float)Math.sin(phase-i*.72f);
                    int size=Math.max(2,Math.round(dot_size*(.45f+wave*.55f)));
                    int x=i*(dot_size+spacing)+dot_size/2;
                    int alpha=clamp(Math.round(135+wave*120),0,255);
                    g.setColor(new Color(base.getRed(),base.getGreen(),base.getBlue(),alpha));
                    g.fillRect(x-size/2,cy-size/2,size,size);
                }
            } finally { g.dispose(); }
        }
        @Override public void removeNotify(){ stop(); super.removeNotify(); }
    }
}