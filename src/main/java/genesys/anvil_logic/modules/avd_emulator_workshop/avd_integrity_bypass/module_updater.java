package genesys.anvil_logic.modules.avd_emulator_workshop.avd_integrity_bypass;

import com.formdev.flatlaf.FlatClientProperties;
import genesys.anvil_logic.agent.owlcat_provider_store;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.adb_shell_util;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.avd_integrity_config;
import genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager.emulator_controller;
import spawner.main_frame;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static spawner.main_frame.appendToLog;

public class module_updater {

    private static class ModuleUpdateInfo {
        String family; String repo; String currentFile; String currentVer; String latestVer; String downloadUrl; boolean hasUpdate;
        ModuleUpdateInfo(String fam, String repo) { this.family = fam; this.repo = repo; }
    }

    private static final java.util.regex.Pattern TAG_PATTERN = java.util.regex.Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
    private static final java.util.regex.Pattern DL_PATTERN = java.util.regex.Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.zip[^\"]*)\"");

    public static void show(String dir, File dirFile, avd_integrity_config cfg, adb_shell_util adb, emulator_controller controller, Runnable onRefresh) {
        if (dir == null || dir.isEmpty() || !dirFile.isDirectory()) {
            JOptionPane.showMessageDialog(main_frame.mainFrameInstance, "Pick a modules folder first (Step 3).", "No folder", JOptionPane.WARNING_MESSAGE);
            return;
        }

        java.util.LinkedHashMap<String,String> repos = new java.util.LinkedHashMap<>();
        repos.put("zygisk-next", "Dr-TSNG/ZygiskNext");
        repos.put("zygisk-assistant", "snake-4/Zygisk-Assistant");
        repos.put("playintegrityfork", "osm0sis/PlayIntegrityFork");
        repos.put("teesimulator", "KOWX712/TEESimulator");
        repos.put("trickyaddonmodule", "KOWX712/TrickyAddon");
        repos.put("avd-network-fix", "and-Python/avd-network-fix");

        boolean hasHarnessTmp = false;
        try { hasHarnessTmp = owlcat_provider_store.hasAnyUsable(); } catch(Exception ignored){}
        final boolean hasHarness = hasHarnessTmp;
        String harnessNote = hasHarness ? "OwlCat AI provider configured." : "Direct GitHub API mode. Add an OwlCat AI provider for assisted troubleshooting.";

        List<ModuleUpdateInfo> infos = new ArrayList<>();
        for (Map.Entry<String,String> e : repos.entrySet()) {
            ModuleUpdateInfo mi = new ModuleUpdateInfo(e.getKey(), e.getValue());
            File[] files = dirFile.listFiles();
            if (files != null) {
                for (File f : files) if (f.isFile() && f.getName().toLowerCase().endsWith(".zip") && matchesFamily(f.getName(), e.getKey())) {
                    mi.currentFile = f.getName();
                    String base = f.getName().substring(0, f.getName().length()-4);
                    int idx = Math.max(base.lastIndexOf('-'), base.lastIndexOf('_'));
                    if (idx > 0 && idx+1 < base.length()) mi.currentVer = base.substring(idx+1);
                    else mi.currentVer = base;
                    break;
                }
            }
            infos.add(mi);
        }

        JDialog dlg = new JDialog(main_frame.mainFrameInstance, "Module Updater", true);
        Dimension ss = Toolkit.getDefaultToolkit().getScreenSize();
        dlg.setSize(Math.min(850, ss.width - 80), Math.min(580, ss.height - 80));
        dlg.setLocationRelativeTo(main_frame.mainFrameInstance);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setLayout(new BorderLayout(0, 0));

        JPanel root = new JPanel(new BorderLayout(0,0));
        root.putClientProperty(FlatClientProperties.STYLE, "background: #0B0E14;");
        root.setBorder(new EmptyBorder(20, 24, 20, 24));

        JPanel header = new JPanel(new BorderLayout(15, 10));
        header.setOpaque(false);
        header.setBorder(new EmptyBorder(0, 0, 15, 0));

        JLabel title = new JLabel("Module Updater");
        title.putClientProperty(FlatClientProperties.STYLE, "font: bold 26 $h1.font; foreground: #FFFFFF;");

        JLabel subTitle = new JLabel("Synchronize and deploy upstream Play Integrity patches.");
        subTitle.putClientProperty(FlatClientProperties.STYLE, "font: 13; foreground: #8A91A6;");

        JPanel titleStack = new JPanel(new GridLayout(2, 1, 0, 2));
        titleStack.setOpaque(false);
        titleStack.add(title);
        titleStack.add(subTitle);
        header.add(titleStack, BorderLayout.WEST);

        JLabel summaryLabel = new JLabel("Scanning repositories...");
        summaryLabel.putClientProperty(FlatClientProperties.STYLE, "font: bold 12; foreground: #8A91A6; background: #151822; arc: 999; border: 8,16,8,16;");
        summaryLabel.setOpaque(true);
        summaryLabel.setHorizontalAlignment(SwingConstants.CENTER);
        header.add(summaryLabel, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));

        JScrollPane scroll = new JScrollPane(center);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.putClientProperty(FlatClientProperties.STYLE, "border: null; showButtons: false; thumbInsets: 0,0,0,0;");
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        root.add(scroll, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8,4));
        footer.setOpaque(false);
        footer.setBorder(new EmptyBorder(20,0,0,0));

        JLabel status = new JLabel(harnessNote);
        status.putClientProperty(FlatClientProperties.STYLE, "font: 12; foreground: #626A7F;");
        footer.add(status, BorderLayout.WEST);

        JPanel fbtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        fbtns.setOpaque(false);

        JButton closeBtn = new JButton("Dismiss");
        closeBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 12; background: #1C1F2B; foreground: #FFFFFF; borderWidth: 0; padding: 8, 20, 8, 20; font: bold 13; focusedBackground: #262939; hoverBackground: #262939;");

        JButton dlBtn = new JButton("Deploy Updates");
        dlBtn.putClientProperty(FlatClientProperties.STYLE, "arc: 12; background: #7367F0; foreground: #FFFFFF; borderWidth: 0; padding: 8, 20, 8, 20; font: bold 13; focusedBackground: #5E53D4; hoverBackground: #5E53D4;");

        fbtns.add(closeBtn);
        fbtns.add(dlBtn);
        footer.add(fbtns, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        dlg.setContentPane(root);

        final int[] dueCount = {0};
        Runnable updateSummary = () -> {
            int due = dueCount[0];
            summaryLabel.setText(due > 0 ? due + " Updates Available" : "All Systems Nominal");
            summaryLabel.putClientProperty(FlatClientProperties.STYLE, due > 0
                    ? "font: bold 12; foreground: #111111; background: #FF9F43; arc: 999; border: 8,16,8,16;"
                    : "font: bold 12; foreground: #FFFFFF; background: #28C76F; arc: 999; border: 8,16,8,16;");
        };
        SwingUtilities.invokeLater(updateSummary);

        List<JCheckBox> checkBoxes = new ArrayList<>();
        List<ModuleUpdateInfo> withUpdate = new ArrayList<>();

        for (ModuleUpdateInfo mi : infos) {
            JPanel card = new JPanel(new BorderLayout(15, 8));
            card.putClientProperty(FlatClientProperties.STYLE, "arc: 16; background: #151822; border: 1,1,1,1,#262A3B,16;");
            card.setBorder(new EmptyBorder(16, 20, 16, 20));
            card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
            card.setPreferredSize(new Dimension(0, 80));

            JCheckBox chk = new JCheckBox();
            chk.setOpaque(false);
            chk.setEnabled(false);
            chk.putClientProperty(FlatClientProperties.STYLE, "iconTextGap: 0;");
            card.add(chk, BorderLayout.WEST);

            JPanel info = new JPanel(new GridLayout(2, 1, 0, 4));
            info.setOpaque(false);

            JLabel name = new JLabel(mi.family);
            name.putClientProperty(FlatClientProperties.STYLE, "font: bold 15; foreground: #E2E4E9;");

            JLabel versionDetails = new JLabel("Current: " + (mi.currentFile == null ? "Not Installed" : mi.currentVer) + "   |   Latest: Scanning...");
            versionDetails.putClientProperty(FlatClientProperties.STYLE, "font: 12; foreground: #8A91A6;");

            info.add(name);
            info.add(versionDetails);
            card.add(info, BorderLayout.CENTER);

            JLabel badgeStatus = new JLabel("PENDING");
            badgeStatus.putClientProperty(FlatClientProperties.STYLE, "font: bold 11; foreground: #8A91A6; background: #1C1F2B; arc: 999; border: 6,12,6,12;");
            card.add(badgeStatus, BorderLayout.EAST);

            center.add(card);
            center.add(Box.createVerticalStrut(10));
            checkBoxes.add(chk);
            withUpdate.add(mi);

            new Thread(() -> {
                java.net.HttpURLConnection conn = null;
                try {
                    String api = "https://api.github.com/repos/" + mi.repo + "/releases/latest";
                    conn = (java.net.HttpURLConnection) new java.net.URI(api).toURL().openConnection();
                    conn.setRequestProperty("User-Agent", "AnvilHelios-Module-Updater");
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);

                    int code = conn.getResponseCode();
                    if (code == 403 || code == 429) {
                        SwingUtilities.invokeLater(() -> {
                            versionDetails.setText("Current: " + (mi.currentFile == null ? "Not Installed" : mi.currentVer) + "   |   Latest: Rate Limited");
                            badgeStatus.setText("API BLOCKED");
                            badgeStatus.putClientProperty(FlatClientProperties.STYLE, "font: bold 11; foreground: #FFFFFF; background: #EA5455; arc: 999; border: 6,12,6,12;");
                            updateSummary.run();
                        });
                        return;
                    }
                    if (code != 200) {
                        SwingUtilities.invokeLater(() -> {
                            versionDetails.setText("Current: " + (mi.currentFile == null ? "Not Installed" : mi.currentVer) + "   |   Latest: Error " + code);
                            badgeStatus.setText("UNKNOWN");
                            updateSummary.run();
                        });
                        return;
                    }

                    String json = new String(conn.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    String dlTmp = extractJson(json, DL_PATTERN);

                    String tag = extractJson(json, TAG_PATTERN);
                    if (tag == null) tag = "unknown";
                    mi.latestVer = tag;
                    mi.downloadUrl = dlTmp;

                    // Normalize both sides (strip a single leading v, trim) before comparing.
                    String normCur = mi.currentVer == null ? null : mi.currentVer.replaceFirst("^v", "").trim();
                    String normTag = tag.replaceFirst("^v", "").trim();
                    boolean updateTmp = mi.currentFile == null || normCur == null || !normCur.equalsIgnoreCase(normTag);

                    final boolean update = updateTmp;
                    final String tagF = tag;
                    mi.hasUpdate = update;

                    SwingUtilities.invokeLater(() -> {
                        versionDetails.setText("Current: " + (mi.currentFile == null ? "Not Installed" : mi.currentVer) + "   |   Latest: " + tagF);
                        if (update) {
                            badgeStatus.setText("UPDATE");
                            badgeStatus.putClientProperty(FlatClientProperties.STYLE, "font: bold 11; foreground: #111111; background: #7367F0; arc: 999; border: 6,12,6,12;");
                            chk.setEnabled(true);
                            chk.setSelected(true);
                            dueCount[0]++;
                        } else {
                            badgeStatus.setText("SYNCED");
                            badgeStatus.putClientProperty(FlatClientProperties.STYLE, "font: bold 11; foreground: #FFFFFF; background: #28C76F; arc: 999; border: 6,12,6,12;");
                        }
                        updateSummary.run();
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        versionDetails.setText("Current: " + (mi.currentFile == null ? "Not Installed" : mi.currentVer) + "   |   Latest: Network Error");
                        badgeStatus.setText("OFFLINE");
                        badgeStatus.putClientProperty(FlatClientProperties.STYLE, "font: bold 11; foreground: #FFFFFF; background: #EA5455; arc: 999; border: 6,12,6,12;");
                        updateSummary.run();
                    });
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }, "mod-check-" + mi.family).start();
        }

        dlBtn.addActionListener(e -> {
            List<ModuleUpdateInfo> toDl = new ArrayList<>();
            for (int i=0;i<withUpdate.size();i++) if (checkBoxes.get(i).isSelected() && withUpdate.get(i).downloadUrl != null) toDl.add(withUpdate.get(i));
            if (toDl.isEmpty()) {
                JOptionPane.showMessageDialog(dlg, "No actionable updates selected.", "Validation Error", JOptionPane.WARNING_MESSAGE);
                return;
            }
            Object[] opts = {"Overwrite Existing", "Keep Both", "Abort"};
            int choice = JOptionPane.showOptionDialog(dlg, "Deploying " + toDl.size() + " payloads to the active directory.\nHow should existing module conflicts be handled?", "Deployment Protocol", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[1]);
            if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) return;

            final boolean replaceExisting = (choice == 0);
            status.setText("Downloading " + toDl.size() + " module(s)...");
            dlBtn.setEnabled(false);

            new Thread(() -> {
                int ok=0;
                for (ModuleUpdateInfo mi : toDl) {
                    java.net.HttpURLConnection c2 = null;
                    try {
                        String url = mi.downloadUrl;
                        String nameTmp = new File(new java.net.URI(url).toURL().getPath()).getName();
                        try {
                            nameTmp = java.net.URLDecoder.decode(nameTmp, StandardCharsets.UTF_8);
                        } catch (Exception ignored) {
                        }
                        if (nameTmp.isEmpty()) nameTmp = mi.family + "-" + mi.latestVer + ".zip";
                        File outTmp = new File(dirFile, nameTmp);
                        if (outTmp.exists() && !replaceExisting) {
                            String base = nameTmp.substring(0, nameTmp.lastIndexOf('.'));
                            String ext = nameTmp.substring(nameTmp.lastIndexOf('.'));
                            outTmp = new File(dirFile, base + "_" + System.currentTimeMillis() + ext);
                        }
                        final File out = outTmp;
                        final String name = out.getName();

                        SwingUtilities.invokeLater(() -> status.setText("Fetching " + name + "..."));
                        c2 = (java.net.HttpURLConnection) new java.net.URI(url).toURL().openConnection();
                        c2.setRequestProperty("User-Agent", "AnvilHelios");
                        c2.setInstanceFollowRedirects(true);
                        c2.setConnectTimeout(10000);
                        c2.setReadTimeout(30000);

                        try (java.io.InputStream in = c2.getInputStream(); java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                            byte[] buf = new byte[8192]; int r;
                            while ((r=in.read(buf))!=-1) fos.write(buf,0,r);
                        }
                        if (out.isFile() && out.length()>1024) ok++;
                    } catch (Exception ex) {
                        appendToLog("[avd-updater] Download failed: " + ex.getMessage(), "error");
                    } finally {
                        if (c2 != null) c2.disconnect();
                    }
                }
                int fok = ok;
                SwingUtilities.invokeLater(() -> {
                    status.setText("Deployment finished. " + fok + "/" + toDl.size() + " secured.");
                    dlBtn.setEnabled(true);
                    if (onRefresh != null) onRefresh.run();
                    if (fok>0) JOptionPane.showMessageDialog(dlg, "Successfully pulled " + fok + " payload(s).", "Operation Complete", JOptionPane.INFORMATION_MESSAGE);
                });
            }, "mod-download").start();
        });
        closeBtn.addActionListener(e -> dlg.dispose());
        dlg.setVisible(true);
    }

    private static String extractJson(String json, java.util.regex.Pattern p) {
        try {
            java.util.regex.Matcher m = p.matcher(json);
            if (m.find()) return m.group(1);
        } catch (Exception ignored) {
        }
        return null;
    }

    // Shared with handle_avd_integrity_bypass (scan/deploy UI). Normalized names are
    // computed by callers via normName() so no regex runs per comparison.
    public static String normName(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9]", "");
    }

    public static boolean matchesFamily(String fileName, String fam) {
        return normName(fileName).startsWith(normName(fam));
    }

    public static String getModulePurpose(String fileName) {
        String lower = fileName == null ? "" : fileName.toLowerCase();
        if (lower.contains("zygisk") && lower.contains("next")) return "core Zygisk engine that lets modules inject into system processes";
        if (lower.contains("zygisk") && lower.contains("assistant")) return "helper for Zygisk Next that hides root traces and manages loading";
        if (lower.contains("playintegrity") || lower.contains("integrityfork")) return "used to spoof device details during attestation to pass Play Integrity";
        if (lower.contains("teesimulator") || (lower.contains("tee") && lower.contains("sim"))) return "simulates hardware Trusted Execution Environment for Strong attestation";
        if (lower.contains("tricky") && lower.contains("addon")) return "adds extra TrickyStore patches to achieve Strong Integrity on AVDs";
        if (lower.contains("avd") && lower.contains("network")) return "fixes emulator network/DNS so Play Services can reach Google servers";
        return "extra module shown for reference - not auto-installed";
    }
}