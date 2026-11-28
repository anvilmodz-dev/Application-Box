package genesys.anvil_logic.modules.quick_search;

import com.formdev.flatlaf.FlatClientProperties;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class ScannerPanel {

    public static List<String>       scanTerms      = new ArrayList<>();
    public static JPanel             tagContainer;
    public static JTextField         inputField;
    public static JLabel             termCountLabel;

    public static Consumer<Boolean>  buttonToggle;

    public static JPanel build_scanner_panel_new() {

        JPanel scanner_panel = new JPanel(new GridBagLayout());
        scanner_panel.setBorder(BorderFactory.createTitledBorder("String Scanner"));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill    = GridBagConstraints.HORIZONTAL;
        gbc.insets  = new Insets(6, 4, 6, 4);
        gbc.weightx = 1;

        // --- Component Definitions ---
        inputField     = new JTextField(40);
        termCountLabel = new JLabel("0 terms");

        final JButton add_btn  = new JButton("+");
        add_btn.setPreferredSize(new Dimension(150, 34));
        add_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        final JButton scan_btn = new JButton(">  Scan");
        scan_btn.setPreferredSize(new Dimension(150, 34));
        scan_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        final JButton clear_btn = new JButton("Clear All");
        clear_btn.setPreferredSize(new Dimension(150, 34));
        clear_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        final JCheckBox open_checkbox = new JCheckBox("Open in Notepad++ if found");

        final List<JButton> controlledButtons = Arrays.asList(add_btn, scan_btn, clear_btn);

        buttonToggle = (enabled) -> SwingUtilities.invokeLater(() -> {
            for (JButton btn : controlledButtons) {
                btn.setEnabled(enabled);
            }
        });

        // --- Row 0: Term input ---
        gbc.gridx = 0;
        gbc.gridy = 0;
        scanner_panel.add(new JLabel("Add scan term:"), gbc);

        inputField.setToolTipText("Enter a term and press Enter or click +");
        inputField.addActionListener(e -> addTerm(inputField.getText().trim()));
        gbc.gridx = 1;
        scanner_panel.add(inputField, gbc);

        gbc.gridx = 2;
        scanner_panel.add(add_btn, gbc);
        add_btn.addActionListener(e -> addTerm(inputField.getText().trim()));

        // --- Row 1: Term count label ---
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 3;
        scanner_panel.add(termCountLabel, gbc);
        gbc.gridwidth = 1;

        // --- Row 2: Tag container ---
        tagContainer = new JPanel(new WrapLayout(FlowLayout.LEFT, 6, 6));
        tagContainer.setBorder(BorderFactory.createEtchedBorder());
        tagContainer.setPreferredSize(new Dimension(0, 100));

        JLabel emptyHint = new JLabel("No terms yet, type above and press Enter or +");
        emptyHint.setFont(emptyHint.getFont().deriveFont(Font.ITALIC));
        emptyHint.setName("emptyHint");
        tagContainer.add(emptyHint);

        JScrollPane scroll = new JScrollPane(tagContainer);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        gbc.gridx     = 0;
        gbc.gridy     = 2;
        gbc.gridwidth = 3;
        gbc.fill      = GridBagConstraints.BOTH;
        gbc.weighty   = 1;
        scanner_panel.add(scroll, gbc);
        gbc.fill    = GridBagConstraints.HORIZONTAL;
        gbc.weighty = 0;
        gbc.gridwidth = 1;

        // --- Row 3: Checkbox ---
        open_checkbox.setSelected(cacheManager != null ? cacheManager.loadCheckbox("open_if_found", true) : true);
        open_checkbox.addItemListener(e -> { if (cacheManager != null) cacheManager.saveCheckbox("open_if_found", open_checkbox); });

        gbc.gridx     = 0;
        gbc.gridy     = 3;
        gbc.gridwidth = 3;
        scanner_panel.add(open_checkbox, gbc);
        gbc.gridwidth = 1;

        // --- Row 4: Action buttons ---
        JPanel action_panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 0));
        action_panel.add(clear_btn);
        action_panel.add(scan_btn);

        gbc.gridx     = 0;
        gbc.gridy     = 4;
        gbc.gridwidth = 3;
        scanner_panel.add(action_panel, gbc);

        // --- Button Actions ---
        clear_btn.addActionListener(e -> clearAllTerms());

        scan_btn.addActionListener(e -> {
            if (scanTerms.isEmpty()) {
                appendToLog("Add at least one scan term first.\n", "info");
                return;
            }
            String[] words      = scanTerms.toArray(new String[0]);
            boolean  openIfFound = open_checkbox.isSelected();

            buttonToggle.accept(false);

            new Thread(() -> {
                try {
                    scan_tool.run_scan_tool(words, openIfFound);
                } catch (IOException ex) {
                    appendToLog("Scan failed: " + ex.getMessage() + "\n", "error");
                } finally {
                    buttonToggle.accept(true);
                }
            }).start();
        });

        return scanner_panel;
    }

    ///

    public static void addTerm(String term) {
        if (term.isEmpty()) return;
        if (scanTerms.contains(term)) {
            shakeComponent(inputField);
            return;
        }
        scanTerms.add(term);
        inputField.setText("");
        refreshTags();
        appendToLog("Added scan term: " + term + "\n", "info");
    }

    public static void removeTerm(String term) {
        scanTerms.remove(term);
        refreshTags();
    }

    public static void clearAllTerms() {
        scanTerms.clear();
        refreshTags();
    }

    public static void refreshTags() {
        tagContainer.removeAll();
        if (scanTerms.isEmpty()) {
            JLabel emptyHint = new JLabel("No terms yet, type above and press Enter or +");
            emptyHint.setFont(emptyHint.getFont().deriveFont(Font.ITALIC));
            tagContainer.add(emptyHint);
        } else {
            for (String term : scanTerms) tagContainer.add(buildTag(term));
        }
        int count = scanTerms.size();
        termCountLabel.setText(count + (count == 1 ? " term" : " terms"));
        tagContainer.revalidate();
        tagContainer.repaint();
    }

    public static JPanel buildTag(String term) {
        JPanel tag = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        tag.setBorder(BorderFactory.createEtchedBorder());

        JLabel label = new JLabel(term);

        JLabel close = new JLabel("x");
        close.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        close.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) { removeTerm(term); }
        });

        tag.add(label);
        tag.add(close);
        return tag;
    }

    public static void shakeComponent(JComponent c) {
        Point origin    = c.getLocation();
        int[] offsets   = {-6, 6, -4, 4, -2, 2, 0};
        Timer timer     = new Timer(40, null);
        final int[] i   = {0};
        timer.addActionListener(e -> {
            if (i[0] < offsets.length) {
                c.setLocation(origin.x + offsets[i[0]], origin.y);
                i[0]++;
            } else {
                c.setLocation(origin);
                timer.stop();
            }
        });
        timer.start();
    }

    public static boolean isNotepadPlusPlusAvailable() {
        return true;
    }

    public static boolean getOpenIfFoundState() {
        return true;
    }

    static class WrapLayout extends FlowLayout {
        WrapLayout(int align, int hgap, int vgap) { super(align, hgap, vgap); }

        @Override public Dimension preferredLayoutSize(Container target) { return layoutSize(target, true);  }
        @Override public Dimension minimumLayoutSize(Container target)   { return layoutSize(target, false); }

        private Dimension layoutSize(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                int targetWidth = target.getSize().width;
                if (targetWidth == 0) targetWidth = Integer.MAX_VALUE;
                int hgap = getHgap(), vgap = getVgap();
                Insets insets = target.getInsets();
                int maxW  = targetWidth - insets.left - insets.right;
                int x = 0, y = insets.top + vgap, rowH = 0;
                for (Component m : target.getComponents()) {
                    if (!m.isVisible()) continue;
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (x != 0 && x + d.width > maxW) { y += rowH + vgap; x = 0; rowH = 0; }
                    rowH = Math.max(rowH, d.height);
                    x += d.width + hgap;
                }
                return new Dimension(maxW, y + rowH + insets.bottom + vgap);
            }
        }
    }
}