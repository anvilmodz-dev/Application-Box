package genesys.notifications;

import genesys.tools.utility_tools;
import spawner.main_frame;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

public class NotificationManager {

    private static final int TOAST_WIDTH = 320;
    private static final int TOAST_HEIGHT = 52;
    private static final int GAP = 8;
    private static final int MARGIN = 16;
    private static final int DISPLAY_MS = 4000;
    private static final int ANIM_MS = 300;

    private static final List<ToastPanel> activeToasts = new ArrayList<>();
    private static Timer layoutTimer;

    private NotificationManager() {}

    public static void showSuccess(String message) {
        // Every success toast plays the standard chime so feedback is
        // consistent across panels (one place to change it).
        try { utility_tools.play_success_sound(); } catch (Exception ignored) {}
        show(message, new Color(0, 200, 83), "OK");
    }
    public static void showError(String message)   { show(message, new Color(230, 70, 70), "WARN"); }
    public static void showInfo(String message)    { show(message, new Color(50, 130, 220), "i"); }

    private static void show(String message, Color accent, String prefix) {
        if (main_frame.mainFrameInstance == null) return;
        SwingUtilities.invokeLater(() -> {
            JLayeredPane lp = main_frame.mainFrameInstance.getLayeredPane();
            ToastPanel toast = new ToastPanel(message, accent, prefix);
            lp.add(toast, JLayeredPane.PALETTE_LAYER);
            activeToasts.add(toast);
            toast.startSlideIn();
            scheduleDismiss(toast);
            relayout();
        });
    }

    private static void scheduleDismiss(ToastPanel toast) {
        Timer t = new Timer(DISPLAY_MS, e -> dismiss(toast));
        t.setRepeats(false);
        t.start();
    }

    private static void dismiss(ToastPanel toast) {
        activeToasts.remove(toast);
        toast.startSlideOut();
        Timer cleanup = new Timer(ANIM_MS, e -> {
            if (toast.getParent() != null) {
                toast.getParent().remove(toast);
                main_frame.mainFrameInstance.getLayeredPane().revalidate();
                main_frame.mainFrameInstance.getLayeredPane().repaint();
            }
        });
        cleanup.setRepeats(false);
        cleanup.start();
        relayout();
    }

    private static void relayout() {
        if (layoutTimer != null && layoutTimer.isRunning()) return;
        layoutTimer = new Timer(20, e -> {
            layoutTimer = null;
            JLayeredPane lp = main_frame.mainFrameInstance.getLayeredPane();
            int bottom = lp.getHeight() - MARGIN;
            for (int i = activeToasts.size() - 1; i >= 0; i--) {
                ToastPanel t = activeToasts.get(i);
                if (t.isDismissed || t.getParent() == null) continue;
                int x = lp.getWidth() - TOAST_WIDTH - MARGIN;
                int y = bottom - TOAST_HEIGHT;
                t.setBounds(x, y, TOAST_WIDTH, TOAST_HEIGHT);
                bottom = y - GAP;
            }
        });
        layoutTimer.setRepeats(false);
        layoutTimer.start();
    }

    private static class ToastPanel extends JPanel {
        private final String message;
        private final Color accent;
        private final String prefix;
        private final Timer slideTimer;
        private int slideOffset;
        boolean isDismissed;

        ToastPanel(String message, Color accent, String prefix) {
            this.message = message;
            this.accent = accent;
            this.prefix = prefix;
            this.slideTimer = new Timer(16, null);
            setOpaque(false);
            setSize(TOAST_WIDTH, TOAST_HEIGHT);
            slideOffset = TOAST_WIDTH + 20;
        }

        void startSlideIn() {
            slideOffset = TOAST_WIDTH + 20;
            slideTimer.addActionListener(e -> {
                slideOffset = Math.max(0, slideOffset - 30);
                repaint();
                if (slideOffset <= 0) {
                    slideOffset = 0;
                    slideTimer.stop();
                }
            });
            slideTimer.start();
        }

        void startSlideOut() {
            isDismissed = true;
            slideOffset = 0;
            slideTimer.addActionListener(e -> {
                slideOffset += 30;
                repaint();
                if (slideOffset > TOAST_WIDTH + 20) slideTimer.stop();
            });
            slideTimer.start();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int alpha = isDismissed ? Math.max(0, 255 - slideOffset * 3) : 255;
            Color bg = new Color(30, 30, 35, alpha);
            g2.setColor(bg);
            g2.fillRoundRect(0, 0, w, h, 10, 10);

            g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), alpha));
            g2.fillRoundRect(0, 4, 4, h - 8, 2, 2);

            g2.setColor(new Color(180, 180, 190, alpha));
            g2.setFont(new Font("Consolas", Font.BOLD, 12));
            String tag = "[" + prefix + "]";
            g2.drawString(tag, 16, 22);

            g2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            String msg = message.length() > 38 ? message.substring(0, 35) + "..." : message;
            g2.drawString(msg, 16, 40);

            g2.dispose();
        }

        @Override
        public Dimension getPreferredSize() { return new Dimension(TOAST_WIDTH, TOAST_HEIGHT); }
    }
}
