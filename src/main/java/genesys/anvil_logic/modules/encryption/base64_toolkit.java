package genesys.anvil_logic.modules.encryption;

import com.formdev.flatlaf.FlatClientProperties;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Consumer;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class base64_toolkit {

    private static final String HISTORY_CACHE_KEY = "base64_key_history";
    private static final String KEY_CACHE_KEY = "base64_key";

    public static JPanel build_base64_panel() {

        JPanel base64_panel = new JPanel(new GridBagLayout());
        base64_panel.setBorder(BorderFactory.createTitledBorder("Base64 / XOR Encoder Decoder"));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.weightx = 1;

        JComboBox<String> keyHistoryCombo = new JComboBox<>();
        keyHistoryCombo.setEditable(true);
        keyHistoryCombo.setPreferredSize(new Dimension(200, 28));
        JCheckBox xorToggle = new JCheckBox("XOR Mode", false);
        xorToggle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        final JTextArea input_area = new JTextArea(8, 40);
        final JTextArea output_area = new JTextArea(8, 40);

        final JButton encode_btn = new JButton("Encode");
        encode_btn.setPreferredSize(new Dimension(130, 34));
        encode_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        final JButton decode_btn = new JButton("Decode");
        decode_btn.setPreferredSize(new Dimension(130, 34));
        decode_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        final JButton clear_btn = new JButton("Clear All");
        clear_btn.setPreferredSize(new Dimension(130, 34));
        clear_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        final JButton copy_output_btn = new JButton("Copy Output");
        copy_output_btn.setPreferredSize(new Dimension(130, 34));
        copy_output_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        final java.util.List<JButton> controlledButtons = java.util.List.of(
                encode_btn, decode_btn, clear_btn, copy_output_btn
        );

        final Consumer<Boolean> buttonToggle = (enabled) -> SwingUtilities.invokeLater(() -> {
            for (JButton btn : controlledButtons) {
                btn.setEnabled(enabled);
            }
        });

        // Load key history from cache
        String historyRaw = cacheManager.read_from_cache(HISTORY_CACHE_KEY);
        if (historyRaw != null && !historyRaw.isEmpty()) {
            String[] keys = historyRaw.split("\\|");
            for (String k : keys) {
                if (!k.trim().isEmpty()) keyHistoryCombo.addItem(k.trim());
            }
        }
        String cachedKey = cacheManager.read_from_cache(KEY_CACHE_KEY);
        if (cachedKey != null) {
            keyHistoryCombo.setSelectedItem(cachedKey);
        }

        // Layout
        // Row 0: XOR toggle + Key history
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1; gbc.weightx = 0.0;
        base64_panel.add(xorToggle, gbc);
        gbc.gridx = 1; gbc.weightx = 0.0;
        base64_panel.add(new JLabel("Key:"), gbc);
        gbc.gridx = 2; gbc.weightx = 1.0;
        base64_panel.add(keyHistoryCombo, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 3;
        base64_panel.add(new JLabel("Input Data:"), gbc);

        input_area.setLineWrap(true);
        input_area.setWrapStyleWord(true);
        JScrollPane input_scroll = new JScrollPane(input_area);
        input_scroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3; gbc.fill = GridBagConstraints.BOTH; gbc.weighty = 1;
        base64_panel.add(input_scroll, gbc);

        JPanel action_panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        action_panel.add(encode_btn);
        action_panel.add(decode_btn);
        action_panel.add(clear_btn);
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 3; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weighty = 0;
        base64_panel.add(action_panel, gbc);

        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 3;
        base64_panel.add(new JLabel("Output:"), gbc);

        output_area.setLineWrap(true);
        output_area.setWrapStyleWord(true);
        output_area.setEditable(false);

        JScrollPane output_scroll = new JScrollPane(output_area);
        output_scroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        gbc.gridx = 0; gbc.gridy = 5; gbc.gridwidth = 3; gbc.fill = GridBagConstraints.BOTH; gbc.weighty = 1;
        base64_panel.add(output_scroll, gbc);

        JPanel copy_panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        copy_panel.add(copy_output_btn);
        gbc.gridx = 0; gbc.gridy = 6; gbc.gridwidth = 3; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weighty = 0;
        base64_panel.add(copy_panel, gbc);

        // XOR helper
        java.util.function.BiFunction<byte[], String, byte[]> xorProcess = (data, keyStr) -> {
            if (keyStr == null || keyStr.isEmpty()) return data;
            byte[] keyBytes = keyStr.getBytes(StandardCharsets.UTF_8);
            byte[] result = new byte[data.length];
            for (int i = 0; i < data.length; i++) {
                result[i] = (byte) (data[i] ^ keyBytes[i % keyBytes.length]);
            }
            return result;
        };

        // Save key to history
        Consumer<String> saveKey = (key) -> {
            if (key == null || key.isEmpty()) return;
            cacheManager.write_to_cache(KEY_CACHE_KEY, key);
            // Update history: prepend, remove duplicates, keep last 10
            java.util.Set<String> allKeys = new java.util.LinkedHashSet<>();
            allKeys.add(key);
            for (int i = 0; i < keyHistoryCombo.getItemCount(); i++) {
                allKeys.add(keyHistoryCombo.getItemAt(i));
            }
            java.util.List<String> limited = new java.util.ArrayList<>(allKeys);
            if (limited.size() > 10) limited = limited.subList(0, 10);
            keyHistoryCombo.removeAllItems();
            for (String k : limited) keyHistoryCombo.addItem(k);
            cacheManager.write_to_cache(HISTORY_CACHE_KEY, String.join("|", limited));
            keyHistoryCombo.setSelectedItem(key);
        };

        // ENCODE
        encode_btn.addActionListener(e -> {
            buttonToggle.accept(false);
            new Thread(() -> {
                try {
                    String input = input_area.getText();
                    String key = keyHistoryCombo.getSelectedItem() != null ? keyHistoryCombo.getSelectedItem().toString() : "";
                    boolean useXor = xorToggle.isSelected();

                    if (input == null || input.isEmpty()) {
                        appendToLog("No input to encode\n", "info");
                        SwingUtilities.invokeLater(() -> output_area.setText(""));
                        return;
                    }

                    if (useXor && !key.isEmpty()) saveKey.accept(key);

                    byte[] inputBytes = input.getBytes(StandardCharsets.UTF_8);
                    byte[] processedBytes = useXor ? xorProcess.apply(inputBytes, key) : inputBytes;
                    String encoded = Base64.getEncoder().encodeToString(processedBytes);

                    SwingUtilities.invokeLater(() -> {
                        output_area.setText(encoded);
                        String mode = useXor ? "XOR+Base64" : "Base64";
                        appendToLog("Encoded with " + mode + "\n", "info");
                    });

                } catch (Exception ex) {
                    appendToLog("Error: " + ex.getMessage() + "\n", "error");
                } finally {
                    buttonToggle.accept(true);
                }
            }).start();
        });

        // DECODE
        decode_btn.addActionListener(e -> {
            buttonToggle.accept(false);
            new Thread(() -> {
                try {
                    String input = input_area.getText();
                    String key = keyHistoryCombo.getSelectedItem() != null ? keyHistoryCombo.getSelectedItem().toString() : "";
                    boolean useXor = xorToggle.isSelected();

                    if (input == null || input.isEmpty()) {
                        appendToLog("No input to decode\n", "info");
                        return;
                    }

                    if (useXor && !key.isEmpty()) saveKey.accept(key);

                    byte[] decodedBytes = Base64.getDecoder().decode(input.trim());
                    byte[] processedBytes = useXor ? xorProcess.apply(decodedBytes, key) : decodedBytes;
                    String finalResult = new String(processedBytes, StandardCharsets.UTF_8);

                    SwingUtilities.invokeLater(() -> {
                        output_area.setText(finalResult);
                        String mode = useXor ? "XOR+Base64" : "Base64";
                        appendToLog("Decoded with " + mode + "\n", "info");
                    });

                } catch (IllegalArgumentException ex) {
                    appendToLog("Invalid Base64 format\n", "error");
                } catch (Exception ex) {
                    appendToLog("Error: " + ex.getMessage() + "\n", "error");
                } finally {
                    buttonToggle.accept(true);
                }
            }).start();
        });

        clear_btn.addActionListener(e -> {
            input_area.setText("");
            output_area.setText("");
            appendToLog("Fields Cleared\n", "info");
        });

        copy_output_btn.addActionListener(e -> {
            String txt = output_area.getText();
            if (txt != null && !txt.isEmpty()) {
                Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
                clip.setContents(new StringSelection(txt), null);
                appendToLog("Copied to clipboard\n", "info");
            }
        });

        return base64_panel;
    }
}
