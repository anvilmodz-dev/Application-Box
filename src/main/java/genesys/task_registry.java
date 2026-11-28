package genesys;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Central registry for external processes started by KIT.
 *
 * Every long-running tool invocation (apktool, zipalign, apksigner, adb,
 * scrcpy, ffmpeg, yt-dlp, frida, ...) can register itself here so the Task
 * Manager view can show elapsed time, CPU usage, live state and offer
 * kill / restart without guessing which OS process belongs to which panel.
 */
public final class task_registry {

    private task_registry() {}

    private static final AtomicLong SEQ = new AtomicLong(1);
    private static final Map<Long, Task> TASKS = new ConcurrentHashMap<>();

    public static final class Task {
        public final long id;
        public final String name;
        public final List<String> command;
        public final long startMillis;
        private volatile Process process;
        private volatile String state = "running";

        Task(long id, String name, Process process, List<String> command, long startMillis) {
            this.id = id;
            this.name = name;
            this.process = process;
            this.command = command == null ? Collections.emptyList() : new ArrayList<>(command);
            this.startMillis = startMillis;
        }

        public Process process() { return process; }

        public String state() {
            Process p = process;
            if (p != null && !p.isAlive() && "running".equals(state)) return "exited";
            return state;
        }

        public boolean alive() {
            Process p = process;
            return p != null && p.isAlive();
        }

        public long elapsedMillis() {
            return System.currentTimeMillis() - startMillis;
        }

        public long cpuMillis() {
            Process p = process;
            if (p == null) return -1;
            try {
                return p.info().totalCpuDuration().map(java.time.Duration::toMillis).orElse(-1L);
            } catch (Exception e) {
                return -1L;
            }
        }

        public long pid() {
            Process p = process;
            return p == null ? -1 : p.pid();
        }

        public String commandLine() {
            return command.isEmpty() ? "<unknown>" : String.join(" ", command);
        }

        void setState(String s) { this.state = s; }
    }

    /** Registers an already-started process. */
    public static Task register(String name, Process process, List<String> command) {
        long id = SEQ.getAndIncrement();
        Task t = new Task(id, name == null ? "task" : name, process, command, System.currentTimeMillis());
        TASKS.put(id, t);
        try {
            process.onExit().thenAccept(p -> t.setState("exited"));
        } catch (Exception ignored) {}
        return t;
    }

    /**
     * Starts a process, streams merged stdout/stderr to {@code logger} and
     * registers it for the Task Manager.
     */
    public static Task run(String name, List<String> command, Consumer<String> logger) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        Task t = register(name, p, command);
        Thread reader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (logger != null) logger.accept(line);
                }
            } catch (Exception ignored) {
            } finally {
                t.setState("exited");
            }
        }, "task-" + t.id + "-reader");
        reader.setDaemon(true);
        reader.start();
        return t;
    }

    public static void unregister(Task t) {
        if (t != null) TASKS.remove(t.id);
    }

    /** True when {@code pid} belongs to a task this kit launched. */
    public static boolean isRegistryPid(long pid) {
        for (Task t : TASKS.values()) {
            if (t.pid() == pid) return true;
        }
        return false;
    }

    /** Finds a registered task by its OS pid. */
    public static Task findTaskByPid(long pid) {
        for (Task t : TASKS.values()) {
            if (t.pid() == pid) return t;
        }
        return null;
    }

    public static List<Task> all() {
        List<Task> out = new ArrayList<>(TASKS.values());
        out.sort((a, b) -> Long.compare(a.startMillis, b.startMillis));
        return out;
    }

    public static int runningCount() {
        int n = 0;
        for (Task t : TASKS.values()) if (t.alive()) n++;
        return n;
    }

    /** Force-kills the task process. */
    public static boolean kill(long id) {
        Task t = TASKS.get(id);
        if (t == null) return false;
        Process p = t.process();
        if (p == null) return false;
        try {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
            t.setState("killed");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Relaunches a task with the same command. Returns the new task, or
     * null when the original command is unknown.
     */
    public static Task restart(long id, Consumer<String> logger) {
        Task t = TASKS.get(id);
        if (t == null || t.command.isEmpty()) return null;
        try {
            kill(id);
            return run(t.name, t.command, logger);
        } catch (Exception e) {
            return null;
        }
    }

    /** Relaunches a registered task by its OS pid. */
    public static Task restartByPid(long pid, Consumer<String> logger) {
        Task t = findTaskByPid(pid);
        if (t == null) return null;
        return restart(t.id, logger);
    }
}
