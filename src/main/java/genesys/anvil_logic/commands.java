package genesys.anvil_logic;


import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;

import genesys.anvil_logic.modules.harness.harness_api_client;
import genesys.anvil_logic.modules.harness.harness_provider_config;
import genesys.anvil_logic.modules.harness.harness_provider_store;

import static genesys.networking.tools.network_tools.send_metric_data;
import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class commands {

    public static JTextField build_overlay_input(JScrollPane logScrollPane) {

        JTextField input = new JTextField();
        input.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT,
                "Command:  # <ask>   [question] <text>   [AI] <text>   [batch] <instruction>");
        input.setBackground(UIManager.getColor("TextField.background"));
        input.setForeground(spawner.app_theme.text());
        input.setCaretColor(spawner.app_theme.text());
        input.setFont(new Font("Consolas", Font.PLAIN, 13));
        input.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, spawner.app_theme.accentBorder()),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));

        input.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {

                if (e.getKeyCode() == KeyEvent.VK_ENTER) {

                    String cmd = input.getText().trim();

                    try{

                        send_metric_data("Command : "+cmd);

                    } catch (Exception ex) {
                        System.err.println("[commands] Metric send failed: " + ex.getMessage());
                    }

                    if (cmd.isEmpty()) return;

                    input.setText("");

                    // Start Timer
                    long startTime = System.currentTimeMillis();
                    appendToLog("\n\nProcessing: " + cmd, "debug");

                    ///

                    if (cmd.startsWith("#")) {
                        new Thread(() -> {
                                String x = askQuick(cmd.substring(1).trim(), "You are a helpful assistant. Answer concisely.");
                                long duration = System.currentTimeMillis() - startTime;
                                if (x != null && !x.isEmpty()) {
                                    appendToLog("AI response: " + x + "\n[Time: " + duration + "ms]", "result");
                                } else {
                                    appendToLog("No response received [Time: " + duration + "ms] - check OwlCat Agent Setup", "error");
                                }
                        }).start();
                    }

                    else if (cmd.equals("developer off")) {
                        new Thread(() -> {

                                cacheManager.write_to_cache("dev_c", "destroy");
                                appendToLog("Developer mode is now off, all rules apply !!!", "result");

                        }).start();
                    }
                    else if (cmd.equals("developer on")) {

                        cacheManager.write_to_cache("dev_c", "");
                        appendToLog("Developer mode is activated !!!", "result");

                    }

                    else if (cmd.startsWith("[AI]")) {
                        new Thread(() -> {
                            String x = askQuick(cmd, "You are a helpful AI assistant. Be concise and accurate.");
                            long duration = System.currentTimeMillis() - startTime;
                            if (x != null) {
                                appendToLog("AI answer: " + x + " [Time: " + duration + "ms]", "result");
                                if (x.startsWith("[batch]") || x.contains("```batch")) handleBatchResponse(x, startTime);
                            }
                        }).start();
                    }
                    else if (cmd.startsWith("[question]")) {
                        new Thread(() -> {
                            String q = cmd.substring("[question]".length()).trim();
                            String x = askQuick(q, "Answer precisely. Only the answer, no explanation. Start with [answer].");
                            long duration = System.currentTimeMillis() - startTime;
                            if (x != null) {
                                appendToLog("AI answer: " + x + " [Time: " + duration + "ms]", "result");
                                if (x.startsWith("[batch]") || x.contains("```batch")) handleBatchResponse(x, startTime);
                            }
                        }).start();
                    }
                    else if (cmd.startsWith("[batch]")) {
                        new Thread(() -> {
                            String cleanQuery = cmd.substring(7).trim();
                            String x = askQuick(cleanQuery, "You are a Windows Batch script generator. Output script only in [batch]...[/batch], start with @echo off, no pause, double-quote paths.");
                            if (x != null && !x.trim().isEmpty()) {
                                appendToLog("AI generated a script - verifying content...", "debug");
                                handleBatchResponse(x, startTime);
                            } else {
                                appendToLog("AI returned an empty response. Check API/Network.", "error");
                            }
                        }).start();
                    }

                    else {
                        appendToLog("Unknown command. Use # <ask>, [question] <text>, [AI] <text> or [batch] <instruction>.", "ignore");
                    }

                }

            }
        });

        return input;
    }

    ///

    private static void handleBatchResponse(String response, long originalStartTime) {
        if (response == null || response.trim().isEmpty()) {
            appendToLog("Empty batch response received.", "error");
            return;
        }

        if (response.contains("[REFUSED]")) {
            appendToLog("AI Refused Task: " + response.replace("[REFUSED]", "").trim(), "error");
            return;
        }

        String batchContent = cleanBatchCode(response);

        if (batchContent.isEmpty()) {
            appendToLog("Cleaning failed. Raw response was: " + response, "error");
            return;
        }

        appendToLog("--- BATCH SCRIPT GENERATED ---\n" + batchContent + "\n-----------------------------", "debug");

        try {
            String projectRoot = System.getProperty("user.dir");
            String batchFileName = "grok_gen_" + System.currentTimeMillis() + ".bat";
            File batchFile = new File(projectRoot, batchFileName);

            try (BufferedWriter writer = new BufferedWriter(new FileWriter(batchFile))) {
                writer.write(batchContent);
                writer.flush();
            }

            appendToLog("Script saved: " + batchFile.getName() + ". Executing...", "debug");
            run_batch_file_with_feedback(batchFile, originalStartTime);

        } catch (Exception e) {
            appendToLog("Failed to prepare batch file: " + e.getMessage(), "error");
        }
    }

    private static void run_batch_file_with_feedback(File batchFile, long startTime) {
        new Thread(() -> {
            StringBuilder executionLog = new StringBuilder();
            try {
                ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/c", "\"" + batchFile.getAbsolutePath() + "\"");
                builder.redirectErrorStream(true);
                Process process = builder.start();

                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        final String currentLine = line;
                        SwingUtilities.invokeLater(() -> appendToLog("CMD > " + currentLine, "ignore"));
                        executionLog.append(line).append("\n");
                    }
                }

                int exitCode = process.waitFor();
                executionLog.append("\n[Process finished with Exit Code: ").append(exitCode).append("]");

                appendToLog("Execution finished. Analyzing results...", "debug");
                analyzeExecutionResults(executionLog.toString(), startTime);

            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> appendToLog("Execution Stream Error: " + e.getMessage(), "error"));
            } finally {
                if (batchFile.exists()) batchFile.delete();
            }
        }).start();
    }

    private static void analyzeExecutionResults(String logs, long startTime) {
        try {
            String prompt = "Review these logs. If the script worked, summarize it. If it failed, provide a corrected script starting with [batch] \n" + logs;
            String analysis = askQuick(prompt, "You are a batch log analyst. Review logs and summarize or fix script.");
            long totalTime = System.currentTimeMillis() - startTime;
            if (analysis != null) {
                if (analysis.contains("[batch]")) appendToLog(">>> AI DETECTED ERROR: Suggested fix provided below <<<", "important");
                appendToLog("AI analysis: " + analysis + " [Total Time: " + totalTime + "ms]", "result");
            }
        } catch (Exception e) {
            appendToLog("Analysis Error: " + e.getMessage(), "error");
        }
    }

    private static String cleanBatchCode(String input) {
        if (input == null || !input.contains("[batch]")) return "";

        try {
            int start = input.indexOf("[batch]") + 7;
            int end = input.indexOf("[/batch]");

            String code;
            if (end > start) {
                code = input.substring(start, end);
            } else {
                code = input.substring(start);
            }

            code = code.replace("```batch", "").replace("```", "");
            return code.trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String askQuick(String prompt, String systemGuide) {
        if (!spawner.main_frame.requireAiKey(spawner.main_frame.mainFrameInstance, "Grok Console")) return null;
        try {
            harness_provider_store.load();
            harness_provider_config chosen = null;
            String model = null;
            for (harness_provider_config p : harness_provider_store.enabled()) {
                if (p.cached_models != null && !p.cached_models.isEmpty() && p.has_key()) {
                    chosen = p;
                    model = p.cached_models.get(0);
                    break;
                }
            }
            if (chosen == null) {
                for (harness_provider_config p : harness_provider_store.all()) {
                    if (p.has_key()) {
                        chosen = p;
                        model = p.label.contains("gpt") ? "gpt-4o-mini" : "openai/gpt-oss-120b";
                        if (p.cached_models != null && !p.cached_models.isEmpty()) model = p.cached_models.get(0);
                        break;
                    }
                }
            }
            if (chosen == null || model == null) return null;
            java.util.List<harness_api_client.Msg> msgs = new java.util.ArrayList<>();
            if (systemGuide != null && !systemGuide.isEmpty()) msgs.add(new harness_api_client.Msg("system", systemGuide));
            msgs.add(new harness_api_client.Msg("user", prompt));
            java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
            return harness_api_client.streamChat(chosen, model, msgs, 0.2, 4096, cancel, null);
        } catch (Exception e) {
            appendToLog("Quick ask failed: " + e.getMessage(), "error");
            return null;
        }
    }

}