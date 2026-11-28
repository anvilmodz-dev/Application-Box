package genesys.anvil_logic.modules.encryption;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.memory.local_storage;

import javax.crypto.*;
import javax.crypto.spec.*;
import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class directory_encryption_tool {

    private static final String ALGO = "AES/GCM/NoPadding";
    private static final int TAG_LENGTH_BIT = 128;
    private static final int IV_LENGTH_BYTE = 12;
    private static final int AES_KEY_BIT = 256;
    private static final int BUFFER_SIZE = 1024 * 1024; // 1MB

    public static JPanel build_secure_files() {
        JPanel crypto_panel = new JPanel(new GridBagLayout());
        TitledBorder border = BorderFactory.createTitledBorder("Secure Encryption Core");
        crypto_panel.setBorder(border);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- UI Components ---
        JLabel src_path_label = new JLabel("No Source Selected");
        src_path_label.setForeground(Color.GRAY);

        JPasswordField key_field = new JPasswordField(20);
        JCheckBox show_key_check = new JCheckBox("Show");
        show_key_check.setSelected(cacheManager != null ? cacheManager.loadCheckbox("show_key", false) : false);
        show_key_check.addItemListener(e -> { if (cacheManager != null) cacheManager.saveCheckbox("show_key", show_key_check); });
        JButton gen_key_btn = new JButton("Generate");
        gen_key_btn.setPreferredSize(new Dimension(150, 34));
        gen_key_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");

        JProgressBar progress_bar = new JProgressBar(0, 100);
        progress_bar.setStringPainted(true);
        progress_bar.setString("System Ready");

        JButton browse_src_btn = new JButton("Select Source");
        browse_src_btn.setPreferredSize(new Dimension(150, 34));
        browse_src_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        JButton encrypt_btn = new JButton("Encrypt");
        encrypt_btn.setPreferredSize(new Dimension(150, 34));
        encrypt_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        JButton decrypt_btn = new JButton("Decrypt");
        decrypt_btn.setPreferredSize(new Dimension(150, 34));
        decrypt_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        JButton stop_btn = new JButton("Stop");
        stop_btn.setPreferredSize(new Dimension(150, 34));
        stop_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        stop_btn.setEnabled(false);

        // --- ROW 1: Source Selection ---
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0;
        crypto_panel.add(new JLabel("Source Path:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        crypto_panel.add(src_path_label, gbc);
        gbc.gridx = 2; gbc.weightx = 0.0;
        crypto_panel.add(browse_src_btn, gbc);

        // --- ROW 2: Security Key ---
        gbc.gridx = 0; gbc.gridy = 1;
        crypto_panel.add(new JLabel("Master Key:"), gbc);
        gbc.gridx = 1;
        crypto_panel.add(key_field, gbc);

        JPanel key_actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        key_actions.add(show_key_check);
        key_actions.add(gen_key_btn);
        gbc.gridx = 2;
        crypto_panel.add(key_actions, gbc);

        // --- ROW 3: Separator ---
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3;
        gbc.insets = new Insets(15, 8, 15, 8);
        crypto_panel.add(new JSeparator(), gbc);

        // --- ROW 4: Progress Bar ---
        gbc.gridy = 3;
        gbc.insets = new Insets(0, 8, 10, 8);
        crypto_panel.add(progress_bar, gbc);

        // --- ROW 5: Action Buttons ---
        gbc.gridy = 4;
        gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.CENTER;
        JPanel button_container = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        button_container.add(encrypt_btn);
        button_container.add(decrypt_btn);
        button_container.add(stop_btn);
        crypto_panel.add(button_container, gbc);

        // --- Logic: Key & Path Handling ---
        show_key_check.addActionListener(e -> {
            // Replace '*' with '\u2022' to avoid encoding errors
            key_field.setEchoChar(show_key_check.isSelected() ? (char)0 : '\u2022');
        });

        gen_key_btn.addActionListener(e -> {
            try {
                key_field.setText(generateMasterKey());
            } catch (Exception ex) {
                appendToLog("Key Generation Error: " + ex.getMessage(), "error");
            }
        });

        browse_src_btn.addActionListener(e -> {
            try {
                String path = String.valueOf(local_storage.selectDirectory(null, "Select File or Folder"));
                if (path != null && !path.equals("null")) {
                    src_path_label.setText(path);
                    src_path_label.setForeground(UIManager.getColor("Label.foreground"));
                    appendToLog("Target acquired: " + path, "info");
                }
            } catch (Exception ex) {
                appendToLog("Selection error: " + ex.getMessage(), "error");
            }
        });

        // --- Logic: Execution ---
        ActionListener actionHandler = e -> {
            String src = src_path_label.getText();
            String key = new String(key_field.getPassword());
            String modeName = e.getActionCommand();

            if (src.contains("No Source") || key.isEmpty()) {
                appendToLog("Vault access denied: Missing source path or master key!", "important");
                return;
            }

            encrypt_btn.setEnabled(false);
            decrypt_btn.setEnabled(false);
            stop_btn.setEnabled(true);
            progress_bar.setIndeterminate(true);

            SwingWorker<Void, Integer> worker = new SwingWorker<>() {
                @Override
                protected Void doInBackground() throws Exception {
                    int mode = modeName.equals("Encrypt") ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE;
                    executeVault(src, key, mode, this::publish);
                    return null;
                }

                @Override
                protected void process(java.util.List<Integer> chunks) {
                    int latestProgress = chunks.get(chunks.size() - 1);
                    progress_bar.setIndeterminate(false);
                    progress_bar.setValue(latestProgress);
                    progress_bar.setString(modeName + "ing... " + latestProgress + "%");
                }

                @Override
                protected void done() {
                    try {
                        get();
                        appendToLog(modeName + " sequence completed successfully.", "result");
                        progress_bar.setString("Operation Successful");
                    } catch (CancellationException ce) {
                        appendToLog("Process interrupted by user (Ctrl+X) !!\n", "important");
                        progress_bar.setString("Aborted");
                    } catch (Exception ex) {
                        appendToLog("CRITICAL VAULT ERROR: " + ex.getMessage(), "error");
                        progress_bar.setString("System Failure");
                    } finally {
                        encrypt_btn.setEnabled(true);
                        decrypt_btn.setEnabled(true);
                        stop_btn.setEnabled(false);
                    }
                }
            };

            stop_btn.addActionListener(ev -> worker.cancel(true));
            worker.execute();
        };

        encrypt_btn.addActionListener(actionHandler);
        decrypt_btn.addActionListener(actionHandler);

        return crypto_panel;
    }

    public static String generateMasterKey() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(AES_KEY_BIT);
        String key = Base64.getEncoder().encodeToString(kg.generateKey().getEncoded());
        appendToLog("NEW MASTER KEY GENERATED: " + key, "debug");
        appendToLog("Warning: Store this key safely. Losing it means permanent data loss.", "important");
        return key;
    }

    public static void executeVault(String source, String base64Key, int mode, java.util.function.Consumer<Integer> progressCallback) throws Exception {
        boolean isEncrypt = (mode == Cipher.ENCRYPT_MODE);
        String modeTag = isEncrypt ? "ENCRYPTED" : "DECRYPTED";

        Path sourcePath = Paths.get(source);
        // Automatic Path Resolution: Create a sibling folder named ENCRYPTED or DECRYPTED
        Path rootOutput = sourcePath.getParent().resolve(modeTag);

        SecretKey key = new SecretKeySpec(Base64.getDecoder().decode(base64Key), "AES");

        appendToLog("Initiating vault protocol: " + modeTag, "info");
        appendToLog("Source: " + sourcePath.toString(), "debug");
        appendToLog("Output base: " + rootOutput.toString(), "debug");

        if (!Files.exists(rootOutput)) {
            Files.createDirectories(rootOutput);
            appendToLog("Created output directory structure.", "debug");
        }

        // Count total files for progress
        AtomicInteger totalFiles = new AtomicInteger(0);
        Files.walkFileTree(sourcePath, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                totalFiles.incrementAndGet();
                return FileVisitResult.CONTINUE;
            }
        });

        appendToLog("Inventory complete: " + totalFiles.get() + " objects found.", "info");

        AtomicInteger processedFiles = new AtomicInteger(0);

        Files.walkFileTree(sourcePath, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path target = rootOutput.resolve(sourcePath.relativize(dir));
                if (!Files.exists(target)) Files.createDirectories(target);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path relative = sourcePath.relativize(file);
                Path target = rootOutput.resolve(relative);

                File targetFile = isEncrypt ?
                        new File(target.toString() + ".vlt") :
                        new File(target.toString().replace(".vlt", ""));

                try {
                    appendToLog("Processing: " + relative.toString(), "debug");
                    processFile(file.toFile(), targetFile, key, mode);
                } catch (Exception e) {
                    appendToLog("Failed to process object: " + file.getFileName(), "error");
                    throw new IOException("Vault encryption failure", e);
                }

                int progress = (int) ((processedFiles.incrementAndGet() / (double) totalFiles.get()) * 100);
                progressCallback.accept(progress);

                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void processFile(File in, File out, SecretKey key, int mode) throws Exception {
        try (FileChannel inChannel = new FileInputStream(in).getChannel();
             FileChannel outChannel = new FileOutputStream(out).getChannel()) {

            byte[] iv = new byte[IV_LENGTH_BYTE];
            Cipher cipher = Cipher.getInstance(ALGO);

            if (mode == Cipher.ENCRYPT_MODE) {
                new SecureRandom().nextBytes(iv);
                outChannel.write(ByteBuffer.wrap(iv));
                cipher.init(mode, key, new GCMParameterSpec(TAG_LENGTH_BIT, iv));
            } else {
                ByteBuffer ivBuffer = ByteBuffer.allocate(IV_LENGTH_BYTE);
                if (inChannel.read(ivBuffer) < IV_LENGTH_BYTE) throw new IOException("Corrupt Vault File (Missing IV)");
                cipher.init(mode, key, new GCMParameterSpec(TAG_LENGTH_BIT, ivBuffer.array()));
            }

            ByteBuffer inBuffer = ByteBuffer.allocate(BUFFER_SIZE);
            ByteBuffer outBuffer = ByteBuffer.allocate(cipher.getOutputSize(BUFFER_SIZE));

            while (inChannel.read(inBuffer) != -1) {
                inBuffer.flip();
                cipher.update(inBuffer, outBuffer);
                outBuffer.flip();
                outChannel.write(outBuffer);
                inBuffer.clear();
                outBuffer.clear();
            }
            outChannel.write(ByteBuffer.wrap(cipher.doFinal()));
        }
    }

}