package genesys.anvil_logic.modules.pro_guard;

import com.formdev.flatlaf.FlatClientProperties;
import javax.swing.*;

import static spawner.main_frame.appendToLog;
import static genesys.memory.local_storage.write;

import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;

public class pro_guard_obb_file_generator {

    ///

    public static JPanel build_obfuscation_panel()  {

        JPanel obfuscation_panel = new JPanel(new GridBagLayout());
        obfuscation_panel.setBorder(BorderFactory.createTitledBorder("ProGuard Obfuscation"));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 4, 6, 4);

        // --- ROW 0: Pattern ---
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0;
        obfuscation_panel.add(new JLabel("Pattern:"), gbc);

        JTextField pattern_field = new JTextField(40);
        pattern_field.setToolTipText("Enter the text pattern (e.g. 'class_name')");

        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0;
        obfuscation_panel.add(pattern_field, gbc);

        JButton generate_btn = new JButton("Generate");
        generate_btn.setPreferredSize(new Dimension(150, 34));
        generate_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        gbc.gridx = 2; gbc.gridy = 0; gbc.weightx = 0.0;
        obfuscation_panel.add(generate_btn, gbc);

        // --- ROW 1: String Count ---
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        obfuscation_panel.add(new JLabel("String Count:"), gbc);

        JTextField count_field = new JTextField(40);
        count_field.setText("4000");
        count_field.setToolTipText("Enter the number of strings to generate");

        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        obfuscation_panel.add(count_field, gbc);

        JButton save_btn = new JButton("Save");
        save_btn.setPreferredSize(new Dimension(150, 34));
        save_btn.putClientProperty(FlatClientProperties.STYLE, "borderColor: $Component.accentColor; foreground: $Component.accentColor");
        gbc.gridx = 2; gbc.gridy = 1; gbc.weightx = 0.0;
        obfuscation_panel.add(save_btn, gbc);

        // --- ROW 2: Desired Length ---
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0;
        obfuscation_panel.add(new JLabel("Desired Length:"), gbc);

        JTextField length_field = new JTextField(40);
        length_field.setText("74");
        length_field.setToolTipText("Enter the length of the generated strings");

        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        gbc.gridwidth = 2; // Span across to fill space
        obfuscation_panel.add(length_field, gbc);
        gbc.gridwidth = 1; // Reset

        // --- ROW 3: Progress Bar ---
        final JProgressBar progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setValue(0);
        progressBar.setVisible(false); // Hidden by default

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 1.0;
        gbc.gridwidth = 3; // Span across all 3 columns
        obfuscation_panel.add(progressBar, gbc);
        gbc.gridwidth = 1; // Reset

        // --- ACTION LISTENERS ---
        generate_btn.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {

                String patternVal = pattern_field.getText().trim();

                if (patternVal.length() >= 1){

                    int countVal = 0;
                    int lengthVal = 0;

                    try {
                        countVal = Integer.parseInt(count_field.getText().trim());
                        lengthVal = Integer.parseInt(length_field.getText().trim());
                    } catch (NumberFormatException nfe) {
                        JOptionPane.showMessageDialog(obfuscation_panel, "String Count and Length must be valid integers.", "Input Error", JOptionPane.ERROR_MESSAGE);
                        return;
                    }

                    appendToLog("Select a deposit location\n","info");
                    appendToLog("-------------------------------------\n","info");

                    File storeObbHere = null;

                    JFileChooser fileChooser = genesys.memory.local_storage.chooser(
                            spawner.main_frame.cacheManager.read_from_cache("proguard_last_dir"),
                            JFileChooser.FILES_AND_DIRECTORIES, "Select a deposit location");
                    int result = fileChooser.showOpenDialog(obfuscation_panel);
                    if (result == JFileChooser.APPROVE_OPTION) {
                        storeObbHere = new File(fileChooser.getSelectedFile().getAbsolutePath());
                        spawner.main_frame.cacheManager.write_to_cache("proguard_last_dir", storeObbHere.getAbsolutePath());
                    }

                    if (storeObbHere == null) {
                        appendToLog("[WARN] No directory selected. Exiting\n\n","info");
                        return;
                    }
                    appendToLog("Selected : " + storeObbHere+"\n","info");

                    final String finalPattern = patternVal;
                    final int finalCount = countVal;
                    final int finalLength = lengthVal;
                    final File finalStoreObbHere = storeObbHere;

                    generate_btn.setEnabled(false);
                    save_btn.setEnabled(false);
                    progressBar.setVisible(true);
                    progressBar.setIndeterminate(false);

                    appendToLog("Generating " + finalCount + " strings with pattern: " + finalPattern + "...\n","info");

                    SwingWorker<Void, Integer> worker = new SwingWorker<Void, Integer>() {

                        @Override
                        protected Void doInBackground() throws Exception {

                            // --- FIX: Move core generation loop here to access publish() ---

                            // List to hold all generated strings for batch writing (Performance Improvement)
                            List<String> allStringsToWrite = new ArrayList<>();
                            String generatedFile = finalStoreObbHere + "\\obb_" + finalPattern + "_dictionary.txt";

                            appendToLog("[DEBUG] Starting generator...\n","info");

                            appendToLog("[DEBUG] Provided pattern size: " + finalPattern.length()+"\n","info");
                            appendToLog("-------------------------------------\n","info");

                            Set<String> obfuscationStrings = new HashSet<>();
                            List<String> characters = splitIntoUnicodeCharacters(finalPattern);

                            int uniqueCombinations = 0;
                            int maxIterations = calculateMaxIterations(characters.size());

                            appendToLog("[DEBUG] Working ..."+"\n","info");

                            for (int i = 0; i < finalCount; i++) {

                                if (uniqueCombinations == maxIterations) {
                                    appendToLog("[WARN] No more combinations possible. All possible sets have been generated."+"\n","info");
                                    break;
                                }

                                Collections.shuffle(characters);
                                String obfuscationString = getStringFromList(characters, finalLength);

                                if (!obfuscationStrings.contains(obfuscationString)) {

                                    obfuscationStrings.add(obfuscationString);
                                    allStringsToWrite.add(obfuscationString);

                                    uniqueCombinations++;
                                }

                                // Call to protected publish() method is now valid
                                if (i % 100 == 0 || i == finalCount - 1) {
                                    int progress = (int) (((double) i / finalCount) * 100);
                                    publish(progress);
                                }
                            }

                            try {

                                appendToLog("[DEBUG] Writing " + allStringsToWrite.size() + " unique strings to file ...\n","info");
                                write(generatedFile, String.join("\n", allStringsToWrite));

                            } catch (Exception e) {
                                throw new RuntimeException("Error during file writing: " + e.getMessage(), e);
                            }

                            publish(100);

                            appendToLog("-------------------------------------\n","info");
                            appendToLog("[DEBUG] Generation complete. Verifying no duplicates in " + generatedFile+"\n"+"\n","info");

                            if (!detectDuplicates(generatedFile)) {
                                appendToLog("\n[DEBUG] Success: Obfuscation dictionary created.\n\n","info");
                            } else {
                                appendToLog("\n[WARN] Duplicates found in obfuscation dictionary.\n\n","info");
                            }

                            return null;

                        }

                        // Receives published progress chunks on the EDT
                        @Override
                        protected void process(List<Integer> chunks) {
                            progressBar.setValue(chunks.get(chunks.size() - 1));
                        }

                        @Override
                        protected void done() {

                            try {

                                get(); // Checks if any exceptions were thrown during doInBackground

                                // Success State
                                progressBar.setValue(100);
                                JOptionPane.showMessageDialog(obfuscation_panel, "Obfuscation strings generated successfully!");

                            } catch (ExecutionException ex) {
                                // Error State
                                Throwable cause = ex.getCause();
                                appendToLog("Obfuscation error: " + cause + "\n","info");

                                String msg = cause.getMessage();
                                if (msg == null || msg.isEmpty()) msg = "An unexpected error occurred.";

                                JOptionPane.showMessageDialog(obfuscation_panel, "Error: " + msg, "Obfuscation Error", JOptionPane.ERROR_MESSAGE);
                                cause.printStackTrace();

                            } catch (InterruptedException ex) {
                                appendToLog("Process interrupted.\n","info");
                            } finally {
                                generate_btn.setEnabled(true);
                                save_btn.setEnabled(true);
                                progressBar.setValue(0);
                                progressBar.setVisible(false);
                            }
                        }

                    };

                    worker.execute();

                }else{
                    appendToLog("Provide a sufficient pattern\n","info");
                }

            }

        });

        save_btn.addActionListener(e -> {
            appendToLog("Save button clicked (Implement save logic here)\n","info");
        });

        return obfuscation_panel;
    }

    ///

    private static List<String> splitIntoUnicodeCharacters(String input) {
        List<String> characters = new ArrayList<>();
        for (int i = 0; i < input.length(); i++) {
            characters.add(String.valueOf(input.charAt(i)));
        }
        return characters;
    }

    private static String getStringFromList(List<String> characters, int desiredLength) {
        StringBuilder sb = new StringBuilder();

        while (sb.length() < desiredLength) {
            for (String c : characters) {
                if (sb.length() + c.length() <= desiredLength) {
                    sb.append(c);
                } else {
                    break;
                }
            }
        }

        return sb.substring(0, Math.min(sb.length(), desiredLength));
    }

    public static boolean detectDuplicates(String filePath) {
        Map<String, Integer> lineCounts = new HashMap<>();

        try (BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) {
                    lineCounts.put(line, lineCounts.getOrDefault(line, 0) + 1);
                }
            }
        } catch (IOException e) {
            System.err.println("Error reading the file: " + e.getMessage());
            return false;
        }

        for (Map.Entry<String, Integer> entry : lineCounts.entrySet()) {
            if (entry.getValue() > 1) {
                System.out.println(entry.getKey() + " Found duplicate (Count: " + entry.getValue() + ")");
                return true;
            }
        }

        return false;
    }

    private static int calculateMaxIterations(int length) {
        int maxIterations = 1;
        for (int i = length; i > 1; i--) {
            maxIterations *= i;
        }
        return maxIterations;
    }

}