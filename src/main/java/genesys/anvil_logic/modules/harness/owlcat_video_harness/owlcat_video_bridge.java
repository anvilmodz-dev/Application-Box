package genesys.anvil_logic.modules.harness.owlcat_video_harness;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * Bridge to OpenMontage Python tools.
 * Executes python snippets against the bundled owlcat_tools tree via ProcessBuilder.
 * Efficiency: single python invocation per operation, timeouts, output caps, no shell injection.
 * All calls are logged to owlcat_video_logger + main logcat.
 */
public final class owlcat_video_bridge {

    private static final int DEFAULT_TIMEOUT_SEC = 90;
    private static final int MAX_OUTPUT_CHARS = 200_000;
    private static final ExecutorService EXEC = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "owlcat-video-bridge");
        t.setDaemon(true);
        return t;
    });

    private owlcat_video_bridge() { throw new AssertionError("no instances"); }

    public static final class BridgeResult {
        public final boolean ok;
        public final String stdout;
        public final String stderr;
        public final int exitCode;
        public final long millis;
        BridgeResult(boolean ok, String out, String err, int code, long ms) {
            this.ok = ok; this.stdout = out; this.stderr = err; this.exitCode = code; this.millis = ms;
        }
    }

    public static BridgeResult runPythonSnippet(String snippet, Map<String,String> envOverrides, int timeoutSec) {
        long t0 = System.currentTimeMillis();
        File toolsRoot = owlcat_video_runtime.toolsRoot();
        File py = owlcat_video_runtime.pythonExecutable();
        List<String> cmd = new ArrayList<>();
        if (py.getName().equals("py")) {
            cmd.add(py.getAbsolutePath()); cmd.add("-3"); cmd.add("-c"); cmd.add(snippet);
        } else {
            cmd.add(py.getAbsolutePath()); cmd.add("-c"); cmd.add(snippet);
        }
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(toolsRoot);
        Map<String,String> env = pb.environment();
        if (envOverrides != null) env.putAll(envOverrides);
        // inject video provider keys into env for this invocation (first key per provider)
        for (owlcat_video_config.VideoProvider vp : owlcat_video_config.CATALOG) {
            String k = owlcat_video_config.getKey(vp);
            if (k != null && !k.isEmpty() && !env.containsKey(vp.envVar)) env.put(vp.envVar, k);
        }
        pb.redirectErrorStream(false);
        owlcat_video_logger.debug("bridge: exec snippet " + snippet.substring(0, Math.min(120, snippet.length())).replace("\n"," ") + " ...");
        try {
            Process p = pb.start();
            Future<String> outF = EXEC.submit(() -> readCapped(p.getInputStream()));
            Future<String> errF = EXEC.submit(() -> readCapped(p.getErrorStream()));
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                long ms = System.currentTimeMillis() - t0;
                owlcat_video_logger.warn("bridge: timeout " + timeoutSec + "s snippet=" + snippet.substring(0, Math.min(60, snippet.length())));
                return new BridgeResult(false, "", "timeout after " + timeoutSec + "s", -1, ms);
            }
            int code = p.exitValue();
            String out = getQuiet(outF);
            String err = getQuiet(errF);
            long ms = System.currentTimeMillis() - t0;
            boolean ok = code == 0;
            if (ok) owlcat_video_logger.perf("bridge: python snippet", ms, "exit0 out=" + out.length());
            else owlcat_video_logger.warn("bridge: python exit=" + code + " err=" + truncate(err, 400) + " out=" + truncate(out, 400));
            return new BridgeResult(ok, out, err, code, ms);
        } catch (Exception e) {
            long ms = System.currentTimeMillis() - t0;
            owlcat_video_logger.error("bridge: exec failed " + e.getMessage(), e);
            return new BridgeResult(false, "", e.getMessage(), -1, ms);
        }
    }

    public static BridgeResult providerMenuSummary() {
        String snippet = ""
                + "import json, sys;\n"
                + "try:\n"
                + " from tools.tool_registry import registry\n"
                + " registry.discover()\n"
                + " print(json.dumps(registry.provider_menu_summary(), indent=2))\n"
                + "except Exception as e:\n"
                + " print(json.dumps({'error': str(e)}))\n"
                + " sys.exit(1)\n";
        return runPythonSnippet(snippet, null, 30);
    }

    /**
     * Execute a snippet with automatic key rotation on 429/rate-limit.
     * Iterates over all stored keys for the given provider id until success or keys exhausted.
     */
    public static BridgeResult runWithKeyRotation(String providerId, String snippetTemplate, int timeoutSec) {
        owlcat_video_config.VideoProvider vp = owlcat_video_config.byId(providerId);
        if (vp == null) return runPythonSnippet(snippetTemplate, null, timeoutSec);
        List<String> keys = owlcat_video_config.getKeys(vp);
        if (keys.isEmpty()) {
            owlcat_video_logger.warn("bridge: no keys for " + providerId + " - single attempt");
            return runPythonSnippet(snippetTemplate, null, timeoutSec);
        }
        BridgeResult last = null;
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            Map<String,String> env = new HashMap<>();
            env.put(vp.envVar, key);
            owlcat_video_logger.info("bridge: rotation attempt " + (i+1) + "/" + keys.size() + " provider=" + providerId);
            BridgeResult r = runPythonSnippet(snippetTemplate, env, timeoutSec);
            last = r;
            String combined = (r.stdout == null ? "" : r.stdout) + (r.stderr == null ? "" : r.stderr);
            boolean rateLimited = r.exitCode != 0 && (combined.contains("429") || combined.toLowerCase().contains("rate limit") || combined.toLowerCase().contains("rate_limit") || combined.toLowerCase().contains("too many requests"));
            if (r.ok) {
                if (i > 0) owlcat_video_logger.result("bridge: rotation succeeded on key " + (i+1) + " for " + providerId);
                return r;
            }
            if (!rateLimited) {
                owlcat_video_logger.warn("bridge: attempt " + (i+1) + " failed non-429 for " + providerId + " code=" + r.exitCode);
                return r;
            }
            owlcat_video_logger.warn("bridge: key " + (i+1) + " rate-limited for " + providerId + " - trying next");
        }
        return last != null ? last : new BridgeResult(false, "", "no keys tried", -1, 0);
    }

    public static BridgeResult subtitleGen(Path segmentsJson, String format, Path outPath, int maxWords, String highlight) {
        String fmt = format == null ? "srt" : format;
        String snippet = String.format(Locale.ROOT,
                "import json; from pathlib import Path; from tools.subtitle.subtitle_gen import SubtitleGen\n"
                + "segs=json.loads(Path(r'%s').read_text(encoding='utf-8'))\n"
                + "tool=SubtitleGen()\n"
                + "res=tool.execute({'segments': segs, 'format': '%s', 'output_path': r'%s', 'max_words_per_cue': %d, 'highlight_style': '%s'})\n"
                + "print(json.dumps({'success': res.success, 'data': res.data, 'artifacts': res.artifacts, 'error': res.error}))\n",
                segmentsJson.toAbsolutePath().toString().replace("\\","\\\\"),
                fmt,
                outPath.toAbsolutePath().toString().replace("\\","\\\\"),
                maxWords,
                highlight == null ? "none" : highlight);
        return runPythonSnippet(snippet, null, 30);
    }

    public static BridgeResult videoProbeInfo(Path videoPath) {
        String snippet = String.format(Locale.ROOT,
                "import subprocess, json, shutil; p=r'%s';\n"
                + "out=subprocess.check_output(['ffprobe','-v','quiet','-print_format','json','-show_format','-show_streams',p], text=True)\n"
                + "print(out)\n",
                videoPath.toAbsolutePath().toString().replace("\\","\\\\"));
        return runPythonSnippet(snippet, null, 15);
    }

    public static BridgeResult listPipelines() {
        String snippet = ""
                + "import json, pathlib; p=pathlib.Path('pipeline_defs')\n"
                + "items=[]\n"
                + "for f in p.glob('*.yaml'):\n"
                + "  import yaml; data=yaml.safe_load(f.read_text(encoding='utf-8'))\n"
                + "  items.append({'file': f.name, 'name': data.get('name'), 'description': data.get('description','')[:120]})\n"
                + "print(json.dumps(items, indent=2))\n";
        return runPythonSnippet(snippet, null, 15);
    }

    private static String readCapped(InputStream in) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) != -1) {
                sb.append(buf, 0, n);
                if (sb.length() > MAX_OUTPUT_CHARS) { sb.append("\n...[truncated]"); break; }
            }
            return sb.toString();
        } catch (IOException e) { return ""; }
    }

    private static String getQuiet(Future<String> f) {
        try { return f.get(5, TimeUnit.SECONDS); } catch (Exception e) { return ""; }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "...[" + s.length() + "]" : s;
    }
}
