package genesys.anvil_logic.modules.modding.apktool;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static spawner.main_frame.appendToLog;
import static spawner.main_frame.cacheManager;

public class apktool_decompiled_scanner extends apktool_wrapper {

    public static String rootActivityName = "";
    public static boolean lifecycleOnCreate = false;
    public static boolean lifecycleOnResume = false;
    public static boolean lifecycleOnPause = false;
    public static boolean lifecycleOnDestroy = false;

    public static String extractAttribute(String xml, String attr) {
        int idx = xml.indexOf(attr + "=\"");
        if (idx < 0) return null;
        idx += attr.length() + 2;
        int end = xml.indexOf("\"", idx);
        return (end > idx) ? xml.substring(idx, end) : null;
    }

    public static String findLauncherActivity(String xml) {
        int searchFrom = 0;
        while (true) {
            int start = xml.indexOf("<activity", searchFrom);
            if (start < 0) break;
            int closeTag = xml.indexOf("</activity>", start);
            if (closeTag < 0) break;
            String block = xml.substring(start, closeTag + 11);
            if (block.contains("android.intent.action.MAIN") && block.contains("android.intent.category.LAUNCHER")) {
                return extractAttribute(block, "android:name");
            }
            searchFrom = closeTag + 11;
        }
        return null;
    }

    public static String findFirstActivity(String xml) {
        int start = xml.indexOf("<activity");
        if (start < 0) return null;
        int closeTag = xml.indexOf("</activity>", start);
        int end = (closeTag > 0) ? closeTag : xml.indexOf(">", start);
        if (end < 0) return null;
        String tag = xml.substring(start, Math.min(xml.length(), end));
        return extractAttribute(tag, "android:name");
    }

    public static void applyDebuggable(String decompiledDir) {
        try {
            File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
            if (!manifestFile.exists()) {
                appendToLog("AndroidManifest.xml not found.\n", "error");
                return;
            }
            String content = new String(Files.readAllBytes(manifestFile.toPath()));
            if (content.contains("android:debuggable=\"true\"")) {
                appendToLog("Already debuggable.\n", "info");
                return;
            }
            String modified = content.replace("<application", "<application android:debuggable=\"true\"");
            if (modified.equals(content)) {
                modified = content.replaceFirst("android:debuggable=\"false\"", "android:debuggable=\"true\"");
            }
            Files.write(manifestFile.toPath(), modified.getBytes(StandardCharsets.UTF_8));
            appendToLog("Enabled debugging in AndroidManifest.xml\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to enable debugging: " + e.getMessage() + "\n", "error");
        }
    }

    public static void corruptAdLinks(String decompiledDir) {
        try {
            File dir = new File(decompiledDir);
            List<File> smaliFiles = new ArrayList<>();
            File[] smaliDirs = dir.listFiles((d, n) -> n.startsWith("smali"));
            if (smaliDirs == null) return;
            for (File smaliDir : smaliDirs) {
                try (java.util.stream.Stream<Path> walk = Files.walk(smaliDir.toPath())) {
                    walk.filter(p -> p.toString().endsWith(".smali"))
                            .forEach(p -> smaliFiles.add(p.toFile()));
                }
            }
            int corrupted = 0;
            String[][] adTargets = {
                    {"admob", "adm0b"},
                    {"googleads", "g00gleads"},
                    {"applovin", "appl0vin"},
                    {"unityads", "unity_ads"},
                    {"vungle", "vungle_"},
                    {"inmobi", "inm0bi"},
                    {"facebook.ads", "faceb00k.ads"},
                    {"startapp", "start_pp"},
                    {"chartboost", "chartb00st"},
                    {"ironsrc", "ir0nsrc"}
            };
            for (File smali : smaliFiles) {
                String text = new String(Files.readAllBytes(smali.toPath()), StandardCharsets.UTF_8);
                String modified = text;
                for (String[] pair : adTargets) {
                    modified = modified.replaceAll("(?i)" + pair[0], pair[1]);
                }
                if (!modified.equals(text)) {
                    Files.write(smali.toPath(), modified.getBytes(StandardCharsets.UTF_8));
                    corrupted++;
                }
            }
            appendToLog("Corrupted ad links in " + corrupted + " smali file(s)\n", corrupted > 0 ? "result" : "debug");
        } catch (Exception e) {
            appendToLog("Failed to corrupt ad links: " + e.getMessage() + "\n", "error");
        }
    }

    public static void openAdvertSmaliFiles(String decompiledDir) {
        try {
            File dir = new File(decompiledDir);
            File[] smaliDirs = dir.listFiles((d, n) -> n.startsWith("smali"));
            if (smaliDirs == null) return;
            String[] adKeywords = {"ad", "ads", "admob", "applovin", "unity", "vungle", "inmobi", "startapp", "chartboost", "ironsource", "facebook"};
            List<File> opened = new ArrayList<>();
            for (File smaliDir : smaliDirs) {
                try (java.util.stream.Stream<Path> walk = Files.walk(smaliDir.toPath())) {
                    walk.filter(p -> p.toString().endsWith(".smali"))
                            .forEach(p -> {
                                String name = p.getFileName().toString().toLowerCase();
                                for (String kw : adKeywords) {
                                    if (name.contains(kw)) {
                                        opened.add(p.toFile());
                                        break;
                                    }
                                }
                            });
                }
            }
            if (opened.isEmpty()) {
                appendToLog("No advert-related smali files found.\n", "debug");
                return;
            }
            for (File f : opened) {
                try {
                    Desktop.getDesktop().open(f);
                } catch (Exception ex) {
                    appendToLog("Failed to open: " + f.getName() + "\n", "error");
                }
            }
            appendToLog("Opened " + opened.size() + " advert smali file(s)\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to open advert smali: " + e.getMessage() + "\n", "error");
        }
    }

    public static void applyAppIcon(String decompiledDir, File iconFile) {
        try {
            File resDir = new File(decompiledDir + File.separator + "res");
            if (!resDir.exists() || !resDir.isDirectory()) {
                appendToLog("No res/ directory found. Recompile with resources enabled.\n", "error");
                return;
            }
            byte[] iconBytes = Files.readAllBytes(iconFile.toPath());
            List<Path> iconDirs;
            try (java.util.stream.Stream<Path> walk = Files.walk(resDir.toPath())) {
                iconDirs = walk
                        .filter(p -> p.getFileName().toString().startsWith("mipmap") || p.getFileName().toString().startsWith("drawable"))
                        .filter(Files::isDirectory)
                        .flatMap(p -> {
                            try { return Files.list(p); } catch (Exception ex) { return java.util.stream.Stream.empty(); }
                        })
                        .filter(p -> {
                            String name = p.getFileName().toString().toLowerCase();
                            return name.contains("ic_launcher") && (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp"));
                        })
                        .collect(java.util.stream.Collectors.toList());
            }
            if (iconDirs.isEmpty()) {
                appendToLog("No existing launcher icons found. Place your icon manually in res/mipmap-*/\n", "debug");
                return;
            }
            for (Path iconPath : iconDirs) {
                try {
                    Files.write(iconPath, iconBytes);
                    appendToLog("Replaced: " + iconPath + "\n", "debug");
                } catch (Exception ex) {
                    appendToLog("Failed to replace: " + iconPath + "\n", "error");
                }
            }
            appendToLog("App icon replaced in " + iconDirs.size() + " location(s)\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to change app icon: " + e.getMessage() + "\n", "error");
        }
    }

    public static void loadPermissionsFromManifest(String dir, DefaultTableModel model) {
        model.setRowCount(0);
        if (dir == null || dir.isEmpty()) return;
        try {
            File mf = new File(dir, "AndroidManifest.xml");
            if (!mf.exists()) return;
            String content = new String(Files.readAllBytes(mf.toPath()));
            int idx = 0;
            while (true) {
                int start = content.indexOf("<uses-permission", idx);
                if (start < 0) break;
                int end = content.indexOf("/>", start);
                if (end < 0) break;
                String tag = content.substring(start, end + 2);
                int nameIdx = tag.indexOf("android:name=\"");
                if (nameIdx >= 0) {
                    nameIdx += 14;
                    int nameEnd = tag.indexOf("\"", nameIdx);
                    if (nameEnd > nameIdx) {
                        model.addRow(new Object[]{tag.substring(nameIdx, nameEnd)});
                    }
                }
                idx = end + 2;
            }
        } catch (Exception e) {
            appendToLog("Failed to load permissions: " + e.getMessage() + "\n", "error");
        }
    }

    ///

    public static void changePackageName(String decompiledDir) {
        try {
            File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
            if (!manifestFile.exists()) {
                appendToLog("AndroidManifest.xml not found.\n", "error");
                return;
            }
            String content = new String(Files.readAllBytes(manifestFile.toPath()));
            String currentPkg = extractAttribute(content, "package");
            if (currentPkg == null) {
                appendToLog("No package attribute found in manifest.\n", "error");
                return;
            }
            String newPkg = JOptionPane.showInputDialog("Enter new package name:", currentPkg + ".mod");
            if (newPkg == null || newPkg.isEmpty()) {
                appendToLog("Package name change cancelled.\n", "debug");
                return;
            }
            String modified = content.replace("package=\"" + currentPkg + "\"", "package=\"" + newPkg + "\"");
            Files.write(manifestFile.toPath(), modified.getBytes(StandardCharsets.UTF_8));
            appendToLog("Changed package name: " + currentPkg + " -> " + newPkg + "\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to change package name: " + e.getMessage() + "\n", "error");
        }
    }

    public static void changeVersion(String decompiledDir) {
        try {
            File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
            if (!manifestFile.exists()) {
                appendToLog("AndroidManifest.xml not found.\n", "error");
                return;
            }
            String content = new String(Files.readAllBytes(manifestFile.toPath()));
            String currentVer = extractAttribute(content, "android:versionName");
            if (currentVer == null) currentVer = "1.0";
            String newVer = JOptionPane.showInputDialog("Enter new version name:", currentVer);
            if (newVer == null || newVer.isEmpty()) {
                appendToLog("Version change cancelled.\n", "debug");
                return;
            }
            String modified = content.replace("android:versionName=\"" + currentVer + "\"", "android:versionName=\"" + newVer + "\"");
            Files.write(manifestFile.toPath(), modified.getBytes(StandardCharsets.UTF_8));
            appendToLog("Changed version: " + currentVer + " -> " + newVer + "\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to change version: " + e.getMessage() + "\n", "error");
        }
    }

    public static void changeVersionCode(String decompiledDir) {
        try {
            File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
            if (!manifestFile.exists()) {
                appendToLog("AndroidManifest.xml not found.\n", "error");
                return;
            }
            String content = new String(Files.readAllBytes(manifestFile.toPath()));
            String currentCode = extractAttribute(content, "android:versionCode");
            if (currentCode == null) currentCode = "1";
            String newCode = JOptionPane.showInputDialog("Enter new version code:", currentCode);
            if (newCode == null || newCode.isEmpty()) {
                appendToLog("Version code change cancelled.\n", "debug");
                return;
            }
            String modified = content.replace("android:versionCode=\"" + currentCode + "\"", "android:versionCode=\"" + newCode + "\"");
            Files.write(manifestFile.toPath(), modified.getBytes(StandardCharsets.UTF_8));
            appendToLog("Changed version code: " + currentCode + " -> " + newCode + "\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to change version code: " + e.getMessage() + "\n", "error");
        }
    }

    public static void changeSigningConfig(String decompiledDir) {
        try {
            File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
            if (manifestFile.exists()) {
                String content = new String(Files.readAllBytes(manifestFile.toPath()));
                boolean v1 = content.contains("android:signingConfig") || content.contains("v1Signature");
                boolean v2 = content.contains("v2Signature");
                boolean v3 = content.contains("v3Signature");
                appendToLog("Existing signing config in manifest:\n", "info");
                appendToLog("  V1 signing: " + (v1 ? "present" : "default (apksigner enables it)") + "\n", "info");
                appendToLog("  V2 signing: " + (v2 ? "present" : "default (apksigner enables it)") + "\n", "info");
                appendToLog("  V3 signing: " + (v3 ? "present" : "default (apksigner enables it)") + "\n", "info");
            } else {
                appendToLog("Manifest not found. Signing config preserved as-is.\n", "info");
            }
            appendToLog("Signing schemes are applied at compile-time by apksigner. Preserving existing config.\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to read signing config: " + e.getMessage() + "\n", "error");
        }
    }

    public static void changeApkName(String decompiledDir) {
        try {
            String currentName = new File(decompiledDir).getName();
            String newName = JOptionPane.showInputDialog("Enter new APK name (without .apk):", currentName + "_mod");
            if (newName == null || newName.isEmpty()) {
                appendToLog("APK name change cancelled.\n", "debug");
                return;
            }
            cacheManager.write_to_cache("custom_apk_name", newName);
            appendToLog("APK name will be: " + newName + ".apk on next recompile\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to change APK name: " + e.getMessage() + "\n", "error");
        }
    }

    public static void changeAppIcon(String decompiledDir) {
        try {
            File resDir = new File(decompiledDir + File.separator + "res");
            if (!resDir.exists() || !resDir.isDirectory()) {
                appendToLog("No res/ directory found. Recompile with resources enabled.\n", "error");
                return;
            }
            JFileChooser fc = genesys.memory.local_storage.chooser(decompiledDir,
                    JFileChooser.FILES_ONLY, "Select new app icon");
            fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Image files (*.png, *.jpg, *.jpeg)", "png", "jpg", "jpeg"));
            if (fc.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) {
                appendToLog("Icon selection cancelled.\n", "debug");
                return;
            }
            File selectedIcon = fc.getSelectedFile();
            byte[] iconBytes = Files.readAllBytes(selectedIcon.toPath());
            List<Path> iconDirs;
            try (java.util.stream.Stream<Path> walk = Files.walk(resDir.toPath())) {
                iconDirs = walk
                        .filter(p -> p.getFileName().toString().startsWith("mipmap") || p.getFileName().toString().startsWith("drawable"))
                        .filter(Files::isDirectory)
                        .flatMap(p -> {
                            try { return Files.list(p); } catch (Exception ex) { return java.util.stream.Stream.empty(); }
                        })
                        .filter(p -> {
                            String name = p.getFileName().toString().toLowerCase();
                            return name.contains("ic_launcher") && (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp"));
                        })
                        .collect(java.util.stream.Collectors.toList());
            }
            if (iconDirs.isEmpty()) {
                appendToLog("No existing launcher icons found. Place your icon manually in res/mipmap-*/\n", "debug");
                return;
            }
            for (Path iconPath : iconDirs) {
                try {
                    Files.write(iconPath, iconBytes);
                    appendToLog("Replaced: " + iconPath + "\n", "debug");
                } catch (Exception ex) {
                    appendToLog("Failed to replace: " + iconPath + "\n", "error");
                }
            }
            appendToLog("App icon replaced in " + iconDirs.size() + " location(s)\n", "result");
        } catch (Exception e) {
            appendToLog("Failed to change app icon: " + e.getMessage() + "\n", "error");
        }
    }

    public static void findRootActivity(String decompiledDir) {
        // Reset static fields
        rootActivityName = "";
        lifecycleOnCreate = false;
        lifecycleOnResume = false;
        lifecycleOnPause = false;
        lifecycleOnDestroy = false;

        File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
        if (!manifestFile.exists()) {
            appendToLog("AndroidManifest.xml not found in: " + decompiledDir + "\n", "error");
            return;
        }
        try {
            String manifest = new String(Files.readAllBytes(manifestFile.toPath()));
            String pkg = extractAttribute(manifest, "package");
            if (pkg == null) pkg = "";
            appendToLog("\n--- Root Activity Analysis ---\n", "important");
            appendToLog("Package: " + pkg + "\n", "info");

            String rootActivity = findLauncherActivity(manifest);
            if (rootActivity == null) {
                rootActivity = findFirstActivity(manifest);
                if (rootActivity == null) {
                    appendToLog("No activity found in manifest.\n", "error");
                    return;
                }
                appendToLog("Root Activity (first defined): " + rootActivity + "\n", "result");
            } else {
                appendToLog("Root Activity (launcher): " + rootActivity + "\n", "result");
            }

            String fqcn = rootActivity.startsWith(".") ? pkg + rootActivity : rootActivity;
            if (!fqcn.contains(".")) fqcn = pkg + "." + rootActivity;
            rootActivityName = fqcn;
            String smaliPath = fqcn.replace('.', File.separatorChar) + ".smali";

            File smaliBase = new File(decompiledDir);
            File[] smaliDirs = smaliBase.listFiles((d, n) -> n.startsWith("smali"));
            String foundPath = null;
            if (smaliDirs != null) {
                for (File sDir : smaliDirs) {
                    File candidate = new File(sDir, smaliPath);
                    if (candidate.exists()) {
                        foundPath = candidate.getAbsolutePath();
                        break;
                    }
                }
            }

            if (foundPath != null) {
                appendToLog("Smali path: " + foundPath + "\n", "debug");
                String smali = new String(Files.readAllBytes(Paths.get(foundPath)));
                lifecycleOnCreate = smali.contains("onCreate");
                lifecycleOnResume = smali.contains("onResume");
                lifecycleOnPause = smali.contains("onPause");
                lifecycleOnDestroy = smali.contains("onDestroy");
                appendToLog("  onCreate:   [" + (lifecycleOnCreate ? "YES" : "NO") + "]\n", lifecycleOnCreate ? "result" : "debug");
                appendToLog("  onDestroy:  [" + (lifecycleOnDestroy ? "YES" : "NO") + "]\n", lifecycleOnDestroy ? "result" : "debug");
                appendToLog("  onPause:    [" + (lifecycleOnPause ? "YES" : "NO") + "]\n", lifecycleOnPause ? "result" : "debug");
                appendToLog("  onResume:   [" + (lifecycleOnResume ? "YES" : "NO") + "]\n", lifecycleOnResume ? "result" : "debug");
            } else {
                appendToLog("Smali file not found for: " + fqcn + "\n", "error");
                appendToLog("Searched in: " + decompiledDir + File.separator + "smali*/" + smaliPath + "\n", "debug");
            }

        } catch (Exception e) {
            appendToLog("Error reading manifest: " + e.getMessage() + "\n", "error");
        }
    }

    ///

    public static void injectOverlayPermissions(String decompiledDir) {
        try {
            File manifestFile = new File(decompiledDir + File.separator + "AndroidManifest.xml");
            if (!manifestFile.exists()) {
                appendToLog("AndroidManifest.xml not found in: " + decompiledDir + "\n", "error");
                return;
            }

            String content = new String(Files.readAllBytes(manifestFile.toPath()));

            boolean hasAlertWindow = content.contains("android.permission.SYSTEM_ALERT_WINDOW");
            boolean hasPostNotifications = content.contains("android.permission.POST_NOTIFICATIONS");

            if (hasAlertWindow && hasPostNotifications) {
                appendToLog("Both overlay permissions already present in manifest.\n", "info");
                return;
            }

            // Build missing permissions block
            StringBuilder permBlock = new StringBuilder("\n");
            if (!hasAlertWindow) {
                permBlock.append("    <uses-permission android:name=\"android.permission.SYSTEM_ALERT_WINDOW\" />\n");
            }
            if (!hasPostNotifications) {
                permBlock.append("    <uses-permission android:name=\"android.permission.POST_NOTIFICATIONS\" />\n");
            }

            // Find insertion point: before <application> tag
            String applicationTag = "<application";
            int insertIdx = content.indexOf(applicationTag);
            if (insertIdx < 0) {
                // Fallback: before </manifest>
                insertIdx = content.indexOf("</manifest>");
                if (insertIdx < 0) {
                    appendToLog("Could not find insertion point in manifest.\n", "error");
                    return;
                }
            }

            String newContent = content.substring(0, insertIdx) + permBlock.toString() + content.substring(insertIdx);
            Files.write(manifestFile.toPath(), newContent.getBytes(StandardCharsets.UTF_8));

            appendToLog("Injected overlay permissions into AndroidManifest.xml\n", "result");
            if (!hasAlertWindow) appendToLog("  + Added SYSTEM_ALERT_WINDOW\n", "result");
            if (!hasPostNotifications) appendToLog("  + Added POST_NOTIFICATIONS\n", "result");

        } catch (Exception e) {
            appendToLog("Failed to inject permissions: " + e.getMessage() + "\n", "error");
        }
    }

}
