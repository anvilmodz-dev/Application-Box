package genesys.anvil_logic.modules.harness.owlcat_video_harness;

import genesys.dependencies.ensure_my_tools_exist;
import genesys.memory.local_storage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Resolves OwlCat Video runtime paths and tool availability.
 * All Python/Node/FFmpeg invocations go through here so we can ship a self-contained
 * ApkBox_Environment/Resources/owlcat_tools bundle and avoid PATH surprises.
 * Efficiency: lazy probe + memoized results, no repeated ProcessBuilder startups.
 */
public final class owlcat_video_runtime {

    private static volatile File resolvedToolsRoot;
    private static volatile File resolvedPython;
    private static volatile File resolvedNode;
    private static volatile Boolean ffmpegAvailable;
    private static volatile String pythonVersion;
    private static volatile String nodeVersion;

    private owlcat_video_runtime() { throw new AssertionError("no instances"); }

    public static File toolsRoot() {
        File cached = resolvedToolsRoot;
        if (cached != null && cached.isDirectory()) return cached;
        synchronized (owlcat_video_runtime.class) {
            if (resolvedToolsRoot != null && resolvedToolsRoot.isDirectory()) return resolvedToolsRoot;
            String base = local_storage.get_default_path();
            File[] candidates = new File[]{
                new File(base, "ApkBox_Environment/Resources/owlcat_tools"),
                new File(base, "build/classes/java/ApkBox_Environment/Resources/owlcat_tools"),
                new File(base, "../build/classes/java/ApkBox_Environment/Resources/owlcat_tools"),
                new File(System.getProperty("user.dir"), "build/classes/java/ApkBox_Environment/Resources/owlcat_tools"),
            };
            for (File c : candidates) {
                owlcat_video_logger.debug("runtime: probing toolsRoot " + c.getAbsolutePath() + " exists=" + c.isDirectory());
                if (c.isDirectory() && new File(c, "tools").isDirectory()) {
                    resolvedToolsRoot = c;
                    owlcat_video_logger.info("runtime: toolsRoot resolved -> " + c.getAbsolutePath());
                    return c;
                }
            }
            // classpath fallback: src/main/resources
            try {
                java.net.URL url = owlcat_video_runtime.class.getClassLoader().getResource("owlcat_tools/config.yaml");
                if (url != null) {
                    File cp = new File(url.toURI()).getParentFile();
                    if (cp != null && cp.isDirectory()) {
                        resolvedToolsRoot = cp;
                        owlcat_video_logger.info("runtime: toolsRoot via classpath -> " + cp.getAbsolutePath());
                        return cp;
                    }
                }
            } catch (Exception e) { owlcat_video_logger.debug("runtime: classpath probe failed " + e.getMessage()); }
            // fallback to first candidate even if missing
            resolvedToolsRoot = candidates[0];
            owlcat_video_logger.warn("runtime: toolsRoot fallback (may be missing) -> " + resolvedToolsRoot.getAbsolutePath());
            return resolvedToolsRoot;
        }
    }

    public static File pythonExecutable() {
        File cached = resolvedPython;
        if (cached != null) return cached;
        synchronized (owlcat_video_runtime.class) {
            if (resolvedPython != null) return resolvedPython;
            String[] names = System.getProperty("os.name").toLowerCase().contains("win")
                    ? new String[]{"python.exe", "python3.exe", "py.exe"}
                    : new String[]{"python3", "python"};
            for (String n : names) {
                File probed = probeOnPath(n);
                if (probed != null) {
                    resolvedPython = probed;
                    owlcat_video_logger.info("runtime: python resolved -> " + probed.getAbsolutePath());
                    return probed;
                }
            }
            // try common Windows py launcher
            if (System.getProperty("os.name").toLowerCase().contains("win")) {
                try {
                    Process p = new ProcessBuilder("py", "-3", "--version").start();
                    if (p.waitFor() == 0) {
                        File f = new File("py");
                        resolvedPython = f;
                        owlcat_video_logger.info("runtime: python via py launcher");
                        return f;
                    }
                } catch (Exception ignored) {}
            }
            resolvedPython = new File("python");
            owlcat_video_logger.warn("runtime: python fallback -> python (PATH)");
            return resolvedPython;
        }
    }

    public static File nodeExecutable() {
        File cached = resolvedNode;
        if (cached != null) return cached;
        synchronized (owlcat_video_runtime.class) {
            if (resolvedNode != null) return resolvedNode;
            File probed = probeOnPath(System.getProperty("os.name").toLowerCase().contains("win") ? "node.exe" : "node");
            if (probed == null) probed = probeOnPath("node");
            if (probed == null) probed = probeOnPath("nodejs");
            if (probed != null) {
                resolvedNode = probed;
                owlcat_video_logger.info("runtime: node resolved -> " + probed.getAbsolutePath());
                return probed;
            }
            resolvedNode = new File("node");
            owlcat_video_logger.warn("runtime: node fallback -> node (PATH)");
            return resolvedNode;
        }
    }

    public static boolean isFfmpegAvailable() {
        Boolean cached = ffmpegAvailable;
        if (cached != null) return cached;
        synchronized (owlcat_video_runtime.class) {
            if (ffmpegAvailable != null) return ffmpegAvailable;
            File bundled = ensure_my_tools_exist.findTool(
                    System.getProperty("os.name").toLowerCase().contains("win") ? "ffmpeg.exe" : "ffmpeg");
            if (bundled != null && bundled.canExecute()) {
                ffmpegAvailable = true;
                owlcat_video_logger.info("runtime: ffmpeg bundled -> " + bundled.getAbsolutePath());
                return true;
            }
            File probed = probeOnPath("ffmpeg");
            if (probed == null && System.getProperty("os.name").toLowerCase().contains("win")) probed = probeOnPath("ffmpeg.exe");
            ffmpegAvailable = probed != null;
            owlcat_video_logger.info("runtime: ffmpeg PATH=" + ffmpegAvailable + (probed != null ? " -> " + probed.getAbsolutePath() : ""));
            return ffmpegAvailable;
        }
    }

    public static String pythonVersion() {
        if (pythonVersion != null) return pythonVersion;
        synchronized (owlcat_video_runtime.class) {
            if (pythonVersion != null) return pythonVersion;
            try {
                File py = pythonExecutable();
                List<String> cmd = new ArrayList<>();
                if (py.getName().equals("py")) { cmd.add(py.getAbsolutePath()); cmd.add("-3"); cmd.add("--version"); }
                else { cmd.add(py.getAbsolutePath()); cmd.add("--version"); }
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.redirectErrorStream(true);
                Process p = pb.start();
                String out = new String(p.getInputStream().readAllBytes()).trim();
                p.waitFor();
                pythonVersion = out.isEmpty() ? "unknown" : out;
            } catch (Exception e) { pythonVersion = "unknown (" + e.getMessage() + ")"; }
            owlcat_video_logger.info("runtime: pythonVersion=" + pythonVersion);
            return pythonVersion;
        }
    }

    public static String nodeVersion() {
        if (nodeVersion != null) return nodeVersion;
        synchronized (owlcat_video_runtime.class) {
            if (nodeVersion != null) return nodeVersion;
            try {
                File node = nodeExecutable();
                ProcessBuilder pb = new ProcessBuilder(node.getAbsolutePath(), "--version");
                pb.redirectErrorStream(true);
                Process p = pb.start();
                String out = new String(p.getInputStream().readAllBytes()).trim();
                p.waitFor();
                nodeVersion = out.isEmpty() ? "unknown" : out;
            } catch (Exception e) { nodeVersion = "unknown (" + e.getMessage() + ")"; }
            owlcat_video_logger.info("runtime: nodeVersion=" + nodeVersion);
            return nodeVersion;
        }
    }

    public static boolean isRemotionAvailable() {
        File root = toolsRoot();
        File composer = new File(root, "remotion-composer");
        File pkg = new File(composer, "package.json");
        boolean ok = composer.isDirectory() && pkg.isFile() && nodeVersion() != null;
        owlcat_video_logger.debug("runtime: remotionAvailable=" + ok + " composer=" + composer.getAbsolutePath());
        return ok;
    }

    public static Path projectWorkspace(String slug) {
        File base = new File(local_storage.get_default_path(), "ApkBox_Environment/Resources/owlcat_tools/projects");
        if (!base.isDirectory()) base.mkdirs();
        String safe = slug == null ? "untitled" : slug.toLowerCase().replaceAll("[^a-z0-9-_]+", "-").replaceAll("^-|-$", "");
        if (safe.isEmpty()) safe = "untitled";
        Path p = Paths.get(base.getAbsolutePath(), safe);
        owlcat_video_logger.debug("runtime: workspace slug=" + slug + " -> " + p);
        return p;
    }

    public static void ensureWorkspace(Path ws) {
        try {
            Files.createDirectories(ws);
            Files.createDirectories(ws.resolve("artifacts"));
            Files.createDirectories(ws.resolve("assets/images"));
            Files.createDirectories(ws.resolve("assets/video"));
            Files.createDirectories(ws.resolve("assets/audio"));
            Files.createDirectories(ws.resolve("renders"));
            owlcat_video_logger.debug("runtime: ensured workspace " + ws);
        } catch (Exception e) { owlcat_video_logger.warn("runtime: ensureWorkspace failed " + e.getMessage()); }
    }

    private static File probeOnPath(String exe) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        String[] parts = pathEnv.split(File.pathSeparator);
        for (String part : parts) {
            try {
                File f = new File(part, exe);
                if (f.isFile() && f.canExecute()) return f;
                // also try without .exe suffix probe
                if (!exe.contains(".")) {
                    File fe = new File(part, exe + ".exe");
                    if (fe.isFile() && fe.canExecute()) return fe;
                }
            } catch (Exception ignored) {}
        }
        // also try which/where
        try {
            String probeCmd = System.getProperty("os.name").toLowerCase().contains("win") ? "where" : "which";
            Process p = new ProcessBuilder(probeCmd, exe).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            if (!out.isEmpty()) {
                String first = out.split("\\R")[0].trim();
                File f = new File(first);
                if (f.isFile()) return f;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static String summary() {
        return "toolsRoot=" + toolsRoot().getAbsolutePath()
                + " | python=" + pythonExecutable().getAbsolutePath() + " " + pythonVersion()
                + " | node=" + nodeExecutable().getAbsolutePath() + " " + nodeVersion()
                + " | ffmpeg=" + isFfmpegAvailable() + " | remotion=" + isRemotionAvailable();
    }
}
