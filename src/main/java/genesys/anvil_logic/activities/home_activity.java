package genesys.anvil_logic.activities;

import spawner.app_theme;
import spawner.main_panels_menu;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.Timer;
import java.util.TimerTask;

import static genesys.tools.utility_tools.getRandomTip;

/**
 * Home activity: owns the home screen chrome - header, tips banner, the
 * scrollable home wrapper that hosts all panels, plus the pinned toolbox
 * and the panels/settings card views above it.
 */
public class home_activity {

    private static JPanel cards;

    /** Card views holding the panels scroll and (lazily) the settings view. */
    public static JPanel getCards() {
        return cards;
    }

    /** Home wrapper: header + tips banner. Panels are added to this container. */
    public static JPanel buildHomeWrapper() {
        JPanel top_wrapper = new JPanel() {
            public Dimension getPreferredSize() {
                Dimension pref = super.getPreferredSize();
                Container parent = getParent();
                if (parent instanceof JViewport) {
                    pref.width = parent.getWidth();
                } else if (parent != null) {
                    pref.width = parent.getWidth();
                }
                return pref;
            }
        };
        top_wrapper.setLayout(new BoxLayout(top_wrapper, BoxLayout.Y_AXIS));
        top_wrapper.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        top_wrapper.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setOpaque(false);
        headerPanel.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel title_label = new JLabel("Anvil");
        title_label.setFont(new Font("Segoe UI", Font.BOLD, 26));
        title_label.setForeground(app_theme.brand());
        title_label.setHorizontalAlignment(SwingConstants.CENTER);
        title_label.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_BRAND);
        headerPanel.add(title_label, BorderLayout.CENTER);

        JLabel subtitle_label = new JLabel(genesys.constants.APP_LONG_NAME);
        subtitle_label.setFont(new Font("Segoe UI", Font.BOLD, 12));
        subtitle_label.setForeground(app_theme.text());
        subtitle_label.setHorizontalAlignment(SwingConstants.CENTER);
        subtitle_label.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_TEXT);

        JLabel credit_label = new JLabel(genesys.constants.APP_CREDIT);
        credit_label.setFont(new Font("Consolas", Font.PLAIN, 11));
        credit_label.setForeground(app_theme.brand2());
        credit_label.setHorizontalAlignment(SwingConstants.CENTER);
        credit_label.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_BRAND2);

        JPanel subtitleWrap = new JPanel(new GridLayout(2, 1, 0, 0));
        subtitleWrap.setOpaque(false);
        subtitleWrap.add(subtitle_label);
        subtitleWrap.add(credit_label);
        headerPanel.add(subtitleWrap, BorderLayout.SOUTH);

        top_wrapper.add(headerPanel);
        top_wrapper.add(Box.createVerticalStrut(app_theme.SPACE_12));

        JPanel tipsPanel = new JPanel(new BorderLayout());
        tipsPanel.setMaximumSize(new Dimension(800, 50));
        tipsPanel.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(app_theme.accentBorder()),
                "DID YOU KNOW?",
                TitledBorder.CENTER,
                TitledBorder.TOP,
                new Font("Consolas", Font.BOLD, 12),
                app_theme.brand2()
        ));

        JLabel tipsLabel = new JLabel(getRandomTip(), SwingConstants.CENTER);
        tipsLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        tipsLabel.setForeground(app_theme.text());
        tipsLabel.putClientProperty(app_theme.PROP_LABEL_KIND, app_theme.LABEL_TEXT);
        tipsPanel.add(tipsLabel, BorderLayout.CENTER);

        // Auto-rotate tips every 15 seconds
        new Timer("home-tips-rotator", true).scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                SwingUtilities.invokeLater(() -> tipsLabel.setText(getRandomTip()));
            }
        }, 15000, 15000);

        top_wrapper.add(tipsPanel);
        top_wrapper.add(Box.createVerticalStrut(20));
        return top_wrapper;
    }

    /**
     * Top area: pinned toolbox above, card views below (panels scroll;
     * settings replaces the panels area while the toolbar stays put).
     */
    public static JPanel buildTopArea(JPanel homeWrapper) {
        JScrollPane top_scroll = new JScrollPane(homeWrapper,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        top_scroll.getVerticalScrollBar().setUnitIncrement(16);

        JPanel topAreaPanel = new JPanel(new BorderLayout());
        topAreaPanel.add(main_panels_menu.build(), BorderLayout.NORTH);
        cards = new JPanel(new CardLayout());
        cards.add(top_scroll, "panels");
        topAreaPanel.add(cards, BorderLayout.CENTER);
        return topAreaPanel;
    }
}
