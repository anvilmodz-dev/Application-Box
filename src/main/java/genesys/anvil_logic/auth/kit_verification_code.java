package genesys.anvil_logic.auth;

import javax.swing.*;
import javax.swing.text.DefaultCaret;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;

public class kit_verification_code extends JDialog {

    private static long lastShownTime = 0;
    private static final long COOLDOWN_MS = 3 * 60 * 60 * 1000;

    private final JTextField[] digitFields = new JTextField[6];
    private String enteredKey = null;

    // ---------- Public interface ----------
    public static String showDialog(Frame owner) {
        long now = System.currentTimeMillis();
        if (lastShownTime != 0 && (now - lastShownTime) < COOLDOWN_MS) {
            return "654321";
        }
        lastShownTime = now;
        kit_verification_code dialog = new kit_verification_code(owner);
        dialog.setVisible(true);
        return dialog.getEnteredKey();
    }

    // ---------- Constructor ----------
    public kit_verification_code(Frame owner) {
        super(owner, "", true);
        setUndecorated(true);
        setBackground(new Color(0, 0, 0, 0));   // transparent for custom shape
        setupUI();
        pack();
        setLocationRelativeTo(owner);
    }

    // ---------- UI building ----------
    private void setupUI() {
        // Root panel with rounded corners and a soft shadow
        JPanel root = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                // Soft shadow
                int shadowSize = 8;
                for (int i = 0; i < shadowSize; i++) {
                    g2.setColor(new Color(0, 0, 0, (shadowSize - i) * 5));
                    g2.fillRoundRect(i, i, getWidth() - 2 * i, getHeight() - 2 * i, 30 + i, 30 + i);
                }

                // Main background (drawn first, will be partially covered by header's custom paint)
                g2.setColor(UIManager.getColor("Panel.background"));
                g2.fillRoundRect(shadowSize, shadowSize, getWidth() - 2 * shadowSize,
                        getHeight() - 2 * shadowSize, 30, 30);
                g2.dispose();
            }
        };
        root.setLayout(new BorderLayout());
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // ----- Header with rounded top corners -----
        JPanel header = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                int arc = 30;   // same as root's arc

                // Draw only the top part with rounded corners, bottom is flat because it merges with body
                g2.setColor(UIManager.getColor("Panel.background"));
                // Fill a rectangle and then round the top two corners using a clip
                RoundRectangle2D roundedRect = new RoundRectangle2D.Double(0, 0, w, h + arc, arc, arc);
                g2.setClip(new Rectangle(0, 0, w, h)); // limit drawing to header area
                g2.fill(roundedRect);
                g2.setClip(null);

                // Subtle border line at the bottom (optional)
                g2.setColor(UIManager.getColor("Component.borderColor"));
                g2.drawLine(0, h - 1, w, h - 1);

                g2.dispose();
                super.paintComponent(g); // paint children
            }
        };
        header.setOpaque(false);   // crucial - lets root's shadow and background show behind
        header.setPreferredSize(new Dimension(380, 60));
        header.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 24));

        JLabel headerTitle = new JLabel("Anvil", SwingConstants.CENTER);
        headerTitle.setFont(new Font("SansSerif", Font.BOLD, 22));
        headerTitle.setForeground(UIManager.getColor("Label.foreground"));
        header.add(headerTitle, BorderLayout.CENTER);

        root.add(header, BorderLayout.NORTH);

        // ----- Body -----
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(24, 30, 24, 30));

        // Instruction label
        JLabel subtitle = new JLabel("Enter the 6-digit code to continue");
        subtitle.setFont(new Font("SansSerif", Font.PLAIN, 13));
        subtitle.setForeground(UIManager.getColor("Label.foreground"));
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);
        body.add(subtitle);

        body.add(Box.createVerticalStrut(20));

        // Digit fields panel
        JPanel keyPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 0));
        keyPanel.setOpaque(false);
        for (int i = 0; i < 6; i++) {
            JTextField field = createDigitField();
            digitFields[i] = field;
            keyPanel.add(field);
            setupDigitBehavior(field, i);
        }
        keyPanel.setAlignmentX(Component.CENTER_ALIGNMENT);
        body.add(keyPanel);

        root.add(body, BorderLayout.CENTER);

        setContentPane(root);

        // ---- Window behavior ----
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                digitFields[0].requestFocusInWindow();
            }
        });

        // Escape closes dialog (enteredKey stays null)
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    // ---------- Create one digit field (unchanged) ----------
    private JTextField createDigitField() {
        JTextField field = new JTextField() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();

                if (isFocusOwner()) {
                    g2.setColor(UIManager.getColor("Panel.background"));
                } else if (!getText().isEmpty()) {
                    g2.setColor(UIManager.getColor("Panel.background"));
                } else {
                    g2.setColor(UIManager.getColor("TextField.background"));
                }
                g2.fillRoundRect(0, 0, w, h, 12, 12);

                g2.setColor(UIManager.getColor("Component.borderColor"));
                g2.drawRoundRect(0, 0, w - 1, h - 1, 12, 12);

                g2.dispose();
                super.paintComponent(g);
            }
        };
        field.setHorizontalAlignment(JTextField.CENTER);
        field.setFont(new Font("Monospaced", Font.BOLD, 28));
        field.setPreferredSize(new Dimension(52, 58));
        field.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        field.setOpaque(false);
        field.setForeground(spawner.app_theme.text());
        field.setCaret(new DefaultCaret() {
            { setBlinkRate(0); }
            @Override protected void damage(Rectangle r) {}
        });
        // FlatLaf 'selectionForeground' style not recognized in v3.5.4;
// custom paintComponent + setForeground handle appearance instead
        return field;
    }

    // ---------- Field behavior (unchanged) ----------
    private void setupDigitBehavior(JTextField field, int index) {
        field.addKeyListener(new KeyAdapter() {
            @Override
            public void keyTyped(KeyEvent e) {
                char c = e.getKeyChar();
                if (!Character.isDigit(c) || field.getText().length() >= 1) {
                    e.consume();
                    return;
                }
                SwingUtilities.invokeLater(() -> {
                    if (field.getText().length() == 1) {
                        field.setForeground(spawner.app_theme.text());
                        field.repaint();
                        if (index < 5) {
                            digitFields[index + 1].requestFocusInWindow();
                        } else {
                            trySubmit();
                        }
                    }
                });
            }

            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
                    if (field.getText().isEmpty() && index > 0) {
                        digitFields[index - 1].requestFocusInWindow();
                        e.consume();
                    } else if (!field.getText().isEmpty()) {
                        SwingUtilities.invokeLater(() -> {
                            if (field.getText().isEmpty()) {
                                field.setForeground(spawner.app_theme.text());
                                field.repaint();
                            }
                        });
                    }
                }
            }
        });

        field.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { field.repaint(); }
            @Override public void focusLost(FocusEvent e) { field.repaint(); }
        });
    }

    // ---------- Auto-submit (unchanged) ----------
    private void trySubmit() {
        StringBuilder sb = new StringBuilder();
        for (JTextField field : digitFields) {
            String text = field.getText();
            if (text.isEmpty() || !text.matches("\\d")) {
                Toolkit.getDefaultToolkit().beep();
                return;
            }
            sb.append(text);
        }
        enteredKey = sb.toString();
        dispose();
    }

    public String getEnteredKey() {
        return enteredKey;
    }
}