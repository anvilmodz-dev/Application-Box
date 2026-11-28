package genesys.anvil_logic.modules.compression;
import com.formdev.flatlaf.FlatClientProperties;
import com.github.luben.zstd.ZstdInputStream;
import com.github.luben.zstd.ZstdOutputStream;
import genesys.memory.local_storage;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

public class ZstdEngine {

    private static final int BUFFER_SIZE = 1024 * 1024; // 1MB Buffer

    public static JPanel build_compression_panel() {
        JPanel comp_panel = new JPanel(new GridBagLayout());
        TitledBorder border = BorderFactory.createTitledBorder("Zstandard Compression Core");
        comp_panel.setBorder(border);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // --- UI Components ---
        JLabel src_path_label = new JLabel("No Source Selected");
        src_path_label.setForeground(Color.GRAY);

        // Zstd Level Slider (1 - 22). Level 3 is default.
        JSlider level_slider = new JSlider(1, 22, 3);
        level_slider.setMajorTickSpacing(7);
        level_slider.setPaintTicks(true);
        level_slider.setPaintLabels(true);
        level_slider.setToolTipText("Higher level = Better compression, Slower speed");

        JProgressBar progress_bar = new JProgressBar(0, 100);
        progress_bar.setStringPainted(true);
        progress_bar.setString("Engine Idle");

        JButton browse_src_btn = new JButton("Select Source");
        browse_src_btn.setPreferredSize(new Dimension(150, 34));
        browse_src_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        JButton compress_btn = new JButton("Compress");
        compress_btn.setPreferredSize(new Dimension(150, 34));
        compress_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        JButton decompress_btn = new JButton("Decompress");
        decompress_btn.setPreferredSize(new Dimension(150, 34));
        decompress_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        JButton stop_btn = new JButton("Stop");
        stop_btn.setPreferredSize(new Dimension(150, 34));
        stop_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        stop_btn.setEnabled(false);

        // --- Layout ---
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0;
        comp_panel.add(new JLabel("Target:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        comp_panel.add(src_path_label, gbc);
        gbc.gridx = 2; gbc.weightx = 0.0;
        comp_panel.add(browse_src_btn, gbc);

        gbc.gridx = 0; gbc.gridy = 1;
        comp_panel.add(new JLabel("Power Level:"), gbc);
        gbc.gridx = 1; gbc.gridwidth = 2;
        comp_panel.add(level_slider, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3;
        gbc.insets = new Insets(15, 8, 15, 8);
        comp_panel.add(new JSeparator(), gbc);

        gbc.gridy = 3;
        gbc.insets = new Insets(0, 8, 10, 8);
        comp_panel.add(progress_bar, gbc);

        gbc.gridy = 4;
        gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.CENTER;
        JPanel btn_box = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        btn_box.add(compress_btn);
        btn_box.add(decompress_btn);
        btn_box.add(stop_btn);
        comp_panel.add(btn_box, gbc);

        // --- Listeners ---
        browse_src_btn.addActionListener(e -> {
            String path = null;
            try {
                path = String.valueOf(local_storage.selectDirectory(null, "Select File or Folder"));
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
            if (path != null && !path.equals("null")) {
                src_path_label.setText(path);
                src_path_label.setForeground(UIManager.getColor("Label.foreground"));
                appendToLog("Target mounted: " + path, "info");
            }
        });

        ActionListener actionHandler = e -> {
            String src = src_path_label.getText();
            int level = level_slider.getValue();
            boolean isCompress = e.getActionCommand().equals("Compress");

            if (src.contains("No Source")) {
                appendToLog("Operation failed: Select a target first!", "important");
                return;
            }

            compress_btn.setEnabled(false);
            decompress_btn.setEnabled(false);
            stop_btn.setEnabled(true);
            progress_bar.setIndeterminate(true);

            SwingWorker<Void, Integer> worker = new SwingWorker<>() {
                @Override
                protected Void doInBackground() throws Exception {
                    executeZstd(src, level, isCompress, this::publish);
                    return null;
                }

                @Override
                protected void process(java.util.List<Integer> chunks) {
                    int p = chunks.get(chunks.size() - 1);
                    progress_bar.setIndeterminate(false);
                    progress_bar.setValue(p);
                    progress_bar.setString((isCompress ? "Compressing " : "Decompressing ") + p + "%");
                }

                @Override
                protected void done() {
                    try {
                        get();
                        appendToLog("Zstd task finished successfully.", "result");
                        progress_bar.setString("Done");
                    } catch (CancellationException ce) {
                        appendToLog("Process interrupted by user (Ctrl+X) !!\n", "important");
                        progress_bar.setString("Stopped");
                    } catch (Exception ex) {
                        appendToLog("Zstd Engine Error: " + ex.getMessage(), "error");
                        progress_bar.setString("Engine Failure");
                    } finally {
                        compress_btn.setEnabled(true);
                        decompress_btn.setEnabled(true);
                        stop_btn.setEnabled(false);
                    }
                }
            };
            stop_btn.addActionListener(ev -> worker.cancel(true));
            worker.execute();
        };

        compress_btn.addActionListener(actionHandler);
        decompress_btn.addActionListener(actionHandler);

        return comp_panel;
    }

    public static void executeZstd(String source, int level, boolean isCompress, java.util.function.Consumer<Integer> progress) throws Exception {
        Path sourcePath = Paths.get(source);
        String folderName = isCompress ? "COMPRESSED" : "DECOMPRESSED";
        Path rootOutput = sourcePath.getParent().resolve(folderName);

        appendToLog("Starting Zstd " + (isCompress ? "Compression (Level " + level + ")" : "Decompression"), "info");

        if (!Files.exists(rootOutput)) {
            Files.createDirectories(rootOutput);
            appendToLog("Created output root: " + rootOutput, "debug");
        }

        AtomicInteger total = new AtomicInteger(0);
        Files.walkFileTree(sourcePath, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) { total.incrementAndGet(); return FileVisitResult.CONTINUE; }
        });

        AtomicInteger current = new AtomicInteger(0);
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
                Path targetPath = rootOutput.resolve(relative);

                File outFile = isCompress ?
                        new File(targetPath.toString() + ".zst") :
                        new File(targetPath.toString().replace(".zst", ""));

                try {
                    appendToLog("Streaming: " + relative, "debug");
                    streamZstd(file.toFile(), outFile, level, isCompress);
                } catch (Exception e) {
                    appendToLog("IO Error at " + file.getFileName() + ": " + e.getMessage(), "error");
                    throw new IOException(e);
                }

                progress.accept((int) ((current.incrementAndGet() / (double) total.get()) * 100));
                return FileVisitResult.CONTINUE;
            }
        });

        appendToLog("Process Complete. Location: " + rootOutput, "info");
    }

    private static void streamZstd(File in, File out, int level, boolean isCompress) throws Exception {
        try (InputStream fis = new BufferedInputStream(new FileInputStream(in));
             OutputStream fos = new BufferedOutputStream(new FileOutputStream(out))) {

            if (isCompress) {
                try (ZstdOutputStream zos = new ZstdOutputStream(fos, level)) {
                    copy(fis, zos);
                }
            } else {
                try (ZstdInputStream zis = new ZstdInputStream(fis)) {
                    copy(zis, fos);
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        int len;
        while ((len = in.read(buffer)) != -1) {
            out.write(buffer, 0, len);
        }
        out.flush();
    }

    private static void appendToLog(String message, String type) {
        System.out.println("[" + type.toUpperCase() + "] " + message);
    }
}
