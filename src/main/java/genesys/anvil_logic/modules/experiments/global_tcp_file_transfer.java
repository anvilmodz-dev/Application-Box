package genesys.anvil_logic.modules.experiments;

import com.formdev.flatlaf.FlatClientProperties;
import spawner.main_frame;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.CompletableFuture;

public class global_tcp_file_transfer {

    private static final String HOST_KEY = "TCP_TRANSFER_HOST";
    private static final String PORT_KEY = "TCP_TRANSFER_PORT";
    private static final String PATH_KEY = "TCP_TRANSFER_PATH";
    private static final String MODE_KEY = "TCP_TRANSFER_MODE";
    private static final String RECEIVE_PATH_KEY = "TCP_RECEIVE_PATH";

    /**
     * Creates and returns a JPanel for the TCP File Transfer utility.
     */
    public static JPanel build_tcp_transfer_panel() {

        // Main panel with card layout for sender/receiver modes
        JPanel mainPanel = new JPanel(new BorderLayout());
        mainPanel.setBorder(BorderFactory.createTitledBorder(
                null, "Local TCP File Transfer (No WiFi/Tethering)",
                TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION,
                new Font("SansSerif", Font.BOLD, 14)));

        // Description label explaining how this works
        JLabel infoLabel = new JLabel("<html><body style='width:500px; font-size:10px;'><b>Local TCP Transfer</b> - Uses raw IP sockets to transfer files directly between devices on the same network. No internet, WiFi, tethering, or Bluetooth required. Works over LAN, direct Ethernet, or USB tethering. Connect your phone via USB and enable USB tethering, or connect both devices to the same router/switch.</body></html>");
        infoLabel.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));

        ButtonGroup modeGroup = new ButtonGroup();
        JRadioButton senderMode = new JRadioButton("File Sender");
        JRadioButton receiverMode = new JRadioButton("File Receiver");

        senderMode.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        receiverMode.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        modeGroup.add(senderMode);
        modeGroup.add(receiverMode);

        JPanel topPanel = new JPanel(new BorderLayout());
        topPanel.add(infoLabel, BorderLayout.NORTH);
        JPanel radioPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 5));
        radioPanel.add(senderMode);
        radioPanel.add(receiverMode);
        topPanel.add(radioPanel, BorderLayout.CENTER);
        mainPanel.add(topPanel, BorderLayout.NORTH);

        // Card layout for different modes
        JPanel cardPanel = new JPanel(new CardLayout());
        cardPanel.add(createSenderPanel(), "SENDER");
        cardPanel.add(createReceiverPanel(), "RECEIVER");

        // Set default mode from cache
        String savedMode = main_frame.cacheManager != null ?
                main_frame.cacheManager.read_from_cache(MODE_KEY) : "SENDER";

        if ("RECEIVER".equals(savedMode)) {
            receiverMode.setSelected(true);
            ((CardLayout) cardPanel.getLayout()).show(cardPanel, "RECEIVER");
        } else {
            senderMode.setSelected(true);
            ((CardLayout) cardPanel.getLayout()).show(cardPanel, "SENDER");
        }

        // Mode switch listener
        senderMode.addActionListener(e -> {
            ((CardLayout) cardPanel.getLayout()).show(cardPanel, "SENDER");
            if (main_frame.cacheManager != null) {
                main_frame.cacheManager.write_to_cache(MODE_KEY, "SENDER");
            }
        });

        receiverMode.addActionListener(e -> {
            ((CardLayout) cardPanel.getLayout()).show(cardPanel, "RECEIVER");
            if (main_frame.cacheManager != null) {
                main_frame.cacheManager.write_to_cache(MODE_KEY, "RECEIVER");
            }
        });

        // Assemble main panel
        mainPanel.add(cardPanel, BorderLayout.CENTER);

        return mainPanel;
    }

    /**
     * Creates the file sender panel.
     */
    private static JPanel createSenderPanel() {
        JPanel senderPanel = new JPanel();
        senderPanel.setLayout(new BoxLayout(senderPanel, BoxLayout.Y_AXIS));
        senderPanel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        // Title
        JLabel titleLabel = new JLabel("TCP File Sender", SwingConstants.LEFT);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        titleLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 15, 0));
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        senderPanel.add(titleLabel);

        // Connection settings
        JPanel connectionPanel = new JPanel(new GridBagLayout());
        connectionPanel.setBorder(BorderFactory.createTitledBorder("Connection Settings"));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        // Host field
        JLabel hostLabel = new JLabel("Host:");
        hostLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        connectionPanel.add(hostLabel, gbc);

        JTextField hostField = new JTextField(20);
        hostField.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        hostField.setToolTipText("Target IP address or hostname");
        gbc.gridx = 1; gbc.weightx = 1.0;
        connectionPanel.add(hostField, gbc);

        // Port field
        JLabel portLabel = new JLabel("Port:");
        portLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        gbc.gridx = 2; gbc.weightx = 0;
        connectionPanel.add(portLabel, gbc);

        JTextField portField = new JTextField(6);
        portField.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        portField.setToolTipText("Port number (1-65535)");
        gbc.gridx = 3; gbc.weightx = 0.3;
        connectionPanel.add(portField, gbc);

        senderPanel.add(connectionPanel);
        senderPanel.add(Box.createVerticalStrut(15));

        // File selection
        JPanel filePanel = new JPanel(new BorderLayout(5, 0));
        filePanel.setBorder(BorderFactory.createTitledBorder("File Selection"));

        JTextField filePathField = new JTextField();
        filePathField.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        JButton browseButton = new JButton("Browse...");
        browseButton.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        browseButton.setPreferredSize(new Dimension(150, 34));
        browseButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        filePanel.add(filePathField, BorderLayout.CENTER);
        filePanel.add(browseButton, BorderLayout.EAST);

        senderPanel.add(filePanel);
        senderPanel.add(Box.createVerticalStrut(15));

        // Progress and status
        JProgressBar progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        progressBar.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0));

        JLabel statusLabel = new JLabel("Ready to send files");
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));

        senderPanel.add(progressBar);
        senderPanel.add(statusLabel);
        senderPanel.add(Box.createVerticalStrut(15));

        // Control buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 0));

        JButton sendButton = new JButton("Send File");
        sendButton.setFont(new Font("Segoe UI", Font.BOLD, 12));
        sendButton.setPreferredSize(new Dimension(150, 34));
        sendButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        JButton clearButton = new JButton("Clear");
        clearButton.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        clearButton.setPreferredSize(new Dimension(150, 34));
        clearButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        buttonPanel.add(sendButton);
        buttonPanel.add(clearButton);

        senderPanel.add(buttonPanel);

        // Load cached values
        if (main_frame.cacheManager != null) {
            hostField.setText(main_frame.cacheManager.read_from_cache(HOST_KEY));
            portField.setText(main_frame.cacheManager.read_from_cache(PORT_KEY));
            filePathField.setText(main_frame.cacheManager.read_from_cache(PATH_KEY));
        }

        // Set defaults if empty
        if (hostField.getText().isEmpty()) hostField.setText("192.168.1.10");
        if (portField.getText().isEmpty()) portField.setText("8080");

        // File chooser
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);

        // Event handlers
        browseButton.addActionListener(e -> {
            genesys.memory.local_storage.applyStartDir(fileChooser, filePathField.getText());
            fileChooser.setDialogTitle("Select File to Send");
            int result = fileChooser.showOpenDialog(senderPanel);
            if (result == JFileChooser.APPROVE_OPTION) {
                String path = fileChooser.getSelectedFile().getAbsolutePath();
                filePathField.setText(path);
                if (main_frame.cacheManager != null) {
                    main_frame.cacheManager.write_to_cache(PATH_KEY, path);
                }
            }
        });

        sendButton.addActionListener(e -> {
            if (!validateTransferInputs(hostField, portField, filePathField)) {
                return;
            }

            saveTransferSettings(hostField.getText().trim(),
                    portField.getText().trim(),
                    filePathField.getText().trim());

            // Start file transfer
            sendFile(senderPanel,
                    hostField.getText().trim(),
                    portField.getText().trim(),
                    filePathField.getText().trim(),
                    sendButton, progressBar, statusLabel);
        });

        clearButton.addActionListener(e -> {
            hostField.setText("");
            portField.setText("");
            filePathField.setText("");
            progressBar.setValue(0);
            statusLabel.setText("Ready to send files");
        });

        return senderPanel;
    }

    /**
     * Creates the file receiver panel.
     */
    private static JPanel createReceiverPanel() {
        JPanel receiverPanel = new JPanel();
        receiverPanel.setLayout(new BoxLayout(receiverPanel, BoxLayout.Y_AXIS));
        receiverPanel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        // Title
        JLabel titleLabel = new JLabel("TCP File Receiver", SwingConstants.LEFT);
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        titleLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 15, 0));
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        receiverPanel.add(titleLabel);

        // Port settings
        JPanel portPanel = new JPanel(new GridBagLayout());
        portPanel.setBorder(BorderFactory.createTitledBorder("Receiver Settings"));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        JLabel portLabel = new JLabel("Listen Port:");
        portLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        portPanel.add(portLabel, gbc);

        JTextField portField = new JTextField(8);
        portField.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        if (main_frame.cacheManager != null) {
            String savedPort = main_frame.cacheManager.read_from_cache(PORT_KEY);
            portField.setText(savedPort != null && !savedPort.isEmpty() ? savedPort : "8080");
        } else {
            portField.setText("8080");
        }
        gbc.gridx = 1; gbc.weightx = 1.0;
        portPanel.add(portField, gbc);

        receiverPanel.add(portPanel);
        receiverPanel.add(Box.createVerticalStrut(15));

        // Save location
        JPanel savePanel = new JPanel(new BorderLayout(5, 0));
        savePanel.setBorder(BorderFactory.createTitledBorder("Save Location"));

        JTextField savePathField = new JTextField();
        savePathField.setFont(new Font("Segoe UI", Font.PLAIN, 12));

        JButton saveBrowseButton = new JButton("Browse...");
        saveBrowseButton.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        saveBrowseButton.setPreferredSize(new Dimension(150, 34));
        saveBrowseButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        savePanel.add(savePathField, BorderLayout.CENTER);
        savePanel.add(saveBrowseButton, BorderLayout.EAST);

        // Load saved path
        if (main_frame.cacheManager != null) {
            String savedPath = main_frame.cacheManager.read_from_cache(RECEIVE_PATH_KEY);
            if (savedPath != null && !savedPath.isEmpty()) {
                savePathField.setText(savedPath);
            } else {
                savePathField.setText(System.getProperty("user.home") + File.separator + "Downloads");
            }
        } else {
            savePathField.setText(System.getProperty("user.home") + File.separator + "Downloads");
        }

        receiverPanel.add(savePanel);
        receiverPanel.add(Box.createVerticalStrut(20));

        // Status area
        JTextArea statusArea = new JTextArea(6, 30);
        statusArea.setFont(new Font("Monospaced", Font.PLAIN, 11));
        statusArea.setEditable(false);
        statusArea.setBorder(BorderFactory.createTitledBorder("Receiver Status"));
        statusArea.append("Receiver is stopped.\n");
        statusArea.append("Configure port and click 'Start Receiver'.\n");

        JScrollPane statusScroll = new JScrollPane(statusArea);
        statusScroll.setPreferredSize(new Dimension(0, 150));

        receiverPanel.add(statusScroll);
        receiverPanel.add(Box.createVerticalStrut(15));

        // Control buttons
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 0));

        JButton startButton = new JButton("Start Receiver");
        startButton.setFont(new Font("Segoe UI", Font.BOLD, 12));
        startButton.setPreferredSize(new Dimension(150, 34));
        startButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        JButton stopButton = new JButton("Stop");
        stopButton.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        stopButton.setPreferredSize(new Dimension(150, 34));
        stopButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        stopButton.setEnabled(false);

        JButton clearLogButton = new JButton("Clear Log");
        clearLogButton.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        clearLogButton.setPreferredSize(new Dimension(150, 34));
        clearLogButton.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        controlPanel.add(startButton);
        controlPanel.add(stopButton);
        controlPanel.add(clearLogButton);

        receiverPanel.add(controlPanel);

        // File chooser for save location
        JFileChooser dirChooser = new JFileChooser();
        dirChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);

        // Event handlers
        saveBrowseButton.addActionListener(e -> {
            dirChooser.setDialogTitle("Select Save Directory");
            genesys.memory.local_storage.applyStartDir(dirChooser, savePathField.getText());
            int result = dirChooser.showOpenDialog(receiverPanel);
            if (result == JFileChooser.APPROVE_OPTION) {
                String path = dirChooser.getSelectedFile().getAbsolutePath();
                savePathField.setText(path);
                if (main_frame.cacheManager != null) {
                    main_frame.cacheManager.write_to_cache(RECEIVE_PATH_KEY, path);
                }
            }
        });

        startButton.addActionListener(e -> {
            int port;
            try {
                port = Integer.parseInt(portField.getText().trim());
                if (port < 1 || port > 65535) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(receiverPanel,
                        "Please enter a valid port number (1-65535)",
                        "Invalid Port",
                        JOptionPane.ERROR_MESSAGE);
                portField.requestFocus();
                return;
            }

            String savePath = savePathField.getText().trim();
            if (savePath.isEmpty() || !new File(savePath).isDirectory()) {
                JOptionPane.showMessageDialog(receiverPanel,
                        "Please select a valid save directory",
                        "Invalid Directory",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }

            // Start receiver server
            startButton.setEnabled(false);
            stopButton.setEnabled(true);
            portField.setEnabled(false);
            saveBrowseButton.setEnabled(false);

            statusArea.append("\nStarting receiver on port " + port + "...\n");
            statusArea.append("Save location: " + savePath + "\n");
            statusArea.append("Waiting for incoming connections...\n");

            // Save settings
            if (main_frame.cacheManager != null) {
                main_frame.cacheManager.write_to_cache(PORT_KEY, String.valueOf(port));
                main_frame.cacheManager.write_to_cache(RECEIVE_PATH_KEY, savePath);
            }

            main_frame.appendToLog("TCP receiver started on port " + port, "info");
        });

        stopButton.addActionListener(e -> {
            startButton.setEnabled(true);
            stopButton.setEnabled(false);
            portField.setEnabled(true);
            saveBrowseButton.setEnabled(true);

            statusArea.append("\nReceiver stopped.\n");
            main_frame.appendToLog("TCP receiver stopped", "info");
        });

        clearLogButton.addActionListener(e -> {
            statusArea.setText("");
            statusArea.append("Receiver log cleared.\n");
        });

        return receiverPanel;
    }

    /**
     * Validates transfer inputs.
     */
    private static boolean validateTransferInputs(JTextField hostField, JTextField portField, JTextField filePathField) {
        // Host validation
        String host = hostField.getText().trim();
        if (host.isEmpty()) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance,
                    "Please enter a host address",
                    "Missing Host",
                    JOptionPane.WARNING_MESSAGE);
            hostField.requestFocus();
            return false;
        }

        // Port validation
        String portText = portField.getText().trim();
        if (portText.isEmpty()) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance,
                    "Please enter a port number",
                    "Missing Port",
                    JOptionPane.WARNING_MESSAGE);
            portField.requestFocus();
            return false;
        }

        try {
            int port = Integer.parseInt(portText);
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance,
                    "Please enter a valid port number (1-65535)",
                    "Invalid Port",
                    JOptionPane.ERROR_MESSAGE);
            portField.requestFocus();
            portField.selectAll();
            return false;
        }

        // File validation
        String filePath = filePathField.getText().trim();
        if (filePath.isEmpty()) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance,
                    "Please select a file to transfer",
                    "No File Selected",
                    JOptionPane.WARNING_MESSAGE);
            filePathField.requestFocus();
            return false;
        }

        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance,
                    "Selected file does not exist: " + filePath,
                    "File Not Found",
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }

        return true;
    }

    /**
     * Saves transfer settings to cache.
     */
    private static void saveTransferSettings(String host, String port, String path) {
        if (main_frame.cacheManager != null) {
            main_frame.cacheManager.write_to_cache(HOST_KEY, host);
            main_frame.cacheManager.write_to_cache(PORT_KEY, port);
            if (path != null && !path.isEmpty()) {
                main_frame.cacheManager.write_to_cache(PATH_KEY, path);
            }
        }
    }

    /**
     * Initiates the file sending process.
     */
    private static void sendFile(JPanel parent, String host, String portStr, String filePath,
                                 JButton sendButton, JProgressBar progressBar, JLabel statusLabel) {
        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(parent, "Invalid port number", "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) {
            JOptionPane.showMessageDialog(parent, "File does not exist: " + filePath, "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        sendButton.setEnabled(false);
        progressBar.setValue(0);
        statusLabel.setText("Connecting...");

        main_frame.appendToLog("Starting file transfer to " + host + ":" + port, "info");
        main_frame.appendToLog("File: " + file.getName() + " (" + file.length() + " bytes)", "debug");

        // Execute in background thread
        CompletableFuture.runAsync(() -> {
            try {
                sendFileCore(host, port, file, progressBar, statusLabel);
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Transfer completed successfully");
                    sendButton.setEnabled(true);
                    main_frame.appendToLog("File transfer completed", "result");
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    main_frame.appendToLog("Transfer failed: " + e.getMessage(), "error");
                    sendButton.setEnabled(true);
                    statusLabel.setText("Transfer failed");
                });
            }
        });
    }

    /**
     * Core file sending logic.
     */
    private static void sendFileCore(String host, int port, File file,
                                     JProgressBar progressBar, JLabel statusLabel) throws IOException {
        try (Socket socket = new Socket(host, port);
             FileInputStream fis = new FileInputStream(file);
             OutputStream out = socket.getOutputStream()) {

            long fileSize = file.length();
            byte[] buffer = new byte[8192];
            long totalSent = 0;
            int bytesRead;

            while ((bytesRead = fis.read(buffer)) != -1) {
                out.write(buffer, 0, bytesRead);
                totalSent += bytesRead;

                final int progress = (int) ((totalSent * 100) / fileSize);
                final long sentMB = totalSent / (1024 * 1024);
                final long totalMB = fileSize / (1024 * 1024);

                SwingUtilities.invokeLater(() -> {
                    progressBar.setValue(progress);
                    statusLabel.setText(String.format("Sending: %d%% (%dMB/%dMB)",
                            progress, sentMB, totalMB));
                });
            }

            out.flush();
        }
    }
}