package genesys.anvil_logic.modules.avd_emulator_workshop.avd_instance_manager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static spawner.main_frame.appendToLog;

public class adb_shell_util {

    public static class AdbResult {
        public final int exitCode;
        public final String output;

        public AdbResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
        }

        public boolean success() {
            return exitCode == 0;
        }

        public boolean outputContains(String needle) {
            return output.toLowerCase().contains(needle.toLowerCase());
        }
    }

    public static volatile Process currentProcess;

    public volatile boolean quietMode = false;

    private String adbPath;

    public adb_shell_util(String adbPath) {
        this.adbPath = (adbPath == null || adbPath.trim().isEmpty()) ? "adb" : adbPath.trim();
    }

    public String getAdbPath() {
        return adbPath;
    }

    public void setAdbPath(String path) {
        if (path != null && !path.trim().isEmpty()) adbPath = path.trim();
    }

    public AdbResult run(List<String> args, long timeoutSeconds, boolean logOutput) {
        List<String> cmd = new ArrayList<>();
        cmd.add(adbPath);
        cmd.addAll(args);
        return runRaw(cmd, timeoutSeconds, logOutput);
    }

    public AdbResult shell(String command, long timeoutSeconds, boolean logOutput) {
        return run(List.of("shell", command), timeoutSeconds, logOutput);
    }

    public AdbResult su(String command, long timeoutSeconds, boolean logOutput) {
        return run(List.of("shell", "su", "-c", command), timeoutSeconds, logOutput);
    }

    public AdbResult runOn(String serial, List<String> args, long timeoutSeconds, boolean logOutput) {
        List<String> a = new ArrayList<>();
        if (serial != null && !serial.trim().isEmpty()) {
            a.add("-s");
            a.add(serial.trim());
        }
        a.addAll(args);
        return run(a, timeoutSeconds, logOutput);
    }

    public AdbResult shellOn(String serial, String command, long timeoutSeconds, boolean logOutput) {
        return runOn(serial, List.of("shell", command), timeoutSeconds, logOutput);
    }

    public AdbResult suOn(String serial, String command, long timeoutSeconds, boolean logOutput) {
        return runOn(serial, List.of("shell", "su", "-c", command), timeoutSeconds, logOutput);
    }

    public AdbResult push(String serial, String localFile, String remotePath, long timeoutSeconds, boolean logOutput) {
        return runOn(serial, List.of("push", localFile, remotePath), timeoutSeconds, logOutput);
    }

    public AdbResult runRaw(List<String> cmd, long timeoutSeconds, boolean logOutput) {
        long start = System.currentTimeMillis();
        if (!quietMode) appendToLog("adb > " + String.join(" ", cmd), "debug");
        StringBuilder out = new StringBuilder();
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            p = pb.start();
            currentProcess = p;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (logOutput && !line.trim().isEmpty()) {
                        appendToLog("  adb | " + line, "info");
                    }
                    out.append(line).append("\n");
                }
            }
            boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                appendToLog("adb command timed out after " + timeoutSeconds + "s and was killed.", "error");
                return new AdbResult(-1, out + "[Timed out after " + timeoutSeconds + "s]");
            }
            long dur = System.currentTimeMillis() - start;
            if (!quietMode) appendToLog("adb exit=" + p.exitValue() + " in " + dur + "ms", "debug");
            return new AdbResult(p.exitValue(), out.toString());
        } catch (Exception e) {
            appendToLog("adb execution error: " + e.getMessage(), "error");
            return new AdbResult(-1, out + "[Exception: " + e.getMessage() + "]");
        } finally {
            if (p != null && currentProcess == p) currentProcess = null;
        }
    }

    public void killCurrent() {
        if (currentProcess != null && currentProcess.isAlive()) {
            try {
                currentProcess.destroyForcibly();
            } catch (Exception ignored) {
            }
            currentProcess = null;
        }
    }
}
