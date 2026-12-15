package genesys.anvil_logic.modules.modding.apktool;

import genesys.dependencies.ensure_my_tools_exist;

import javax.swing.*;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.security.Key;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static genesys.anvil_logic.modules.quick_search.sauron_scanner.*;
import static spawner.main_frame.appendToLog;

public class apktool_helper extends apktool_wrapper {

    private static final String default_store_pass = "qwerty667";
    private static final String default_alias = "key0";
    private static final String default_key_pass = "qwerty667";
    private static final String[] fallback_store_passwords = {"qwerty", "android", "123456", "password", "keystore", "changeit"};
    private static final String[] keystore_types = {"JKS", "PKCS12"};

    private static final class keystore_credentials {
        final String path;
        final String store_type;
        final String store_pass;
        final String alias;
        final String key_pass;

        keystore_credentials(String path, String store_type, String store_pass, String alias, String key_pass) {
            this.path = path;
            this.store_type = store_type;
            this.store_pass = store_pass;
            this.alias = alias;
            this.key_pass = key_pass;
        }
    }

    public static boolean detectIl2Cpp(String decompiledDir) {
        try {
            if (decompiledDir == null || decompiledDir.isEmpty()) {
                appendToLog("[il2cpp] decompiled dir is empty", "warning");
                return false;
            }
            File lib_dir = new File(decompiledDir, "lib");
            if (!lib_dir.isDirectory()) {
                appendToLog("[il2cpp] no lib dir at: " + lib_dir, "debug");
                return false;
            }
            File[] abi_dirs = lib_dir.listFiles(File::isDirectory);
            if (abi_dirs == null) {
                appendToLog("[il2cpp] failed to list abi dirs in: " + lib_dir, "warning");
                return false;
            }
            for (File abi : abi_dirs) {
                if (new File(abi, "libil2cpp.so").isFile()) {
                    appendToLog("[il2cpp] found in abi: " + abi.getName(), "debug");
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            appendToLog("[il2cpp] detection failed: " + e, "error");
            return false;
        }
    }

    public static void updateIl2CppStatus(String decompiledDir) {
        final boolean found = detectIl2Cpp(decompiledDir);
        SwingUtilities.invokeLater(() -> {
            try {
                if (il2cppStatusLabel == null) return;
                if (found) {
                    il2cppStatusLabel.setText(" IL2CPP: Detected");
                    il2cppStatusLabel.setForeground(spawner.app_theme.good());
                } else {
                    il2cppStatusLabel.setText(" IL2CPP: Not Detected");
                    il2cppStatusLabel.setForeground(spawner.app_theme.muted());
                }
            } catch (Exception e) {
                appendToLog("[il2cpp] label update failed: " + e, "error");
            }
        });
    }

    public static void updateBadges(String decompiledDir) {
        appendToLog("Processing decompiled : " + decompiledDir, "important");
        appendToLog(separator, "debug");

        Thread worker = new Thread(() -> {
            try {
                appendToLog("Checking for il2cpp : " + decompiledDir, "debug");
                updateIl2CppStatus(decompiledDir);
                ScanResult last_result = getLastResult();
                appendToLog("Last scan result present: " + (last_result != null), "debug");
                appendToLog("Done Processing", "result");
            } catch (Throwable t) {
                appendToLog("Processing decompiled error : " + t, "error");
            }
        }, "scrpy-launcher");
        worker.setDaemon(true);
        worker.start();
    }

    public static boolean run_apksigner(String resPath, String inputApk, String outputApk) throws Exception {
        return run_apksigner(resPath, inputApk, outputApk, true);
    }

    public static boolean run_apksigner(String resPath, String inputApk, String outputApk, boolean logOutput) throws Exception {
        try {
            String default_ks = ensure_my_tools_exist.toolPath("anvil_default_keystore.jks");
            String apksigner_jar = ensure_my_tools_exist.toolPath("apksigner.jar");

            if (apksigner_jar == null || !new File(apksigner_jar).isFile()) {
                appendToLog("[sign] apksigner.jar not found: " + apksigner_jar, "error");
                return false;
            }
            if (inputApk == null || !new File(inputApk).isFile()) {
                appendToLog("[sign] input apk not found: " + inputApk, "error");
                return false;
            }

            keystore_credentials creds = select_keystore(default_ks);
            if (creds == null) {
                appendToLog("[sign] no usable keystore, aborting", "error");
                return false;
            }

            appendToLog("=== FINAL KEYSTORE: " + creds.path + " | type=" + creds.store_type + " | alias=" + creds.alias + " ===", "info");

            List<String> cmd = new ArrayList<>();
            cmd.add("java");
            cmd.add("-jar");
            cmd.add(apksigner_jar);
            cmd.add("sign");
            cmd.add("--ks");
            cmd.add(creds.path);
            if (creds.store_type != null) {
                cmd.add("--ks-type");
                cmd.add(creds.store_type);
            }
            cmd.add("--ks-pass");
            cmd.add("pass:" + creds.store_pass);
            cmd.add("--ks-key-alias");
            cmd.add(creds.alias);
            cmd.add("--key-pass");
            cmd.add("pass:" + creds.key_pass);
            cmd.add("--out");
            cmd.add(outputApk);
            cmd.add(inputApk);

            boolean ok = run_internal_process(cmd, logOutput);
            appendToLog("[sign] apksigner finished ok=" + ok, ok ? "info" : "error");

            try {
                if (Files.deleteIfExists(new File(outputApk + ".idsig").toPath()) && logOutput) {
                    appendToLog("Cleaned up .idsig file.", "debug");
                }
            } catch (Exception e) {
                appendToLog("[sign] idsig cleanup failed: " + e, "warning");
            }
            return ok;
        } catch (Exception e) {
            appendToLog("[sign] run_apksigner failed: " + e, "error");
            throw e;
        }
    }

    private static keystore_credentials select_keystore(String default_ks) {
        boolean use_custom;
        String custom_path;
        String source;

        if (customKeystoreCheckbox != null) {
            use_custom = customKeystoreEnabled;
            custom_path = customKeystorePath;
            source = "live";
        } else {
            source = "cache";
            use_custom = false;
            custom_path = null;
            try {
                if (spawner.main_frame.cacheManager != null) {
                    spawner.main_frame.cacheManager.flush();
                    use_custom = spawner.main_frame.cacheManager.loadCheckbox("custom_keystore", false);
                    custom_path = spawner.main_frame.cacheManager.read_from_cache("keystore_path");
                }
            } catch (Exception e) {
                appendToLog("[keystore] cache read failed: " + e, "error");
            }
        }

        appendToLog("=== KEYSTORE SELECTION === source=" + source + " custom_enabled=" + use_custom + " path=[" + custom_path + "]", "info");

        if (use_custom) {
            String path = custom_path == null ? "" : custom_path.trim();
            if (path.isEmpty()) {
                appendToLog("[keystore] custom path is empty, using default", "warning");
            } else if (!new File(path).isFile()) {
                appendToLog("[keystore] custom file does not exist: " + path + ", using default", "warning");
            } else {
                keystore_credentials creds = resolve_credentials(path);
                if (creds != null) {
                    appendToLog("[keystore] using custom keystore: " + path, "result");
                    return creds;
                }
                appendToLog("[keystore] custom keystore could not be opened, using default", "warning");
            }
        }

        if (default_ks == null || !new File(default_ks).isFile()) {
            appendToLog("[keystore] default keystore missing: " + default_ks, "error");
            return null;
        }
        appendToLog("[keystore] using default keystore: " + default_ks, "info");
        return new keystore_credentials(default_ks, null, default_store_pass, default_alias, default_key_pass);
    }

    private static keystore_credentials resolve_credentials(String ks_path) {
        Set<String> store_passwords = new LinkedHashSet<>();
        store_passwords.add(default_store_pass);
        Collections.addAll(store_passwords, fallback_store_passwords);

        for (String store_type : keystore_types) {
            int pass_index = 0;
            for (String store_pass : store_passwords) {
                pass_index++;
                KeyStore ks;
                try (InputStream in = new FileInputStream(ks_path)) {
                    ks = KeyStore.getInstance(store_type);
                    ks.load(in, store_pass.toCharArray());
                } catch (Exception e) {
                    appendToLog("[keystore] open failed type=" + store_type + " pass#" + pass_index + ": " + e.getClass().getSimpleName() + ": " + e.getMessage(), "debug");
                    continue;
                }

                appendToLog("[keystore] opened type=" + store_type + " with pass#" + pass_index, "info");
                try {
                    List<String> aliases = Collections.list(ks.aliases());
                    appendToLog("[keystore] aliases: " + aliases, "info");

                    List<String> alias_order = new ArrayList<>();
                    if (ks.isKeyEntry(default_alias)) alias_order.add(default_alias);
                    for (String alias : aliases) {
                        if (!alias_order.contains(alias) && ks.isKeyEntry(alias)) alias_order.add(alias);
                    }
                    if (alias_order.isEmpty()) {
                        appendToLog("[keystore] no private key entries in keystore type=" + store_type, "warning");
                        continue;
                    }

                    Set<String> key_passwords = new LinkedHashSet<>();
                    key_passwords.add(default_key_pass);
                    key_passwords.add(store_pass);

                    for (String alias : alias_order) {
                        for (String key_pass : key_passwords) {
                            try {
                                Key key = ks.getKey(alias, key_pass.toCharArray());
                                if (key != null) {
                                    appendToLog("[keystore] verified alias=" + alias + " type=" + store_type, "info");
                                    return new keystore_credentials(ks_path, store_type, store_pass, alias, key_pass);
                                }
                            } catch (Exception e) {
                                appendToLog("[keystore] key recover failed alias=" + alias + ": " + e.getClass().getSimpleName() + ": " + e.getMessage(), "debug");
                            }
                        }
                    }
                    appendToLog("[keystore] no alias could be unlocked with known passwords type=" + store_type, "warning");
                } catch (Exception e) {
                    appendToLog("[keystore] inspection failed type=" + store_type + ": " + e, "warning");
                }
            }
        }

        appendToLog("[keystore] validation failed for: " + ks_path, "error");
        return null;
    }

    private static boolean run_internal_process(List<String> cmd) throws Exception {
        return run_internal_process(cmd, true);
    }

    private static boolean run_internal_process(List<String> cmd, boolean logOutput) throws Exception {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            process = pb.start();
            currentProcess = process;

            try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (logOutput) appendToLog(line, "debug");
                    if (currentProcess == null) {
                        appendToLog("[process] cancelled by user", "warning");
                        process.destroy();
                        return false;
                    }
                }
            }

            int exit_code = process.waitFor();
            appendToLog("[process] exit code: " + exit_code, exit_code == 0 ? "debug" : "error");
            return exit_code == 0;
        } catch (Exception e) {
            appendToLog("[process] execution failed: " + e, "error");
            if (process != null) process.destroyForcibly();
            throw e;
        } finally {
            currentProcess = null;
        }
    }

    public static void checkHeapUsage() {
        try {
            appendToLog("Calculating heap size", "debug");
            appendToLog(separator, "debug");

            Runtime runtime = Runtime.getRuntime();
            long total_memory = runtime.totalMemory();
            long free_memory = runtime.freeMemory();
            long max_memory = runtime.maxMemory();
            long used_memory = total_memory - free_memory;
            double used_percent = max_memory > 0 ? (double) used_memory / max_memory * 100.0 : 0.0;

            double mb = 1024.0 * 1024.0;
            appendToLog(String.format(Locale.ROOT, "Heap: Used=%.1f MB / Total=%.1f MB / Max=%.1f MB (%.0f%%)",
                    used_memory / mb, total_memory / mb, max_memory / mb, used_percent), "debug");

            if (used_percent > 80.0) {
                appendToLog(String.format(Locale.ROOT, "[!] CRITICAL HEAP USAGE: %.0f%% used. Consider restarting for faster performance.", used_percent), "error");
                genesys.tools.utility_tools.play_critical_heap_sound();
                spawner.main_frame.showVolcanoAnimation();
            } else if (used_percent > 60.0) {
                appendToLog(String.format(Locale.ROOT, "[WARN] High heap usage: %.0f%%", used_percent), "warning");
            }
        } catch (Exception e) {
            appendToLog("[heap] check failed: " + e, "error");
        }
    }
}