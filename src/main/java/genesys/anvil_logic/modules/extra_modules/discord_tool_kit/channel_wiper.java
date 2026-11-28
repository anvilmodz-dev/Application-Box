package genesys.anvil_logic.modules.extra_modules.discord_tool_kit;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.networking.discord.discord_rest_api;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class channel_wiper {

    public static JPanel build_panel() {

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder(null, "Channel Wiper", TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION, new Font("SansSerif", Font.BOLD, 14)));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 4, 6, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;

        String last_token   = cacheManager.read_from_cache("wiper_token");
        String last_channel = cacheManager.read_from_cache("wiper_channel");
        String last_count   = cacheManager.read_from_cache("wiper_count");

        // Row 0 : bot key
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0;
        panel.add(new JLabel("Bot Key:"), gbc);

        JTextField tokenField = new JTextField(last_token);
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0;
        panel.add(tokenField, gbc);

        // Row 1 : channel
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        panel.add(new JLabel("Channel ID:"), gbc);

        JTextField channelField = new JTextField(last_channel);
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        panel.add(channelField, gbc);

        // Row 2 : message count
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0;
        panel.add(new JLabel("Messages to Delete:"), gbc);

        JTextField countField = new JTextField(last_count == null ? "100" : last_count);
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        panel.add(countField, gbc);

        // Row 3 : delete all checkbox
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 2; gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        JCheckBox deleteAllCheck = new JCheckBox("Delete All Messages");
        deleteAllCheck.setSelected(cacheManager.loadCheckbox("wiper_delete_all", false));
        panel.add(deleteAllCheck, gbc);

        // Row 4 : wipe button
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 2; gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.NONE;

        JButton wipeBtn = new JButton("WIPE CHANNEL");
        wipeBtn.setPreferredSize(new Dimension(150, 34));
        wipeBtn.putClientProperty(FlatClientProperties.STYLE,
                "borderColor: $Component.accentColor; foreground: $Component.accentColor; " +
                "background: #d32f2f; foreground: #ffffff; arc: 10; hoverBackground: #b71c1c; focusWidth: 0");
        panel.add(wipeBtn, gbc);

        // Persist token / channel on focus loss
        tokenField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                cacheManager.write_to_cache("wiper_token", tokenField.getText().trim());
            }
        });

        channelField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                cacheManager.write_to_cache("wiper_channel", channelField.getText().trim());
            }
        });

        // Persist count on focus loss
        countField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                String value = countField.getText().trim();
                if (value.isEmpty()) {
                    countField.setText("100");
                } else {
                    cacheManager.write_to_cache("wiper_count", value);
                }
            }
        });

        // Delete-all disables the count field
        deleteAllCheck.addItemListener(e -> {
            countField.setEnabled(!deleteAllCheck.isSelected());
            cacheManager.saveCheckbox("wiper_delete_all", deleteAllCheck);
        });
        countField.setEnabled(!deleteAllCheck.isSelected());

        wipeBtn.addActionListener(e -> {
            String token   = tokenField.getText().trim();
            String channel = channelField.getText().trim();
            String countStr = countField.getText().trim();
            boolean deleteAll = deleteAllCheck.isSelected();

            if (token.isEmpty()) {
                appendToLog("Bot key is empty", "error");
                return;
            }

            if (channel.isEmpty()) {
                appendToLog("Channel ID is empty", "error");
                return;
            }

            int count = 0;
            if (!deleteAll) {
                try {
                    count = Integer.parseInt(countStr);
                } catch (NumberFormatException ex) {
                    appendToLog("Invalid message count : " + countStr, "error");
                    return;
                }

                if (count <= 0) {
                    appendToLog("Message count must be greater than 0", "error");
                    return;
                }
            }

            final int wipeCount = count;

            cacheManager.write_to_cache("wiper_token", token);
            cacheManager.write_to_cache("wiper_channel", channel);
            if (!deleteAll) {
                cacheManager.write_to_cache("wiper_count", countStr);
            }
            cacheManager.saveCheckbox("wiper_delete_all", deleteAllCheck);

            appendToLog(deleteAll
                    ? "Starting full channel wipe from latest to oldest"
                    : "Starting channel wipe of " + wipeCount + " messages from latest to oldest", "important");

            wipeBtn.setEnabled(false);
            wipeBtn.setText("WIPING...");

            new Thread(() -> {
                try {
                    if (deleteAll) {
                        discord_rest_api.get().delete_messages_and_media_anything(token, channel);
                    } else {
                        discord_rest_api.get().wipe_messages(token, channel, wipeCount);
                    }
                } finally {
                    SwingUtilities.invokeLater(() -> {
                        wipeBtn.setEnabled(true);
                        wipeBtn.setText("WIPE CHANNEL");
                    });
                }
            }).start();
        });

        return panel;
    }

}
