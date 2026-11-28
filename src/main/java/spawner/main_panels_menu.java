package spawner;

import genesys.task_registry;

import javax.swing.*;
import java.awt.*;

/**
 * Pinned horizontal toolbox above the panels area (IntelliJ-style):
 * PANELS opens the panel-visibility popup (same content as Ctrl+M),
 * TASKS shows running processes, AGENT opens the OwlCat Agent harness as a
 * full activity, SETTINGS swaps in the settings view (its label becomes
 * CLOSE while that view is open) and ABOUT shows kit info, Discord and credits.
 *
 * The bar never scrolls away and stays visible in every view.
 */
public class main_panels_menu {

    private static JButton panelsBtn;
    private static JButton tasksBtn;
    private static JButton agentBtn;
    private static JButton settingsBtn;
    private static JButton aboutBtn;
    private static JLabel statusLabel;

    public static JComponent build() {
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, app_theme.separator()),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        left.setOpaque(false);

        panelsBtn = toolButton("Panels");
        panelsBtn.setToolTipText("Show panels view and toggle visibility (Ctrl+M)");
        panelsBtn.addActionListener(e -> {
            main_frame.showPanels();
            main_frame.showVisibilityMenuAt(panelsBtn, 0, panelsBtn.getHeight());
        });

        tasksBtn = toolButton("Tasks");
        tasksBtn.setToolTipText("Running tasks, usage stats, end or restart a process");
        tasksBtn.addActionListener(e -> toggleCard("tasks", tasksBtn));

        agentBtn = toolButton("Agent");
        agentBtn.setToolTipText("Open OwlCat Agent harness as a full activity");
        agentBtn.addActionListener(e -> toggleCard("agent", agentBtn));

        settingsBtn = toolButton("Settings");
        settingsBtn.setToolTipText("Open settings (replaces panels area)");
        settingsBtn.addActionListener(e -> toggleCard("settings", settingsBtn));

        aboutBtn = toolButton("About");
        aboutBtn.setToolTipText("About the kit, Discord and credits");
        aboutBtn.addActionListener(e -> toggleCard("about", aboutBtn));

        left.add(panelsBtn);
        left.add(tasksBtn);
        left.add(agentBtn);
        left.add(settingsBtn);
        left.add(aboutBtn);
        bar.add(left, BorderLayout.WEST);

        statusLabel = new JLabel();
        statusLabel.setFont(new Font("Consolas", Font.PLAIN, 11));
        statusLabel.setForeground(app_theme.muted());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        right.add(statusLabel);
        bar.add(right, BorderLayout.EAST);

        refresh();
        return bar;
    }

    /** Clicking the active view's button returns to the panels view. */
    private static void toggleCard(String card, JButton source) {
        if (card.equals(main_frame.activeCard())) {
            main_frame.showPanels();
        } else {
            main_frame.showCard(card);
        }
    }

    private static JButton toolButton(String text) {
        JButton b = new JButton(text);
        b.setFont(new Font("Segoe UI", Font.BOLD, 12));
        b.setFocusPainted(false);
        b.setContentAreaFilled(false);
        b.setOpaque(false);
        b.setBorder(BorderFactory.createEmptyBorder(5, 12, 5, 12));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseEntered(java.awt.event.MouseEvent e) {
                if (!isActive(b)) b.setContentAreaFilled(true);
            }
            @Override public void mouseExited(java.awt.event.MouseEvent e) {
                if (!isActive(b)) b.setContentAreaFilled(false);
            }
        });
        return b;
    }

    private static boolean isActive(JButton b) {
        String card = main_frame.activeCard();
        if (b == settingsBtn) return "settings".equals(card);
        if (b == tasksBtn) return "tasks".equals(card);
        if (b == agentBtn) return "agent".equals(card);
        if (b == aboutBtn) return "about".equals(card);
        return false;
    }

    private static void paintActive(JButton b, boolean active) {
        if (b == null) return;
        b.setContentAreaFilled(active);
        b.setOpaque(active);
        if (active) {
            b.setBackground(app_theme.accentBorder());
            b.setForeground(app_theme.brand());
        } else {
            b.setForeground(app_theme.text());
        }
    }

    /** Refresh status text, running-task count and active-view highlight. */
    public static void refresh() {
        try {
            if (statusLabel != null) {
                int visible = 0;
                int total = main_frame.managedPanels.size();
                for (JComponent c : main_frame.managedPanels.values()) {
                    if (c != null && c.isVisible()) visible++;
                }
                int running = task_registry.runningCount();
                statusLabel.setText(visible + " / " + total + " panels visible"
                        + (running > 0 ? "  |  " + running + " task" + (running == 1 ? "" : "s") + " running" : ""));
            }
            if (settingsBtn != null) {
                settingsBtn.setText("settings".equals(main_frame.activeCard()) ? "Close" : "Settings");
                settingsBtn.setToolTipText("settings".equals(main_frame.activeCard())
                        ? "Close settings and return to panels"
                        : "Open settings (replaces panels area)");
            }
            paintActive(settingsBtn, "settings".equals(main_frame.activeCard()));
            paintActive(tasksBtn, "tasks".equals(main_frame.activeCard()));
            paintActive(agentBtn, "agent".equals(main_frame.activeCard()));
            paintActive(aboutBtn, "about".equals(main_frame.activeCard()));
        } catch (Exception ignored) {}
    }
}
